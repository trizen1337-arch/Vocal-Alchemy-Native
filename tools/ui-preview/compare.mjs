// Compare captures from the same platform, screen, size and fixture state.
import { readdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { options } from './config.mjs';

const opt = options([...process.argv.slice(2,5),'before',...process.argv.slice(5)]);
if (opt.live) throw Error('compare has no live mode');
const folder = fileURLToPath(new URL('./output/',import.meta.url));
const dir = path.join(folder,opt.mode,opt.screen,`${opt.width}x${opt.height}${opt.member?'-member':''}`);
const names = async phase => (await readdir(path.join(dir,phase))).filter(x=>x.endsWith('.png')).sort();
const before = await names('before'), after = await names('after');
if (!before.length || !after.length) throw Error('Capture both before and after first.');
const e = s => s.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const cell = (name, phase, list) => list.includes(name)
  ? `<img src="${phase}/${encodeURIComponent(name)}" alt="${phase}: ${e(name)}">`
  : '<p>Not captured</p>';
const rows = [...new Set([...before,...after])].sort().map(name =>
  `<section><h2>${e(name)}</h2><div class="pair"><div><b>Before</b>${cell(name,'before',before)}</div><div><b>After</b>${cell(name,'after',after)}</div></div></section>`).join('\n');
const file = path.join(dir,'compare.html');
await writeFile(file,`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Deivox UI comparison</title><style>
body{font:16px system-ui;background:#121418;color:#eee;margin:24px}h1,h2{font-weight:600}.pair{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px}.pair>div{min-width:0}img{display:block;width:100%;height:auto;object-fit:contain;margin:12px 0}section{border-top:1px solid #484848}
</style><h1>${e(opt.mode)} · ${e(opt.screen)} · ${opt.width}×${opt.height}</h1>${rows}`);
console.log(file);
