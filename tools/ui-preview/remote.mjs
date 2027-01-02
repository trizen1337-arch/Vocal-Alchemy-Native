// Phone workflow: use GitHub CLI's own authentication, never a token in the
// local browser. Only accept successful runs of our explicitly guarded workflow.
import { spawnSync } from 'node:child_process';
import { readdir, mkdtemp, rm, readFile, mkdir, cp, rename, writeFile, stat } from 'node:fs/promises';
import path from 'node:path';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { importCapture, readCapture, commitPattern } from './captures.mjs';

const root=fileURLToPath(new URL('../../',import.meta.url));
const repo='trizen1337-arch/Vocal-Alchemy-Native', branch='codex/devtools-ui-previewer';
function gh(args,quiet=false){
  const r=spawnSync('gh',[...args,'--repo',repo],{cwd:root,encoding:'utf8',stdio:quiet?['ignore','pipe','inherit']:'inherit'});
  if(r.error)throw r.error;
  if(r.status!==0)throw Error('GitHub CLI exited '+r.status);
  return r.stdout;
}
async function find(dir,name){
  const matches=[];
  for(const e of await readdir(dir,{withFileTypes:true})){
    const p=path.join(dir,e.name);
    if(e.isDirectory())matches.push(...await find(p,name));
    else if(e.isFile()&&e.name===name)matches.push(p);
  }
  return matches;
}
async function noLinks(dir){
  for(const e of await readdir(dir,{withFileTypes:true})){
    if(e.isSymbolicLink())throw Error('Unexpected link in Studio bundle');
    if(e.isDirectory())await noLinks(path.join(dir,e.name));
  }
}
async function bundle(dir,sha){
  const m=JSON.parse(await readFile(path.join(dir,'bundle.json'),'utf8'));
  if(m.version!==1||m.commit!==sha||!commitPattern.test(sha))throw Error('Bundle SHA mismatch');
  const source=path.join(dir,'studio'), build=JSON.parse(await readFile(path.join(source,'build.json'),'utf8'));
  if(!/^[a-zA-Z0-9_-]+$/.test(build.id))throw Error('Invalid Studio build ID');
  await stat(path.join(source,'v',build.id,'studio.js'));
  await noLinks(source);
  // Only replace the generated Studio subtree, not app source or user data.
  const dest=path.join(root,'web/public/studio');
  // Staging/backup are outside the public directory so they are not packaged.
  const work=await mkdtemp(path.join(root,'tools/ui-preview/output/bundle-'));
  const stage=path.join(work,'studio'),old=path.join(work,'old');
  try{
    await cp(source,stage,{recursive:true,dereference:false,errorOnExist:true});
    let had=false;
    try{await rename(dest,old);had=true;}catch(e){if(e.code!=='ENOENT')throw e;}
    try{await rename(stage,dest);}catch(e){if(had)await rename(old,dest);throw e;}
    await writeFile(path.join(root,'tools/ui-preview/output/bundle.json'),JSON.stringify(m,null,2));
  }finally{await rm(work,{recursive:true,force:true});}
  console.log('Installed Studio bundle from '+sha.slice(0,8)+'; reload dashboard.');
}
const [action,id]=process.argv.slice(2);
if(action==='import'&&id){
  // Offline import for a manually extracted capture artifact. No GitHub auth
  // needed. Folder must contain exactly one capture.json.
  const matches=await find(path.resolve(id),'capture.json');
  if(matches.length!==1)throw Error('Expected exactly one capture manifest');
  console.log(await importCapture(root,path.dirname(matches[0])));
}else if(action==='fetch'&&/^\d+$/.test(id||'')){
  const info=JSON.parse(gh(['run','view',id,'--json','headBranch,headSha,workflowName,conclusion'],true));
  if(info.headBranch!==branch||info.workflowName!=='DX UI preview'||info.conclusion!=='success'||!commitPattern.test(info.headSha))
    throw Error('Select a successful DX UI preview run on '+branch);
  const dir=await mkdtemp(path.join(tmpdir(),'dx-ui-preview-'));
  try{
    gh(['run','download',id,'--pattern','dx-*','--dir',dir]);
    const captures=await find(dir,'capture.json'), bundles=await find(dir,'bundle.json');
    if(captures.length===1&&bundles.length===0){
      const data=await readCapture(path.dirname(captures[0]));
      if(data.m.commit!==info.headSha)throw Error('Capture SHA does not match workflow run');
      console.log('Imported:',await importCapture(root,path.dirname(captures[0])));
    }else if(captures.length===0&&bundles.length===1){
      await mkdir(path.join(root,'tools/ui-preview/output'),{recursive:true});
      await bundle(path.dirname(bundles[0]),info.headSha);
    }else throw Error('Expected exactly one preview capture or Studio bundle artifact');
  }finally{await rm(dir,{recursive:true,force:true});}
}else throw Error('Usage: node tools/ui-preview/remote.mjs fetch RUN_ID | import EXTRACTED_CAPTURE_FOLDER');
