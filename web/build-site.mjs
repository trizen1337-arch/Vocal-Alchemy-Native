// Package the already built Studio and its matching Social Worker locally.
import { cpSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { execFileSync } from 'node:child_process';

const root = resolve(import.meta.dirname, '..');
const out = process.argv[2] && resolve(process.argv[2]);
if (!out) throw new Error('Provide an output directory for the built site');
const web = join(root, 'web/public');
const build = JSON.parse(readFileSync(join(web, 'studio/build.json'), 'utf8'));
if (!build.id || !statSync(join(web, 'studio/v', build.id, 'studio.js')).size) throw new Error('Studio build is missing');
cpSync(web, out, { recursive: true, force: false, errorOnExist: true });

const walk = (base, dir = '') => readdirSync(join(base, dir), { withFileTypes: true }).flatMap((entry) => {
  const file = dir ? `${dir}/${entry.name}` : entry.name;
  return entry.isDirectory() ? walk(base, file) : [file];
});
const read = (base) => Object.fromEntries(walk(base).sort().map((file) => [file, readFileSync(join(base, file), 'utf8')]));
const worker = join(root, 'social/worker');
writeFileSync(join(out, 'server.json'), JSON.stringify({ src: read(join(worker, 'src')), migrations: read(join(worker, 'migrations')) }));
const commit = execFileSync('git', ['rev-parse', 'HEAD'], { cwd: root, encoding: 'utf8' }).trim();
writeFileSync(join(out, 'release-build.json'), JSON.stringify({ commit, studio: build.id }));
const files = walk(out).sort().map((file) => [file, statSync(join(out, file)).size]);
writeFileSync(join(out, 'files.json'), JSON.stringify(files));
console.log(`Packed ${files.length} files for ${commit}`);
