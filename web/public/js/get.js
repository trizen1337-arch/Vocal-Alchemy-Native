import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, device } from './core.js';
import { Icon, Push, TextAction, Page, Scroll, Panel, MenuRow } from './look.js';
import { install, isApple, standalone } from './install.js';
import { downloadInfo } from './get-metadata.js';

export function GetPage() {
  useSession();
  const [downloads, setDownloads] = useState(null), app = downloads?.android, win = downloads?.windows, platform = device(), android = platform.startsWith('Android');
  useEffect(() => {
    const fetchInfo = (path) => fetch(path).then((r) => r.ok ? r.json() : null).catch(() => null);
    Promise.all([fetchInfo('/get.json'), fetchInfo('/get-windows.json')])
      .then(([android, windows]) => setDownloads({ ...downloadInfo(android, windows), paused: !!(android?.paused || windows?.paused) }));
  }, []);
  const phone = html`<${Panel} className="getit android" key="android">
    <h2 class="h2">On Android</h2>
    <p>Deivox must add your Google account to the internal tester list before you can join. Use that same account in your browser and the Play Store.</p>
    <a class="push main" href="https://play.google.com/apps/internaltest/4701677003797973693">Join on Google Play</a>
    <p class="small">Accept the test invitation, then follow the Google Play link to install Deivox.</p>
    <h3 class="h2">Prefer a direct APK?</h3>
    <p>No Play invitation needed. Requires Android 12 or newer.</p>
    ${app ? html`<a class="push quiet" href=${`/v1/app/${app.file}`} download=${app.file}><${Icon} g="Download" size=${18}/><span>Download APK</span></a>
      <p class="small">${app.name} · ${app.version} · ${Math.round(app.bytes / 1e6)} MB · Open the APK from Downloads and follow Android’s installation prompts.</p>
      <p class="small">Switching versions? Back up your local projects before removing an older app.</p>`
      : html`<p role="status" class="small">${downloads === null ? 'Checking for the APK…' : 'APK details are unavailable. Try again later or open Deivox in your browser.'}</p>`}
    <//>`;
  const web = html`<${Panel} className="getit" key="web"><h2 class="h2">In your browser</h2>${downloads?.paused && html`<p role="status">The apps can't be downloaded where you are for now.</p>`}<p>Nothing to install. Deivox runs in your browser, with the same account and the studio.</p><${Push} text="Open Deivox" look=${android ? 'quiet' : 'main'} icon="Mic" onClick=${() => { session.stack.length ? session.select('studio') : session.firstTab('studio'); }}/>
    ${isApple() && !standalone() && html`<${TextAction} text="Put it on your Home Screen" onClick=${install}/>`}<//>`;
  const windows = html`<${Panel} className="getit" key="windows">
    <h2 class="h2">On Windows</h2>
    ${win ? html`<p class="small">Windows ${win.arch} · ${win.name} · ${Math.round(win.bytes / 1e6)} MB</p>
      <p>Desktop Studio with MIDI and experimental VST3 support. Use a project file to move an editable song between desktop and browser.</p>
      ${!win.signed && html`<p class="small">This app isn't signed yet, so Windows may show a security warning.</p>`}
      <a class="push main" href=${win.from}><${Icon} g="Download" size=${18}/><span>Download for Windows</span></a>
      <p class="small"><a href=${win.notes}>Release notes</a> · ${win.checksum ? html`<a href=${win.checksum}>SHA-256 checksum</a>` : html`SHA-256 <code style="overflow-wrap:anywhere">${win.sha256}</code>`}</p>`
      : html`<p role="status" class="small">${downloads === null ? 'Checking for a Windows download…' : 'Windows download details are unavailable. You can open Deivox in your browser.'}</p>`}
    <//>`;
  return html`<${Page} title="Get Deivox"><${Scroll} className="gaps"><div class="getlogo"><img src="/icons/mark.png" alt="" width="84" height="84"/><p class="mid">Record, make beats, post your songs and get heard by real people.</p></div>
    <div class="beta-access">${downloads?.paused ? web : android ? [phone, web, windows] : platform.startsWith('Windows') ? [windows, web, phone] : [web, windows, phone]}</div>
    <${MenuRow} text="Licenses and source" g="Info" about="Deivox is free software under the GPL-3.0, built on PAW" arrow href="/credits"/><div class="tail"/><//><//>`;
}
