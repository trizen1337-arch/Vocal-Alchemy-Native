import {screens,dimensions,needsStudio} from './config.mjs';
const $=id=>document.getElementById(id), branch='codex/devtools-ui-previewer';
const labels={studio:'Studio / DAW',library:'Studio Library',pulse:'Pulse song cards',radio:'Radio',barvis:'BARVIS',lessons:'Lessons',profile:'Profile',cropper:'Image cropper',membership:'Membership'};
for(const s of screens){const o=document.createElement('option');o.value=s;o.textContent=labels[s];$('screen').append(o);}
let active=null,frame=null,version=null,ready=false,fit=true,loading=false,requestNumber=0;
const selection=()=>{
  const screen=$('screen').value, size=$('size').value==='custom'?$('custom').value:$('size').value;
  const [width,height]=dimensions(size);
  return {screen,size,width,height,member:$('member').value==='1'};
};
function status(state,msg){$('status').dataset.state=state;$('status').textContent=msg;}
function layout(){
  if(!frame||!active)return;
  const scale=fit?Math.min(1,($('viewport').clientWidth||active.width)/active.width):1;
  frame.style.width=active.width+'px';frame.style.height=active.height+'px';frame.style.transform='scale('+scale+')';
  $('scale-box').style.width=active.width*scale+'px';$('scale-box').style.height=active.height*scale+'px';
}
async function openPreview(reload=false){
  if(loading)return;
  let opt;try{opt=reload&&active?active:selection();}catch(e){status('error',e.message);return;}
  if(needsStudio(opt.screen)&&!ready){status('error','Studio bundle missing. Choose Studio web bundle under Remote captures.');return;}
  loading=true;const n=++requestNumber;
  $('open').disabled=true;$('reload').disabled=true;
  status('loading','Opening '+labels[opt.screen]+'…');
  frame?.remove();frame=null;
  try{
    const q=new URLSearchParams({screen:opt.screen,member:opt.member?'1':'0'});
    const r=await fetch('/__preview/launch?'+q,{method:'POST'});
    const data=await r.json();if(!r.ok)throw Error(data.error);
    if(n!==requestNumber)return;
    active=opt;frame=document.createElement('iframe');
    frame.title=labels[opt.screen]+' in local demo';frame.setAttribute('sandbox','allow-scripts allow-same-origin allow-forms');
    frame.src=data.route;$('view').hidden=false;$('view-title').textContent=labels[opt.screen]+' · '+opt.width+' × '+opt.height;
    $('scale-box').append(frame);layout();
  }catch(e){status('error',e.message);}
  finally{loading=false;$('open').disabled=false;$('reload').disabled=false;}
}
addEventListener('message',e=>{
  if(e.origin===location.origin&&e.source===frame?.contentWindow&&e.data?.type==='dx-preview')
    status(e.data.state,e.data.message);
});
new ResizeObserver(layout).observe($('viewport'));
$('fit').onclick=()=>{fit=!fit;$('fit').textContent=fit?'Fit screen':'Actual size';$('fit').setAttribute('aria-pressed',String(fit));layout();};
$('open').onclick=()=>openPreview();$('reload').onclick=()=>openPreview(true);
async function poll(){
  try{const r=await fetch('/__preview/status');if(!r.ok)throw Error('Local server unavailable');const v=await r.json();ready=v.studio;
    if(version===null)status('ready','Local demo ready'+(ready?'':' · Studio bundle not installed'));
    else if(v.version!==version&&$('auto').checked&&active)await openPreview(true);
    version=v.version;
  }catch(e){status('error','Local server disconnected. Restart Termux preview.');}
}
function runCommand(){
  const opt=selection(),target=$('target').value;
  let command='gh workflow run dx-ui-preview.yml --repo trizen1337-arch/Vocal-Alchemy-Native --ref '+branch+' -f target='+target+' -f screen='+opt.screen+' -f size='+opt.size+' -f phase='+$('phase').value;
  if(target==='web')command+=' -f member='+String(opt.member);
  return command;
}
function downloadCommand(){const id=$('run-id').value.trim();return /^\d+$/.test(id)?'node tools/ui-preview/remote.mjs fetch '+id:'node tools/ui-preview/remote.mjs fetch RUN_ID';}
function update(){
  $('custom-field').hidden=$('size').value!=='custom';
  try{$('run-command').textContent=runCommand();}catch(e){$('run-command').textContent=e.message;}
  $('fetch-command').textContent=downloadCommand();
}
async function copy(value){try{await navigator.clipboard.writeText(value);$('copy-status').textContent='Copied. Paste into Termux from the devtools checkout.';}catch{$('copy-status').textContent='Clipboard unavailable. Select and copy the command manually.';}}
$('copy-run').onclick=()=>{try{copy(runCommand());}catch(e){$('copy-status').textContent=e.message;}};
$('copy-fetch').onclick=()=>copy(downloadCommand());
for(const id of ['screen','size','custom','member','target','phase','run-id'])$(id).addEventListener('input',update);
for(const id of ['screen','size','member','target'])$(id).addEventListener('change',compare);
async function compare(){
  $('pairs').replaceChildren();
  try{
    const opt=selection(),mode=$('target').value==='web'?'web':'android';
    const q=new URLSearchParams({mode,screen:opt.screen,size:opt.size,member:mode==='web'&&opt.member?'1':'0'});
    const r=await fetch('/__preview/captures?'+q),data=await r.json();if(!r.ok)throw Error(data.error);
    const names=[...new Set([...data.before?.files||[],...data.after?.files||[]])].sort();
    $('compare-status').textContent=names.length?'Compare captured renders from matching screen, size and fixture.':'No imported captures for this selection.';
    for(const name of names){
      const shot=document.createElement('article');shot.className='shot';const h=document.createElement('h3');h.textContent=name;shot.append(h);
      const pair=document.createElement('div');pair.className='pair';
      for(const phase of ['before','after']){
        const col=document.createElement('div'),caption=document.createElement('small');caption.textContent=phase+' · '+(data[phase]?.commit?.slice(0,8)||'local');col.append(caption);
        if(data[phase]?.files.includes(name)){
          const img=document.createElement('img');img.alt=phase+' '+name;img.loading='lazy';img.src='/__preview/image?'+q+'&phase='+phase+'&name='+encodeURIComponent(name);col.append(img);
        }else{const m=document.createElement('div');m.className='missing';m.textContent='Not captured';col.append(m);}
        pair.append(col);
      }
      shot.append(pair);$('pairs').append(shot);
    }
  }catch(e){$('compare-status').textContent=e.message;}
}
$('compare').onclick=compare;
update();await poll();await compare();
setInterval(poll,2200);
