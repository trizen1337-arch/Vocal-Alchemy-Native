import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, device } from './core.js';
import { Icon, Push, TextAction, Page, Scroll, Panel, MenuRow } from './look.js';
import { install, isApple, standalone } from './install.js';

export function GetPage() {
  useSession();
  const [app, setApp] = useState(null), platform = device(), android = platform.startsWith('Android');
  // Only the direct APK depends on the hosted release metadata.
  useEffect(() => {
    fetch('/get.json').then((r) => r.ok ? r.json() : null)
      .then((a) => setApp(a?.bytes > 0 && /^[\w.-]+\.apk$/.test(a.file) ? a : false))
      .catch(() => setApp(false));
  }, []);
  const phone = html`<${Panel} className="getit android" key="android">
    <h2 class="h2">On Android</h2>
    <p>Deivox must add your Google account to the internal tester list before you can join. Use that same account in your browser and the Play Store.</p>
    <a class="push main" href="https://play.google.com/apps/internaltest/4701677003797973693">Join on Google Play</a>
    <p class="small">Accept the test invitation, then follow the Google Play link to install Deivox.</p>
    <h3 class="h2">Prefer a direct APK?</h3>
    <p>No Play invitation needed. Requires Android 12 or newer.</p>
    ${app ? html`<a class="push quiet" href=${`/v1/app/${app.file}`} download=${app.file}><${Icon} g="Download" size=${18}/><span>Download APK</span></a>
      <p class="small">${app.name} · ${Math.round(app.bytes / 1e6)} MB · Open the APK from Downloads and follow Android’s installation prompts.</p>
      <p class="small">Switching versions? Back up your local projects before removing an older app.</p>`
      : html`<p role="status" class="small">${app === null ? 'Checking for the APK…' : 'APK details are unavailable. Try again later or open Deivox in your browser.'}</p>`}
    <//>`;
  const web = html`<${Panel} className="getit" key="web"><h2 class="h2">In your browser</h2><p>Nothing to install. Deivox runs in your browser, with the same account and the studio.</p><${Push} text="Open Deivox" look=${android ? 'quiet' : 'main'} icon="Mic" onClick=${() => { session.stack.length ? session.select('studio') : session.firstTab('studio'); }}/>
    ${isApple() && !standalone() && html`<${TextAction} text="Put it on your Home Screen" onClick=${install}/>`}<//>`;
  const windows = html`<${Panel} className="getit" key="windows">
    <h2 class="h2">On Windows</h2>
    <p class="small">Windows x64 · Experimental Beta · 194 MB</p>
    <p>Download the desktop edition with MIDI and experimental VST3 support.</p>
    <p class="small">This experimental preview is unsigned. Windows may show a security warning. Browser and desktop projects are stored separately. Export a project before moving between them.</p>
    <a class="push main" href="https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-windows-midi-v1/Deivox-Windows-x64.exe"><${Icon} g="Download" size=${18}/><span>Download for Windows</span></a>
    <p class="small">Unsigned preview. Windows may display a security warning. Real-time VST3 playback is still undergoing validation.</p>
    <p class="small"><a href="https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/tag/deivox-windows-midi-v1">Release notes</a> · <a href="https://github.com/trizen1337-arch/Vocal-Alchemy-Native/releases/download/deivox-windows-midi-v1/SHA256SUMS">SHA256 checksum</a></p>
    <//>`;
  return html`<${Page} title="Get Deivox"><${Scroll} className="gaps"><div class="getlogo"><img src="/icons/mark.png" alt="" width="84" height="84"/><p class="mid">Record, make beats, post your songs and get heard by real people.</p></div>
    <div class="beta-access">${android ? [phone, web, windows] : platform.startsWith('Windows') ? [windows, web, phone] : [web, windows, phone]}</div>
    <${MenuRow} text="Licenses and source" g="Info" about="Deivox is free software under the GPL-3.0, built on PAW" arrow href="/credits"/><div class="tail"/><//><//>`;
}
