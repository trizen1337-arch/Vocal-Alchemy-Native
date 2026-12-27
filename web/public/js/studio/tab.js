// The studio's own tab, and the screen an open song has to itself.
import { html, useEffect, useRef } from '../vendor/preact.js';
import { session, useSession } from '../core.js';
import { Empty, useFront } from '../look.js';
import { room, start, again, stand, wentAway, goingBack } from './room.js';

const Wait = () => (room.failed ? html`<${Empty} g="Mic" title="The studio didn't open" body=${room.failed} action="Try again" onAction=${again}/>` : html`<div class="studiowait"><img src="/icons/mark.png" alt="" width="72" height="72"/><p class="dim">Opening the studio</p></div>`);
function Stand() {
  const box = useRef(null), front = useFront();
  useSession();
  useEffect(() => { start().catch(() => {}); }, []);
  useEffect(() => { if (!front) return undefined; stand(box.current); return () => stand(null); }, [front]);
  return html`<div class="studiobox" ref=${box}>${!room.ready && html`<${Wait}/>`}</div>`;
}
export const StudioTab = () => html`<${Stand}/>`;
export function StudioRoom() {
  // Opened by its address, with no song behind it, it is the list.
  // Opened with no song to show, by an address of long ago, it leads to the songs. Not while a song that was here is just being left: that goes back by itself.
  useEffect(() => { let here = true; start().then(() => setTimeout(() => { if (here && room.shown === 'songs' && !goingBack()) session.select('studio'); }, 400)).catch(() => {}); return () => { here = false; queueMicrotask(wentAway); }; }, []);
  return html`<${Stand}/>`;
}
