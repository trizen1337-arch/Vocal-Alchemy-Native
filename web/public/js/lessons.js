// The picture lessons: one step at a time, with a circle around what to tap. They are the app's own
// (app/src/main/assets/lessons) and lie with the studio's sounds, so the studio's list knows where.
// On Android: social/LessonScreens.kt.
import { html, useEffect, useRef, useState } from './vendor/preact.js';
import { session, keep, useLoad } from './core.js';
import { Page, Scroll, Push, Section, Bar, Empty, Ready, Icon, cx } from './look.js';

/** Lessons for under 18 (young.json) say what is different, and point at the others with "same": those are shown as they are, apart from the words given here. */
export const withSame = (groups, all) => groups.map((g) => ({ ...g, lessons: g.lessons.map((l) => { const as = l.same && all.flatMap((x) => x.lessons).find((x) => x.id === l.same); return as ? { ...as, about: l.about ?? as.about, steps: as.steps.map((s) => ({ ...s, ...(l.more && s.picture in l.more ? { more: l.more[s.picture] } : {}) })) } : l; }) }));
let known = null, asking = null;
/** The lessons, each picture with its address. Asked for once. */
export function knowLessons() {
  return (asking ||= (async () => {
    const list = await (await fetch('/studio/assets.json')).json(), at = new Map(list.filter(([p]) => p.startsWith('lessons/')).map(([p, , , print]) => [p, `/studio/a/${print}/${p}`]));
    const from = at.get('lessons/lessons.json');
    if (!from) return (known = { on: false, groups: [] });
    const all = await (await fetch(from)).json();
    const own = at.get('lessons/young.json'), young = own ? await (await fetch(own)).json() : { on: false, groups: [] };
    all.young = { on: young.on, groups: withSame(young.groups, all.groups) };
    for (const g of [...all.groups, ...all.young.groups]) for (const l of g.lessons) for (const s of l.steps) if (s.picture) s.src = at.get(`lessons/${s.picture}`);
    return (known = all);
  })().catch((e) => { asking = null; throw e; }));
}
/** One switch for all of it, in lessons.json. `dvx.lessons` shows them before that, on one device, for trying them out. */
const mine = (all) => (session.me?.young ? all.young : all);
const shown = (all) => mine(all).on || keep.get('lessons') === true;
export const lessonsOn = () => !!known && shown(known);
/** The same for a page: false until it is known. */
export function useLessonsOn() { const l = useLoad('lessons', knowLessons); return !!l.value && shown(l.value); }

const no = (all, l) => mine(all).groups.flatMap((g) => g.lessons).findIndex((x) => x.id === l.id) + 1;
const done = (id) => keep.get('lesson.' + id) === true;
const Off = () => html`<${Scroll}><${Empty} g="Search" title="Nothing here" body="That link doesn't lead anywhere any more." action="Go to the feed" onAction=${() => session.select('feed')}/><//>`;

export function LessonsPage() {
  const load = useLoad('lessons', knowLessons);
  return html`<${Page} title="Lessons" close><${Ready} load=${load}>${(all) => (!shown(all) ? html`<${Off}/>` : html`<${Scroll}>
    <p class="lessonsabout dim">Each one is a few taps. Look for the circle.</p>
    ${mine(all).groups.map((g) => html`<${Section} key=${g.title} text=${g.title}/>${g.lessons.map((l) => html`<button type="button" key=${l.id} class="row menu lessonrow" onClick=${() => session.open(`/lessons/${l.id}`)}>
      <span class=${cx('lessonno', done(l.id) && 'done')}>${done(l.id) ? html`<${Icon} g="Check" size=${18} color="var(--ink)"/>` : no(all, l)}</span>
      <span class="grow"><span class="title">${l.title}</span><span class="small">${l.about}</span></span><span class="small">${done(l.id) ? 'Done' : `${l.steps.length} steps`}</span></button>`)}`)}<//>`)}<//><//>`;
}

/** One lesson. A finger moves the steps sideways, and so do the buttons and the arrow keys. */
export function LessonPage({ id }) {
  const load = useLoad('lessons', knowLessons), [now, setNow] = useState(id);
  const all = load.value && shown(load.value) ? mine(load.value).groups.flatMap((g) => g.lessons) : [], i = all.findIndex((l) => l.id === now);
  if (load.value && i < 0) return html`<${Page} title="Lessons"><${Off}/><//>`;
  return i < 0 ? html`<${Page} title="Lessons"><${Ready} load=${load}>${() => null}<//><//>` : html`<${Steps} key=${now} lesson=${all[i]} next=${all[i + 1]} go=${setNow}/>`;
}
function Steps({ lesson: l, next, go }) {
  const row = useRef(null), [at, setAt] = useState(0), last = at === l.steps.length - 1;
  const to = (n) => { const r = row.current; r.scrollTo({ left: Math.max(0, Math.min(l.steps.length - 1, n)) * r.clientWidth, behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' }); };
  useEffect(() => { if (last) { keep.set('lesson.' + l.id, true); session.emit(); } }, [last]);
  return html`<${Page} title=${l.title} subtitle=${`Step ${at + 1} of ${l.steps.length}`}><div class="lessonbar"><${Bar} value=${(at + 1) / l.steps.length}/></div>
    <div class="lessonsteps" ref=${row} tabindex="0" aria-label="Steps" onScroll=${(e) => { const n = Math.round(e.currentTarget.scrollLeft / e.currentTarget.clientWidth); if (n !== at) setAt(n); }}
      onKeyDown=${(e) => { const by = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (by) { e.preventDefault(); to(at + by); } }}>
      ${l.steps.map((s, n) => html`<section key=${s.picture ?? s.say} aria-hidden=${n !== at}><h2 class="h1">${s.say}</h2>${s.more && html`<p class="dim">${s.more}</p>`}<div>${s.picture ? html`<img src=${s.src} alt="" decoding="async"/>` : html`<span class="lessonicon"><${Icon} g=${s.icon} size=${88}/></span>`}</div></section>`)}</div>
    <div class="pair lessonnext">${at > 0 && html`<${Push} text="Back" look="quiet" onClick=${() => to(at - 1)}/>`}${!last ? html`<${Push} text="Next" onClick=${() => to(at + 1)}/>`
      : next ? html`<${Push} text="Next lesson" onClick=${() => go(next.id)}/>` : html`<${Push} text="Done" onClick=${session.back}/>`}</div><//>`;
}
