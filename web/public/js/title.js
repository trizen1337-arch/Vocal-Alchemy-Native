// A title around somebody's picture. Everything is said in parts of the
// picture's size, and the Android app draws it from the same numbers
// (TitleArt.kt): a ribbon around the bottom from 72 px up, a rim and a small
// badge below that, and a whole ring for what is given once a year.
import { html } from './vendor/preact.js';

/** From this size up there is room for letters. */
export const LETTERED = 72;
const R = 0.565, THICK = 0.175, LETTER = 0.118, LEAST = 0.07, GAP = 0.022; // the ribbon: its middle, how thick, its letters at most and at least, and the page showing around it
const EASY = 165, MOST = 210;                                              // degrees: letters shrink to stay within the first, and never go past the second
const RING = 0.605, RINGTHICK = 0.19;                                      // the ring of the year
const CAP = 0.708, SPACE = 0.035;                                          // of a letter's size: how tall a capital is, and the air after each
/** How wide each capital of Onest 800 is. In a table, so that every phone comes to the same ribbon. */
const WIDE = { A: 0.725, B: 0.684, C: 0.718, D: 0.734, E: 0.625, F: 0.605, G: 0.736, H: 0.748, I: 0.304, J: 0.593, K: 0.688, L: 0.6, M: 0.914, N: 0.775, O: 0.777, P: 0.661, Q: 0.778, R: 0.7, S: 0.662, T: 0.603, U: 0.741, V: 0.725, W: 1.011, X: 0.694, Y: 0.704, Z: 0.624, 0: 0.659, 1: 0.399, 2: 0.559, 3: 0.617, 4: 0.638, 5: 0.614, 6: 0.624, 7: 0.514, 8: 0.626, 9: 0.622, ' ': 0.286, "'": 0.255, '-': 0.467, '&': 0.731, '.': 0.29 };
const wide = (c) => (WIDE[c] ?? 0.7) + SPACE;
const ICON = 1.12, AFTER = 0.34, ENDS = 0.62;                              // of a letter's size: the icon, the air after it, and the air at both ends
const rad = (d) => (d * Math.PI) / 180, n3 = (x) => Math.round(x * 1000) / 1000;

/** Where every letter of [name] goes on a circle of radius [r], from the left, as angles from the middle of the line. */
export function lettered(name, { r = R, icon = true, easy = EASY, most = MOST } = {}) {
  const text = [...name.toUpperCase()], em = text.reduce((n, c) => n + wide(c), -SPACE) + (icon ? ICON + AFTER : 0), long = em + 2 * ENDS;
  const size = Math.max(LEAST, Math.min(LETTER, (rad(easy) * r) / long)), fit = Math.min(1, (rad(most) * r) / (long * size)); // past the most, letters move closer
  const k = (size * fit) / r;
  let at = (-em / 2) * k;
  const mark = icon ? at + (ICON / 2) * k : null;
  if (icon) at += (ICON + AFTER) * k;
  return { size, half: (long / 2) * k, mark, letters: text.map((c) => { const a = at + ((wide(c) - SPACE) / 2) * k; at += wide(c) * k; return { c, a }; }) };
}
/** A point [a] around from the bottom, to the right, at [r]. */
const low = (a, r) => [n3(r * Math.sin(a)), n3(r * Math.cos(a))];
/** A piece of a ring from [a] to [b], between two radii. */
const band = (a, b, r0, r1) => { const big = b - a > Math.PI ? 1 : 0; return `M${low(a, r1)}A${r1} ${r1} 0 ${big} 0 ${low(b, r1)}L${low(b, r0)}A${r0} ${r0} 0 ${big} 1 ${low(a, r0)}z`; };

const mix = (hex, to, k) => { const p = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16)), a = p(hex), b = p(to); return `#${a.map((x, i) => Math.round(x + (b[i] - x) * k).toString(16).padStart(2, '0')).join('')}`; };
const INK = '#0B1020', NIGHT = '#141B31';
/** What a title is painted in: the ribbon, what stands on it, and its edge. */
function paint(t) {
  if (t.kind === 'unlock') return { fill: NIGHT, ink: t.color, edge: t.color, back: mix(NIGHT, t.color, 0.34) };
  return { fill: t.color, ink: INK, edge: null, back: mix(t.color, '#0B1020', 0.46) };
}
let seq = 0;
const Glyph = ({ d, x, y, size, turn = 0, color, thick = 2.2 }) => html`<path d=${d} transform=${`translate(${n3(x)} ${n3(y)}) rotate(${n3(turn)}) scale(${n3(size / 24 * 1000) / 1000}) translate(-12 -12)`} fill="none" stroke=${color} stroke-width=${thick} stroke-linecap="round" stroke-linejoin="round"/>`;

/** The ribbon around the bottom, with its ends folded back. */
function Ribbon({ t }) {
  const p = paint(t), l = lettered(t.name), r0 = R - THICK / 2, r1 = R + THICK / 2, h = l.half, id = `rb${++seq}`;
  const T = 0.03, tail = 0.2, q0 = r0 + T + 0.012, q1 = r1 + T - 0.012, mid = (q0 + q1) / 2; // the ends lie a little further out, and are a little narrower
  const end = (s) => { const a = s * (h - 0.05), b = s * (h + tail), c = s * (h + tail - 0.075), w = s > 0 ? 0 : 1; return `M${low(a, q1)}A${q1} ${q1} 0 0 ${w} ${low(b, q1)}L${low(c, mid)}L${low(b, q0)}A${q0} ${q0} 0 0 ${1 - w} ${low(a, q0)}z`; };
  const fold = (s) => `M${low(s * h, r1)}L${low(s * (h - 0.07), r1)}L${low(s * (h - 0.07), q1)}z`;
  const whole = band(-h, h, r0, r1), base = R + (l.size * CAP) / 2;
  return html`<defs><linearGradient id=${id} x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color=${mix(p.fill, '#ffffff', p.edge ? 0.05 : 0.2)}/><stop offset="1" stop-color=${mix(p.fill, '#0B1020', p.edge ? 0 : 0.1)}/></linearGradient></defs>
    <g stroke="var(--bg)" stroke-width=${GAP * 2} stroke-linejoin="round" fill="var(--bg)"><path d=${end(-1)}/><path d=${end(1)}/><path d=${whole}/></g>
    <path d=${end(-1)} fill=${p.back}/><path d=${end(1)} fill=${p.back}/><path d=${fold(-1)} fill=${mix(p.back, '#000000', 0.45)}/><path d=${fold(1)} fill=${mix(p.back, '#000000', 0.45)}/>
    <path d=${whole} fill=${t.kind === 'week' ? 'url(#title-gold)' : `url(#${id})`} stroke=${p.edge || 'none'} stroke-width=${p.edge ? 0.013 : 0}/>
    <${Glyph} d=${t.icon} x=${low(l.mark, R)[0]} y=${low(l.mark, R)[1]} size=${l.size * ICON} turn=${(-l.mark * 180) / Math.PI} color=${p.ink} thick=${2.5}/>
    <g class="titletext" fill=${p.ink} font-size=${n3(l.size * 100)}>${l.letters.map(({ c, a }, i) => c !== ' ' && html`<text key=${i} transform=${`translate(${low(a, base)}) rotate(${n3((-a * 180) / Math.PI)}) scale(.01)`}>${c}</text>`)}</g>`;
}
const top = (a, r) => [n3(r * Math.sin(a)), n3(-r * Math.cos(a))];
/** A laurel twig from the medal up along one side. */
const twig = (s) => Array.from({ length: 5 }, (_, i) => { const a = s * (0.3 + i * 0.105), out = i % 2 ? 0.034 : -0.034, [x, y] = low(a, RING + out); return { x, y, turn: (-a * 180) / Math.PI + s * (i % 2 ? 48 : 132) - 90 }; });
const Leaves = ({ color }) => [1, -1].map((s) => html`<path d=${`M${low(s * 0.24, RING)}A${RING} ${RING} 0 0 ${s > 0 ? 0 : 1} ${low(s * 0.76, RING)}`} fill="none" stroke=${color} stroke-width=".008"/>${twig(s).map((l, i) => html`<ellipse key=${i} cx=${l.x} cy=${l.y} rx=".034" ry=".0145" transform=${`rotate(${n3(l.turn)} ${l.x} ${l.y})`} fill=${color}/>`)}`);

/** The whole ring: enamel between golden edges, laurels, and the year on a medal. A nominee's is one thin line and no enamel. */
function Ring({ t }) {
  const r0 = RING - RINGTHICK / 2, r1 = RING + RINGTHICK / 2, l = lettered(t.name, { r: RING, icon: false, easy: 200, most: 230 }), base = RING - (l.size * CAP) / 2, id = `yr${++seq}`, bare = t.kind === 'nominee';
  const year = String(t.year ?? ''), ys = 0.088, yw = [...year].reduce((n, c) => n + (WIDE[c] ?? 0.6), 0) * ys;
  return html`<defs><radialGradient id=${id} gradientUnits="userSpaceOnUse" cx="0" cy="0" r=${r1}><stop offset=${r0 / r1} stop-color=${mix(t.enamel || '#0B1020', '#000000', 0.35)}/><stop offset=${RING / r1} stop-color=${mix(t.enamel || '#0B1020', '#ffffff', 0.13)}/><stop offset="1" stop-color=${mix(t.enamel || '#0B1020', '#000000', 0.3)}/></radialGradient></defs>
    <circle r=${RING} fill="none" stroke="var(--bg)" stroke-width=${RINGTHICK + 0.02}/>
    ${bare ? html`<circle r=${r0 + 0.012} fill="none" stroke="url(#title-gold)" stroke-width=".014"/>` : html`<circle r=${RING} fill="none" stroke=${`url(#${id})`} stroke-width=${RINGTHICK}/>
      <circle r=${r0 + 0.007} fill="none" stroke="url(#title-gold)" stroke-width=".014"/><circle r=${r1 - 0.007} fill="none" stroke="url(#title-gold)" stroke-width=".014"/>
      <circle r=${r1 - 0.028} fill="none" stroke="#E2B15A" stroke-width=".011" stroke-linecap="round" stroke-dasharray=".0001 .0265"/>`}
    <g class="titletext" fill="url(#title-letters)" font-size=${n3(l.size * 100)}>${l.letters.map(({ c, a }, i) => c !== ' ' && html`<text key=${i} transform=${`translate(${top(a, base)}) rotate(${n3((a * 180) / Math.PI)}) scale(.01)`}>${c}</text>`)}</g>
    ${bare ? html`<circle cx=${low(-0.27, RING)[0]} cy=${low(-0.27, RING)[1]} r=".012" fill="#EDBB5F"/><circle cx=${low(0.27, RING)[0]} cy=${low(0.27, RING)[1]} r=".012" fill="#EDBB5F"/>` : html`<${Leaves} color="#EDBB5F"/>
      <circle cy=${RING} r=".135" fill=${mix(t.enamel, '#000000', 0.45)} stroke="url(#title-gold)" stroke-width=".018"/><circle cy=${RING} r=".112" fill="none" stroke="#EDBB5F" stroke-width=".005"/>
      <g class="glint"><path d=${band(Math.PI - 0.22, Math.PI + 0.22, r0, r1)} fill="url(#title-glint)"/></g>`}
    <text class="titletext" fill="url(#title-letters)" font-size=${ys * 100} transform=${`translate(${n3(-yw / 2)} ${n3(RING + (ys * CAP) / 2)}) scale(.01)`} style="text-anchor:start">${year}</text>`;
}

// The small one -------------------------------------------------------------

/** Outlines around 0,0 with a reach of 1: a kind is known by its shape alone. */
const SHAPE = {
  staff: 'M0-1C.34-.74.62-.66.88-.64V.06C.88.56.46.86 0 1.02-.46.86-.88.56-.88.06V-.64C-.62-.66-.34-.74 0-1z',
  ambassador: `M${[0, 1, 2, 3, 4, 5].map((i) => `${n3(Math.sin((i * Math.PI) / 3))} ${n3(-Math.cos((i * Math.PI) / 3))}`).join('L')}z`,
  year: (() => { const n = 10, r = 0.86; return `M${Array.from({ length: n }, (_, i) => { const a = (i * 2 * Math.PI) / n, b = ((i + 1) * 2 * Math.PI) / n; return `${i ? '' : `${n3(r * Math.sin(a))} ${n3(-r * Math.cos(a))}`}A.29 .29 0 0 1 ${n3(r * Math.sin(b))} ${n3(-r * Math.cos(b))}`; }).join('')}z`; })(),
  round: 'M0-.94A.94.94 0 1 1 0 .94.94.94 0 1 1 0-.94z',
};
const shapeOf = (t) => (t.kind === 'staff' || t.kind === 'ambassador' ? SHAPE[t.kind] : t.kind === 'year' || t.kind === 'nominee' ? SHAPE.year : SHAPE.round);
export function TitleBadge({ t, size, gap = true }) {
  const p = paint(t), gold = t.kind === 'week' || t.kind === 'year' || t.kind === 'nominee', d = shapeOf(t), open = t.kind === 'nominee';
  return html`<svg class="titlebadge" width=${size} height=${size} viewBox="-1.2 -1.2 2.4 2.4" aria-hidden="true">${gap && html`<path d=${d} fill="var(--bg)" stroke="var(--bg)" stroke-width=".4" stroke-linejoin="round"/>`}
    <path d=${d} fill=${open ? NIGHT : gold ? 'url(#title-gold)' : p.fill} stroke=${open ? '#EDBB5F' : p.edge || 'none'} stroke-width=${p.edge || open ? 0.16 : 0} stroke-linejoin="round"/><${Glyph} d=${t.icon} x=${0} y=${t.kind === 'staff' ? -0.02 : 0} size=${1.14} color=${open ? '#EDBB5F' : p.ink} thick=${2.9}/></svg>`;
}
/** What a small picture's rim is painted in. */
export const rimOf = (t) => (t.kind === 'week' || t.kind === 'year' || t.kind === 'nominee' ? '#EDBB5F' : t.color);

/** The title around a picture of this size, or its badge. */
export function Worn({ t, size }) {
  if (size < 28) return null; // the rim has to do
  if (size < LETTERED) { const b = Math.max(17, size * 0.46); return html`<span class="wornbadge" style=${`left:${n3(-b * 0.24)}px;bottom:${n3(-b * 0.2)}px`}><${TitleBadge} t=${t} size=${b}/></span>`; }
  return html`<svg class="worn" viewBox="-.75 -.75 1.5 1.5" style=${`width:${size * 1.5}px;height:${size * 1.5}px;left:${-size * 0.25}px;top:${-size * 0.25}px`} aria-hidden="true">${t.kind === 'year' || t.kind === 'nominee' ? html`<${Ring} t=${t}/>` : html`<${Ribbon} t=${t}/>`}</svg>`;
}
/** The golds every title shares, once on the page. */
export const TitlePaints = () => html`<svg width="0" height="0" style="position:absolute" aria-hidden="true"><defs>
  <linearGradient id="title-gold" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#FFF0C4"/><stop offset=".3" stop-color="#EDBB5F"/><stop offset=".52" stop-color="#C48628"/><stop offset=".72" stop-color="#F6D88C"/><stop offset="1" stop-color="#DDA13E"/></linearGradient>
  <linearGradient id="title-letters" x1="0" y1="0" x2="0" y2="1"><stop offset=".2" stop-color="#FFF3CF"/><stop offset=".62" stop-color="#F0C263"/><stop offset=".85" stop-color="#D1973A"/></linearGradient>
  <linearGradient id="title-glint" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#FFF8E0" stop-opacity="0"/><stop offset=".5" stop-color="#FFF8E0" stop-opacity=".62"/><stop offset="1" stop-color="#FFF8E0" stop-opacity="0"/></linearGradient></defs></svg>`;
/** Up to three of them under a name, in words. */
export const TitleTags = ({ list }) => (list?.length ? html`<div class="titletags">${list.slice(0, 3).map((t) => html`<span class="titletag" key=${t.id + (t.year || '')} style=${`--t:${rimOf(t)}`}><${TitleBadge} t=${t} size=${19} gap=${false}/>${t.name}${t.year ? ` ${t.year}` : ''}</span>`)}</div>` : null);
/** For whoever hears the page instead of seeing it. */
export const spoken = (t) => (t ? `${t.name}${t.year ? ` ${t.year}` : ''}` : '');
