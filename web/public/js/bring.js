// One window at each address. Only one unacknowledged message at a time.
const { peer, source } = document.body.dataset;
const sending = source === 'true', button = document.querySelector('button');
const say = text => { document.querySelector('[role=status]').textContent = text; };
const root = '/Documents/VocalAlchemyAlpha/', chunk = 262144;
const stores = ['mixes', 'files', 'notes'];
// Only device preferences. Recovery, identity, age and posting state stay local.
const prefs = ['goon', 'shuffle', 'repeat', 'stillCovers', 'barvis.locale'].map(k => 'dvx.' + k);
const space = 'There is not enough space at the new address. Free some space and try again.';
const check = ok => { if (!ok) throw Error('Incomplete copy. Your originals are safe.'); };
const count = n => Number.isSafeInteger(n) && n >= 0;
const request = r => new Promise((resolve, reject) => {
  r.onsuccess = () => resolve(r.result);
  r.onerror = () => reject(r.error);
});
async function database(name) {
  const r = indexedDB.open(name, 1);
  r.onupgradeneeded = () => {
    if (sending) return r.transaction.abort(); // Don't create a database on the old site.
    if (name === 'deivox') for (const s of [...stores, 'outbox']) r.result.createObjectStore(s);
    else {
      r.result.createObjectStore('names', { keyPath: 'id' });
      r.result.createObjectStore('bytes');
    }
  };
  try { return await request(r); }
  catch (e) { if (sending && e.name === 'AbortError') return null; throw e; }
}
const read = (db, store) => db.transaction(store).objectStore(store);
function write(db, tables, add) {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(tables, 'readwrite');
    tx.oncomplete = resolve;
    tx.onabort = () => reject(tx.error || Error('Copy interrupted'));
    try { add(name => tx.objectStore(name)); } catch (e) { tx.abort(); reject(e); }
  });
}
let other, run, sequence = 0, studio, library, names, release;
const summary = (done, songs) => done + (done === 1 ? ' song copied.' : ' songs copied.') + (done < songs.length ? ' Could not copy ' + songs.slice(done).map(s => s.name).join(', ') : '');
const progress = (name, i, total) => say('Copying ' + name + ' · ' + Math.floor(100 * i / total) + '%');
function finish(message) {
  say(message);
  button.disabled = true;
  studio?.close();
  library?.close();
  release?.();
  other = pending = null;
}
const valid = e => other && e.source === other && e.origin === peer && e.data?.run === run && e.data.seq === sequence;
function send(type, value) {
  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => end('The other window stopped responding.'), 60000);
    function end(error) {
      clearTimeout(timeout);
      removeEventListener('message', reply);
      sequence++;
      if (error) reject(Error(error)); else resolve();
    }
    function reply(e) {
      if (valid(e) && e.data.type === 'ack' && typeof e.data.error === 'string') end(e.data.error);
    }
    addEventListener('message', reply);
    other.postMessage({ run, seq: sequence, type, value }, peer);
  });
}
const blocks = f => Math.ceil(f.size / chunk);
function inventory() {
  const songs = [];
  for (const n of names) {
    if (!n.path.startsWith(root) || !/^[^./][^/]*\/project\.json$/.test(n.path.slice(root.length))) continue;
    const name = n.path.slice(root.length).split('/')[0], dir = root + name;
    const files = names.filter(f => f.path === dir || f.path.startsWith(dir + '/'));
    const total = files.reduce((sum, f) => sum + blocks(f), 0);
    songs.push({ name, files, total });
    const item = document.createElement('li');
    item.textContent = name + ' · ' + files.reduce((sum, f) => sum + f.size, 0).toLocaleString() + ' bytes';
    document.querySelector('ul').append(item);
  }
  return songs;
}
async function copy(songs) {
  let done = 0;
  button.disabled = true;
  try {
    await send('plan', songs.map(({ name, total }) => ({ name, total })));
    for (const { name, files, total } of songs) {
      await send('files', files);
      let i = 0;
      for (const f of files) for (let c = 0; c < blocks(f); c++) {
        const data = await request(read(studio, 'bytes').get([f.id, c]));
        await send('chunk', data);
        progress(name, ++i, total);
      }
      await send('commit', name);
      done++;
    }
    if (library) for (const store of stores) {
      for (const key of await request(read(library, store).getAllKeys())) {
        await send('extra', { store, key, data: await request(read(library, store).get(key)) });
      }
    }
    for (const key of prefs) if (localStorage.getItem(key) !== null) await send('preference', { key, data: localStorage.getItem(key) });
    await send('end', done);
    finish(summary(done, songs));
  } catch (e) { finish(summary(done, songs) + ' ' + e.message); }
}

// Buffer one song. All names and bytes become visible together or none do.
let plan, pending, done = 0, nextId = 0;
function prepare(files, song) {
  const dir = root + song.name;
  let target = dir;
  for (let i = 2; names.some(n => n.path === target || n.path.startsWith(target + '/')); i++) target = dir + ' (' + i + ')';
  check(Array.isArray(files) && files.some(f => f.path === dir + '/project.json' && !f.dir && f.size > 0));
  check(new Set(files.map(f => f.path)).size === files.length);
  const keys = [], rows = [];
  for (const path of ['/Documents', root.slice(0, -1), target]) {
    if (!names.some(n => n.path === path)) rows.push({ id: ++nextId, path, dir: true, size: 0, time: Date.now() });
  }
  for (const { path, size, time, dir: folder } of files) {
    check(typeof path === 'string' && (path === dir || path.startsWith(dir + '/')) &&
      !path.slice(1).split('/').some(p => !p || p === '.' || p === '..' || /[\0\r\n]/.test(p)));
    check(count(size) && Number.isFinite(time) && typeof folder === 'boolean' && (!folder || !size));
    if (path === dir) { check(folder); continue; }
    const id = ++nextId;
    rows.push({ id, path: target + path.slice(dir.length), size, time, dir: folder });
    check(keys.length + blocks({ size }) <= song.total);
    for (let c = 0; c * chunk < size; c++) keys.push([id, c, Math.min(chunk, size - c * chunk)]);
  }
  check(keys.length === song.total && nextId < 2 ** 30);
  return { keys, rows, parts: [] };
}
async function accept(type, value) {
  if (!plan) {
    check(type === 'plan' && Array.isArray(value) && value.every(s => typeof s?.name === 'string' && /^[^./][^/]*$/.test(s.name) && count(s.total)));
    plan = value;
    const { usage, quota } = await navigator.storage.estimate();
    if (quota - usage < plan.reduce((sum, s) => sum + s.total * chunk, 0)) throw Error(space);
    return;
  }
  const song = plan[done];
  if (song) {
    if (!pending) {
      check(type === 'files');
      pending = prepare(value, song);
      return;
    }
    const { keys, rows, parts } = pending;
    if (parts.length < keys.length) {
      const minimum = keys[parts.length][2];
      check(type === 'chunk' && value instanceof ArrayBuffer && (value.byteLength === chunk || value.byteLength === minimum));
      parts.push(value);
      progress(song.name, parts.length, keys.length);
      return;
    }
    check(type === 'commit' && value === song.name);
    await write(studio, ['names', 'bytes'], table => {
      for (const row of rows) table('names').add(row);
      keys.forEach(([id, c], i) => table('bytes').add(parts[i], [id, c]));
    });
    names.push(...rows);
    pending = null;
    done++;
  } else if (type === 'extra') {
    check(stores.includes(value?.store) && value.data !== undefined);
    indexedDB.cmp(value.key, value.key);
    await write(library, [value.store], table => {
      const add = table(value.store).add(value.data, value.key);
      add.onerror = e => { if (add.error.name === 'ConstraintError') e.preventDefault(); };
    });
  } else if (type === 'preference') {
    check(prefs.includes(value?.key) && typeof value.data === 'string');
    if (localStorage.getItem(value.key) === null) localStorage.setItem(value.key, value.data);
  } else check(type === 'end' && value === done);
}
async function receive(e) {
  if (!valid(e)) return;
  removeEventListener('message', receive);
  const { type, value } = e.data;
  let error = '';
  try { await accept(type, value); }
  catch (x) { error = x.name === 'QuotaExceededError' ? space : x.message; }
  other?.postMessage({ type: 'ack', seq: sequence++, run, error }, peer);
  if (error || type === 'end') finish(summary(done, plan || []) + ' ' + error);
  else addEventListener('message', receive);
}
async function start() {
  if (sending) {
    other = window.opener;
    run = location.hash.slice(1);
    check(other && /^[a-f0-9-]{36}$/.test(run));
  }
  studio = await database('deivox-studio');
  library = await database('deivox');
  names = studio ? await request(read(studio, 'names').getAll()) : [];
  for (const n of names) nextId = Math.max(nextId, n.id);
  if (sending) {
    const songs = inventory();
    if (library && await request(read(library, 'outbox').count())) document.querySelector('#waiting').textContent = 'Waiting posts stay here so they won’t be sent twice.';
    if (!songs.length) say('No studio songs found here.');
    button.onclick = () => copy(songs);
  } else button.onclick = () => {
    run = crypto.randomUUID();
    other = window.open(peer + '/v1/bring#' + run, '_blank', 'popup,width=500,height=680');
    if (!other) return say('Allow popups for this site, then try again.');
    button.disabled = true;
    say('Choose Copy in the other window.');
    addEventListener('message', receive);
    const timer = setInterval(() => {
      if (other && !other.closed) return;
      clearInterval(timer);
      if (other) finish(summary(done, plan || []) + ' The old window closed.');
    }, 500);
  };
  button.disabled = false;
}
if (sending && window.opener && globalThis.BroadcastChannel) {
  const channel = new BroadcastChannel('deivox-bring');
  channel.postMessage('save');
  channel.close();
}
navigator.locks.request('deivox-studio', async () => {
  const held = new Promise(resolve => { release = resolve; });
  say('');
  await start();
  await held;
}).catch(e => finish(e.message));
say('Save and close any other studio tabs at this address to continue.');
