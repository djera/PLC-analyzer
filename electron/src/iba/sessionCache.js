const OMIT = new Set(['actualValue', 'actualValues', 'lastUpdateTime', 'receivedAt', 'stale', 'connectionState', 'connected', 'lastException', 'running', 'history', 'graphs']);
const SCHEMA_OMIT = new Set([...OMIT, 'observingList', 'observingHash', 'recordingSession', 'refreshTime', 'lastError']);
const valueAtPath = (sessions, keyPath) => (Array.isArray(keyPath) ? keyPath.reduce((value, key) => value?.[key], sessions) : undefined);
const addressKey = (ip, memAddress) => JSON.stringify([ip, memAddress]);

// Compare the hashes received with loaded schemas, without hashing DB definitions again.
export function getSchemaCacheVersions(sessions) {
  return Object.fromEntries(Object.entries(sessions).map(([ip, session]) => [ip, JSON.stringify([session.schemaHash ?? null, session.name ?? null, Array.isArray(session.dbList)])]));
}

export function serializeSchemaCache(sessions) {
  return JSON.stringify(sessions, (key, child) => (SCHEMA_OMIT.has(key) ? undefined : child));
}

export function serializeMonitoringCache(sessions, groups) {
  const paths = new Map();
  const cachedGroups = groups.map((group) => ({
    ...group,
    objects: group.objects.map(({ value, ...item }) => {
      const schemaValue = valueAtPath(sessions, item.keyPath);
      const inSchema = item.keyPath?.[0] === group.ip && item.keyPath?.[1] !== 'observingList' && value?.memAddress && schemaValue?.memAddress === value.memAddress;
      if (inSchema) paths.set(addressKey(group.ip, value.memAddress), item.keyPath);
      return { ...item, memAddress: value?.memAddress, ...(inSchema ? {} : { fallbackValue: value }) };
    })
  }));
  const observing = Object.fromEntries(
    Object.entries(sessions)
      .filter(([, session]) => Array.isArray(session.observingList))
      .map(([ip, session]) => [
        ip,
        {
          observingHash: session.observingHash,
          values: session.observingList.map((value) => {
            const keyPath = paths.get(addressKey(ip, value.memAddress));
            return { memAddress: value.memAddress, ...(keyPath ? { keyPath } : { fallbackValue: value }) };
          })
        }
      ])
  );
  return JSON.stringify({ groups: cachedGroups, observing }, (key, child) => (OMIT.has(key) ? undefined : child));
}

function restoreMonitoringCache(sessions, monitoring) {
  const resolved = new Map();
  const resolve = (ip, item) => {
    if (item.memAddress) {
      const value = valueAtPath(sessions, item.keyPath);
      if (item.keyPath?.[0] === ip && item.keyPath?.[1] !== 'observingList' && value?.memAddress === item.memAddress) return { value, keyPath: item.keyPath };
      const key = addressKey(ip, item.memAddress);
      if (resolved.has(key)) return resolved.get(key);
      const visit = (value, keyPath) => {
        if (!value || typeof value !== 'object') return null;
        if (typeof value.type === 'string' && value.memAddress === item.memAddress) return { value, keyPath };
        for (const [name, child] of Object.entries(value)) {
          if (name === 'observingList' || name === 'recordingSession' || !child || typeof child !== 'object') continue;
          const found = visit(child, [...keyPath, Array.isArray(value) ? Number(name) : name]);
          if (found) return found;
        }
        return null;
      };
      const found = visit(sessions[ip]?.dbList, [ip, 'dbList']);
      if (found) {
        resolved.set(key, found);
        return found;
      }
    }
    return item.fallbackValue ? { value: item.fallbackValue, keyPath: item.keyPath } : null;
  };
  for (const [ip, observing] of Object.entries(monitoring.observing ?? {})) {
    if (!sessions[ip]) continue;
    sessions[ip] = {
      ...sessions[ip],
      observingHash: observing.observingHash,
      observingList: observing.values.map((item) => resolve(ip, item)?.value).filter(Boolean)
    };
  }
  const groups = (monitoring.groups ?? []).map((group) => {
    const paths = new Map();
    const objects = group.objects
      .map(({ memAddress, fallbackValue, ...item }) => {
        const match = resolve(group.ip, { ...item, memAddress, fallbackValue });
        if (!match) return null;
        const keyPath = match.keyPath ?? item.keyPath;
        const pathKey = JSON.stringify(keyPath);
        paths.set(item.pathKey, pathKey);
        return { ...item, value: match.value, keyPath, pathKey, path: 'data.' + keyPath.join('.') };
      })
      .filter(Boolean);
    return { ...group, objects, ...(group.displayOrder ? { displayOrder: group.displayOrder.map((path) => paths.get(path) ?? path) } : {}) };
  });
  return { sessions, groups };
}

function openCache() {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open('iba-session-cache', 1);
    request.onupgradeneeded = () => request.result.createObjectStore('hosts');
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
    request.onblocked = () => reject(new Error('IBA cache is blocked by another tab'));
  });
}

function readCacheEntry(db, key) {
  return new Promise((resolve, reject) => {
    const request = db.transaction('hosts').objectStore('hosts').get(key);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

const yieldCacheWork = () => new Promise((resolve) => setTimeout(resolve, 16));

export async function readSessionCache(host, { onRestore, onProgress, isCancelled = () => false } = {}) {
  const db = await openCache();
  try {
    const index = await readCacheEntry(db, [host, 'schema-index']);
    if (isCancelled()) return;
    let monitoringCache = await readCacheEntry(db, [host, 'monitoring']);
    if (isCancelled()) return;
    let legacySessions;
    let legacyGroups;
    let ips;
    if (index !== undefined) {
      ips = JSON.parse(index);
    } else {
      const schemas = await readCacheEntry(db, [host, 'schemas']);
      if (isCancelled()) return;
      if (schemas !== undefined) {
        legacySessions = JSON.parse(schemas);
      } else if (monitoringCache === undefined) {
        const stored = await readCacheEntry(db, host);
        if (isCancelled()) return;
        const legacy = typeof stored === 'string' ? JSON.parse(stored) : stored;
        legacySessions = legacy?.sessions ?? {};
        legacyGroups = legacy?.groups ?? [];
      } else {
        legacySessions = {};
      }
      ips = Object.keys(legacySessions).sort();
    }
    const monitoring = monitoringCache === undefined ? {} : JSON.parse(monitoringCache);
    const cachedGroups = legacyGroups ?? monitoring.groups ?? [];
    const sessions = {};
    onProgress?.({ loaded: 0, total: ips.length });
    await yieldCacheWork();
    for (let loaded = 0; loaded < ips.length; loaded += 1) {
      if (isCancelled()) return;
      const ip = ips[loaded];
      let session;
      if (legacySessions) {
        session = legacySessions[ip];
      } else {
        const stored = await readCacheEntry(db, [host, 'schema', ip]);
        if (isCancelled()) return;
        if (stored === undefined) throw new Error('Missing cached schema for ' + ip);
        session = JSON.parse(stored);
      }
      const groups = cachedGroups.filter((group) => group.ip === ip);
      const restored = legacyGroups
        ? { sessions: { [ip]: session }, groups }
        : restoreMonitoringCache({ [ip]: session }, { groups, observing: monitoring.observing?.[ip] ? { [ip]: monitoring.observing[ip] } : {} });
      sessions[ip] = restored.sessions[ip];
      onRestore?.(restored);
      onProgress?.({ loaded: loaded + 1, total: ips.length });
      await yieldCacheWork();
    }
    if (isCancelled()) return;
    const orphanGroups = cachedGroups.filter((group) => !Object.prototype.hasOwnProperty.call(sessions, group.ip));
    if (orphanGroups.length) onRestore?.(legacyGroups ? { sessions: {}, groups: orphanGroups } : restoreMonitoringCache({}, { groups: orphanGroups }));
    return {
      schemaCacheVersions: index === undefined ? null : getSchemaCacheVersions(sessions),
      monitoringCache,
      groupOrder: cachedGroups.map((group) => group.id)
    };
  } finally {
    db.close();
  }
}

export async function writeSessionCache(host, updates) {
  const db = await openCache();
  try {
    for (const [ip, session] of Object.entries(updates.schemas ?? {})) {
      const serialized = serializeSchemaCache(session);
      await new Promise((resolve, reject) => {
        const transaction = db.transaction('hosts', 'readwrite');
        transaction.oncomplete = resolve;
        transaction.onerror = () => reject(transaction.error);
        transaction.onabort = () => reject(transaction.error);
        transaction.objectStore('hosts').put(serialized, [host, 'schema', ip]);
      });
      await yieldCacheWork();
    }
    await new Promise((resolve, reject) => {
      const transaction = db.transaction('hosts', 'readwrite');
      transaction.oncomplete = resolve;
      transaction.onerror = () => reject(transaction.error);
      transaction.onabort = () => reject(transaction.error);
      const store = transaction.objectStore('hosts');
      if (updates.schemaIps) store.put(JSON.stringify(updates.schemaIps), [host, 'schema-index']);
      for (const ip of updates.removedIps ?? []) store.delete([host, 'schema', ip]);
      if (updates.monitoring !== undefined) store.put(updates.monitoring, [host, 'monitoring']);
    });
  } finally {
    db.close();
  }
}
