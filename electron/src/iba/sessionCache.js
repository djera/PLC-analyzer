const OMIT = new Set(['actualValue', 'actualValues', 'lastUpdateTime', 'receivedAt', 'stale', 'connectionState', 'connected', 'running', 'history', 'graphs']);

export function cacheSnapshot(value) {
  if (Array.isArray(value)) return value.map(cacheSnapshot);
  if (value && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value)
        .filter(([key]) => !OMIT.has(key))
        .map(([key, child]) => [key, cacheSnapshot(child)])
    );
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
