// Who helps run Deivox, and who does what in it. A place in the team (mod,
// admin) is one thing, a role in the music another, and a title a third: any
// of them go together, and none brings another. Roles and titles are the
// owner's to give; the server checks that again.
import { html, useState } from './vendor/preact.js';
import { session, useSession, useLoad, api, q, count, keep, label } from './core.js';
import { Icon, IconButton, Page, Scroll, Ready, Section, Panel, SheetBody, SwitchRow, TextAction, Push, HandleInput, Empty, ask, askWho } from './look.js';
import { PersonRow } from './cards.js';

const PLACES = [
  ['user', 'No place in the team', 'Like everyone else here'],
  ['mod', 'Mod', "Picks for the radio and Deivox's playlists. Hides things, warns and mutes. All of it can be undone"],
  ['admin', 'Admin', 'Also takes things down for good, bans, verifies and runs contests'],
];
const ROLES = [
  ['reviewer', 'Reviewer', 'Edit', 'Hears the songs people paid to have reviewed, and writes to the artist'],
  ['judge', 'Official Judge', 'Gem', 'Says who judges for Deivox. It changes nothing else until you switch judge rewards on'],
  ['curator', 'Music Curator', 'Award', 'Picks Featured songs and 7-day spotlights, on the page of any song. In the Android app only mods and admins can do it so far'],
];
const TITLES = [['founding_reviewer', 'Founding Reviewer'], ['founding_judge', 'Founding Judge'], ['founding_curator', 'Founding Curator']];
const PLACE = { owner: 'Owner', admin: 'Admin', mod: 'Mod' };
/** What a role or a title is called, for the team's record as well. */
export const roleName = (key) => [...ROLES, ...TITLES].find((r) => r[0] === key)?.[1] || key;
const inTeam = (p) => p.role === 'mod' || p.role === 'admin';
/** What someone is, in a line. Reviewing comes with a place in the team, so there it goes without saying. */
export const whatTheyAre = (p) => [PLACE[p.role], ...(p.can || []).filter((k) => k !== 'reviewer' || !(PLACE[p.role])).map(roleName)].filter(Boolean).join(', ')
  || (p.titles?.length ? `${p.titles.map(roleName).join(', ')}, a title only` : 'Nothing special');

/** Everyone who helps, and what they are. */
export function HelpersPage() {
  useSession();
  const owner = !!session.me?.owner;
  const load = useLoad('helpers', async () => (await api.get('/v1/admin/team?roles=1')).people);
  const add = () => (owner ? askWho('Who helps?', (h) => session.open(`/helper/${q(h)}`), { yes: 'Go on', about: 'Next you pick what they can do.' }) : placeSheet('', 'user', load.again));
  const change = (h) => (owner ? session.open(`/helper/${h.handle}`) : placeSheet(`@${h.handle}`, h.role, load.again));
  const mayChange = (h) => h.role !== 'owner' && !session.isMe(h) && (h.role !== 'admin' || owner);
  return html`<${Page} title="Who helps" actions=${html`<${IconButton} g="Plus" label="Add someone" onClick=${add}/>`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${(l) => html`
    ${owner && html`<${WhoPicks} list=${l} again=${load.again}/>`}
    ${l.map((h) => html`<${PersonRow} key=${h.handle} person=${h} follow=${false} wrap about=${[h.held && 'On hold', whatTheyAre(h), h.did > 0 && `${count(h.did, 'thing')} done in 30 days`].filter(Boolean).join('. ')} trail=${mayChange(h) && html`<${TextAction} text="Change" onClick=${() => change(h)}/>`}/>`)}
    ${l.length < 2 && html`<${Empty} g="Shield" title="Just you so far" body="A mod can pick songs and keep things clean, and everything a mod does can be undone." action="Add someone" onAction=${add}/>`}`}<//><//><//>`;
}

/** Mods and admins used to feature songs. Now that takes a role, so the owner is asked once about each who hasn't got it. */
function WhoPicks({ list, again }) {
  const [, turn] = useState(0), asked = keep.get('curators-asked', []);
  const without = list.filter((p) => inTeam(p) && !p.held && !p.can.includes('curator') && !p.refused.includes('curator') && !asked.includes(p.handle));
  if (!without.length) return null;
  const give = (p) => session.guarded(async () => { await api.put(`/v1/admin/editorial/${q(p.handle)}`, { kind: 'permission', key: 'curator', enabled: true }); again(); session.say(`${label(p)} is a Music Curator`); });
  return html`<div class="gapy"><${Panel}><p class="title">Who picks Featured songs?</p><p class="small">That's a role of its own now. Without it, ${without.length === 1 ? 'this person' : 'these people'} can't feature songs or artists any more. You always can, except for songs you have a part in.</p>
    ${without.map((p) => html`<div class="line" key=${p.handle}><span class="grow"><span class="title med">${label(p)}</span><span class="small">${PLACE[p.role]}</span></span><${Push} small text="Make curator" onClick=${() => give(p)}/></div>`)}
    <${TextAction} text="Leave it at that" color="var(--dim)" onClick=${() => { keep.set('curators-asked', [...asked, ...without.map((p) => p.handle)]); turn((n) => n + 1); }}/><//></div>`;
}

/** One person: their place in the team, their roles in the music, their titles. Each switch counts at once. */
export function HelperPage({ id }) {
  useSession();
  const load = useLoad(`helper-${id.toLowerCase()}`, async () => (await api.get(`/v1/admin/editorial/${q(id)}`)).person), p = load.value;
  const done = (person, said) => { if (person) load.set(person); else load.again(); session.say(said); };
  const set = (kind, key, on) => session.guarded(async () => done((await api.put(`/v1/admin/editorial/${q(id)}`, { kind, key, enabled: on })).person, on ? `${label(p)}: ${roleName(key)}` : `${roleName(key)} is off`));
  const place = (role) => {
    const go = () => session.guarded(async () => { await api.post('/v1/admin/roles', { handle: p.handle, role }); done(null, role === 'user' ? 'No place in the team any more' : `${label(p)} is ${role === 'admin' ? 'an admin' : 'a mod'}`); });
    if (role === 'admin') ask(`Make ${label(p)} an admin?`, 'Admins ban people, take things down for good and read what people report about the app. Only you can take it back.', 'Make them an admin', go, false); else go();
  };
  const nothing = () => ask(`Take everything off ${label(p)}?`, 'Their place in the team and their roles end now. Their titles stay, and so does their account.', 'Take it all off', () => session.guarded(async () => {
    if (inTeam(p)) await api.post('/v1/admin/roles', { handle: p.handle, role: 'user' });
    for (const key of p.can) if (p.given.includes(key) || p.role === 'reviewer') await api.put(`/v1/admin/editorial/${q(id)}`, { kind: 'permission', key, enabled: false });
    done(null, 'All of it is off');
  }));
  return html`<${Page} title=${`What @${id.toLowerCase()} can do`}><${Scroll} again=${load.again} busy=${load.busy}><${Ready} load=${load}>${() => html`
    <${PersonRow} person=${p} follow=${false} wrap about=${whatTheyAre(p)}/>
    ${p.role === 'owner' ? html`<p class="pad">This is the owner. There is nothing to give.</p>` : html`
    ${p.held && html`<${Panel} className="flagged"><p class="title">None of this works for them right now</p><p class="small">Their age is being looked at, or it's under 18. What you set here waits until that is settled.</p><//>`}
    <${Section} text="Their place in the team"/><div class="pad choices" role="radiogroup" aria-label="Their place in the team">${PLACES.map(([k, name, about]) => { const on = (inTeam(p) ? p.role : 'user') === k; return html`<button type="button" role="radio" aria-checked=${on} key=${k} onClick=${() => !on && place(k)}><span class="grow"><span>${name}</span><span class="small">${about}</span></span>${on && html`<${Icon} g="Check" size=${20} color="var(--accent)"/>`}</button>`; })}</div>
    <${Section} text="Their roles in the music"/>
    ${ROLES.map(([k, name, g, about]) => html`<${SwitchRow} key=${k} text=${name} g=${g} on=${p.can.includes(k)} about=${k === 'reviewer' && inTeam(p) && !p.given.includes(k) ? (p.can.includes(k) ? `Comes with being ${p.role === 'admin' ? 'an admin' : 'a mod'}. ${about}` : `You took this off. ${about}`) : about} onChange=${(on) => set('permission', k, on)}/>`)}
    <p class="small pad">They can have any of these together. They get a note when you give one, and everything here is written down in what the team did.</p>
    <${Section} text="Titles"/>
    ${TITLES.map(([k, name]) => html`<${SwitchRow} key=${k} text=${name} g="Medal" on=${p.titles.includes(k)} onChange=${(on) => set('title', k, on)}/>`)}
    <p class="small pad">A title is an honor. It never lets anyone do anything, and it doesn't show on their page yet.</p>
    ${(inTeam(p) || p.can.length > 0) && html`<div class="pad"><${Push} text="Take everything off" look="danger" onClick=${nothing}/></div>`}`}<div class="tail"/>`}<//><//><//>`;
}

/** What an admin decides: who is a mod. The rest is the owner's. */
const placeSheet = (start = '', now = 'user', then) => session.show(({ close }) => {
  const [who, setWho] = useState(start), [role, setRole] = useState(start && now === 'mod' ? 'mod' : start ? 'user' : 'mod');
  return html`<${SheetBody} title=${start ? `What ${start} can do` : 'Who helps?'} about="Roles in the music, titles and admins are the owner's to give."><div class="pad col">${!start && html`<${HandleInput} value=${who} onInput=${setWho}/>`}<div class="choices" role="radiogroup">${PLACES.filter(([k]) => k !== 'admin').map(([k, name, about]) => html`<button type="button" role="radio" aria-checked=${role === k} key=${k} onClick=${() => setRole(k)}><span class="grow"><span>${name}</span><span class="small">${about}</span></span>${role === k && html`<${Icon} g="Check" size=${20} color="var(--accent)"/>`}</button>`)}</div>
    <${Push} text="Save" disabled=${who.trim().length <= 2} onClick=${() => { close(); session.guarded(async () => { await api.post('/v1/admin/roles', { handle: who.trim().replace(/^@/, '').toLowerCase(), role }); session.say('Done'); then?.(); }); }}/></div><//>`;
});
/** From the team's sheet about a person. */
export const whatTheyCanDo = (handle, role, then) => (session.me?.owner ? session.open(`/helper/${handle}`) : placeSheet(`@${handle}`, role, then));
