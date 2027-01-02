// What stays on this device: songs in the studio, their mixes, and posts that
// are still on their way.
const NAME = 'deivox', STORES = ['mixes', 'outbox', 'files', 'notes'];
let open = null;
function db() {
  return (open ||= new Promise((ok, no) => {
    const r = indexedDB.open(NAME, 1);
    r.onupgradeneeded = () => { for (const s of STORES) if (!r.result.objectStoreNames.contains(s)) r.result.createObjectStore(s); };
    r.onsuccess = () => { r.result.onversionchange = () => { r.result.close(); open = null; }; r.result.onclose = () => { open = null; }; ok(r.result); };
    r.onerror = () => { open = null; no(r.error); };
  }));
}
const run = async (store, mode, work) => {
  const d = await db();
  return new Promise((ok, no) => {
    const t = d.transaction(store, mode), r = work(t.objectStore(store));
    t.oncomplete = () => ok(r?.result);
    t.onerror = t.onabort = () => no(t.error || r?.error || new Error('storage'));
  });
};
export const put = (store, key, value) => run(store, 'readwrite', (s) => s.put(value, key));
export const get = (store, key) => run(store, 'readonly', (s) => s.get(key));
export const del = (store, key) => run(store, 'readwrite', (s) => s.delete(key));
export const all = (store) => run(store, 'readonly', (s) => s.getAll());
export const keys = (store) => run(store, 'readonly', (s) => s.getAllKeys());
export const clear = (store) => run(store, 'readwrite', (s) => s.clear());
/** Asks the browser not to clear any of it away when space runs short. */
export const stay = () => { try { navigator.storage?.persist?.(); } catch { /* it may */ } };
export const full = (e) => e?.name === 'QuotaExceededError';
