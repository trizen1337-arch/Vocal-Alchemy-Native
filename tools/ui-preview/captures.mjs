import { mkdir, readdir, readFile, writeFile, copyFile, lstat } from 'node:fs/promises';
import path from 'node:path';
import { options } from './config.mjs';

export const captureName = /^[-a-zA-Z0-9_]+\.png$/;
export const commitPattern = /^[a-f0-9]{40}$/;
export function captureOptions(mode, screen, size, phase, member = false) {
  return options([mode,screen,size,phase,...(member?['--member']:[])]);
}
export function captureDir(root, opt) {
  return path.join(root,'tools/ui-preview/output',opt.mode,opt.screen,
    `${opt.width}x${opt.height}${opt.member?'-member':''}`,opt.phase);
}
export async function pngNames(dir) {
  const entries = await readdir(dir,{withFileTypes:true}).catch(e => { if(e.code==='ENOENT') return []; throw e; });
  return entries.filter(x=>x.isFile() && captureName.test(x.name)).map(x=>x.name).sort();
}
export async function manifest(dir, opt, commit) {
  const files=await pngNames(dir);
  if (!files.length) throw Error('No screenshots were produced');
  if (commit && !commitPattern.test(commit)) throw Error('Invalid commit SHA');
  const data={version:1, mode:opt.mode, screen:opt.screen, size:`${opt.width}x${opt.height}`,
    phase:opt.phase,member:opt.member,commit:commit||null,files};
  await writeFile(path.join(dir,'capture.json'),JSON.stringify(data,null,2)+'\n');
  return data;
}
export async function readCapture(dir, expected) {
  let m;
  try { m=JSON.parse(await readFile(path.join(dir,'capture.json'),'utf8')); }
  catch(e) { if (e.code==='ENOENT') return null; throw e; }
  if (m.version!==1 || typeof m.member!=='boolean' || (m.commit!==null && !commitPattern.test(m.commit)) ||
      !Array.isArray(m.files) || !m.files.length || m.files.length>100 ||
      new Set(m.files).size!==m.files.length || m.files.some(n=>typeof n!=='string'||!captureName.test(n)))
    throw Error('Invalid capture manifest');
  const opt=captureOptions(m.mode,m.screen,m.size,m.phase,m.member);
  if(expected && ['mode','screen','width','height','phase','member'].some(k=>expected[k]!==opt[k])) throw Error('Capture metadata does not match selection');
  for(const n of m.files) {
    const st=await lstat(path.join(dir,n)); if(!st.isFile() || st.size>32*1024*1024) throw Error('Invalid screenshot: '+n);
    const b=await readFile(path.join(dir,n)); if(!b.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10]))) throw Error('Not a PNG: '+n);
  }
  return {m,opt};
}
export async function importCapture(root, source) {
  const data=await readCapture(source);
  if(!data) throw Error('Artifact missing capture.json');
  const {m,opt}=data, out=captureDir(root,opt);
  if(path.resolve(source)===path.resolve(out)) return out;
  await mkdir(out,{recursive:true});
  // Manifest written last. Readers never see an incomplete import as successful.
  const { unlink }=await import('node:fs/promises');
  await unlink(path.join(out,'capture.json')).catch(e=>{if(e.code!=='ENOENT') throw e});
  for(const n of m.files) await copyFile(path.join(source,n),path.join(out,n));
  await writeFile(path.join(out,'capture.json'),JSON.stringify(m,null,2)+'\n');
  return out;
}
