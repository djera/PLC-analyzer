const OMIT = new Set(['actualValue', 'actualValues', 'lastUpdateTime', 'receivedAt', 'stale', 'connectionState', 'connected', 'lastException', 'running', 'history', 'graphs']);
const snapshots = new WeakMap();
const serializedSnapshots = new WeakMap();

export function cacheSnapshot(value) {
  if (value && typeof value === 'object') {
    if (snapshots.has(value)) return snapshots.get(value);
    const snapshot = Array.isArray(value)
      ? value.map(cacheSnapshot)
      : Object.fromEntries(
          Object.entries(value)
            .filter(([key]) => !OMIT.has(key))
            .map(([key, child]) => [key, cacheSnapshot(child)])
        );
    snapshots.set(value, snapshot);
    return snapshot;
  }
  if (typeof value === 'string' && /^[\[{]/.test(value.trim())) {
    try {
      return JSON.stringify(cacheSnapshot(JSON.parse(value)));
    } catch {
      /* Ordinary text. */
    }
  }
  return value;
}

// Schema definitions are immutable: reuse serialized branches across status updates.
export function serializeCacheSnapshot(value) {
  if (!value || typeof value !== 'object') return JSON.stringify(value);
  if (serializedSnapshots.has(value)) return serializedSnapshots.get(value);
  const text = Array.isArray(value)
    ? `[${value.map((child) => serializeCacheSnapshot(child) ?? 'null').join(',')}]`
    : `{${Object.entries(value)
        .filter(([, child]) => child !== undefined)
        .map(([key, child]) => `${JSON.stringify(key)}:${serializeCacheSnapshot(child)}`)
        .join(',')}}`;
  serializedSnapshots.set(value, text);
  return text;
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

export async function readSessionCache(host) {
  const db = await openCache();
  try {
    return await new Promise((resolve, reject) => {
      const request = db.transaction('hosts').objectStore('hosts').get(host);
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error);
    });
  } finally {
    db.close();
  }
}

export async function writeSessionCache(host, snapshot) {
  const db = await openCache();
  try {
    await new Promise((resolve, reject) => {
      const transaction = db.transaction('hosts', 'readwrite');
      transaction.oncomplete = resolve;
      transaction.onerror = () => reject(transaction.error);
      transaction.onabort = () => reject(transaction.error);
      transaction.objectStore('hosts').put(snapshot, host);
    });
  } finally {
    db.close();
  }
}
