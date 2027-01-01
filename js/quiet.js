// Quiet pages: songs for people who have the link, and nobody else. A grown-up
// runs them from their own account and types the password for every change, so
// whoever holds the phone can't post by themselves.
import { html, useState, useEffect, useRef } from './vendor/preact.js';
import { session, useSession, useFront, useLoad, api, q, count, copy, sendOut } from './core.js';
import { cx, Icon, IconButton, Push, TextAction, Page, Scroll, Labeled, Empty, Ready, MenuRow, SwitchRow, Section, Panel, HandleInput, SheetBody, ask, askWho } from './look.js';
import { SongChoices, nameFor } from './post.js';

const LOOKS = [0, 1, 2, 3, 4, 5, 6, 7];
const features = () => api.get('/v1/features').catch((e) => { if (e.status === 404) return {}; throw e; });
export const useFeatures = () => useLoad('features', features).value || {};
/** The same before something opens, so that nothing jumps in under a finger. A line that is down or slow doesn't hold it up for long. */
export const knowFeatures = () => (session.kept.has('features') ? null : Promise.race([features().then((v) => session.kept.set('features', v)).catch(() => {}), new Promise((ok) => setTimeout(ok, 2500))]));
const Drawn = ({ n, size = 56, round }) => html`<img src=${`/v1/looks/${n}`} alt="" width=${size} height=${size} style=${`border-radius:${round ? '50%' : '12px'};flex:none`}/>`;
const LookPick = ({ value, onPick }) => html`<div class="labeled"><span class="small strong">Cover</span><div style="display:grid;grid-template-columns:repeat(4,1fr);gap:10px" role="radiogroup" aria-label="Cover">${LOOKS.map((n) => html`<button key=${n} type="button" role="radio" aria-checked=${value === n} aria-label=${`Cover ${n + 1}`} onClick=${() => onPick(n)} style=${`padding:3px;border-radius:16px;line-height:0;outline:${value === n ? '3px solid var(--accent)' : 'none'}`}><img src=${`/v1/looks/${n}`} alt="" style="width:100%;border-radius:12px"/></button>`)}</div></div>`;

/** Name and cover of a page, new or not. */
const pageForm = (title, start, onYes) => session.show(({ close }) => {
  const [name, setName] = useState(start.name || ''), [look, setLook] = useState(start.look ?? Math.floor(Math.random() * 8));
  return html`<${SheetBody} title=${title} about="Pick a stage name. No real names, schools or places."><div class="pad col"><${Labeled} label="Stage name" value=${name} onInput=${setName} max=${40} capitals/><${LookPick} value=${look} onPick=${setLook}/>
    <${Push} text="Save" disabled=${!name.trim()} onClick=${() => { close(); onYes({ name: name.trim(), look }); }}/></div><//>`;
});

export function QuietPagesPage() {
  useSession();
  const load = useLoad('quiet', () => api.get('/v1/quiet')), d = load.value;
  const make = () => pageForm('New quiet page', {}, (f) => session.guarded(async () => { const { page } = await api.post('/v1/quiet/pages', f); load.again(); session.open(`/quiet/${page.id}`); }));
  const room = d?.invited && d.pages.length < d.most;
  return html`<${Page} title="Quiet pages" actions=${room && html`<${IconButton} g="Plus" label="New quiet page" onClick=${make}/>`}><${Scroll} className="gaps"><${Ready} load=${load}>${() => (!d.on || !d.invited
    ? html`<${Empty} g="Lock" title="By invitation for now" body="A quiet page holds songs that only people with your link can hear."/>`
    : html`<p class="small pad">Only people you give the link can listen. Nobody can comment, write to you or follow, and your name isn't on it.</p>
      ${d.pages.map((p) => html`<${MenuRow} key=${p.id} text=${p.name} about=${p.paused ? 'Closed while the team has a look' : p.closed ? `${count(p.songs.length, 'song')}, the link is closed` : count(p.songs.length, 'song')} trail=${html`<${Drawn} n=${p.look} size=${44} round/>`} href=${`/quiet/${p.id}`}/>`)}
      ${!d.pages.length && html`<${Empty} g="Lock" title="No quiet page yet" body="Give it a stage name and a drawn cover, then add songs." action="Make one" onAction=${make}/>`}`)}<//><//><//>`;
}

/** Plays one, also in a Safari that doesn't know Ogg. */
function Listen({ id }) {
  const [url, setUrl] = useState(null), path = `/v1/quiet/songs/${id}/audio`;
  useEffect(() => () => { if (url?.startsWith('blob:')) URL.revokeObjectURL(url); }, [url]);
  const go = () => session.call(async () => {
    if (document.createElement('audio').canPlayType('audio/ogg; codecs=opus')) return setUrl(path);
    const [{ oggToCaf }, r] = await Promise.all([import('./caf.js'), fetch(path)]);
    if (!r.ok) throw new Error("Couldn't load that song");
    return setUrl(URL.createObjectURL(new Blob([oggToCaf(new Uint8Array(await r.arrayBuffer()))], { type: 'audio/x-caf' })));
  });
  return url ? html`<audio controls autoplay src=${url} style="width:100%"/>` : html`<${TextAction} text="Listen" onClick=${go}/>`;
}

export function QuietPagePage({ id }) {
  useSession();
  const load = useLoad(`quiet-${id}`, async () => (await api.get(`/v1/quiet/pages/${q(id)}`)).page), p = load.value, front = useFront(), been = useRef(false);
  // Come back to from adding a song.
  useEffect(() => { if (front && been.current) load.again(); been.current = true; }, [front]);
  const change = (body, says) => session.guarded(async () => { load.set({ ...(await api.patch(`/v1/quiet/pages/${id}`, body)).page, yours: true }); session.kept.delete('quiet'); if (says) session.say(says); });
  const drop = () => ask('Delete this page?', 'The page and every song on it are deleted for good. The link stops working.', 'Delete it all', () => session.guarded(async () => { await api.delete(`/v1/quiet/pages/${id}`); session.kept.delete('quiet'); session.back(); session.say('Deleted'); }));
  const dropSong = (s) => ask(`Delete “${s.title}”?`, 'It is deleted for good. The song in the studio stays.', 'Delete it', () => session.guarded(async () => { await api.delete(`/v1/quiet/songs/${s.id}`); load.again(); session.kept.delete('quiet'); }));
  return html`<${Page} title=${p?.name || 'Quiet page'} subtitle="Only people with the link"><${Scroll} className="gaps" again=${load.again} busy=${load.busy}><${Ready} load=${load}>${() => html`
    <div class="pad line"><${Drawn} n=${p.look} size=${72} round/><span class="grow"><b class="title">${p.name}</b><span class="small">${count(p.songs.length, 'song')}</span></span></div>
    ${p.paused && html`<${Panel}><b class="title">Closed for now</b><p class="small">Somebody with the link said something is wrong. The page opens again when the team has looked at it.</p><//>`}
    ${p.yours && !p.paused && html`<${Section} text="The link"/>${p.link
      ? html`<${Panel}><p class="small">Whoever has it can listen. Give it to family, not to a group chat.</p><div class="pair"><${Push} text="Send it" icon="Share" onClick=${() => sendOut(p.link)}/><${Push} text="Copy it" look="quiet" onClick=${async () => { await copy(p.link); session.say('Copied'); }}/></div><//>
        <${MenuRow} text="Make a new link" g="Refresh" about="The old one stops working at once" onClick=${() => ask('Make a new link?', 'Everyone who has the old one is out until you send them the new one.', 'Make a new one', () => change({ link: 'new' }, 'The old link no longer works'), false)}/><${MenuRow} text="Close the link" g="Lock" about="Nobody can listen until you open it again" onClick=${() => change({ link: 'close' }, "It's closed")}/>`
      : html`<${MenuRow} text="Open it with a new link" g="Lock" about="It's closed, and nobody can listen" onClick=${() => change({ link: 'new' }, "It's open")}/>`}`}
    <${Section} text="Songs" action=${p.yours && !p.paused ? 'Add a song' : null} onAction=${() => session.open(`/quiet-song/${id}`)}/>
    ${p.songs.map((s) => html`<${Panel} key=${s.id}><div class="line"><${Drawn} n=${s.look}/><span class="grow"><b class="title">${s.title}</b><span class="small">${[s.beat && `On ${s.beat}`, `Played ${count(s.plays, 'time')}`].filter(Boolean).join(', ')}</span></span>${p.yours && html`<${IconButton} g="Trash" label=${`Delete ${s.title}`} onClick=${() => dropSong(s)}/>`}</div><${Listen} id=${s.id}/><//>`)}
    ${!p.songs.length && html`<${Empty} g="Mic" title="No songs yet" body="Add one from the studio, or any file on this device." action=${p.yours && !p.paused ? 'Add a song' : null} onAction=${() => session.open(`/quiet-song/${id}`)}/>`}
    ${p.yours && html`<${Section} text="The page"/><${MenuRow} text="Name and cover" g="Edit" onClick=${() => pageForm('Name and cover', p, (f) => change(f, 'Changed'))}/><${MenuRow} text="Delete this page" g="Trash" color="#FF8A8F" onClick=${drop}/>`}`}<//><//><//>`;
}

export function QuietSongPage({ id }) {
  useSession();
  const [m, setM] = useState(null), [f, set] = useState({ title: '', look: Math.floor(Math.random() * 8), mine: false, clean: false, safe: false }), [busy, setBusy] = useState('');
  const on = (k) => (v) => set((o) => ({ ...o, [k]: v }));
  if (!m) return html`<${Page} title="Add a song" close><${Scroll}><div class="gapy"><${SongChoices} onPick=${(x) => { setM(x); set((o) => ({ ...o, title: nameFor(x.song).slice(0, 60) })); }}/></div><//><//>`;
  const go = async () => {
    setBusy('Getting it ready');
    try {
      const { make } = await import('./encode.js');
      const made = await make(await m.blob(), false, { progress: (x) => setBusy(`Getting it ready ${Math.floor(x * 100)}%`) }).catch((e) => { session.say(e.message); return null; });
      if (made) await session.guarded(async () => {
        setBusy('Sending it');
        try {
          const { audioUpload } = await api.post(`/v1/quiet/pages/${id}/songs`, { title: f.title.trim(), look: f.look, durationMs: made.durationMs, peaks: made.peaks, beatId: m.beat?.id, agreed: true });
          await api.upload(audioUpload, made.song, 'audio/ogg', (x) => setBusy(`Sending it ${Math.floor(x * 100)}%`));
          for (const k of ['quiet', `quiet-${id}`]) session.kept.delete(k);
          if (session.stack[session.stack.length - 2]?.path === `/quiet/${id}`) session.back(); else session.swap(`/quiet/${id}`);
          session.say("It's on the page");
        } finally { setBusy(''); }
      });
    } finally { setBusy(''); }
  };
  return html`<${Page} title="Add a song" close><${Scroll} className="form"><button type="button" class="deskrow" onClick=${() => setM(null)}><${Icon} g="Mic" color="var(--on)"/><span class="title grow cut">${m.song}</span><${Icon} g="Right" size=${18} color="var(--dim)"/></button>
      <${Labeled} label="Title" value=${f.title} onInput=${on('title')} max=${60} capitals/><${LookPick} value=${f.look} onPick=${on('look')}/>
      <${SwitchRow} bare text="I may share this song" about="It's mine, or I'm the parent or guardian of whoever made it" on=${f.mine} onChange=${on('mine')}/>
      <${SwitchRow} bare text="No explicit words" about="I listened to all of it" on=${f.clean} onChange=${on('clean')}/>
      <${SwitchRow} bare text="Nothing says who or where" about="No full names, school, street or phone number in it" on=${f.safe} onChange=${on('safe')}/><//>
    <div class="bottom"><${Push} text=${busy || 'Put it on the page'} disabled=${!!busy || !f.title.trim() || !(f.mine && f.clean && f.safe)} onClick=${go}/></div><//>`;
}

/** For the owner: who may have quiet pages. */
export function QuietPeoplePage() {
  const load = useLoad('quiet-people', () => api.get('/v1/admin/quiet')), set = (handle, on) => session.guarded(async () => { load.set(await api.post('/v1/admin/quiet', { handle, on })); session.say(on ? `@${handle} can make quiet pages` : 'Taken back'); });
  const add = () => askWho('Who may have quiet pages?', (h) => set(h.replace(/^@/, '').toLowerCase(), true), { yes: 'Let them in', about: 'Only grown-ups you know. They can post songs that people with their link can hear.' });
  return html`<${Page} title="Quiet pages" actions=${html`<${IconButton} g="Plus" label="Let someone in" onClick=${add}/>`}><${Scroll}><${Ready} load=${load}>${(d) => (d.people.length
    ? html`<p class="small pad">${d.people.length} of ${d.most} people</p>${d.people.map((x) => html`<${MenuRow} key=${x.handle} text=${`@${x.handle}`} about=${`${count(x.pages, 'page')}, ${count(x.songs, 'song')}`} onClick=${() => ask(`Take it back from @${x.handle}?`, 'Their links stop working. Their songs stay theirs to delete.', 'Take it back', () => set(x.handle, false))}/>`)}`
    : html`<${Empty} g="Lock" title="Nobody yet" body="Quiet pages are by invitation. Let the first person in." action="Let someone in" onAction=${add}/>`)}<//><//><//>`;
}
