// Every address the website and the app ask for, read out of their code, held against a server.
// A route nobody has answers 404 "not_found"; one that is there and doesn't know HEAD answers 405, and does nothing.
//   node test/routes.js <folder of a server's src>    a server from another commit, on this machine
//   node test/routes.js https://...                   one that runs, the live one included: it only looks
// CLIENTS=<another checkout> reads the website and app of that one: whether people who haven't updated go on.
import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = fileURLToPath(new URL('../../..', import.meta.url)), ROOT = process.env.CLIENTS || HERE;
export const WEB = join(ROOT, 'web/public/js');
export const APP = join(ROOT, 'app/src/main/kotlin/org/paw/app');

/** From the opening quote at [i] to the end of the text, with what is filled in later as "x". */
function text(s, i) {
  const end = s[i];
  let out = '';
  for (i++; i < s.length && s[i] !== end; i++) {
    if (s[i] === '\\') { i++; continue; }
    if (s[i] === '$' && s[i + 1] === '{') {
      let deep = 1;
      for (i += 2; deep > 0 && i < s.length; i++) { if (s[i] === '{') deep++; else if (s[i] === '}') deep--; }
      i--; out += 'x';
    } else if (s[i] === '$' && /[a-z]/i.test(s[i + 1])) { while (/\w/.test(s[i + 1])) i++; out += 'x'; } else out += s[i];
  }
  return out;
}

/** Addresses whose last part is filled in from a short list: one of that list stands for it. The downloads (/v1/app/) are the website's own. */
const FOR = { '/v1/users/x/x': '/v1/users/x/followers', '/v1/feed/x': '/v1/feed/hot', '/v1/me/x': '/v1/me/avatar', '/v1/matches/x': '/v1/matches/x/verse', '/v1/app/x': '/v1/app', '/v1/x': '/v1/health' };

/** The addresses in the code under [dir], each with a file it stands in. */
export function asked(dir, ends) {
  const found = new Map();
  for (const f of readdirSync(dir, { recursive: true }).filter((x) => x.endsWith(ends) && !/(^|\/)(vendor|studio)\//.test(x))) {
    const s = readFileSync(join(dir, f), 'utf8');
    for (const m of s.matchAll(/["'`]\/(?:v1|i|s)\//g)) {
      // A prefix that something is added to ('/v1/leagues/' + mode) gets an "x" of its own.
      const path = text(s, m.index).replace(/[?#].*$/, '').replace(/\/$/, '/x').replace(/\/xx+(?=\/|$)/g, '/x').replace(/(?<=[a-z])x$/, (m, at, all) => (/\/[a-z-]*[^/]x$/.test(all) ? '' : m));
      if (path === "/v1/bring") continue; // Served entirely by the website Worker.
      if (/^\/(v1|i|s)\/[\w/.-]+$/.test(path)) found.set(FOR[path] ?? path, f);
    }
  }
  return found;
}

/** Which of [paths] the server behind [ask] doesn't have. */
export async function missing(paths, ask) {
  const out = [];
  for (const p of paths) if ((await ask(p)) === 404) out.push(p);
  return out;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const at = process.argv[2] || join(HERE, 'social/worker/src');
  const { handle } = /^https?:/.test(at) ? {} : await import(pathToFileURL(join(at, 'index.js')));
  const ask = async (p) => (handle ? await handle(new Request(`http://x${p}`, { method: 'HEAD' }), {}) : await fetch(at.replace(/\/$/, '') + p, { method: 'HEAD' })).status;
  let bad = 0;
  for (const [who, dir, ends] of [['website', WEB, '.js'], ['app', APP, '.kt']]) {
    const all = asked(dir, ends), gone = await missing(all.keys(), ask);
    bad += gone.length;
    console.log(`${who}: ${all.size} addresses, ${gone.length ? `${gone.length} MISSING there` : 'all there'}`);
    for (const p of gone) console.log(`  ${p}   (${all.get(p)})`);
  }
  process.exit(bad ? 1 : 0);
}
