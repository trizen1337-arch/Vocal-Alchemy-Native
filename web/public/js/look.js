// The pieces every screen is built from: the Android app's Look.kt, in HTML.
// How they look is in app.css; here is what they are and how they behave.
import { html, useState, useEffect, useRef, useLayoutEffect } from './vendor/preact.js';
import { GLYPHS } from './glyphs.js';
import { session, useSession, useLoad, useFront, api, q, label, compact } from './core.js';
import { Worn, LETTERED, rimOf, spoken } from './title.js';
import { cropView, gesture, initialState, matrixFor, MAX_ZOOM, moveBy, rotate, unchanged, zoomAt } from './picture-crop.js';

export const cx = (...a) => a.filter(Boolean).join(' ');

export function Icon({ g, size = 22, color, className }) {
  let d = GLYPHS[g] || '';
  const solid = d[0] === '!';
  if (solid) d = d.slice(1);
  return html`<svg class=${cx('icon', className)} width=${size} height=${size} viewBox="0 0 24 24" style=${color ? `color:${color}` : undefined} aria-hidden="true"
    fill=${solid ? 'currentColor' : 'none'} stroke="currentColor" stroke-width=${solid ? 1 : 2} stroke-linecap="round" stroke-linejoin="round"><path d=${d}/></svg>`;
}
export const Badge = ({ n, className }) => (n > 0 ? html`<span class=${cx('badge', className)}>${n > 99 ? '99+' : n}</span>` : null);
export function IconButton({ g, label: name, onClick, size = 44, icon, color, back, badge = 0, className, disabled }) {
  return html`<button type="button" class=${cx('ib', className)} aria-label=${name} title=${name} disabled=${disabled} onClick=${onClick} style=${`width:${size}px;height:${size}px;${color ? `color:${color};` : ''}${back ? `background:${back};` : ''}`}>
    <${Icon} g=${g} size=${icon || Math.round(size * 0.5)}/><${Badge} n=${badge} /></button>`;
}
/** A pill to press. look: main, fame, quiet or danger. */
export function Push({ text, onClick, look = 'main', disabled, icon, small, className, type = 'button', style }) {
  return html`<button type=${type} class=${cx('push', look, small && 'small', className)} disabled=${disabled} onClick=${onClick} style=${style}>
    ${icon && html`<${Icon} g=${icon} size=${small ? 15 : 18}/>`}<span>${text}</span></button>`;
}
export const TextAction = ({ text, onClick, color, className }) => html`<button type="button" class=${cx('ta', className)} style=${color ? `color:${color}` : undefined} onClick=${onClick}>${text}</button>`;

/** The top of a pushed screen, and what is under it. [bare] leaves the scrolling to the content. */
export function Page({ title, subtitle, close, actions, children, className, root }) {
  return html`<div class=${cx('page', className)}>
    <header class=${cx('topbar', root && 'root')}>${!root && html`<${IconButton} g=${close ? 'Close' : 'Back'} label="Back" onClick=${session.back}/>`}
      <div class="grow"><h1>${title}</h1>${subtitle && html`<p class="tiny cut">${subtitle}</p>`}</div>${actions}</header>
    ${children}</div>`;
}
/** The part of a page that scrolls; pulled down it calls [again]. */
export function Scroll({ children, again, busy, className, onRef }) {
  const el = useRef(null);
  const [pull, setPull] = useState(0);
  const [asked, setAsked] = useState(false);
  const from = useRef(null);
  if (asked && !busy) setTimeout(() => setAsked(false), 0);
  useEffect(() => { onRef?.(el.current); }, []);
  useEffect(() => {
    if (!again) return undefined;
    const e = el.current;
    const start = (x) => { from.current = e.scrollTop <= 0 && x.touches.length === 1 ? x.touches[0].clientY : null; };
    const move = (x) => {
      if (from.current === null) return;
      const d = x.touches[0].clientY - from.current;
      if (d <= 0 || e.scrollTop > 0) { setPull(0); return; }
      if (d > 8 && x.cancelable) x.preventDefault();
      setPull(Math.min(90, d * 0.45));
    };
    const end = () => { from.current = null; setPull((p) => { if (p > 55) { setAsked(true); again(); } return 0; }); };
    e.addEventListener('touchstart', start, { passive: true });
    e.addEventListener('touchmove', move, { passive: false });
    e.addEventListener('touchend', end);
    e.addEventListener('touchcancel', end);
    return () => { e.removeEventListener('touchstart', start); e.removeEventListener('touchmove', move); e.removeEventListener('touchend', end); e.removeEventListener('touchcancel', end); };
  }, [again]);
  const shown = asked && busy ? 46 : pull;
  return html`<div class=${cx('scroll', className)} ref=${el}>
    ${shown > 0 && html`<div class="pull" style=${`height:${shown}px`}><span class=${cx('spin', asked && busy && 'on')} style=${`transform:rotate(${pull * 4}deg)`}><${Icon} g="Refresh" size=${20}/></span></div>`}
    ${children}</div>`;
}
/** At the end of a list: fetches the next page as it comes near. */
export function More({ pages }) {
  const el = useRef(null);
  useEffect(() => {
    if (!pages.hasMore) return undefined;
    const o = new IntersectionObserver((x) => { if (x.some((y) => y.isIntersecting) && !pages.failed) pages.more(); }, { rootMargin: '900px' });
    o.observe(el.current);
    return () => o.disconnect();
  }, [pages.items?.length, pages.hasMore]);
  return html`<div class="more" ref=${el}>${pages.hasMore && pages.failed ? html`<${TextAction} text="Try again" onClick=${pages.more}/>` : pages.hasMore ? html`<span class="spin on"><${Icon} g="Refresh" size=${18}/></span>` : null}</div>`;
}

export function Chips({ options, selected, onSelect, inset = true }) {
  return html`<div class=${cx('chips', inset && 'inset')} role="radiogroup">${options.map((o, i) => html`<button type="button" key=${o} role="radio" aria-checked=${i === selected} class=${cx('chip', i === selected && 'on')} onClick=${() => onSelect(i)}>${o}</button>`)}</div>`;
}
export function Tabs({ options, selected, onSelect, color, clear, dots = [] }) {
  const el = useRef(null);
  useEffect(() => { const b = el.current?.children[selected]; if (b && el.current.scrollWidth > el.current.clientWidth) el.current.scrollTo({ left: b.offsetLeft - 60, behavior: 'smooth' }); }, [selected]);
  return html`<div class=${cx('tabs', options.length > 4 && 'many', clear && 'clear')} role="tablist" ref=${el} style=${color ? `--tab:${color}` : undefined}>
    ${options.map((o, i) => html`<button type="button" key=${o} role="tab" aria-selected=${i === selected} class=${i === selected ? 'on' : ''} onClick=${() => onSelect(i)}><span>${o}${dots.includes(i) && html`<i class="reddot"/>`}</span></button>`)}</div>`;
}

// Pictures and faces ----------------------------------------------------------

const COVERS = [['7C5CFF', 'FF5C8A'], ['FF7A45', 'FFC145'], ['1FB7A6', '3A6BFF'], ['E5484D', '7A1FA2'], ['2E7D32', '9BE15D'], ['3A3F8F', '00C2FF'], ['B0306F', 'FF8A65'], ['455A64', 'A496FF']];
/** As Java counts it, so everyone has the same colours here as in the Android app. */
export const hash = (s) => { let h = 0; for (let i = 0; i < s.length; i++) h = (Math.imul(h, 31) + s.charCodeAt(i)) | 0; return h; };
export const colorsOf = (seed) => COVERS[((hash(seed || '') % 8) + 8) % 8];
const NAMES = ['#7FC4FF', '#FF9E94', '#C1B5FF', '#F2C76B', '#6BD8A8', '#F59ACB', '#BCD96A', '#63D2DF'];
/** The colour somebody's name has in a chat. */
export const nameColor = (h) => NAMES[((hash(h) % 8) + 8) % 8];
const slope = (seed) => { const [a, b] = colorsOf(seed); return `linear-gradient(135deg,#${a},#${b})`; };

/** A member's sound wave, from their handle: the same everywhere, and nobody else's. The app draws it alike (Look.kt). */
export function halo(handle, n = 60) {
  let h = 2166136261;
  for (let i = 0; i < handle.length; i++) h = Math.imul(h ^ handle.toLowerCase().charCodeAt(i), 16777619) >>> 0;
  const r = () => { h ^= h << 13; h >>>= 0; h ^= h >>> 17; h ^= h << 5; h >>>= 0; return h / 4294967296; };
  for (let i = 0; i < 4; i++) r();
  const a = 2 + Math.floor(r() * 3), b = 5 + Math.floor(r() * 4), c = 11 + Math.floor(r() * 5), p = r() * 6.283, q = r() * 6.283, s = r() * 6.283;
  return Array.from({ length: n }, (_, i) => { const t = (i / n) * 2 * Math.PI; return Math.max(0.12, Math.min(1, 0.46 + 0.24 * Math.sin(a * t + p) + 0.2 * Math.sin(b * t + q) + 0.16 * Math.sin(c * t + s) + 0.14 * (r() - 0.5))); });
}
/** Polished gold, once around: where the light falls on it. */
const POLISH = [[0, [246, 216, 140]], [0.13, [255, 246, 214]], [0.28, [222, 160, 58]], [0.45, [150, 96, 22]], [0.6, [237, 187, 95]], [0.7, [255, 240, 196]], [0.84, [196, 134, 40]], [1, [246, 216, 140]]];
const gold = (t) => { const i = Math.max(1, POLISH.findIndex((x) => x[0] >= t)), [p, a] = POLISH[i - 1], [q, b] = POLISH[i], k = (t - p) / (q - p); return `rgb(${a.map((x, j) => Math.round(x + (b[j] - x) * k)).join(',')})`; };
const WAVE = 0.14, OFF = 0.028;  // of the picture's size: how far it stands out, and where it starts
function Halo({ handle, size }) {
  const bars = halo(handle), box = size * (1 + 2 * WAVE), mid = box / 2, from = size * (0.5 + OFF), wide = (2 * Math.PI * from / bars.length) * 0.62;
  return html`<svg class="halo" width=${box} height=${box} style=${`left:${-size * WAVE}px;top:${-size * WAVE}px`} aria-hidden="true">${bars.map((v, i) => { const t = i / bars.length, x = Math.sin(t * 2 * Math.PI), y = -Math.cos(t * 2 * Math.PI), to = from + v * (WAVE - OFF) * size; return html`<line key=${i} x1=${mid + from * x} y1=${mid + from * y} x2=${mid + to * x} y2=${mid + to * y} stroke=${gold(t)} stroke-width=${wide} stroke-linecap="round"/>`; })}</svg>`;
}
/** Someone's picture. A member's has a gold ring, and where it is large their sound wave around it. [plain] leaves that away, where gold says who won. */
export function Face({ person, size = 44, ring, plain, onClick, className }) {
  // In a crew "title" is the name tag its people gave them, in words: nothing to draw.
  const p = person || {}, t = plain || typeof p.title !== 'object' ? null : p.title, large = size >= LETTERED, yearly = t?.kind === 'year' || t?.kind === 'nominee';
  const first = [...label(p)].find((c) => /[\p{L}\p{N}]/u.test(c))?.toUpperCase() || '?';
  const member = !plain && !!(p.member || p.premium), rim = t && !large && !member ? rimOf(t) : null, kind = cx('face', member ? 'member-ring' : rim ? 'titlerim' : ring && !(t && large) && 'ringed', t && large && 'titled', t && large && yearly && 'yearly', className);
  const inner = html`${member && size >= 72 && !(large && yearly) && html`<${Halo} handle=${p.handle || ''} size=${size}/>`}<span class="img" style=${`background:${slope(p.handle)};font-size:${size * 0.42}px`}>${p.avatar ? html`<img src=${p.avatar} alt="" loading="lazy"/>` : first}</span>${t && html`<${Worn} t=${t} size=${size}/>`}${p.online && html`<i class="online" style=${`--d:${Math.min(22, Math.max(11, size * 0.28))}px`}/>`}`;
  const style = `width:${size}px;height:${size}px;${member ? `--rim:${Math.max(1.6, size * 0.034)}px;--off:${Math.max(1, size * 0.022)}px;` : rim ? `--ring:${rim};--rim:${Math.max(1.6, size * 0.045)}px;` : ring ? `--ring:${ring};` : ''}`;
  return onClick ? html`<button type="button" class=${kind} style=${style} aria-label=${[label(p), spoken(t)].filter(Boolean).join(', ')} onClick=${onClick}>${inner}</button>` : html`<span class=${kind} style=${style}>${inner}${t && html`<span class="unseen">${spoken(t)}</span>`}</span>`;
}
export function Faces({ people, size = 40, most = 2 }) {
  const step = size * 0.62;
  return html`<span class="faces" style=${`width:${size + step * Math.max(0, Math.min(people.length, most) - 1)}px;height:${size}px`}>
    ${people.slice(0, most).map((p, i) => html`<span key=${p.handle} style=${`position:absolute;left:${step * i}px`}><${Face} person=${p} size=${size}/></span>`)}
    ${people.length > most && html`<b class="plus" style=${`width:${size / 2}px;height:${size / 2}px`}>+${people.length - most}</b>`}</span>`;
}
export function Emblem({ picture, name = '', size = 48, hiring, glyph, onClick }) {
  const letters = name.split(/[ \-_]/).filter((w) => w.trim()).slice(0, 2).map((w) => [...w].find((c) => /[\p{L}\p{N}]/u.test(c)) || '').join('').toUpperCase() || '?';
  return html`<span class=${cx('emblem', hiring && 'hiring')} style=${`width:${size}px;height:${size}px;font-size:${size * 0.34}px;${hiring ? `border-width:${size * 0.055}px` : ''}`} onClick=${onClick}>
    <span class="img" style=${`background:${slope(name)}`}>${picture ? html`<img src=${picture} alt="" loading="lazy"/>` : glyph ? html`<${Icon} g=${glyph} size=${size * 0.46}/>` : letters}</span>
    ${hiring && size >= 64 && html`<b class="hire">Hiring</b>`}</span>`;
}
export const Tick = ({ size = 16 }) => html`<svg class="tick" width=${size || undefined} height=${size || undefined} viewBox="0 0 24 24" role="img" aria-label="Verified"><path d="M3.85 8.62a4 4 0 0 1 4.78-4.77 4 4 0 0 1 6.74 0 4 4 0 0 1 4.78 4.78 4 4 0 0 1 0 6.74 4 4 0 0 1-4.77 4.78 4 4 0 0 1-6.75 0 4 4 0 0 1-4.78-4.77 4 4 0 0 1 0-6.76" fill="var(--on)"/><path d="M8.2 12.2 11 15l5-5.4" fill="none" stroke="var(--bg)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/></svg>`;
export const Name = ({ person, className = 'title', tick = 0 }) => html`<span class=${cx('name', className)}><span class="cut">${label(person)}</span>${person?.verified && html`<${Tick} size=${tick || null}/>`}</span>`;
/** Under a name: who runs the place, then what they wear, then that they're new, then their handle. */
export const Standing = ({ person: p }) => (p.staff ? html`<span class="tiny standing" style=${`color:${p.staff === 'admin' ? 'var(--text)' : 'var(--on)'}`}><${Icon} g="Shield" size=${12}/>${p.staff === 'admin' ? 'Admin' : 'Mod'}</span>`
  : p.title?.name ? html`<span class="tiny standing" style=${`color:${rimOf(p.title)}`}>${spoken(p.title)}</span>` : html`<span class="tiny" style=${p.rookie ? 'color:var(--green)' : ''}>${p.rookie ? 'New here' : `@${p.handle}`}</span>`);
export const Tag = ({ text, color, icon }) => html`<span class="tag" style=${`color:${color}`}>${icon && html`<${Icon} g=${icon} size=${12}/>`}${text}</span>`;
export const FameTag = ({ text, icon }) => html`<span class="fame"><${Icon} g=${icon} size=${13}/>${text}</span>`;

/** How loud each of the [n] bars is. Without a shape from the song, one that belongs to [seed]. */
const shapes = new Map();
function rand(seed) { let s = (BigInt(seed) ^ 0x5DEECE66Dn) & ((1n << 48n) - 1n); return () => { s = (s * 0x5DEECE66Dn + 0xBn) & ((1n << 48n) - 1n); return Number(s >> 24n) / (1 << 24); }; }
export function bars(peaks, seed, n) {
  if (peaks && peaks.length >= 8) return Array.from({ length: n }, (_, i) => (parseInt(peaks[Math.floor((i * peaks.length) / n)], 36) || 0) / 35);
  const key = seed + n;
  if (!shapes.has(key)) { const r = rand(hash(seed || '')); shapes.set(key, Array.from({ length: n }, (_, i) => Math.min(1, Math.max(0.1, 0.3 + 0.7 * r() * r() + 0.12 * Math.sin(i * 0.7))))); }
  return shapes.get(key);
}
const toBg = (hex, by) => 'rgb(' + [0, 2, 4].map((i) => Math.round(parseInt(hex.slice(i, i + 2), 16) * (1 - by) + [12, 16, 27][i / 2] * by)).join(',') + ')';
/** A song's picture. One without gets a record drawn from its own sound, so no two look the same. */
export function Cover({ path, seed = '', peaks, className, style, children, onClick, label: name, big }) {
  let art;
  if (path) art = html`<img src=${path} alt="" loading="lazy" decoding="async"/>`;
  else {
    const [a, b] = colorsOf(seed);
    const n = big ? 72 : 36;
    const d = bars(peaks, seed, n).map((v, i) => { const t = (i / n) * 2 * Math.PI - Math.PI / 2, f = 22.5, to = f + 2 + 17 * v, c = Math.cos(t), s = Math.sin(t); return `M${(50 + c * f).toFixed(1)} ${(50 + s * f).toFixed(1)}L${(50 + c * to).toFixed(1)} ${(50 + s * to).toFixed(1)}`; }).join('');
    art = html`<span class="record" style=${`background:linear-gradient(135deg,${toBg(a, 0.12)},${toBg(b, 0.3)})`}><svg viewBox="0 0 100 100" preserveAspectRatio="xMidYMid meet" aria-hidden="true"><path d=${d} stroke="#fff" stroke-opacity=".86" stroke-width=${((2 * Math.PI * 20) / n) * 0.52} stroke-linecap="round"/><circle cx="50" cy="50" r="20" fill="#0C101B" fill-opacity=".42"/><circle cx="50" cy="50" r="2.2" fill="#fff" fill-opacity=".86"/></svg></span>`;
  }
  const T = onClick ? 'button' : 'span';
  return html`<${T} type=${onClick ? 'button' : undefined} class=${cx('cover', className)} style=${style} onClick=${onClick} aria-label=${name}>${art}${children}</${T}>`;
}
/** The song's shape: lit as far as it has played, and a tap jumps there. */
export function Waveform({ peaks, seed, played = 0, onSeek, n = 72 }) {
  const loud = bars(peaks, seed, n);
  const draw = (cls) => html`<svg class=${cls} viewBox="0 0 ${n} 100" preserveAspectRatio="none" aria-hidden="true"><path d=${loud.map((v, i) => { const h = Math.max(4, v * 100); return `M${i + 0.2} 100V${(100 - h).toFixed(0)}h.6V100z`; }).join('')}/></svg>`;
  return html`<div class="wave" onClick=${onSeek && ((e) => { e.stopPropagation(); const r = e.currentTarget.getBoundingClientRect(); onSeek(Math.min(1, Math.max(0, (e.clientX - r.left) / r.width))); })}>
    ${draw('rest')}<div class="lit" style=${`clip-path:inset(0 ${100 - played * 100}% 0 0)`}>${draw('')}</div></div>`;
}
export const PlayDisc = ({ playing, size, className }) => html`<span class=${cx('disc', playing && 'on', className)} style=${`width:${size}px;height:${size}px`}><${Icon} g=${playing ? 'Pause' : 'Play'} size=${size * 0.46}/></span>`;

// Lists and rows --------------------------------------------------------------

export function Empty({ g, title, body, action, look, onAction }) {
  return html`<div class="empty"><span class="spot"><${Icon} g=${g} size=${28}/></span><h2>${title}</h2><p>${body}</p>${action && html`<${Push} text=${action} look=${look} onClick=${onAction}/>`}</div>`;
}
export function Waiting({ rows = 5, big }) {
  return html`<div class="waiting" role="status" aria-label="Loading">${Array.from({ length: big ? 1 : rows }, (_, i) => html`<div key=${i}><i class="o"/><span><i style=${`width:${130 + 23 * (i % 3)}px`}/><i style=${`width:${80 + 17 * (i % 4)}px`}/></span></div>`)}${big && html`<i class="big"/>`}</div>`;
}
/** What a load brought, or the waiting shapes, or why it isn't there with a way to try again. */
export function Ready({ load, big, rows, children }) {
  const v = load.value ?? load.items;
  if (v != null) return children(v);
  if (load.failed && !load.busy) return html`<${Empty} g="Refresh" title="Didn't load" body=${load.failed} action="Try again" look="quiet" onAction=${load.again}/>`;
  return html`<${Waiting} big=${big} rows=${rows}/>`;
}
// No lookbehind: Safari before 16.4 can't read a script that has one.
const MARKS = /(^|[^A-Za-z0-9_])(#[\p{L}\p{N}_]{2,40}|@[a-zA-Z0-9_]{3,20})/gu;
/** Text the way people write it: #tags and @handles lead where they say. */
export function Words({ text = '', className, lines }) {
  const [all, setAll] = useState(!lines);
  const [cut, setCut] = useState(false);
  const el = useRef(null);
  useLayoutEffect(() => { if (!all && el.current) setCut(el.current.scrollHeight > el.current.clientHeight + 2); }, [text, all]);
  const out = [];
  let at = 0;
  for (const m of text.matchAll(MARKS)) {
    const w = m[2].slice(1).toLowerCase(), from = m.index + m[1].length;
    out.push(text.slice(at, from), html`<a href=${m[2][0] === '#' ? `/tag/${q(w)}` : `/u/${w}`}>${m[2]}</a>`);
    at = from + m[2].length;
  }
  out.push(text.slice(at));
  return html`<div class=${cx('words', className)}><div ref=${el} style=${all ? undefined : `display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:${lines};overflow:hidden`}>${out}</div>${cut && !all && html`<button type="button" class="small strong" onClick=${() => setAll(true)}>more</button>`}</div>`;
}
export function MenuRow({ text, g, detail, about, color, tint, arrow, trail, onClick, href, className }) {
  const T = href ? 'a' : 'button';
  return html`<${T} type=${href ? undefined : 'button'} href=${href} class=${cx('row menu', className)} onClick=${onClick}>
    ${g && html`<${Icon} g=${g} size=${21} color=${tint || color || 'var(--accent)'}/>`}
    <span class="grow"><span class="title med" style=${color ? `color:${color}` : undefined}>${text}</span>${about && html`<span class="small">${about}</span>`}</span>
    ${detail && html`<span class="small">${detail}</span>`}${trail}${arrow && html`<${Icon} g="Right" size=${18} color="var(--dim)"/>`}</${T}>`;
}
export const Switch = ({ on }) => html`<span class=${cx('switch', on && 'on')}><i/></span>`;
export const SwitchRow = ({ text, on, about, g, onChange, bare }) => html`<button type="button" role="switch" aria-checked=${!!on} class=${cx('row menu', bare && 'bare')} onClick=${() => onChange(!on)}>${g && html`<${Icon} g=${g} size=${21} color="var(--accent)"/>`}<span class="grow"><span class="title med">${text}</span>${about && html`<span class="small">${about}</span>`}</span><${Switch} on=${on}/></button>`;
export const Section = ({ text, action, icon, tint = 'var(--warn)', onAction }) => html`<div class="section">${icon && html`<${Icon} g=${icon} size=${20} color=${tint}/>`}<h2 class="grow">${text}</h2>${action && html`<${TextAction} text=${action} onClick=${onAction}/>`}</div>`;
export const Panel = ({ children, onClick, className }) => (onClick ? html`<div class=${cx('panel press', className)} role="button" tabindex="0" onClick=${(e) => { if (!e.target.closest('a,button')) onClick(e); }}>${children}</div>` : html`<div class=${cx('panel', className)}>${children}</div>`);
export const Bar = ({ value, color, height = 5, back }) => html`<div class="bar" style=${`height:${height}px;${back ? `background:${back};` : ''}`}><i style=${`width:${Math.min(1, Math.max(0, value || 0)) * 100}%;${color ? `background:${color}` : ''}`}/></div>`;
export const Tile = ({ value, label: name, icon, color, onClick, top }) => html`<${onClick ? 'button' : 'div'} type=${onClick ? 'button' : undefined} class="tile" onClick=${onClick}><span class="t">${top || html`<${Icon} g=${icon} color=${color}/>`}</span><b class="cut">${value}</b><span class="tiny cut">${name}</span></${onClick ? 'button' : 'div'}>`;
export const Tiles = ({ children }) => html`<div class="shelf tight">${children}</div>`;
export const Shelf = ({ children }) => html`<div class="shelf">${children}</div>`;
export const Numbers = ({ items }) => html`<div class="numbers">${items.map(([n, name]) => html`<div key=${name}><b>${typeof n === 'number' ? compact(n) : n}</b><span class="tiny">${name}</span></div>`)}</div>`;

/** A button that opens a short menu. Items that start with "!" are red. */
export function MoreMenu({ items, g = 'More', color, size = 44, back }) {
  const [at, setAt] = useState(null);
  const el = useRef(null);
  const box = useRef(null);
  useEffect(() => {
    if (!at) return undefined;
    const away = (e) => { if (!box.current?.contains(e.target)) setAt(null); };
    const esc = (e) => { if (e.key === 'Escape') setAt(null); };
    document.addEventListener('pointerdown', away, true);
    document.addEventListener('scroll', away, true);
    document.addEventListener('keydown', esc);
    box.current?.querySelector('button')?.focus({ preventScroll: true });
    return () => { document.removeEventListener('pointerdown', away, true); document.removeEventListener('scroll', away, true); document.removeEventListener('keydown', esc); };
  }, [at]);
  if (!items.length) return null;
  const open = (e) => {
    e.stopPropagation();
    const r = el.current.getBoundingClientRect(), tall = items.length * 46 + 16;
    const low = r.bottom + tall > innerHeight - 12;
    setAt({ right: Math.max(8, innerWidth - r.right), ...(low ? { bottom: Math.max(8, Math.min(innerHeight - r.top, innerHeight - tall - 8)) } : { top: r.bottom }) });
  };
  return html`<span class="mm" ref=${el}><${IconButton} g=${g} label="More" color=${color} size=${size} icon=${21} back=${back} onClick=${open}/>
    ${at && html`<div class="pop" role="menu" ref=${box} style=${Object.entries(at).map(([k, v]) => `${k}:${v}px`).join(';')}>${items.map(([name, act]) => html`<button type="button" role="menuitem" key=${name} class=${name[0] === '!' ? 'danger' : ''} onClick=${(e) => { e.stopPropagation(); setAt(null); act(); }}>${name.replace(/^!/, '')}</button>`)}</div>`}</span>`;
}

// Boxes to type in ------------------------------------------------------------

export function Input({ value, onInput, placeholder, max = 60, lead, lines = 1, type = 'text', onDone, trail, autofocus, capitals, name, autocomplete = 'off', mode, className, label: said, errorId }) {
  const el = useRef(null);
  const grow = () => { const e = el.current; if (lines > 1 && e) { e.style.height = 'auto'; e.style.height = `${Math.min(e.scrollHeight, 420)}px`; } };
  useLayoutEffect(grow, [value]);
  useEffect(() => { if (autofocus) el.current?.focus(); }, []);
  const props = {
    ref: el, value, placeholder, maxLength: max, name, 'aria-label': said || placeholder || undefined, 'aria-invalid': errorId ? 'true' : undefined, 'aria-describedby': errorId, autocomplete, onInput: (e) => onInput(e.target.value),
    // Some phones fill a box in without a word while somebody types, and only say so when it is left.
    onChange: (e) => { if (e.target.value !== value) onInput(e.target.value); },
    autocapitalize: capitals || lines > 1 ? 'sentences' : 'none', autocorrect: capitals || lines > 1 ? 'on' : 'off', spellcheck: lines > 1,
    onKeyDown: (e) => { if (e.key === 'Enter' && lines === 1 && onDone && !e.isComposing) { e.preventDefault(); onDone(); } }, enterkeyhint: lines === 1 && onDone ? 'go' : undefined, inputmode: mode,
  };
  return html`<label class=${cx('input', lines > 1 && 'tall', className)}>${lead && html`<${Icon} g=${lead} size=${18} color="var(--dim)"/>`}${lines > 1 ? html`<textarea rows=${lines} ...${props}/>` : html`<input type=${type} ...${props}/>`}${trail}</label>`;
}
export function Labeled({ label: name, hint, error, errorId, ...rest }) {
  return html`<div class="labeled"><span class="small strong">${name}</span><${Input} label=${name} errorId=${error ? errorId : undefined} ...${rest}/>${error ? html`<span class="wrong" role="alert" id=${errorId}>${error}</span>` : hint && html`<span class="tiny">${hint}</span>`}</div>`;
}
export function PasswordInput({ label: name, value, onInput, hint, onDone, fresh, placeholder = '' }) {
  const [shown, setShown] = useState(false);
  return html`<div class="labeled"><span class="small strong">${name}</span>
    <${Input} label=${name} type=${shown ? 'text' : 'password'} name="password" value=${value} onInput=${onInput} max=${128} placeholder=${placeholder} autocomplete=${fresh ? 'new-password' : 'current-password'} onDone=${onDone} trail=${html`<${TextAction} text=${shown ? 'Hide' : 'Show'} onClick=${(e) => { e.preventDefault(); setShown(!shown); }}/>`}/>
    ${hint && html`<span class="tiny">${hint}</span>`}</div>`;
}
/** The typing bar along the bottom of a chat or comments. */
export function InputBar({ value, onInput, placeholder, onSend, disabled, max = 2000, ready = !!value.trim(), lead }) {
  const el = useRef(null);
  useLayoutEffect(() => { const e = el.current; e.style.height = 'auto'; e.style.height = `${Math.min(e.scrollHeight, 118)}px`; }, [value]);
  const go = ready && !disabled;
  const wide = matchMedia('(hover:hover) and (pointer:fine)').matches;
  return html`<div class="inputbar">${lead}<label><textarea ref=${el} rows="1" value=${value} maxlength=${max} placeholder=${placeholder} aria-label=${placeholder} autocapitalize="sentences" onInput=${(e) => onInput(e.target.value)}
    onKeyDown=${(e) => { if (wide && e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); if (go) onSend(); } }}/></label>
    <button type="button" class="send" aria-label="Send" disabled=${!go} onPointerDown=${(e) => e.preventDefault()} onClick=${onSend}><${Icon} g="Send" size=${20}/></button></div>`;
}
/** A handle, with the people it could mean as it is typed. */
export function HandleInput({ value, onInput, placeholder = '@handle' }) {
  const start = value.trim().replace(/^@/, '').toLowerCase();
  const found = useLoad(start ? `suggest-${start}` : null, async () => (await api.get(`/v1/suggest?q=${q(start)}`)).users);
  return html`<div><${Input} value=${value} onInput=${onInput} placeholder=${placeholder} max=${21} lead="Person"/>
    ${(found.value || []).filter((p) => p.handle !== start).slice(0, 4).map((p) => html`<button type="button" class="row tightrow" key=${p.handle} onClick=${() => onInput('@' + p.handle)}><${Face} person=${p} size=${34}/><${Name} person=${p}/><span class="small cut">@${p.handle}</span></button>`)}</div>`;
}

/** One person, looked for while you type. [onYes] gets the handle. */
export const askWho = (title, onYes, { yes = 'OK', about } = {}) => session.show(({ close }) => {
  const [who, set] = useState(''), h = who.trim().replace(/^@/, '').toLowerCase();
  return html`<${SheetBody} title=${title} about=${about}><div class="pad col"><${HandleInput} value=${who} onInput=${set}/><${Push} text=${yes} disabled=${!h} onClick=${() => { close(); onYes(h); }}/></div><//>`;
});

// Sheets ----------------------------------------------------------------------

export function SheetBody({ title, about, children }) {
  return html`<div class="sheetbody">${title && html`<h2>${title}</h2>`}${about && html`<p class="about">${about}</p>`}${children}</div>`;
}
/** Asks before something that can't be taken back. */
export const ask = (title, about, yes, onYes, danger = true) => session.show(({ close }) => html`<${SheetBody} title=${title} about=${about}><div class="pad col"><${Push} text=${yes} look=${danger ? 'danger' : 'main'} onClick=${() => { close(); onYes(); }}/><${Push} text="Cancel" look="quiet" onClick=${close}/></div><//>`);
/** Asks for one line of text. */
export const askLine = (title, name, onYes, { start = '', yes = 'Save', max = 60, lines = 1, about } = {}) => session.show(({ close }) => {
  const [text, set] = useState(start);
  const go = () => { close(); onYes(text.trim()); };
  return html`<${SheetBody} title=${title} about=${about}><div class="pad col"><${Input} value=${text} onInput=${set} placeholder=${name} max=${max} lines=${lines} capitals autofocus onDone=${go}/><${Push} text=${yes} onClick=${go}/></div><//>`;
});
export const act = (block) => session.call(block);

// Pictures to send -------------------------------------------------------------

/** What a picture is cut to, in pixels. The same frames as the Android app's. */
export const FRAMES = { cover: [1080, 1080], face: [512, 512], banner: [1500, 560] };
const MOST = 690_000;

export async function readPicture(file) {
  try { return await createImageBitmap(file, { imageOrientation: 'from-image' }); } catch {
    // Older Safari reads some pictures only through an <img>.
    const url = URL.createObjectURL(file);
    try { const i = new Image(); i.src = url; await i.decode(); return i; } catch { throw new Error("That picture can't be read here"); } finally { setTimeout(() => URL.revokeObjectURL(url), 10_000); }
  }
}
export const sizeOf = (b) => [b.naturalWidth || b.width, b.naturalHeight || b.height];
/** Cuts [x], [y], [w], [h] out of [b] and makes it a JPEG small enough to send. */
export async function cutPicture(b, x, y, w, h, [W, H]) {
  const c = document.createElement('canvas');
  c.width = W; c.height = H;
  const g = c.getContext('2d');
  g.imageSmoothingQuality = 'high';
  g.fillStyle = '#0C101B'; g.fillRect(0, 0, W, H);
  g.drawImage(b, x, y, w, h, 0, 0, W, H);
  return shrink(c);
}
export async function shrink(c) {
  for (let quality = 0.88; ; quality -= 0.12) {
    const blob = await new Promise((ok) => c.toBlob(ok, 'image/jpeg', quality));
    if (!blob) throw new Error("That picture can't be read here");
    if (blob.size <= MOST || quality < 0.3) return blob;
  }
}
export function paintCrop(g, from, state, sourceSize, frameSize, outW, outH) {
  const view = cropView(state, sourceSize, frameSize), m = matrixFor(view, sourceSize, outW);
  g.save();
  g.fillStyle = '#0C101B'; g.fillRect(0, 0, outW, outH);
  g.imageSmoothingEnabled = true; g.imageSmoothingQuality = 'high';
  g.setTransform(m[0], m[1], m[2], m[3], m[4], m[5]);
  g.drawImage(from, 0, 0);
  g.restore();
}
export async function cropPicture(from, state, frame) {
  const [W, H] = FRAMES[frame], c = document.createElement('canvas');
  c.width = W; c.height = H;
  paintCrop(c.getContext('2d'), from, state, sizeOf(from), FRAMES[frame], W, H);
  return shrink(c);
}
/** The middle of a picture in the shape of [frame]. */
export function cutMiddle(b, frame) {
  return cropPicture(b, initialState(), frame);
}
async function readUrl(url) {
  let r;
  try { r = await fetch(url); } catch { throw new Error("That picture can't be read here"); }
  if (!r.ok) throw new Error("That picture can't be read here");
  return readPicture(await r.blob());
}
/** Opens the device's own picker for one file. */
export function pickFile(accept) {
  return new Promise((ok) => {
    const i = document.createElement('input');
    i.type = 'file'; i.accept = accept; i.style.display = 'none';
    i.addEventListener('change', () => { ok(i.files[0] || null); i.remove(); });
    i.addEventListener('cancel', () => { ok(null); i.remove(); });
    document.body.append(i);
    i.click();
  });
}
export const pickPicture = async () => { const f = await pickFile('image/*'); return f && readPicture(f); };
/** Picks a picture, cuts its middle and hands it over; for menus. */
export const changePicture = (frame, send) => act(async () => { const b = await pickPicture(); if (b) { await send(await cutMiddle(b, frame)); session.say('Changed'); } });

/** A picture's place in a form: what is there now, and a tap to pick and place another. */
export function PicturePick({ frame, picked, now, seed, label: name = 'Add a picture', onPick, save, className }) {
  const url = useUrl(picked);
  const open = () => act(async () => {
    let b, stored = false, existing = false;
    if (save && picked) { b = await readPicture(picked); stored = true; }
    else if (save && now) { b = await readUrl(now); stored = true; existing = true; }
    else b = await pickPicture();
    if (!b) return;
    const busy = { saving: false };
    session.show(({ close }) => html`<${Cutter} from=${b} frame=${frame} stored=${stored} existing=${existing} doneLabel=${save ? 'Save' : 'Use it'} onClose=${close} onDone=${save || ((x) => onPick?.(x))} onSaving=${(v) => { busy.saving = v; }}/>`, () => !busy.saving);
  });
  const over = url || now || (seed && frame === 'cover');
  return html`<button type="button" class=${cx('pick', frame, className)} onClick=${open}>${url || now ? html`<img src=${url || now} alt=""/>` : seed && frame === 'cover' ? html`<${Cover} seed=${seed}/>` : html`<span class="spot"><${Icon} g="Image" size=${22}/></span>`}<span class=${over ? 'over' : ''}>${url ? 'Change it' : name}</span></button>`;
}
export function useUrl(blob) {
  const [url, set] = useState(null);
  useEffect(() => { if (!blob) { set(null); return undefined; } const u = URL.createObjectURL(blob); set(u); return () => URL.revokeObjectURL(u); }, [blob]);
  return url;
}
/** Placing a picture in its frame: drag it, pinch or slide to zoom, turn it, use it. */
function Cutter({ from, frame, onDone, onClose, stored: wasStored = false, existing: wasExisting = false, doneLabel = 'Use it', onSaving }) {
  const [source, setSource] = useState(from);
  const [stored, setStored] = useState(wasStored);
  const [existing, setExisting] = useState(wasExisting);
  const [at, setAt] = useState(initialState), [saving, setSaving] = useState(false);
  const box = useRef(null), canvas = useRef(null), fingers = useRef(new Map());
  const frameSize = FRAMES[frame], [sw, sh] = sizeOf(source), changed = !unchanged(at, [sw, sh], frameSize);
  useEffect(() => () => { if (typeof source?.close === 'function') source.close(); }, [source]);
  useLayoutEffect(() => {
    const c = canvas.current, [W, H] = FRAMES[frame], w = Math.max(1, Math.round(W / 2)), h = Math.max(1, Math.round(H / 2));
    c.width = w; c.height = h;
    paintCrop(c.getContext('2d'), source, at, [sw, sh], FRAMES[frame], w, h);
  }, [at, source, frame, sw, sh]);
  useEffect(() => {
    const el = box.current;
    const wheel = (e) => {
      if (saving) return;
      e.preventDefault();
      const r = el.getBoundingClientRect(), x = (e.clientX - r.left) / Math.max(1, r.width), y = (e.clientY - r.top) / Math.max(1, r.height);
      const factor = Math.exp(-e.deltaY * 0.002);
      setAt((o) => zoomAt(o, o.zoom * factor, x, y, [sw, sh], FRAMES[frame]));
    };
    el.addEventListener('wheel', wheel, { passive: false });
    return () => el.removeEventListener('wheel', wheel);
  }, [source, frame, saving, sw, sh]);
  const move = (e) => {
    if (saving) return;
    const f = fingers.current;
    if (!f.has(e.pointerId)) return;
    const was = [...f.values()];
    f.set(e.pointerId, { x: e.clientX, y: e.clientY });
    const now = [...f.values()], r = box.current.getBoundingClientRect();
    const mid = (p) => ({ x: p.reduce((a, b) => a + b.x, 0) / p.length, y: p.reduce((a, b) => a + b.y, 0) / p.length });
    const far = (p) => (p.length > 1 ? Math.hypot(p[0].x - p[1].x, p[0].y - p[1].y) : 1);
    const norm = (p) => ({ x: (p.x - r.left) / Math.max(1, r.width), y: (p.y - r.top) / Math.max(1, r.height) });
    const a = norm(mid(was)), b = norm(mid(now)), oldFar = far(was), newFar = far(now);
    const factor = was.length > 1 && oldFar > 0 ? newFar / oldFar : 1;
    setAt((o) => gesture(o, { fromX: a.x, fromY: a.y, toX: b.x, toY: b.y, factor }, [sw, sh], FRAMES[frame]));
  };
  const up = (e) => { fingers.current.delete(e.pointerId); };
  const down = (e) => {
    if (saving || (e.pointerType === 'mouse' && e.button !== 0)) return;
    e.currentTarget.focus({ preventScroll: true });
    try { e.currentTarget.setPointerCapture?.(e.pointerId); } catch { /* a synthetic or finished pointer */ }
    fingers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
  };
  const turn = (direction) => setAt((o) => rotate(o, direction, [sw, sh], FRAMES[frame]));
  const key = (e) => {
    if (saving) return;
    const k = e.key, step = e.shiftKey ? 40 : 10, bw = box.current?.clientWidth || 1, bh = box.current?.clientHeight || 1;
    if (k === 'ArrowLeft') { e.preventDefault(); setAt((o) => moveBy(o, -step, 0, bw, bh, [sw, sh], FRAMES[frame])); }
    else if (k === 'ArrowRight') { e.preventDefault(); setAt((o) => moveBy(o, step, 0, bw, bh, [sw, sh], FRAMES[frame])); }
    else if (k === 'ArrowUp') { e.preventDefault(); setAt((o) => moveBy(o, 0, -step, bw, bh, [sw, sh], FRAMES[frame])); }
    else if (k === 'ArrowDown') { e.preventDefault(); setAt((o) => moveBy(o, 0, step, bw, bh, [sw, sh], FRAMES[frame])); }
    else if (k === '+' || k === '=') { e.preventDefault(); setAt((o) => zoomAt(o, o.zoom * 1.1, 0.5, 0.5, [sw, sh], FRAMES[frame])); }
    else if (k === '-' || k === '_') { e.preventDefault(); setAt((o) => zoomAt(o, o.zoom / 1.1, 0.5, 0.5, [sw, sh], FRAMES[frame])); }
    else if (k === '[') { e.preventDefault(); turn(-1); }
    else if (k === ']') { e.preventDefault(); turn(1); }
  };
  const change = () => act(async () => {
    const b = await pickPicture();
    if (!b) return;
    setSource(b); setAt(initialState()); setStored(false); setExisting(false);
  });
  const finish = async () => {
    if (saving) return;
    if (stored && !changed) { onClose(); return; }
    onSaving?.(true); setSaving(true);
    const ok = await act(async () => { await onDone(await cropPicture(source, at, frame)); return true; });
    onSaving?.(false); setSaving(false);
    if (ok) onClose();
  };
  const title = existing ? (frame === 'face' ? 'Edit picture' : frame === 'banner' ? 'Edit banner' : 'Edit cover') : 'Place it';
  return html`<${SheetBody} title=${title} about=${existing ? "This is the saved picture. Parts trimmed before can't be brought back." : undefined}><div class="pad col">
    <div class=${cx('cutter', frame)} ref=${box} tabindex="0" role="group" aria-label="Picture framing" style=${`aspect-ratio:${frameSize[0]}/${frameSize[1]}`}
      onPointerDown=${down} onPointerMove=${move} onPointerUp=${up} onPointerCancel=${up} onKeyDown=${key}><canvas ref=${canvas} aria-hidden="true"/></div>
    <div class="cuttertools">
      <${IconButton} g="RotateLeft" label="Rotate left" size=${46} disabled=${saving} onClick=${() => { if (!saving) turn(-1); }}/>
      <${IconButton} g="RotateRight" label="Rotate right" size=${46} disabled=${saving} onClick=${() => { if (!saving) turn(1); }}/>
      <${IconButton} g="Refresh" label="Reset" size=${46} disabled=${saving || !changed} onClick=${() => { if (!saving) setAt(initialState()); }}/>
    </div>
    <div class="cutterzoom"><span class="small">Zoom</span><input type="range" min="1" max=${MAX_ZOOM} step="0.01" value=${at.zoom} aria-label="Zoom" aria-valuetext=${`${Math.round(at.zoom * 100)}%`} disabled=${saving}
      onInput=${(e) => { const z = +e.target.value; if (!saving) setAt((o) => zoomAt(o, z, 0.5, 0.5, [sw, sh], FRAMES[frame])); }}/><span class="small num">${Math.round(at.zoom * 100)}%</span></div>
    <p class="small mid">Drag to move, pinch or scroll to zoom</p>
    <div class="cutteractions"><${Push} text="Cancel" look="quiet" disabled=${saving} onClick=${onClose}/><${Push} text=${saving ? 'Saving' : doneLabel} disabled=${saving} onClick=${finish}/></div>
    <div class="mid"><${TextAction} text="Choose another" onClick=${() => { if (!saving) change(); }}/></div>
  </div><//>`;
}
export { useSession, useFront };
