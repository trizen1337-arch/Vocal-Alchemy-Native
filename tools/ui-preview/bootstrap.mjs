// Injected only by the loopback dashboard server. Mount the actual app after
// locally seeding the existing studio fixture, and open the requested UI.
import { screens } from './config.mjs';
import { seed, song, takes } from './demosong.js';
const u=new URL(location.href), screen=u.searchParams.get('dxpreview');
const chosen=screens.includes(screen)?screen:null;
u.searchParams.delete('dxpreview');
history.replaceState(null,'',u.pathname+u.search+u.hash);
localStorage.setItem('dvx.grown','true');
localStorage.setItem('deivox.studio.paw.quietReminder','false');
localStorage.setItem('dvx.lessons','true');
const tell=(state,message)=>window.parent.postMessage({type:'dx-preview',state,message},location.origin);
// Browser speech recognition can contact a remote provider. This suite
// exercises the local typed BARVIS UI, not microphone/speech services.
for(const key of ['SpeechRecognition','webkitSpeechRecognition']) {
  try { Object.defineProperty(window,key,{value:undefined,configurable:true}); } catch {}
}
window.open=()=>null;
document.addEventListener('click',e=>{
  const a=e.target.closest?.('a[href]');
  if(a&&a.origin!==location.origin&&!a.href.startsWith('blob:')){
    e.preventDefault();e.stopImmediatePropagation();
    tell('notice','External link blocked in the preview.');
  }
},true);
const wait=async (fn,ms=30000)=>{
  const until=Date.now()+ms;
  while(Date.now()<until){const result=await fn();if(result)return result;await new Promise(r=>setTimeout(r,150));}
  throw Error('Selected interface did not become ready.');
};
try{
  if(['library','studio'].includes(chosen)&&!localStorage.getItem('dx-preview-demo-song-v1')){
    await seed({song,takes});
    localStorage.setItem('dx-preview-demo-song-v1','1');
  }
  await import('/js/app.js');
  if(chosen){
    const {session}=await import('/js/core.js');
    await wait(()=>session.signedIn);
    if(chosen==='barvis'){
      const {askBarvis}=await import('/js/barvis.js');askBarvis();
      await wait(()=>document.body.innerText.includes("Let's go record"));
    }else if(chosen==='cropper'){
      const pick=await wait(()=>document.querySelector('.editpics .pick.face img')?.closest('.pick'));
      pick.click();await wait(()=>document.querySelector('[role=dialog] canvas'));
    }else if(['studio','library'].includes(chosen)){
      const {room}=await import('/js/studio/room.js');
      await wait(()=>room.ready&&room.controls,90000);
      if(chosen==='studio'){
        await wait(()=>room.controls.openSong('Demo Song'));
        await wait(()=>room.controls.state()==='song');
      }
      await wait(()=>document.querySelector('#studio.on canvas'));
    }else if(chosen==='pulse')await wait(()=>document.querySelector('.feed .song .art'));
    else if(chosen==='radio')await wait(()=>document.body.innerText.includes('Coming up'));
    else if(chosen==='profile')await wait(()=>document.body.innerText.includes('Gold Teeth'));
    else if(chosen==='lessons')await wait(()=>document.body.innerText.includes('Each one is a few taps'));
    else if(chosen==='membership')await wait(()=>document.body.innerText.includes('What members get')||document.body.innerText.includes("You're a member"));
  }
  tell('ready','Preview ready');
}catch(e){tell('error',e.message);console.error('UI preview:',e);}
