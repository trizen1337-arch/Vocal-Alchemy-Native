// Offline stand-ins for Cloudflare's D1 and R2, enough for the Worker's own
// calls. D1 is SQLite, so the fake is SQLite too (node:sqlite, Node 22.5+).

import { DatabaseSync } from 'node:sqlite';
import { readFileSync, readdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));

class Statement {
  constructor(db, sql, params = []) {
    this.db = db;
    this.sql = sql;
    this.params = params;
  }
  bind(...params) {
    return new Statement(this.db, this.sql, params.map((p) => (typeof p === 'boolean' ? (p ? 1 : 0) : p === undefined ? null : p)));
  }
  _stmt() {
    return this.db.prepare(this.sql);
  }
  async first() {
    const row = this._stmt().get(...this.params);
    return row ? { ...row } : null;
  }
  async all() {
    return { results: this._stmt().all(...this.params).map((r) => ({ ...r })), success: true };
  }
  async run() {
    const r = this._stmt().run(...this.params);
    return { success: true, meta: { changes: Number(r.changes), last_row_id: Number(r.lastInsertRowid) } };
  }
  _runSync() {
    const r = this._stmt().run(...this.params);
    return { success: true, meta: { changes: Number(r.changes) } };
  }
}

export class FakeD1 {
  constructor() {
    this.db = new DatabaseSync(':memory:');
    const dir = join(here, '..', 'migrations');
    for (const f of readdirSync(dir).filter((x) => x.endsWith('.sql')).sort()) {
      this.db.exec(readFileSync(join(dir, f), 'utf8'));
    }
  }
  prepare(sql) {
    return new Statement(this.db, sql);
  }
  // D1 runs a batch as one transaction: all or nothing.
  async batch(stmts) {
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
    const bytes = value instanceof Uint8Array ? value : new Uint8Array(await new Response(value).arrayBuffer());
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
  async delete(key) {
    this.objects.delete(key);
  }
}

/** A tiny but valid-looking Ogg Opus file: an Ogg page carrying OpusHead. */
export function oggOpus(size = 2000) {
  const b = new Uint8Array(size);
  b.set([0x4f, 0x67, 0x67, 0x53], 0); // OggS
  b.set(new TextEncoder().encode('OpusHead'), 28);
  return b;
}
