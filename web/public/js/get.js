// One address for getting Deivox, to hand to anybody: the Android app with what
// to tap, and the website for everything else. What there is to download stands
// in get.json; the file itself comes from us (src/hosted.js, "app").
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, device } from './core.js';
import { Icon, Push, TextAction, Page, Scroll, Panel, MenuRow } from './look.js';
import { install, isApple, standalone } from './install.js';

export function GetPage() {
  useSession();
  const [app, setApp] = useState(null), android = device().startsWith('Android');
  useEffect(() => { fetch('/get.json').then((r) => r.json()).then(setApp).catch(() => setApp({})); }, []);
  const size = app?.bytes ? `, ${Math.round(app.bytes / 1e6)} MB` : '';
  const phone = html`<${Panel} className="getit" key="android"><h2 class="h2">On Android</h2><p class="small">${app?.bytes ? `${app.name}${size}, for Android 12 and newer` : 'For Android 12 and newer'}</p>
    ${app && !app.bytes ? html`<p>The app is on its way. Until then, use Deivox right here in your browser.</p>` : html`<a class="push main" href=${app ? `/v1/app/${app.file}` : undefined} download=${app?.file}><${Icon} g="Download" size=${18}/><span>Download the app</span></a>
    <ol class="steps bare"><li><span>When the download is done, open it from the message on your screen, or from <b>Downloads</b>.</span></li><li><span>Android asks if your browser may install apps. Tap <b>Settings</b>, switch it on, go back and tap <b>Install</b>.</span></li><li><span>If Google says it doesn't know this app: it isn't in the Play Store yet. Tap <b>More details</b>, then <b>Install anyway</b>.</span></li><li><span>Open Deivox and sign in. New here? Tap <b>Feed</b>, then join with your invite code.</span></li></ol>
    <p class="small"><b>Had an older Deivox?</b> This one goes beside it. Open the new one, go to <b>Studio</b> and tap <b>Bring your songs over</b>. Look at your songs before you remove the old one.</p>`}<//>`;
  const windows = html`<${Panel} className="getit" key="windows">
    <h2 class="h2">On Windows</h2>
    <p class="small">Windows x64 · Desktop preview · Portable EXE</p>
    <p>Use your MIDI keyboard and installed VST3 instruments and effects in Studio.</p>
    <a class="push main" href="https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-windows-midi-v1/Deivox-Windows-x64.exe" download="Deivox-Windows-x64.exe"><${Icon} g="Download" size=${18}/><span>Download for Windows</span></a>
    <p class="small">This preview is unsigned. Windows may show a security warning. Your browser and desktop projects are stored separately. Export a project file to move a song.</p>
    <a href="https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/tag/deivox-windows-midi-v1" target="_blank" rel="noopener noreferrer" class="accent">Release notes and checksum</a>
  <//>`;
  const web = html`<${Panel} className="getit" key="web"><h2 class="h2">On iPhone or a computer</h2><p>Nothing to install. Deivox runs in your browser, with the same account and the studio.</p><${Push} text="Open Deivox" look=${android ? 'quiet' : 'main'} icon="Mic" onClick=${() => { session.stack.length ? session.select('studio') : session.firstTab('studio'); }}/>
    ${isApple() && !standalone() && html`<${TextAction} text="Put it on your Home Screen" onClick=${install}/>`}<//>`;
  return html`<${Page} title="Get Deivox"><${Scroll} className="gaps"><div class="getlogo"><img src="/icons/mark.png" alt="" width="84" height="84"/><p class="mid">Record, make beats, post your songs and get heard by real people.</p></div>${android ? [phone, web, windows] : /Windows/i.test(navigator.userAgent) ? [windows, web, phone] : [web, windows, phone]}
    <${MenuRow} text="Licenses and source" g="Info" about="Deivox is free software under the GPL-3.0, built on PAW" arrow href="/credits"/><div class="tail"/><//><//>`;
}
