// IndexedDB key-value store for VersionedCache. The cache is only an optimization (Timeline.md §4): when
// IndexedDB is unavailable (private mode, quota), every read misses and the page loads from the server.
const DB_NAME = 'chattoexplore';
const STORE = 'timeline';

function request(req) {
  return new Promise((resolve, reject) => {
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function openStore() {
  try {
    const open = indexedDB.open(DB_NAME, 1);
    open.onupgradeneeded = () => open.result.createObjectStore(STORE);
    const db = await request(open);
    const run = (mode, fn) => request(fn(db.transaction(STORE, mode).objectStore(STORE)));
    return {
      get: (key) => run('readonly', (s) => s.get(key)),
      put: (key, value) => run('readwrite', (s) => s.put(value, key)),
      clear: () => run('readwrite', (s) => s.clear()),
    };
  } catch (error) {
    console.warn('IndexedDB unavailable, timeline cache disabled:', error);
    return { get: async () => undefined, put: async () => {}, clear: async () => {} };
  }
}
