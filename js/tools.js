// One sheet for the team, the same wherever it is opened: picking what's good
// on top, keeping the place clean below, and what was done before at the end.
// It shows only what this member of the team may do; the server decides that,
// and checks it again when it's done.
import { html, useState } from './vendor/preact.js';
import { session, useLoad, api, q, count, ago, left, longDay, day, copy } from './core.js';
import { cx, Icon, IconButton, SheetBody, Section, Panel, MenuRow, SwitchRow, TextAction, Push, Input, Labeled, Ready, ask, askLine, act } from './look.js';
import { REASONS, addToPlaylist } from './actions.js';
import { giveTitle } from './titles.js';
import { ShelfRow } from './young.js';
import { roleName, whatTheyCanDo } from './roles.js';

const DANGER = '#FF8A8F';
/** What a thing is called in the team's sheet and in what people are told. */
export const thing = (type) => ({ track: 'song', room_message: 'message', message: 'message', room: 'chat', user: 'account', quiet_page: 'quiet page' }[type] || type);
/** What a picture is called, by where it stands. */
export const pictureWords = (which, type) => ({ avatar: 'profile picture', banner: type === 'crew' ? 'crew banner' : 'banner', cover: 'cover' }[which] || (type === 'crew' ? 'crew picture' : 'picture'));
export const reasonWords = (key) => REASONS.find((r) => r[0] === key)?.[1] || key;
const longFor = (h) => (h === 1 ? 'an hour' : h < 48 ? `${h} hours` : `${Math.floor(h / 24)} days`);
const big = (t) => t[0].toUpperCase() + t.slice(1);

/** What the team did, in words. The note says how long or why. */
export function deedWords(d) {
  const it = d.name?.trim() ? d.name : `a ${thing(d.type)}`, person = d.type === 'user', [key, how] = (d.note || '').split(' '), given = how === 'granted';
  return {
    hide: `hid ${it}`, restore: `put ${it} back`, remove: `took ${it} down`, picture_off: `took a picture off ${it}`, picture_on: `put a picture back on ${it}`, dismiss: `found nothing wrong with ${it}`, warn: person ? `warned ${it}` : `gave a warning about ${it}`, mute: person ? `muted ${it}` : `muted someone over ${it}`,
    unmute: person ? `unmuted ${it}` : `unmuted someone over ${it}`, ban: person ? `banned ${it}` : `banned someone over ${it}`, unban: person ? `let ${it} back in` : `let someone back in`,
    kidshelf: `put ${it} on the shelf for children`, unkidshelf: `took ${it} off the shelf for children`, young_ok: `opened ${it}, a young person's`, young_no: `sent ${it} back to ask a parent again`,
    radio: `put ${it} on the radio`, unradio: `took ${it} off the radio`, spotlight: `featured the artist behind ${it}`, unspotlight: `ended the artist feature for ${it}`, feature: `featured ${it}`, unfeature: `took ${it} off Featured`, shelf: `put ${it} on a Deivox playlist`, official: `made ${it} a Deivox playlist`, unofficial: `gave ${it} back as a normal playlist`,
    beatday: `made ${it} the beat of the day`, verify: `verified ${it}`, unverify: `took the tick off ${it}`, member: `changed the membership of ${it}`, role: `changed what ${it} can do`, credits: `gave credits to ${it}`, reset_password: `made a reset code for ${it}`,
    contest: `opened the contest ${it}`, uncontest: `deleted the contest ${it}`, news: `wrote the news ${it}`, unnews: `deleted the news ${it}`, style: 'changed how Barvis hears a style', music: `said what ${it} sounds like`,
    editorial_permission: given ? `made ${it} ${/^[aeiou]/i.test(roleName(key)) ? 'an' : 'a'} ${roleName(key)}` : `took ${roleName(key)} off ${it}`, editorial_title: given ? `gave ${it} the title ${roleName(key)}` : `took the title ${roleName(key)} off ${it}`,
    age_hold: `put ${it} on hold to look at their age`, age_reviewed: `settled the age of ${it}`, review: `reviewed ${it}`, unshortlist: `took ${it} off the shortlist`, unshelf: `took ${it} off a Deivox playlist`, unpitch: `cleared ${it} from what people sent in`,
    battle_week: `picked ${it} as the battle of the week`, edit_contest: `changed the contest ${it}`, edit_news: `changed the news ${it}`, problem_done: 'closed a problem', problem_open: 'opened a problem again', release: 'told people of a new version', unrelease: 'took back word of a version',
    test_song: `set ${it} aside to check judges with`, untest_song: `put ${it} back where people hear it`, enrollment_policy: 'changed how people join', editorial_reward_policy: 'changed what reviews and judging earn',
  }[d.action] || `${d.action}, ${it}`;
}
const ROLES = { mod: 'Now a mod', admin: 'Now an admin', reviewer: 'Now a reviewer', user: 'Nothing special any more' };
/** Said already, in the line above it. */
const SAID = ['editorial_permission', 'editorial_title', 'enrollment_policy', 'editorial_reward_policy'];
const deedWhy = (d) => (d.action === 'role' && ROLES[d.note]) || d.note.split(': ').map((p) => (REASONS.some((r) => r[0] === p) ? reasonWords(p) : /^\d+ h$/.test(p) ? longFor(parseInt(p, 10)) : d.action.startsWith('picture_') && ['avatar', 'banner', 'cover', 'picture'].includes(p) ? big(pictureWords(p, d.type)) : p)).join(': ');
export const DeedLine = ({ d, onClick }) => html`<div class=${cx('deed', onClick && 'press')} role=${onClick && 'button'} tabindex=${onClick && '0'} onClick=${onClick} onKeyDown=${(e) => onClick && e.key === 'Enter' && onClick()}><p class="line"><span class="grow">${d.by} ${deedWords(d)}</span><span class="tiny">${ago(d.at)}</span></p>${d.note?.trim() && !SAID.includes(d.action) && html`<p class="small">${deedWhy(d)}</p>`}</div>`;

/** What the team tells someone: action|type|reason|hours, or which picture|name|note. */
export function teamWords(body) {
  const [action, type = '', reason = '', hours = '', name = '', note = ''] = body.split('|'), what = `your ${thing(type)}${name.trim() && type !== 'user' ? ` *${name.replace(/\*/g, '')}*` : ''}`;
  const why = [reason && reasonWords(reason), note.replace(/\*/g, '')].filter((x) => x?.trim()).join('. ');
  const pic = pictureWords(hours, type), mine = type === 'user';
  const told = {
    picture_off: `The team took down ${mine ? `your ${pic}` : `the ${pic} of ${what}`}`, picture_on: `${mine ? `Your ${pic}` : `The ${pic} of ${what}`} is back up`,
    hide: `The team hid ${what}`, remove: `The team took down ${what}`, restore: `${big(what)} is back up`, warn: `*A warning from the team*${type !== 'user' ? ` about ${what}` : ''}`,
    mute: `You're *muted for ${longFor(+hours || 24)}*. You can listen, but not post or write`, unmute: 'You can post and write again',
    test_song: `The team set ${what} aside to check judges with. Only you and the team see it until it's back`, untest_song: `${big(what)} is back where people hear it`,
  }[action] || `The team looked at ${what}`;
  return why ? `${told}: ${why}` : told;
}

/** The shield in the bar of a page, for whoever is in the team. */
export const Shield = ({ type, id, then, back }) => (session.me?.team > 0 && id ? html`<${IconButton} g="Shield" label="Team tools" color="var(--warn)" back=${back} onClick=${() => teamTools(type, id, then)}/>` : null);

/** What the team can do about something. [then] runs when it was changed, so the page behind looks again. */
export const teamTools = (type, id, then) => session.show(({ close }) => {
  const load = useLoad(`team-${type}-${id}`, () => api.get(`/v1/team/${type}/${encodeURIComponent(id)}`)), c = load.value;
  const again = () => { then?.(); session.blockTurn++; session.refreshMe(); session.emit(); };
  const go = (action, done, more) => session.guarded(async () => { await api.post('/v1/admin/actions', { action, targetType: type, targetId: id, ...more }); session.say(done); again(); });
  const can = (a) => c.can.includes(a), i = c?.item, who = c?.person, hidden = i?.status === 'hidden';
  const title = !c ? 'Team tools' : type === 'user' ? who.name : i.name?.trim() ? i.name : `This ${thing(type)}`;
  const about = c && (type === 'user' ? standing(who) : [`by ${who.name}`, { hidden: 'hidden now', removed: 'down now' }[i.status]].filter(Boolean).join(', '));
  return html`<${SheetBody} title=${title} about=${about}><div class="sheetlist tall"><${Ready} load=${load} rows=${4}>${() => html`
    ${i?.text?.trim() && html`<p class="pad six">“${i.text}”</p>`}
    ${c.reports.open > 0 && html`<${Panel} className="flagged"><p class="title">${count(c.reports.open, 'report')}: ${c.reports.reasons.map(reasonWords).join(', ')}</p>${c.reports.notes.map((n, k) => html`<p class="small" key=${k}>“${n}”</p>`)}
      ${can('dismiss') && html`<${Push} small look="quiet" text=${hidden ? "It's fine, put it back" : "It's fine"} onClick=${() => { close(); if (hidden) go('restore', "It's back up"); else go('dismiss', 'Closed'); }}/>`}<//>`}
    ${i?.own && !can('radio') && !can('feature') && html`<p class="small pad">You have a part in this one, so someone else on the team has to pick it.</p>`}
    ${(can('radio') || can('shelf') || can('beatday') || can('feature') || i?.canSpotlight) && html`<${Picking} type=${type} id=${id} c=${c} load=${load} then=${then} close=${close}/>`}
    ${type === 'track' && html`<${ShelfRow} t=${{ id, explicit: i?.explicit }} close=${close}/>`}
    ${can('untest') && html`<${Section} text="Set aside"/><${MenuRow} text="Put it back where people hear it" g="Refresh" about="It's set aside to check judges with, and nobody else sees it" onClick=${() => { close(); act(async () => { await api.post('/v1/admin/calibration', { trackId: id, on: false }); again(); session.say("It's back"); }); }}/>`}
    ${type !== 'user' && ['hide', 'restore', 'remove'].some(can) && html`<${Section} text=${`The ${thing(type)}`}/>
      ${can('hide') && html`<${MenuRow} text=${hidden ? 'Keep it hidden' : 'Hide it'} g="Eye" about=${`Nobody sees it until it's put back. ${who.name} hears why`} onClick=${() => why('Why hide it?', 'Hide it', (r) => go('hide', "It's hidden", r))}/>`}
      ${can('restore') && html`<${MenuRow} text="Put it back" g="Refresh" about="Everyone sees it again" onClick=${() => { close(); go('restore', "It's back up"); }}/>`}
      ${can('remove') && html`<${MenuRow} text="Take it down for good" g="Trash" color=${DANGER} about=${['track', 'beat'].includes(type) ? 'Its files are deleted after 30 days' : null} onClick=${() => why('Why take it down?', 'Take it down', (r) => go('remove', "It's down", r), true)}/>`}`}
    ${c.pictures?.length > 0 && html`<${Section} text=${c.pictures.length === 1 ? 'Its picture' : 'Pictures'}/>${c.pictures.map((p) => html`<div class="teampic" key=${p.which}><img src=${p.path} alt="" class=${p.which}/><div class="grow"><p class="title">${big(pictureWords(p.which, type))}</p><p class="small">${p.off ? 'Off. Its file is deleted after 30 days' : 'Everyone sees it'}</p></div>
      ${can(p.off ? 'picture_on' : 'picture_off') && html`<${TextAction} text=${p.off ? 'Put it back' : 'Take it off'} onClick=${() => { if (p.off) { close(); go('picture_on', "It's back up", { which: p.which }); } else why('Why take it off?', 'Take it off', (r) => go('picture_off', "It's off", { which: p.which, ...r })); }}/>`}</div>`)}`}
    <${People} type=${type} c=${c} can=${can} go=${go} close=${close} again=${again}/>
    ${c.why && html`<p class="small pad">${c.why}</p>`}
    ${c.log.length > 0 && html`<${Section} text="What the team did"/>${c.log.map((d, k) => html`<${DeedLine} key=${k} d=${d}/>`)}`}<div class="tail"/>`}<//></div><//>`;
});
const standing = (p) => [p.handle && `@${p.handle}`, { owner: 'the owner', admin: 'an admin', mod: 'a mod', reviewer: 'a reviewer' }[p.role], p.since && `here since ${day(p.since)}`, p.mutedUntil && `muted for ${left(p.mutedUntil)} more`, p.banned && 'banned'].filter(Boolean).join(', ');

/** What's worth hearing: the radio, Featured, Deivox's playlists, the beat of the day. */
function Picking({ type, id, c, load, then, close }) {
  const i = c.item, radio = (on, note) => act(async () => { if (on) await api.put(`/v1/radio/${id}`, { note }); else await api.delete(`/v1/radio/${id}`); load.again(); then?.(); session.say(on ? "It's on Deivox Radio" : "It's off the radio"); });
  if (type === 'beat') return html`<${Section} text="Pick it"/><${MenuRow} text="Beat of the day" g="Calendar" about="In place of the one that is on today" onClick=${() => { close(); act(async () => { await api.post('/v1/admin/beatday', { beatId: id }); then?.(); session.say("It's the beat of the day"); }); }}/>`;
  const may = (a) => c.can.includes(a);
  return html`<${Section} text="Pick it"/>
    ${may('radio') && html`<${SwitchRow} text="Deivox Radio" g="Radio" on=${!!i.radio} about=${i.radio?.note?.trim() ? `“${i.radio.note}”` : 'Plays for everyone who tunes in'} onChange=${(on) => radio(on)}/>`}
    ${i.radio && !i.own && may('radio') && html`<div class="indent"><${TextAction} text=${i.radio.note?.trim() ? 'Change what you said' : 'Say why you picked it'} onClick=${() => askLine('Why this one?', 'Listeners see it while it plays', (t) => radio(true, t || undefined), { start: i.radio.note, max: 140, lines: 2 })}/></div>`}
    ${(c.can.includes('feature') || i.canSpotlight) && html`<${MenuRow} text="Editorial selections" g="Award" arrow onClick=${() => { close(); editorialPicks(id, then); }}/>`}
    ${may('shelf') && html`<${MenuRow} text="Add to a playlist" g="AddToList" about=${i.shelves.length ? `On ${i.shelves.join(', ')}` : "One of Deivox's, or your own"} arrow onClick=${() => addToPlaylist({ id })}/>`}`;
}

/** A curator can open this directly from a song, without access to Team Tools. */
export const editorialPicks = (id, then) => session.show(() => html`<${EditorialPicks} id=${id} then=${then}/>`);

function EditorialPicks({ id, then }) {
  const load = useLoad(`editorial-track-${id}`, () => api.get(`/v1/editorial/tracks/${q(id)}`));
  const change = (kind, on, note) => act(async () => {
    await api.post(kind === 'feature' ? '/v1/admin/feature' : '/v1/admin/spotlight', { trackId: id, on, note });
    then?.();
    session.say(kind === 'feature' ? (on ? 'Featured' : 'Not featured any more') : (on ? 'Artist featured for 7 days' : 'Artist feature ended'));
  });
  return html`<${SheetBody} title="Editorial selections"><${Ready} load=${load}>${(data) => {
    if (load.busy) return html`<p class="small pad" role="status">Loading editorial selections…</p>`;
    if (load.failed) return html`<p class="notice pad">${load.failed}</p>`;
    const featured = data.featuredAt != null, spot = data.spotlight;
    return html`<${Section} text="Permanent recognition"/>
      ${(featured || data.canApprove) && html`<${SwitchRow} text="Featured song" g="Award" on=${featured} about="Stays in Featured until someone explicitly revokes it" onChange=${(on) => on
        ? ask('Recognize this song?', 'The song will be added to Featured.', 'Approve recognition', () => change('feature', true), false)
        : ask('Revoke recognition?', 'This removes the song from Featured and records who revoked it.', 'Revoke recognition', () => change('feature', false))}/>`}
      <${Section} text="Temporary Discover spotlight"/>
      ${(spot || data.canApprove) && html`<${SwitchRow} text="Feature artist" g="Star" on=${!!spot} about=${spot ? `${spot.note} · Ends ${longDay(spot.endsAt)}` : 'Show this song on Discover for 7 days. Replaces their current feature.'} onChange=${(on) => on
        ? askLine('Why this artist?', 'Introduce them to listeners', (note) => note.trim() && change('spotlight', true, note), { max: 140, lines: 2, yes: 'Approve spotlight' })
        : ask('End this spotlight?', 'The song keeps any permanent recognition.', 'End spotlight', () => change('spotlight', false))}/>`}
      ${!data.canApprove && html`<p class="small pad">Someone independent must approve this song.</p>`}`;
  }}<//><//>`;
}

/** About whoever it belongs to. */
function People({ type, c, can, go, close, again }) {
  const p = c.person, name = p.name, handle = p.handle;
  if (!['warn', 'mute', 'unmute', 'ban', 'unban', 'verify', 'member', 'credits', 'role', 'reset'].some(can)) return null;
  const before = [p.warned > 0 && count(p.warned, 'warning'), p.taken > 0 && `${count(p.taken, 'thing')} hidden or taken down`].filter(Boolean);
  return html`${type !== 'user' && html`<${Section} text=${name}/>`}${before.length > 0 && html`<p class="small gold pad">In the last 90 days: ${before.join(', ')}</p>`}
    ${can('warn') && html`<${MenuRow} text="Send a warning" g="Flag" about="They read it in their activity, and it's from the team, not from you" onClick=${() => why("What's the warning about?", 'Send it', (r) => go('warn', "They've been warned", r))}/>`}
    ${can('mute') && html`<${MenuRow} text="Mute" g="Mute" about="They can listen, but not post or write" onClick=${() => muteFor(name, (hours, r) => go('mute', `${name} is muted`, { hours, ...r }))}/>`}
    ${can('unmute') && html`<${MenuRow} text="Unmute" g="Mic" about=${p.mutedUntil && `${left(p.mutedUntil)} are left`} onClick=${() => { close(); go('unmute', `${name} can post again`); }}/>`}
    ${can('ban') && html`<${MenuRow} text="Ban" g="Block" color=${DANGER} about="Signed out everywhere, until an admin lifts it" onClick=${() => ask(`Ban ${name}?`, "They're signed out everywhere and can't come back until you lift it. Whatever they were trusted with here ends too, and doesn't come back by itself.", 'Ban them', () => go('ban', 'Banned'))}/>`}
    ${can('unban') && html`<${MenuRow} text="Lift the ban" g="Follow" onClick=${() => { close(); go('unban', 'They can sign in again'); }}/>`}
    ${handle && (type !== 'user' ? html`<${MenuRow} text=${`Everything about ${name}`} g="Person" arrow onClick=${() => teamTools('user', p.id)}/>` : html`
      ${can('verify') && html`<${SwitchRow} text="Verified" g="Verified" on=${p.verified} about="The tick beside their name" onChange=${(on) => { close(); act(async () => { await api.post('/v1/admin/verify', { handle, on }); again(); session.say(on ? 'Verified' : 'The tick is gone'); }); }}/>`}
      ${can('member') && html`<${MenuRow} text="Give membership" g="Star" about=${p.memberUntil && `A member until ${longDay(p.memberUntil)}`} arrow onClick=${() => giveMembership(name, handle, !!p.memberUntil, again)}/>`}
      ${session.me?.titlesOn && can('verify') && html`<${MenuRow} text="Give a title" g="Award" about="Of the week, of the year, or Ambassador" arrow onClick=${() => giveTitle(name, handle, again)}/>`}
      ${can('credits') && html`<${MenuRow} text="Give credits" g="Wallet" about=${p.credits != null && `They have ${p.credits}`} arrow onClick=${() => giveCredits(name, handle, again)}/>`}
      ${can('role') && html`<${MenuRow} text="What they can do here" g="Shield" about=${{ admin: 'An admin', mod: 'A mod' }[p.role] || (p.helps ? 'Has a role in the music' : 'Nothing special')} arrow onClick=${() => { close(); whatTheyCanDo(handle, p.role, again); }}/>`}
      ${can('reset') && html`<${MenuRow} text="Help them back in" g="Key" about="Makes a reset code that works for a day" onClick=${() => ask(`Make a reset code for @${handle}?`, "Be sure it's really them who asked. Whoever has this code can take the account.", 'Make it', () => resetCode(handle), false)}/>`}`)}`;
}

/** A reason, and a word to go with it. The person reads both. */
export const why = (title, yes, then, danger) => session.show(({ close }) => {
  const [reason, setReason] = useState(null), [note, setNote] = useState('');
  return html`<${SheetBody} title=${title} about="They're told the reason, and never who decided."><div class="pad col"><div class="choices" role="radiogroup">${REASONS.filter(([k]) => k !== 'self_harm').map(([k, name]) => html`<button type="button" role="radio" aria-checked=${reason === k} key=${k} onClick=${() => setReason(k)}><span class="grow">${name}</span>${reason === k && html`<${Icon} g="Check" size=${20} color="var(--accent)"/>`}</button>`)}</div>
    <${Input} value=${note} onInput=${setNote} placeholder="A word to them. You can leave this empty" max=${90} lines=${2} capitals/>
    <${Push} text=${yes} look=${danger ? 'danger' : 'main'} disabled=${!reason} onClick=${() => { close(); then({ reason, note: note.trim() || undefined }); }}/></div><//>`;
});
const muteFor = (name, then) => session.show(() => html`<${SheetBody} title=${`Mute ${name} for how long?`} about="It ends by itself."><div class="sheetlist">${[[1, 'An hour'], [24, 'A day'], [168, 'A week'], [720, '30 days']].map(([h, text]) => html`<${MenuRow} key=${h} text=${text} g="Clock" arrow onClick=${() => why('Why mute them?', 'Mute them', (r) => then(h, r))}/>`)}</div><//>`);

/** For whoever runs Deivox: gives someone membership, or ends it. */
const giveMembership = (name, handle, member, then) => session.show(({ close }) => {
  const give = (days, done) => { close(); session.guarded(async () => { await api.post('/v1/admin/membership', { handle, days }); session.say(done); then(); }); };
  return html`<${SheetBody} title=${`Membership for ${name}`} about=${member ? 'They are a member now. More days are added on.' : 'They get a note about it.'}><div class="pad col">
    ${[7, 30, 90, 365].map((d) => html`<${Push} key=${d} text=${d === 365 ? 'A year' : `${d} days`} look=${d === 30 ? 'main' : 'quiet'} onClick=${() => give(d, `${name} is a member`)}/>`)}${member && html`<${Push} text="End it now" look="danger" onClick=${() => give(0, "It's ended")}/>`}</div><//>`;
});
const giveCredits = (name, handle, then) => session.show(({ close }) => {
  const [n, setN] = useState('50'), [note, setNote] = useState('');
  return html`<${SheetBody} title=${`Credits for ${name}`} about="A thank-you, a prize, or making good on something. They get a note about it."><div class="pad col"><${Labeled} label="Credits" value=${n} onInput=${(x) => setN(x.replace(/\D/g, ''))} max=${4} mode="numeric"/><${Labeled} label="What for" value=${note} onInput=${setNote} max=${140} capitals/>
    <${Push} text="Give them" disabled=${!(+n > 0)} onClick=${() => { close(); session.guarded(async () => { await api.post('/v1/admin/credits', { handle, credits: +n, note: note.trim() || undefined }); session.say(`${name} got ${n} credits`); then(); }); }}/></div><//>`;
});
/** Makes the code and shows it once. */
export const resetCode = (handle) => session.guarded(async () => {
  const c = await api.post('/v1/admin/password-reset', { handle });
  session.show(() => html`<${SheetBody} title=${`Reset code for @${c.handle}`} about="Works once, for a day."><div class="pad col"><b class="h1">${c.code}</b><${Push} text="Copy it" look="quiet" onClick=${() => { copy(c.code); session.say('Copied'); }}/></div><//>`);
});
