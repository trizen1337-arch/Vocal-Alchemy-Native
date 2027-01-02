// Phone-first, loopback-only dashboard. Uses the existing real demo server;
// no Playwright, Android SDK, Wrangler, production secrets or PC needed.
import { readFile, readdir, stat } from 'node:fs/promises';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { start } from '../../web/test/serve.js';
import { screens, webRoutes, needsStudio } from './config.mjs';
import { captureOptions, captureDir, readCapture, captureName } from './captures.mjs';
import { signature } from './web.mjs';

const home=fileURLToPath(new URL('../../',import.meta.url));
const files=new Map([
  ['/__preview/','dashboard.html','text/html; charset=utf-8'],
  ['/__preview/dashboard.css','dashboard.css','text/css'],
  ['/__preview/dashboard.js','dashboard.js','text/javascript'],
  ['/__preview/bootstrap.mjs','bootstrap.mjs','text/javascript'],
  ['/__preview/config.mjs','config.mjs','text/javascript'],
  ['/__preview/demosong.js','../../web/test/demosong.js','text/javascript'],
].map(([route,file,type])=>[route,{file,type}]));
const security={
  'Cache-Control':'no-store','X-Content-Type-Options':'nosniff',
  'Cross-Origin-Opener-Policy':'same-origin','Cross-Origin-Embedder-Policy':'require-corp',
  'Cross-Origin-Resource-Policy':'same-origin','Referrer-Policy':'no-referrer',
  'Permissions-Policy':'microphone=(), camera=(), geolocation=()',
  'Content-Security-Policy':"default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; frame-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'self'",
};
function send(res,status,body,type='application/json',headers={}) {
  res.writeHead(status,{...security,'Content-Type':type,...headers}); res.end(body);
}
const json=(res,status,value,headers)=>send(res,status,JSON.stringify(value),'application/json',headers);
const exists=async p=>stat(p).then(x=>x.isFile(),()=>false);
function selected(url, phase='before') {
  const mode=url.searchParams.get('mode')||'android', screen=url.searchParams.get('screen')||'pulse';
  const size=url.searchParams.get('size')||'phone', member=url.searchParams.get('member')==='1';
  return captureOptions(mode,screen,size,phase,member&&mode==='web');
}
export async function startDashboard({port=8790,root=home}={}) {
  const publicDir=path.join(root,'web/public'), toolsDir=path.join(root,'tools/ui-preview');
  const lessonDir=path.join(root,'app/src/main/assets/lessons');
  const studioReady=()=>exists(path.join(publicDir,'studio/build.json'));
  const hook={
    async handle(req,res,url,info) {
      const p=url.pathname;
      // Fixture changes are POST and only accepted from this dashboard origin.
      if(p==='/__preview/launch') {
        if(req.method!=='POST'||req.headers.origin!==url.origin) {json(res,403,{error:'Use the local dashboard'});return true;}
        const screen=url.searchParams.get('screen'), member=url.searchParams.get('member')==='1';
        if(!screens.includes(screen)) {json(res,400,{error:'Unknown screen'});return true;}
        if(needsStudio(screen)&&!(await studioReady())) {json(res,409,{error:'Studio bundle missing. Use the remote bundle command.'});return true;}
        const handle=screen==='cropper'?'kaylo':'sots';
        const r=await fetch('http://127.0.0.1:'+info.port+'/demo/member',{method:'POST',
          headers:{'content-type':'application/json'},body:JSON.stringify({handle,days:member?14:0}),redirect:'manual'});
        if(!r.ok||!info.tokens[handle]) {json(res,503,{error:'Demo account unavailable'});return true;}
        json(res,200,{route:webRoutes[screen]+'?dxpreview='+screen},
          {'Set-Cookie':'deivox='+info.tokens[handle]+'; Path=/; HttpOnly; SameSite=Strict'});
        return true;
      }
      if(p==='/__preview/status') {
        const ready=await studioReady();
        const version=createHash('sha256').update(await signature(publicDir)).digest('hex');
        json(res,200,{version,studio:ready});return true;
      }
      if(p==='/__preview/captures'||p==='/__preview/image') {
        try {
          if(p.endsWith('/captures')){
            const phases={};
            for(const phase of ['before','after']){
              const opt=selected(url,phase), data=await readCapture(captureDir(root,opt),opt);
              phases[phase]=data?.m||null;
            }
            json(res,200,phases);
          } else {
            const phase=url.searchParams.get('phase'), name=url.searchParams.get('name');
            if(!['before','after'].includes(phase)||!captureName.test(name||''))throw Error('Invalid image selection');
            const opt=selected(url,phase), dir=captureDir(root,opt), data=await readCapture(dir,opt);
            if(!data?.m.files.includes(name)){json(res,404,{error:'Capture not available'});return true;}
            send(res,200,await readFile(path.join(dir,name)),'image/png');
          }
        } catch(e){json(res,400,{error:e.message});}
        return true;
      }
      if(p==='/__preview') {res.writeHead(302,{location:'/__preview/'});res.end();return true;}
      if(files.has(p)) {
        const {file,type}=files.get(p);
        send(res,200,await readFile(path.join(toolsDir,file)),type);return true;
      }
      if(p.startsWith('/__preview/')){json(res,404,{error:'Not found'});return true;}
      // No studio compilation needed to look at existing picture lessons.
      if(p==='/studio/assets.json'&&!(await exists(path.join(publicDir,'studio/assets.json')))){
        const lessonFiles=await readdir(lessonDir).catch(()=>[]);
        json(res,200,lessonFiles.map(f=>['lessons/'+f,1,0,'preview']));return true;
      }
      if(p.startsWith('/studio/a/preview/lessons/')){
        const name=p.slice('/studio/a/preview/lessons/'.length);
        if(!/^[-a-zA-Z0-9_.]+\.(webp|png|json)$/.test(name)||name.includes('..')){json(res,404,{error:'Not found'});return true;}
        const data=await readFile(path.join(lessonDir,name)).catch(()=>null);
        if(!data){json(res,404,{error:'Not found'});return true;}
        send(res,200,data,name.endsWith('.json')?'application/json':name.endsWith('.png')?'image/png':'image/webp');return true;
      }
      // Block service-worker installation and external authentication/payment/transfer.
      if(p==='/sw.js'||/^\/v1\/(google|bring|checkout|shop|billing|payment)(\/|\?|$)/.test(p)){
        json(res,403,{error:'Not available in the local preview'});return true;
      }
      return false;
    },
    async response(r,url) {
      const location=r.headers.get('location');
      if(location&&new URL(location,url).origin!==url.origin)return new Response('External redirect blocked',{status:403});
      if(!r.headers.get('content-type')?.startsWith('text/html')){
        if(/\.(css|js|mjs)$/.test(url.pathname)&&!url.pathname.startsWith('/studio/v/')){
          const h=new Headers(r.headers);h.set('cache-control','no-store');
          return new Response(r.body,{status:r.status,headers:h});
        }
        return r;
      }
      const text=await r.text(), h=new Headers(r.headers);
      h.delete('content-length');h.delete('content-encoding');h.set('cache-control','no-store');
      h.set('Permissions-Policy',security['Permissions-Policy']);
      // Only local development responses can be framed. The production
      // index and headers stay byte-for-byte unchanged in web/public.
      const csp=h.get('content-security-policy')||"default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; form-action 'self'";
      h.set('content-security-policy',csp.replace(/frame-ancestors[^;]*/i,'frame-ancestors \'self\'')+
        (csp.includes('frame-ancestors')?'':"; frame-ancestors 'self'")+"; frame-src 'none'");
      return new Response(text.replace('<script type="module" src="/js/app.js"></script>',
        '<script type="module" src="/__preview/bootstrap.mjs"></script>'),{status:r.status,headers:h});
    }
  };
  return start({port,preview:hook});
}
if(process.argv[1]&&path.resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  const port=Number(process.argv[2]||8790);
  if(!Number.isInteger(port)||port<1024||port>65535)throw Error('Use a port from 1024 to 65535');
  const server=await startDashboard({port});
  console.log('Open on this phone: '+server.url+'/__preview/');
  console.log('Press Ctrl+C to stop. All app requests go to the disposable demo town.');
  for(const signal of ['SIGINT','SIGTERM'])process.once(signal,()=>{server.stop();process.exit(0)});
}
