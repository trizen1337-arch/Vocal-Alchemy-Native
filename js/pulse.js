// Deivox Pulse, the look of the feed: a ring drawn from the song's own sound
// around the play button, a thin line to move along the song, and reactions
// that answer the finger. The Android app does it alike (social/Pulse.kt).
// Only looks live here: what is played, liked and thrown is the session's.
import { html, useState, useEffect, useLayoutEffect, useRef } from './vendor/preact.js';
import { cx, IconButton, PlayDisc } from './look.js';
import { clock } from './core.js';

const still = typeof matchMedia === 'function' ? matchMedia('(prefers-reduced-motion: reduce)') : { matches: false };
const RING = 64;
/** How far round the ring is lit at bar [i] of [n], with [played] of the song gone: clockwise from the top. */
export const lit = (i, n, played) => Math.min(1, Math.max(0, played * n - i));
/** What the ring shows: the song's own shape. One posted without a shape gets an even ring, never an invented one. */
export const ring = (peaks, n) => Array.from({ length: n }, (_, i) => (peaks && peaks.length >= 8 ? (parseInt(peaks[Math.floor((i * peaks.length) / n)], 36) || 0) / 35 : 0.22));

/** The song around its play button. Still while it rests; while it plays, lit as far as it has come, with a soft glow. */
export function PlayRing({ peaks, played = 0, playing, busy }) {
  const at = (i, r) => { const t = ((i + 0.5) / RING) * 2 * Math.PI - Math.PI / 2; return `${(50 + Math.cos(t) * r).toFixed(1)} ${(50 + Math.sin(t) * r).toFixed(1)}`; };
  const bars = ring(peaks, RING).map((v, i) => `M${at(i, 33)}L${at(i, 33 + 1.75 + 15 * v)}`);
  const whole = Math.floor(played * RING), part = lit(whole, RING, played);
  return html`<span class=${cx('ring', playing && 'on')}><i class="glow"/><svg viewBox="0 0 100 100" aria-hidden="true"><path class="rest" d=${bars.join('')}/>${played > 0 && html`${playing && html`<path class="soft" d=${bars.slice(0, whole).join('')}/>`}<path class="lit" d=${bars.slice(0, whole).join('')}/>${part > 0 && html`<path class="lit" style=${`opacity:${part.toFixed(2)}`} d=${bars[whole]}/>`}`}</svg><${PlayDisc} playing=${playing || busy} size=${66}/></span>`;
}

/** A thin line under the picture: how far the song has come, and a finger on it moves along. Without [onSeek] it only rests there. */
export function Scrubber({ played = 0, lengthMs = 0, onSeek }) {
  const [held, setHeld] = useState(null), now = held ?? played;
  const at = (e) => { const r = e.currentTarget.getBoundingClientRect(); return Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)); };
  const line = html`<span><i style=${`width:${(now * 100).toFixed(2)}%`}/></span>`;
  if (!onSeek) return html`<div class="scrub" aria-hidden="true">${line}</div>`;
  const step = (e) => { const by = { ArrowRight: 5000, ArrowUp: 5000, ArrowLeft: -5000, ArrowDown: -5000 }[e.key]; if (!by || !lengthMs) return; e.preventDefault(); onSeek(Math.min(1, Math.max(0, played + by / lengthMs))); };
  return html`<div class=${cx('scrub live', held != null && 'held')} role="slider" tabindex="0" aria-label="Where the song is" aria-valuemin="0" aria-valuemax="100" aria-valuenow=${Math.round(now * 100)} aria-valuetext=${clock(now * lengthMs)}
    onPointerDown=${(e) => { if (e.button) return; e.currentTarget.setPointerCapture?.(e.pointerId); setHeld(at(e)); }} onPointerMove=${(e) => held != null && setHeld(at(e))} onPointerUp=${(e) => { if (held != null) onSeek(at(e)); setHeld(null); }} onPointerCancel=${() => setHeld(null)} onKeyDown=${step}>${line}</div>`;
}

// Reactions -------------------------------------------------------------------

/** How each one answers: what is seen, in which colour, for how long, and what a phone does in the hand. */
export const ANSWERS = {
  like: ['ripple', '#A694FA', 380, [9]], fire: ['embers', '#FF8A3D', 450, [9, 80, 9]], dope: ['sparkle', '#8FE3FF', 360, [13]], bars: ['sound', '#A694FA', 400, [9]],
  goat: ['halo', '#E9BB68', 450, [20]], smooth: ['ripple', '#FFE08A', 380, [9]], cold: ['sparkle', '#BFE9FF', 360, [13]],
};
/** Who records hears a phone that shakes: then, and where motion is unwelcome, it stays quiet. */
const feel = (beat) => { if (!still.matches && !document.querySelector('#studio.on')) navigator.vibrate?.(beat); };
const PIECES = { ripple: 2, halo: 2, embers: 9, sparkle: 7, sound: 9 };
/** The answer to one reaction, around the middle of what it stands in. [turn] goes up with every one given. */
export function Answer({ kind, turn }) {
  const [gone, setGone] = useState(0);
  useEffect(() => { if (!turn) return undefined; feel(ANSWERS[kind][3]); const t = setTimeout(() => setGone(turn), ANSWERS[kind][2]); return () => clearTimeout(t); }, [turn]);
  if (!turn || gone === turn || still.matches) return null;
  const [show, color, ms] = ANSWERS[kind];
  return html`<span class=${cx('answer', show)} key=${turn} style=${`--c:${color};--ms:${ms}ms`} aria-hidden="true">${Array.from({ length: PIECES[show] }, (_, i) => html`<i key=${i} style=${`--i:${i};--x:${(((i * 53) % 19) - 9) * 1.9}px;--late:${((i * 37) % 10) * 14}ms;--a:${(i * 360) / 7}deg`}/>`)}</span>`;
}

/** Held down, or right clicked, a button does [long] instead of what it does when tapped. */
export function useHold(long) {
  const t = useRef(0), at = useRef(null), did = useRef(false), off = () => clearTimeout(t.current);
  useEffect(() => off, []);
  return {
    onPointerDown: (e) => { did.current = false; at.current = [e.clientX, e.clientY]; off(); if (!e.button) t.current = setTimeout(() => { did.current = true; feel([12]); long(); }, 420); },
    onPointerMove: (e) => { if (at.current && Math.hypot(e.clientX - at.current[0], e.clientY - at.current[1]) > 9) off(); },
    onPointerUp: off, onPointerCancel: off, onPointerLeave: off,
    onContextMenu: (e) => { e.preventDefault(); if (!did.current) { off(); long(); } },
    onClickCapture: (e) => { if (did.current) { did.current = false; e.preventDefault(); e.stopImmediatePropagation(); } },
  };
}

/** All the reactions in one row over the finger. One already given is marked, and pressing it takes it back. */
export function ReactionPicker({ all, yours, onPick, onClose }) {
  const box = useRef(null);
  useLayoutEffect(() => {
    // Over the button, and under it where there is no room; never past the edge.
    const b = box.current, near = b.parentElement.getBoundingClientRect(), w = b.offsetWidth, h = b.offsetHeight;
    b.style.left = `${Math.max(10, Math.min(innerWidth - w - 10, near.left + near.width / 2 - w / 2))}px`;
    b.style.top = `${near.top - h - 10 >= 10 ? near.top - h - 10 : near.bottom + 10}px`;
  }, []);
  // Before it is painted: a key pressed the moment it shows has to count.
  useLayoutEffect(() => {
    const was = document.activeElement, away = (e) => { if (!box.current?.contains(e.target)) onClose(); };
    const keys = (e) => {
      if (e.key === 'Escape') { e.stopPropagation(); return onClose(); }
      const by = { ArrowRight: 1, ArrowLeft: -1 }[e.key], all = [...box.current.querySelectorAll('button')], i = all.indexOf(document.activeElement);
      if (by && i >= 0) { e.preventDefault(); all[(i + by + all.length) % all.length].focus(); }
    };
    // The finger that held it open is still down: what it does next doesn't close it.
    const t = setTimeout(() => document.addEventListener('pointerdown', away, true), 0);
    document.addEventListener('scroll', onClose, true); document.addEventListener('keydown', keys, true);
    box.current.querySelector('button').focus({ preventScroll: true });
    return () => { clearTimeout(t); document.removeEventListener('pointerdown', away, true); document.removeEventListener('scroll', onClose, true); document.removeEventListener('keydown', keys, true); was?.focus?.({ preventScroll: true }); };
  }, []);
  return html`<div class="picker" role="group" aria-label="Choose a reaction" ref=${box}>${all.map(([k, name]) => { const [e, ...word] = name.split(' '); return html`<button type="button" key=${k} aria-pressed=${yours.includes(k)} aria-label=${word.join(' ')} class=${yours.includes(k) ? 'on' : ''} onClick=${(ev) => { ev.stopPropagation(); onPick(k); }}><span>${e}</span><b>${word.join(' ')}</b></button>`; })}</div>`;
}

/** Like, and a way to everything else: held down, or with the button beside the counts. */
export function useReactions({ yours, give, signedIn, all }) {
  const [open, setOpen] = useState(null), [thrown, setThrown] = useState({ kind: null, turn: 0 });
  const throwIt = (kind) => setThrown((x) => ({ kind, turn: x.turn + 1 }));
  const pick = (kind) => { setOpen(null); if (signedIn && !yours.includes(kind)) throwIt(kind); give(kind); };
  return { throwIt, hold: useHold(() => setOpen('like')), thrown, picker: (by) => open === by && html`<${ReactionPicker} all=${all} yours=${yours} onPick=${pick} onClose=${() => setOpen(null)}/>`,
    button: html`<span class="reactor"><${IconButton} g="React" label="React" icon=${21} className=${thrown.kind !== 'like' && thrown.turn ? `sprung s${thrown.turn % 2}` : ''} color=${yours.length ? 'var(--accent)' : 'var(--dim)'} onClick=${() => setOpen(open ? null : 'react')}/>${thrown.kind && thrown.kind !== 'like' && html`<${Answer} ...${thrown}/>`}${open === 'react' && html`<${ReactionPicker} all=${all} yours=${yours} onPick=${pick} onClose=${() => setOpen(null)}/>`}</span>` };
}
