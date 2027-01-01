// The studio's own tab, and the screen an open song has to itself.
import { html, useEffect, useRef, useState } from '../vendor/preact.js';
import { session, useSession } from '../core.js';
import { Empty, useFront } from '../look.js';
import { room, start, again, stand, wentAway, goingBack } from './room.js';

const Wait = () => (room.failed ? html`<${Empty} g="Mic" title="The studio didn't open" body=${room.failed} action="Try again" onAction=${again}/>` : html`<div class="studiowait"><img src="/icons/mark.png" alt="" width="72" height="72"/><p class="dim">Opening the studio</p></div>`);
function Stand({ list }) {
  const box = useRef(null), front = useFront();
  useSession();
  const [settings, show] = useState(null);
  useEffect(() => {
    if (!list || /Electron/i.test(navigator.userAgent)) return;
    fetch('/v1/bring?settings').then(r => r.ok && r.json()).then(s => {
      if (s && (!s.source || (s.notice && !localStorage.getItem('bring-dismissed')))) show(s);
    }).catch(() => {});
  }, [list]);
  async function bring() {
    try {
      await room.host?.store.saveAll();
      if (room.host?.store.full) throw Error();
      location.assign('/v1/bring');
    } catch { session.say('Could not save this studio. Free some space and try again.'); }
  }
  const bar = front && settings && room.shown === 'songs' && room.controls?.state() !== 'recording';
  useEffect(() => { start().catch(() => {}); }, []);
  useEffect(() => { if (!front) return undefined; stand(box.current); return () => stand(null); }, [front]);
  return html`<div class="studiobox" style="display:flex;flex-direction:column"><div style="flex:1;min-height:0" ref=${box}>${!room.ready && html`<${Wait}/>`}</div>
    ${bar && html`<div style="padding:6px;text-align:center">${settings.source
      ? html`Deivox has a new address: <a style="text-decoration:underline" href=${settings.destination}>deivox.win</a>. Your songs here stay here, and you can copy them over.
        <button aria-label="Dismiss" onClick=${() => { show(null); localStorage.setItem('bring-dismissed', '1'); }}>×</button>`
      : html`<button style="color:var(--accent);min-height:36px;font-weight:600" onClick=${bring}>Bring my songs from the old address</button>`}</div>`}
  </div>`;
}
export const StudioTab = () => html`<${Stand} list/>`;
export function StudioRoom() {
  // Opened by its address, with no song behind it, it is the list.
  // Opened with no song to show, by an address of long ago, it leads to the songs. Not while a song that was here is just being left: that goes back by itself.
  useEffect(() => { let here = true; start().then(() => setTimeout(() => { if (here && room.shown === 'songs' && !goingBack()) session.select('studio'); }, 400)).catch(() => {}); return () => { here = false; queueMicrotask(wentAway); }; }, []);
  return html`<${Stand}/>`;
}
