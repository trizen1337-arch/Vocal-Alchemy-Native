// Getting Deivox onto the Home Screen. Android and desktop browsers can ask by
// themselves; on an iPhone the person does it from the Share menu, so it is shown.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession } from './core.js';
import { Icon, IconButton, Push, SheetBody } from './look.js';

export const standalone = () => matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
export const isApple = () => /iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1);
let offer = null;
const waiting = new Set();
addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); offer = e; waiting.forEach((f) => f()); });

export function canInstall() { return !standalone() && (isApple() || !!offer); }
export async function install() {
  if (offer) { offer.prompt(); await offer.userChoice; offer = null; session.flag('install', true); return; }
  session.show(({ close }) => html`<${SheetBody} title="Put Deivox on your Home Screen" about="It opens full screen, like any other app. Nothing to download from a store."><ol class="steps">
      <li><span>Tap <b>Share</b> <${Icon} g="Upload" size=${17} color="var(--on)"/> in your browser's bar.</span></li><li><span>Scroll down and tap <b>Add to Home Screen</b>.</span></li><li><span>Tap <b>Add</b>, then open Deivox from there and sign in once.</span></li></ol>
    <div class="pad col"><${Push} text="Got it" look="quiet" onClick=${close}/></div><//>`);
}
export function useInstall() {
  const [, turn] = useState(0);
  useEffect(() => { const f = () => turn((n) => n + 1); waiting.add(f); return () => waiting.delete(f); }, []);
  return canInstall();
}
/** Offered once over the feed. */
export function InstallHint() {
  useSession();
  const can = useInstall();
  if (!can || session.flag('install') || !session.signedIn) return null;
  return html`<div class="strip"><${Icon} g="Phone" size=${20} color="var(--on)"/><button type="button" class="grow title" onClick=${install}>Put Deivox on your Home Screen</button><${IconButton} g="Close" label="Not now" size=${42} icon=${17} color="var(--dim)" onClick=${() => session.flag('install', true)}/></div>`;
}
