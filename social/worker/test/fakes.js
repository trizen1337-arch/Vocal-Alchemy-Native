// Offline stand-ins for Cloudflare's D1 and R2, enough for the Worker's own
// calls. D1 is SQLite, so the fake is SQLite too (node:sqlite, Node 22.5+).

import { DatabaseSync } from 'node:sqlite';
import { readFileSync, readdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));

class Statement {
  constructor(owner, sql, params = []) {
    // The limits D1 has and plain SQLite doesn't.
    if (params.length > 100) throw new Error(`D1 takes 100 parameters, this has ${params.length}`);
    if (sql.length > 100_000) throw new Error('D1 takes statements up to 100 KB');
    this.owner = owner;
    this.db = owner.db;
    this.sql = sql;
    this.params = params;
  }
  bind(...params) {
    return new Statement(this.owner, this.sql, params.map((p) => (typeof p === 'boolean' ? (p ? 1 : 0) : p === undefined ? null : p)));
  }
  _stmt() {
    return this.db.prepare(this.sql);
  }
  async first() {
    await this.owner.trip();
    const row = this._stmt().get(...this.params);
    return row ? { ...row } : null;
  }
  async all() {
    await this.owner.trip();
    return { results: this._stmt().all(...this.params).map((r) => ({ ...r })), success: true };
  }
  async run() {
    await this.owner.trip();
    const r = this._stmt().run(...this.params);
    return { success: true, meta: { changes: Number(r.changes), last_row_id: Number(r.lastInsertRowid) } };
  }
  _runSync() {
    // In a batch D1 answers reads with rows and writes with what changed.
    if (/^\s*(SELECT|WITH)\b/i.test(this.sql)) {
      return { success: true, results: this._stmt().all(...this.params).map((r) => ({ ...r })), meta: { changes: 0 } };
    }
    const r = this._stmt().run(...this.params);
    return { success: true, results: [], meta: { changes: Number(r.changes) } };
  }
}

export class FakeD1 {
  /** [before] can put something in ahead of a migration, as in a database that is in use already. */
  constructor(before = () => {}) {
    this.trips = 0; // round trips to the database, which is what a phone waits for
    this.far = false; // true: every trip takes a turn of the event loop, so requests really cross each other
    this.db = new DatabaseSync(':memory:');
    const dir = join(here, '..', 'migrations');
    for (const f of readdirSync(dir).filter((x) => x.endsWith('.sql')).sort()) {
      before(f, this.db);
      this.db.exec(readFileSync(join(dir, f), 'utf8'));
    }
  }
  prepare(sql) {
    return new Statement(this, sql);
  }
  async trip() {
    this.trips++;
    if (this.far) await new Promise((r) => setImmediate(r));
  }
  // D1 runs a batch as one transaction: all or nothing.
  async batch(stmts) {
    await this.trip();
    this.db.exec('BEGIN');
    try {
      const out = stmts.map((s) => s._runSync());
      this.db.exec('COMMIT');
      return out;
    } catch (e) {
      this.db.exec('ROLLBACK');
      throw e;
    }
  }
}

export class FakeR2 {
  constructor() {
    this.objects = new Map();
  }
  async put(key, value, opts = {}) {
    let bytes = value instanceof Uint8Array ? value : new Uint8Array(await new Response(value).arrayBuffer());
    if (this.short) bytes = bytes.slice(0, this.short); // a test's bad line
    this.objects.set(key, { bytes, httpMetadata: opts.httpMetadata || {} });
    return { key, size: bytes.length };
  }
  async get(key, opts = {}) {
    const o = this.objects.get(key);
    if (!o) return null;
    let slice = o.bytes;
    let range;
    if (opts.range) {
      const offset = opts.range.offset ?? 0;
      const length = opts.range.length ?? o.bytes.length - offset;
      slice = o.bytes.slice(offset, offset + length);
      range = { offset, length: slice.length };
    }
    return { size: o.bytes.length, httpMetadata: o.httpMetadata, range, body: new Response(slice).body };
  }
  async head(key) {
    const o = this.objects.get(key);
    return o ? { size: o.bytes.length } : null;
  }
  async delete(keys) {
    for (const key of [].concat(keys)) this.objects.delete(key);
  }
}

/** A tiny JPEG as far as its first bytes go. */
export function jpeg(size = 1200) {
  const b = new Uint8Array(size);
  b.set([0xff, 0xd8, 0xff, 0xe0], 0);
  return b;
}

/** A tiny but valid-looking Ogg Opus file: an Ogg page carrying OpusHead. */
export function oggOpus(size = 2000) {
  const b = new Uint8Array(size);
  b.set([0x4f, 0x67, 0x67, 0x53], 0); // OggS
  b.set(new TextEncoder().encode('OpusHead'), 28);
  return b;
}
