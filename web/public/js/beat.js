// The cover moves with the music. It stays the one picture it is: what is kept
// of a song is only when its low end hits and how hard, about a thousand
// letters, measured once where the song is posted. While it plays, the picture
// leans into each hit and settles again. The Android app does it alike (Beat.kt).
import { api, keep } from './core.js';
import { player } from './player.js';
import { hitsOf, readHits, swayAt } from './hits.js';

const calm = matchMedia('(prefers-reduced-motion: reduce)');
export const moves = () => !keep.get('stillCovers');
export const letMove = (on) => keep.set('stillCovers', on ? null : true);

const known = new Map();
/** A song's hits, asked for once. Whoever may, measures one that was posted before anybody did. */
async function hitsFor(t) {
  if (known.has(t.id)) return known.get(t.id);
  known.set(t.id, []);
  const said = await api.get(`/v1/tracks/${t.id}/hits`).catch(() => null);
  if (said?.hits) known.set(t.id, readHits(said.hits));
  else if (said?.measure) setTimeout(() => measure(t).catch(() => {}), 4000);
  if (known.size > 60) known.delete(known.keys().next().value);
  return known.get(t.id);
}
async function measure(t) {
  const Ctx = window.OfflineAudioContext, r = Ctx && await fetch(t.audio);
  if (!r?.ok) return;
  const pcm = await new Ctx(1, 1, 8000).decodeAudioData(await r.arrayBuffer());
  const l = pcm.getChannelData(0), text = hitsOf(l, pcm.numberOfChannels > 1 ? pcm.getChannelData(1) : l, pcm.length, pcm.sampleRate);
  known.set(t.id, readHits(text));
  if (text) await api.put(`/v1/tracks/${t.id}/hits`, { hits: text });
}

/** Moves the picture in [el] while [t] plays in it. Gives back what stops it. */
export function moveWith(el, t) {
  const pic = el?.querySelector(':scope > img, :scope > .record');
  if (!pic || calm.matches || !moves()) return () => {};
  let on = true, lean = 0, up = 0, hits = known.get(t.id) || [];
  hitsFor(t).then((h) => { hits = h; });
  pic.style.willChange = 'transform';
  const step = () => {
    if (!on) return;
    if (!hits.length) hits = known.get(t.id) || [];
    if (!document.hidden && player.current === t.id) {
      const { out, side } = swayAt(hits, (player.el?.currentTime ?? 0) * 1000);
      lean += (side * out - lean) * 0.35;
      if (hits.length) up += (1 - up) * 0.08;  // a little larger while it moves, so that no edge shows, and it grows into that
      pic.style.transform = `scale(${(1 + (0.04 + 0.06 * out) * up).toFixed(4)}) rotate(${(0.9 * lean * up).toFixed(3)}deg) translateY(${(-0.8 * out * up).toFixed(3)}%)`;
    }
    requestAnimationFrame(step);
  };
  step();
  return () => { on = false; pic.style.transition = 'transform .35s ease-out'; pic.style.transform = ''; setTimeout(() => { if (!on) { pic.style.transition = pic.style.willChange = ''; } }, 400); };
}
