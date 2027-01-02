// Titles: the page with yours, where you pick what you wear, what is left and how far you are; the
// congratulations; and what an admin gives by hand. Who has earned what is the server's to say (titling.js).
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useLoad, api } from './core.js';
import { cx, Icon, Push, Page, Scroll, Section, SheetBody, MenuRow, Input, Face, Ready, Bar } from './look.js';
import { TitleBadge, TitleTags, rimOf, spoken } from './title.js';

const MOST = 3;
const FAMILIES = [['music', 'Music'], ['together', 'Battles and making it together'], ['helping', 'Ears'], ['showing', 'Being here']];
const Tile = ({ t, place, onClick }) => html`<button type="button" class=${cx('titletile', place && 'on')} aria-pressed=${!!place} onClick=${onClick} style=${`--t:${rimOf(t)}`}>
  <span class="tbadge"><${TitleBadge} t=${t} size=${44} gap=${false}/>${place > 0 && html`<i>${place}</i>`}</span><b class="title">${spoken(t)}${t.times > 1 ? ` ×${t.times}` : ''}</b><span class="tiny">${t.what}</span></button>`;

export function TitlesPage() {
  useSession();
  const load = useLoad('titles', () => api.get('/v1/me/titles')), d = load.value, [worn, setWorn] = useState(null), now = worn ?? d?.worn ?? [];
  const wear = (next) => {
    const was = now; setWorn(next);
    session.call(async () => { try { await api.put('/v1/me/titles', { worn: next }); load.again(); await session.refreshMe(); } catch (e) { setWorn(was); throw e; } });
  };
  const tap = (key) => { if (now.includes(key)) wear(now.filter((k) => k !== key)); else if (now.length >= MOST) session.say(`Up to ${MOST} at a time. Take one off first`); else wear([...now, key]); };
  return html`<${Page} title="Titles"><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${() => {
    const list = now.map((k) => d.have.find((t) => t.key === k)).filter(Boolean);
    return html`<div class="wearing"><${Face} person=${{ ...session.me, title: list[0], online: false }} size=${120}/><div class="wornlist">${list.length ? html`<${TitleTags} list=${list}/>` : html`<p class="small">You wear none right now.</p>`}</div></div>
      <${Section} text="Yours"/>${d.have.length ? html`<p class="small pad">Tap up to three to wear them. The first one goes on your picture.</p><div class="titlegrid">${d.have.map((t) => html`<${Tile} key=${t.key} t=${t} place=${now.indexOf(t.key) + 1} onClick=${() => tap(t.key)}/>`)}</div>
        ${now.length > 0 && html`<div class="pad"><${Push} text="Wear none" look="quiet" small onClick=${() => wear([])}/></div>`}` : html`<p class="small pad">Your first one is on its way.</p>`}
      ${FAMILIES.map(([key, name]) => { const left = d.left.filter((t) => t.family === key); return left.length > 0 && html`<${Section} key=${key} text=${name}/>${left.map((t) => html`<${Left} key=${t.key} t=${t}/>`)}`; })}
      <${Section} text="Hidden"/><p class="small pad">${d.hidden.found} of ${d.hidden.all} found. Nobody says how.</p>
      <${Section} text="Given by the team"/>${d.left.filter((t) => !t.family).map((t) => html`<${Left} key=${t.key} t=${t}/>`)}<div class="tail"/>`;
  }}<//><//><//>`;
}
const Left = ({ t }) => html`<div class="row titleleft"><span class="dimmed"><${TitleBadge} t=${t} size=${34} gap=${false}/></span><span class="grow"><span class="title">${t.name}</span><span class="small">${t.what}</span>${t.needs > 1 && html`<${Bar} value=${t.has / t.needs} color=${t.color} height=${4}/>`}</span>${t.needs > 1 && html`<span class="small num">${t.has} / ${t.needs}</span>`}</div>`;

let asked = false;
/** Shown once, all of them together, and never over the studio or over something that is open. */
export async function congratulate() {
  if (asked || session.sheet || document.hidden || session.path.startsWith('/studio') || session.tab === 'studio') return;
  asked = true;
  try {
    const { titles } = await api.get('/v1/me/titles/new');
    if (!titles.length || session.sheet) return;
    session.show(({ close }) => html`<${Congrats} titles=${titles} close=${close}/>`);
    await api.post('/v1/me/titles/seen');
  } catch { /* they wait for the next time */ } finally { asked = false; }
}
function Congrats({ titles, close }) {
  const [first] = titles, one = titles.length === 1;
  useEffect(() => { if (!matchMedia('(prefers-reduced-motion: reduce)').matches) navigator.vibrate?.([14, 70, 24]); }, []);
  return html`<div class="congrats" style=${`--t:${rimOf(first)}`}><span class="titlerays" aria-hidden="true"/><${Face} person=${{ ...session.me, title: first, online: false }} size=${132}/>
    <h2>${one ? `You're ${/^[AEIOU]/.test(first.name) ? 'an' : 'a'} ${spoken(first)}` : `${titles.length} titles are yours`}</h2>${one ? html`<p>${first.what}</p>` : html`<div class="congratslist">${titles.slice(0, 12).map((t) => html`<span class="titletag" key=${t.id + (t.year || '')} style=${`--t:${rimOf(t)}`}><${TitleBadge} t=${t} size=${19} gap=${false}/>${spoken(t)}</span>`)}</div>`}
    <div class="col"><${Push} text=${one ? 'Wear it' : 'Pick what you wear'} look="fame" onClick=${() => { close(); session.open('/titles'); }}/><${Push} text="Later" look="quiet" onClick=${close}/></div></div>`;
}

/** For admins: an award of a week or a year, or Ambassador. */
export const giveTitle = (name, handle, then) => session.show(({ close }) => {
  const load = useLoad('titles-give', () => api.get('/v1/admin/titles')), [pick, setPick] = useState(null), [when, setWhen] = useState('');
  const send = (method) => { close(); session.call(async () => {
    const body = { handle, title: pick.id, ...(pick.needs && { [pick.needs]: pick.needs === 'year' ? Number(when) : when }) }, r = await api[method]('/v1/admin/titles', body);
    session.say(method === 'post' ? (r.given ? `${name} has it now` : 'They have that one already') : r.taken ? "It's taken back" : "They don't have that one"); then?.();
  }); };
  return html`<${SheetBody} title=${pick ? `${pick.name} for ${name}` : `A title for ${name}`} about=${pick ? (pick.id === 'vocal_week' ? "A voice made by AI can't win this one." : pick.what) : 'They hear of it, and can wear it.'}><${Ready} load=${load}>${(d) => (!pick
    ? html`<div class="sheetlist">${d.titles.map((t) => html`<${MenuRow} key=${t.id} text=${t.name} about=${t.what} arrow onClick=${() => { setPick(t); setWhen(t.needs === 'year' ? String(d.year) : t.needs === 'week' ? d.week : ''); }}/>`)}</div>`
    : html`<div class="pad col">${pick.needs && html`<${Input} value=${when} onInput=${setWhen} label=${pick.needs === 'year' ? 'Which year' : 'Which week'} placeholder=${pick.needs === 'year' ? '2026' : '2026-W52'} max=${8}/>`}
      <${Push} text="Give it" look="fame" disabled=${pick.needs && !when.trim()} onClick=${() => send('post')}/><${Push} text="Take it back" look="danger" disabled=${pick.needs && !when.trim()} onClick=${() => send('delete')}/></div>`)}<//><//>`;
});
