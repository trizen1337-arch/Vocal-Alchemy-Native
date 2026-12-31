// The invented town as files, for the test server (docs/beta6-staging/HANDOFF.md):
//   node --no-warnings demo/staging/export.mjs OUT
// OUT/media/<key>  every picture and sound      OUT/town.json  { load: [sql, …], media: [[key, bytes, type], …] }
// Nobody can sign in to what comes out: there is no password, code, invite or session in it. The
// owner is let in with a recovery code made on the test server itself. Never for the live server.
import { execFileSync } from 'node:child_process';
import { mkdirSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { town } from '../town.js';

const out = process.argv[2], here = dirname(fileURLToPath(import.meta.url));
if (!out) throw new Error('Where to?');
rmSync(out, { recursive: true, force: true });
const { w } = await town(), db = w.env.DB.db, all = (q, ...p) => db.prepare(q).all(...p), at = (key) => join(out, 'media', key);

// Sound that can be heard, in place of the town's silence.
const jobs = [], sizes = [];
const sing = (key, ms, seed, bpm, more = {}) => { jobs.push({ file: at(key), ms, seed, bpm, ...more }); return at(key); };
for (const [i, b] of all(`SELECT * FROM beats`).entries()) sizes.push([sing(b.audio_key, b.duration_ms, i, b.bpm), 'beats', b.id]);
for (const [i, t] of all(`SELECT t.*, b.bpm FROM tracks t LEFT JOIN beats b ON b.id = t.beat_id WHERE t.kind = 'song'`).entries()) {
  const like = [t.duration_ms, t.bpm || 78 + (i * 13) % 70, 5 + i];
  sizes.push([sing(t.audio_key, t.duration_ms, like[2], like[1]), 'tracks', t.id]);
  if (t.preview_key) sing(t.preview_key, 30_000, 0, 0, { like, from: 40_000 });
}
for (const c of all(`SELECT * FROM contests`)) sing(c.beat_key, 150_000, 1, c.bpm);
for (const [i, s] of all(`SELECT * FROM cypher_spots WHERE verse_key != ''`).entries()) sing(s.verse_key, s.ms, 40 + i, 90);
for (const [i, f] of all(`SELECT * FROM collab_files`).entries()) sing(f.key, 10_000, 50 + i, 96, { wav: true });
for (const [i, f] of all(`SELECT * FROM shared_files`).entries()) sing(f.key, f.frames / 48, 60 + i, 86);
for (const [key, o] of w.env.MEDIA.objects) if (/^shared\//.test(key) && o.httpMetadata.contentType === 'audio/ogg' && !jobs.some((j) => j.file === at(key))) sing(key, 94_000, 60, 86);
mkdirSync(join(out, 'media'), { recursive: true });
writeFileSync(join(out, 'jobs.json'), JSON.stringify(jobs));
const said = JSON.parse(execFileSync('python3', ['-I', join(here, 'sounds.py'), join(out, 'jobs.json')], { maxBuffer: 1e8 }));
rmSync(join(out, 'jobs.json'));

const media = [];
for (const [key, o] of w.env.MEDIA.objects) {
  const type = o.httpMetadata.contentType;
  if (!said[at(key)]) {
    if (/^audio/.test(type)) throw new Error(`${key} has no sound`);
    mkdirSync(dirname(at(key)), { recursive: true });
    writeFileSync(at(key), o.bytes);
  }
  media.push([key, statSync(at(key)).size, type]);
}
db.exec('PRAGMA foreign_keys = OFF');
// Counts and copies of facts follow from the rows; they are written as they stand.
const triggers = all(`SELECT name, sql FROM sqlite_master WHERE type = 'trigger' ORDER BY rowid`);
for (const t of triggers) db.exec(`DROP TRIGGER ${t.name}`);
for (const [key, bytes] of media) for (const [table] of [['files'], ['collab_files'], ['shared_files']]) db.prepare(`UPDATE ${table} SET bytes = ? WHERE key = ?`).run(bytes, key);
for (const [file, table, id] of sizes) db.prepare(`UPDATE ${table} SET bytes = ?, peaks = ? WHERE id = ?`).run(said[file].bytes, said[file].peaks, id);
db.exec(`UPDATE usage SET bytes = (SELECT COALESCE(SUM(bytes), 0) FROM files WHERE usage.who IN ('*', files.user_id))`);
db.exec(`UPDATE users SET password_hash = '', recovery_hash = '', totp_secret = NULL, totp_on = 0, google_subject = NULL, verified_email = NULL, email_password_hash = NULL`);

const OUT = new Set(['sessions', 'invites', 'password_claims', 'cache', 'ai_days', 'd1_migrations']);
const names = all(`SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY rowid`).map((x) => x.name);
const secret = names.filter((n) => /session|token|claim|attempt|limit|challenge|oauth|google/i.test(n) && !['career_claims', 'judge_sessions'].includes(n) && all(`SELECT 1 FROM "${n}" LIMIT 1`).length && !OUT.has(n));
if (secret.length) throw new Error(`Look at these first: ${secret}`);
// What others point at goes in first.
const order = [], see = (n, on = []) => { if (order.includes(n) || on.includes(n)) return; for (const f of all(`PRAGMA foreign_key_list("${n}")`)) see(f.table, [...on, n]); order.push(n); };
names.forEach((n) => see(n));
const lit = (v) => (v === null ? 'NULL' : typeof v === 'number' || typeof v === 'bigint' ? String(v) : typeof v === 'string' ? `'${v.replaceAll("'", "''")}'` : `x'${Buffer.from(v).toString('hex')}'`);
const lines = [...triggers.map((t) => `DROP TRIGGER IF EXISTS ${t.name}`), ...[...order].reverse().filter((n) => n !== 'd1_migrations' && n !== 'hold_log').map((n) => `DELETE FROM "${n}"`)];
for (const n of order) if (!OUT.has(n)) for (const r of all(`SELECT * FROM "${n}"`)) lines.push(`INSERT INTO "${n}" (${Object.keys(r).map((k) => `"${k}"`).join(', ')}) VALUES (${Object.values(r).map(lit).join(', ')})`);
lines.push(...triggers.map((t) => t.sql));
const load = [''];
for (const l of lines) { if (load.at(-1).length + l.length > 60_000) load.push(''); load[load.length - 1] += `${l};\n`; }
writeFileSync(join(out, 'town.json'), JSON.stringify({ load, media }));
console.log(names.length, 'tables,', lines.length, 'lines in', load.length, 'parts,', media.length, 'files,', Math.round(media.reduce((n, m) => n + m[1], 0) / 1e6), 'MB');
