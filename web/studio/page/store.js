// Keeps the engine's files in the browser: names in one table, bytes in
// another, in pieces of 256 KB, so a take that is still being recorded is
// already mostly safe. The files that come with the site (drum kits, the
// starter sounds) are fetched when something asks for them.
const ASSET = 1 << 30

/** The browser's own database, or in tests anything with the same four calls. */
class Database {
  async open() {
    this.db = await new Promise((ok, no) => {
      const r = indexedDB.open('deivox-studio', 1)
      r.onupgradeneeded = () => { r.result.createObjectStore('names', { keyPath: 'id' }); r.result.createObjectStore('bytes') }
      r.onsuccess = () => ok(r.result)
      r.onerror = () => no(r.error)
      r.onblocked = () => no(new Error('The studio is open in another tab'))
    })
  }
  names() { return this.ask('names', (t) => t.getAll()) }
  chunk(id, c) { return this.ask('bytes', (t) => t.get([id, c])) }
  ask(table, what) {
    return new Promise((ok, no) => { const r = what(this.db.transaction(table).objectStore(table)); r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error) })
  }
  /** All of it or nothing. */
  write({ gone, names, chunks }) {
    return new Promise((ok, no) => {
      const t = this.db.transaction(['names', 'bytes'], 'readwrite')
      const n = t.objectStore('names'), b = t.objectStore('bytes')
      for (const id of gone) { n.delete(id); b.delete(IDBKeyRange.bound([id, 0], [id, 1e9])) }
      for (const x of names) n.put(x)
      for (const [id, c, bytes] of chunks) b.put(bytes, [id, c])
      t.oncomplete = () => ok()
      t.onabort = t.onerror = () => no(t.error ?? new Error('Storage is full or failing'))
    })
  }
}

export class Store {
  constructor(host, database, fetchBytes) {
    this.host = host
    this.db = database ?? new Database()
    this.fetchBytes = fetchBytes
    this.assets = new Map()
    this.coming = new Map()
    this.onfull = null
  }
  async open() {
    const m = this.host.m
    this.chunkSize = m._files_chunk_size()
    const know = (path, id, dir, size, time, asset) => this.host.withText([path], (p) => m._files_know(p, id, dir ? 1 : 0, size, time, asset ? 1 : 0))
    await this.db.open()
    this.sizes = new Map()
    for (const n of await this.db.names()) { know(n.path, n.id, n.dir, n.size, n.time, false); this.sizes.set(n.id, n.size) }
    // What comes with the site: [path, size, parts, print]. It lies under a/<print>/<path>.
    const list = JSON.parse(new TextDecoder().decode(await this.fetchBytes('assets.json')))
    let id = ASSET
    const folders = new Set()
    for (const [path, size, parts, print] of list) {
      const full = '/assets/' + path
      for (let at = full.indexOf('/', 1); at > 0; at = full.indexOf('/', at + 1)) {
        const f = full.slice(0, at)
        if (!folders.has(f)) { folders.add(f); know(f, ++id, true, 0, 0, true) }
      }
      know(full, ++id, false, size, 0, true)
      this.assets.set(id, { path: `a/${print}/${path}`, size, parts })
    }
    // An Android app finds these two there; the first is never saved (files.cpp).
    for (const d of ['/cache', '/data']) if (this.kind(d) === 0) this.mkdir(d)
    // Until 26 December 2026 every file somebody brought in stayed here a second time.
    if (this.kind('/picked') === 2) this.sweep('/picked')
    this.timer = setInterval(() => { this.serve(); this.save(); if (m._files_short()) this.onshort?.() }, 250)
    globalThis.addEventListener?.('pagehide', () => this.save())
    globalThis.document?.addEventListener('visibilitychange', () => { if (document.hidden) this.save() })
    globalThis.navigator?.storage?.persist?.().catch(() => {})
  }

  /** Brings in the files that threads of the engine are waiting for. */
  serve() {
    for (let id; (id = this.host.m._files_wanted());) this.bring(id)
  }
  /** Brings in a file by its path; the page's own thread has to ask first. */
  async need(path) {
    const m = this.host.m
    const [kind, id] = this.host.withText([path], (p) => [m._files_kind(p), m._files_id(p)])
    if (kind === 3) await this.bring(id)
    return this.host.withText([path], (p) => m._files_kind(p)) === 1
  }
  /** Everything below a folder, or the files of it that are wanted. */
  async needAll(path, wanted = () => true) {
    const names = this.list(path)
    await Promise.all(names.map(async (n) => {
      const p = path + '/' + n
      const kind = this.kind(p)
      if (kind === 2) await this.needAll(p, wanted)
      else if (kind === 3 && wanted(p)) await this.need(p)
    }))
  }
  bring(id) {
    let c = this.coming.get(id)
    if (!c) { c = this.fill(id).finally(() => this.coming.delete(id)); this.coming.set(id, c) }
    return c
  }
  async fill(id) {
    const m = this.host.m
    const put = (c, bytes) => { const at = m._files_room(id, c); if (at === -1) return; if (!at) throw new Error('No memory left for that file'); this.host.u8(at, this.chunkSize).set(bytes.subarray(0, this.chunkSize)) }
    try {
      const a = this.assets.get(id)
      if (a) {
        const pieces = await Promise.all(a.parts ? Array.from({ length: a.parts }, (_, i) => this.fetchBytes(`${a.path}.${i}`)) : [this.fetchBytes(a.path)])
        const all = new Uint8Array(a.size)
        let at = 0
        for (const p of pieces) { all.set(new Uint8Array(p), at); at += p.byteLength }
        if (at !== a.size) throw new Error(a.path + ' came incomplete')
        for (let c = 0; c * this.chunkSize < a.size; c++) put(c, all.subarray(c * this.chunkSize))
      } else {
        await this.saving
        const size = this.sizes.get(id) ?? 0
        for (let c = 0; c * this.chunkSize < size; c++) { const b = await this.db.chunk(id, c); if (b) put(c, new Uint8Array(b)) }
      }
      m._files_arrived(id, 1)
    } catch (e) {
      console.error(e)
      m._files_arrived(id, 0)
    }
  }

  /** Saves what has changed. One save at a time; the next takes up the rest. */
  save() {
    if (this.saving) { this.again = true; return this.saving }
    const text = this.host.read(this.host.m._files_changes())
    if (!text) return Promise.resolve()
    const change = { gone: this.gone ?? [], names: [], chunks: [] }
    this.gone = null
    for (const line of text.split('\n')) {
      if (!line) continue
      if (line[0] === '-') { change.gone.push(+line.slice(1)); continue }
      const [, id, dir, size, time, chunks, path] = /^(\d+) (\d) (\d+) (\d+) (\S+) (.*)$/s.exec(line)
      change.names.push({ id: +id, dir: dir === '1', size: +size, time: +time, path })
      if (chunks !== '-') for (const c of chunks.split(',')) {
        const at = this.host.m._files_chunk(+id, +c)
        if (at) change.chunks.push([+id, +c, this.host.u8(at, this.chunkSize).slice().buffer])
      }
    }
    this.saving = this.db.write(change).then(() => {
      this.host.m._files_saved()
      for (const id of change.gone) this.sizes.delete(id)
      for (const n of change.names) this.sizes.set(n.id, n.size)
      if (this.full) { this.full = false; this.host.m._files_full(0) }
    }, (e) => {
      console.error(e)
      // Kept in memory and tried again; new takes are told there is no room.
      for (const n of change.names) this.host.m._files_again(n.id, -1)
      for (const [id, c] of change.chunks) this.host.m._files_again(id, c)
      this.host.m._files_saved()
      this.gone = change.gone
      if (!this.full) { this.full = true; this.host.m._files_full(1); this.onfull?.() }
    }).finally(() => {
      this.saving = null
      if (this.again) { this.again = false; if (!this.full) this.save() }
    })
    return this.saving
  }
  async saveAll() { while (this.saving) await this.saving; await this.save(); while (this.saving) await this.saving }

  // ---- what java.io.File is made of ----
  kind(path) { return this.host.withText([path], (p) => this.host.m._files_kind(p)) }
  size(path) { return this.host.withText([path], (p) => this.host.m._files_size(p)) }
  time(path) { return this.host.withText([path], (p) => this.host.m._files_time(p)) }
  setTime(path, ms) { return !!this.host.withText([path], (p) => this.host.m._files_set_time(p, ms)) }
  mkdir(path) { return !!this.host.withText([path], (p) => this.host.m._files_mkdir(p)) }
  remove(path) { return !!this.host.withText([path], (p) => this.host.m._files_remove(p)) }
  sweep(path) { for (const n of this.list(path)) if (this.kind(`${path}/${n}`) === 2) this.sweep(`${path}/${n}`); else this.remove(`${path}/${n}`); return this.remove(path) }
  rename(from, to) { return !!this.host.withText([from, to], (a, b) => this.host.m._files_rename(a, b)) }
  list(path) { return this.host.withText([path], (p) => this.host.read(this.host.m._files_list(p))).split('\n').filter(Boolean) }
  empty(path) { return !!this.host.withText([path], (p) => this.host.m._files_empty(p)) }
  letGo(path) { this.host.withText([path], (p) => this.host.m._files_let_go(p)) }
  /** Reads into an Int8Array or Uint8Array; how many bytes, -1 when it can't. */
  read(path, pos, to, from, count) {
    const m = this.host.m
    const at = this.host.room(count || 1)
    try {
      const n = this.host.withText([path], (p) => m._files_read(p, pos, at, count))
      if (n > 0) new Uint8Array(to.buffer, to.byteOffset + from, n).set(this.host.u8(at, n))
      return n
    } finally { m._free(at) }
  }
  write(path, pos, bytes, from, count) {
    // A piece at a time: a whole song at once would need its size in memory twice.
    const m = this.host.m, most = Math.min(count, 1 << 20) || 1, at = this.host.room(most)
    try {
      let done = 0
      do {
        const n = Math.min(most, count - done)
        this.host.u8(at, n).set(new Uint8Array(bytes.buffer, bytes.byteOffset + from + done, n))
        const k = this.host.withText([path], (p) => m._files_write(p, pos + done, at, n))
        if (k < 0) return done || k
        done += k
        if (k < n) break
      } while (done < count)
      return done
    } finally { m._free(at) }
  }
  /** A whole file, for a player, a share sheet or an upload. */
  async bytes(path) {
    if (!(await this.need(path))) throw new Error('That file isn\'t here')
    const n = this.size(path)
    const out = new Uint8Array(n)
    for (let at = 0; at < n; at += 4 << 20) {
      const wanted = Math.min(4 << 20, n - at)
      if (this.read(path, at, out, at, wanted) !== wanted) throw new Error('The file could not be read completely')
    }
    return out
  }
}
