// Who is on a song: picked from a list while you type, a name for whoever
// isn't here yet, and the question that puts a song on somebody's page.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useLoad, api, q, label } from './core.js';
import { player } from './player.js';
import { Icon, IconButton, Push, Input, Face, Name, Cover, PlayDisc, Panel, act } from './look.js';

const MOST = 9;
/** What the server gets: @handles to ask, and names. */
export const tagged = (p) => ({ feats: p.people.map((x) => x.handle), guests: p.guests });
/** Who is on [t] now, asked or on it, to be changed. */
export const onSong = (t) => ({ people: [...(t.feats || []), ...(t.asked || []).map((x) => ({ ...x, waits: true }))], guests: t.guests || [] });

/** The field of a form: chips, what is typed, and who that could be. [value] is {people, guests}. */
export function WhoElse({ value, onChange }) {
  const [text, setText] = useState(''), [asked, setAsked] = useState('');
  const { people, guests } = value, full = people.length + guests.length >= MOST;
  const name = text.trim().replace(/\s+/g, ' '), bare = name.replace(/^@/, '');
  useEffect(() => { const h = setTimeout(() => setAsked(bare.toLowerCase()), 200); return () => clearTimeout(h); }, [bare]);
  const found = useLoad(asked ? `search-artists-${asked}` : null, async () => (await api.get(`/v1/search?q=${q(asked)}&in=artists`)).artists);
  const some = bare ? (found.value || []).filter((p) => !session.isMe(p) && !people.some((x) => x.handle === p.handle)).slice(0, 5) : [];
  const named = guests.some((g) => g.toLowerCase() === bare.toLowerCase());
  return html`<div class="labeled"><span class="small strong">Collaborators</span>
    ${(people.length > 0 || guests.length > 0) && html`<div class="hpills">
      ${people.map((p) => html`<span class="hpill person" key=${p.handle}><${Face} person=${p} size=${28}/><span><span class="title">${label(p)}</span>${p.waits && html`<span class="tiny">Asked</span>`}</span><${IconButton} g="Close" label=${`Take ${label(p)} off`} size=${40} icon=${15} color="var(--dim)" onClick=${() => onChange({ people: people.filter((x) => x.handle !== p.handle), guests })}/></span>`)}
      ${guests.map((g) => html`<span class="hpill" key=${`g ${g}`}><button type="button" class="plainb" aria-label=${`Find ${g} on Deivox`} onClick=${() => setText(g)}><span class="title">${g}</span></button><${IconButton} g="Close" label=${`Take ${g} off`} size=${40} icon=${15} color="var(--dim)" onClick=${() => onChange({ people, guests: guests.filter((x) => x !== g) })}/></span>`)}</div>`}
    ${!full && html`<div><${Input} value=${text} onInput=${setText} placeholder="A name or a @handle" max=${40} lead="Person"/>
      ${some.map((p) => html`<button type="button" class="row tightrow" key=${p.handle} onClick=${() => {
        // They joined since: their name makes room for them.
        onChange({ people: [...people, p], guests: guests.filter((g) => g.toLowerCase() !== bare.toLowerCase()) }); setText('');
      }}><${Face} person=${p} size=${36}/><span class="grow"><${Name} person=${p}/><span class="small cut">@${p.handle}</span></span><${Icon} g="Plus" size=${18} color="var(--on)"/></button>`)}
      ${bare && !name.startsWith('@') && !named && html`<button type="button" class="row tightrow" onClick=${() => { onChange({ people, guests: [...guests, bare] }); setText(''); }}><span class="cspot guestspot"><${Icon} g="Person" size=${18}/></span><span class="grow"><span class="title cut">Add “${bare}” as a name</span><span class="small">If they aren't on Deivox yet</span></span><${Icon} g="Plus" size=${18} color="var(--dim)"/></button>`}
      ${name.startsWith('@') && found.value && !some.length && asked === bare.toLowerCase() && html`<p class="small">Nobody by that handle. Without the @ you can add a name</p>`}</div>`}
    <p class="tiny">${guests.length ? 'Tap a name to look for them once they have joined. ' : ''}${people.length ? "They're asked first. With their yes the song is on their page too" : 'People on Deivox are asked first, and with their yes the song is on their page too'}</p></div>`;
}

/** Says yes or no to being on [t]; [then] once that is through. */
const answer = (t, yes, then) => act(async () => {
  if (yes) session.fresh((await api.post(`/v1/tracks/${t.id}/feat`)).track); else await api.delete(`/v1/tracks/${t.id}/feat`);
  session.kept.delete(`track-${t.id}`); session.kept.delete('invites');
  session.say(yes ? "You're on it. It's on your page now" : 'All right, you stay off it');
  then?.();
});
/** The question itself. [song] shows which one it is about, where that isn't plain. */
export const AskedOn = ({ t, song, then }) => html`<${Panel}><div class="line twelve">${song ? html`<button type="button" class="plainb" aria-label="Play" onClick=${() => player.song(t)}><${Cover} className="c54" path=${t.cover} seed=${t.id} peaks=${t.peaks}><${PlayDisc} playing=${player.current === t.id && player.playing} size=${34}/><//></button>` : html`<${Face} person=${t.artist} size=${46}/>`}
    <a class="grow plain" href=${`/track/${t.id}`}><span class="title two">${label(t.artist)} says you're on ${t.kind === 'photo' ? 'this photo' : song ? t.title : 'this song'}</span><span class="small">With your yes it's on your page too</span></a></div>
    <div class="line"><${Push} text="Put me on it" icon="Check" className="grow" onClick=${() => answer(t, true, then)}/><${Push} text="No" look="quiet" onClick=${() => answer(t, false, then)}/></div><//>`;
