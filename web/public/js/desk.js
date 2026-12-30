// The owner's safety desk: what was reported as sexual and about someone under
// 18. The rules for looking are in docs/audit/CHILD-SAFETY-DESIGN.md: blurred
// and grey first, no sound by itself, one thing at a time, nothing to save.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useLoad, api, ApiError, q, ago, day, count, copy, saveAs } from './core.js';
import { Icon, Push, TextAction, Page, Scroll, Labeled, Empty, Ready, MenuRow, Section, Panel, SwitchRow, SheetBody, pickFile } from './look.js';
import { useFeatures } from './quiet.js';
import { makeKeys, readKey, unlock } from './hold.js';

const KIND = { track: 'A song', beat: 'A beat', comment: 'A comment', message: 'A message', room_message: 'A chat message', playlist: 'A playlist', quiet: 'A song on a quiet page', user: 'A person', room: 'A chat room', crew: 'A crew', battle: 'A battle', cypher: 'A cypher', shared: 'A shared song' };
const PART = { text: 'The words', audio: 'The sound', preview: 'The preview', cover: 'The cover', avatar: 'Their picture', banner: 'Their banner', picture: 'The picture' };
const utc = (ms) => (ms ? `${new Date(ms).toISOString().slice(0, 16).replace('T', ' ')} UTC` : 'not known');

export function SafetyDeskPage() {
  useSession();
  const on = useFeatures().safety;
  return html`<${Page} title="Safety desk"><${Scroll} className="gaps">${on ? html`<${Holds}/>` : html`<${SetUp}/>`}<//><//>`;
}
function Holds() {
  const load = useLoad('holds', async () => (await api.get('/v1/safety/holds')).items);
  return html`<${Ready} load=${load}>${(l) => { const open = l.filter((h) => h.state === 'open'), done = l.filter((h) => h.state !== 'open'); return html`
    ${open.length ? html`<${Section} text="Waiting for you"/>${open.map((h) => html`<${MenuRow} key=${h.id} text=${KIND[h.type] || 'Something'} g="Flag" about=${`${ago(h.openedAt)}, ${h.hidden ? 'hidden' : 'still up: the report came from a new account'}`} detail=${count(h.reports, 'report')} arrow href=${`/safety/${h.id}`}/>`)}` : html`<${Empty} g="Check" title="Nothing waits" body="What people report as sexual and about someone under 18 comes here, to you alone."/>`}
    ${done.length > 0 && html`<${Section} text="Reported and kept"/>${done.map((h) => html`<${MenuRow} key=${h.id} text=${`Report ${h.reportNo}`} g="Lock" about=${`Kept until ${day(h.keepUntil)}`} arrow href=${`/safety/${h.id}`}/>`)}`}`; }}<//>`;
}
/** What is missing, and the pair of keys, made here and nowhere else. */
function SetUp() {
  const [locks, setLocks] = useState(null), [busy, setBusy] = useState(false);
  const make = async () => {
    setBusy(true);
    try {
      const k = await makeKeys();
      saveAs(new Blob([k.opens], { type: 'application/x-pem-file' }), 'deivox-safety-key.pem');
      setLocks(k.locks);
    } catch { session.say("This browser can't make the keys. Try another one"); }
    setBusy(false);
  };
  return html`<${Empty} g="Shield" title="The safety desk is off" body="It hides something at the first report that it's sexual and about someone under 18, and keeps a locked copy that only you can open."/>
    <${Section} text="Your key"/><${Panel}><p class="small">One half locks and goes to the server. The other half opens, and is a file only you have. Without that file nobody can open the copies, you included. Keep it on a USB stick or in your password manager, and never send it to anyone.</p>
      ${locks ? html`<p class="small">The file is in your downloads. This is the half for the server, HOLD_PUBLIC_KEY:</p><p class="small cut">${locks}</p><${Push} text="Copy the server's half" look="quiet" onClick=${async () => { await copy(locks); session.say('Copied'); }}/>` : html`<${Push} text=${busy ? 'Making them' : 'Make my keys'} disabled=${busy} onClick=${make}/>`}<//>`;
}

// Kept while the page is open and never written down.
let key = null;

export function SafetyCasePage({ id }) {
  useSession();
  const [h, setH] = useState(null), [, turn] = useState(0), [shown, show] = useState(null);
  const load = () => session.guarded(async () => setH((await api.get(`/v1/safety/holds/${q(id)}`)).hold));
  useEffect(() => { load(); }, []);
  const pick = async () => { const f = await pickFile('.pem,.txt,application/x-pem-file'); if (!f) return; try { key = await readKey(await f.text()); turn((n) => n + 1); } catch { session.say("That file isn't your key"); } };
  const look = (i) => session.guarded(async () => {
    show(null);
    const r = await fetch(`/v1/safety/holds/${id}/items/${i.kind}`);
    if (!r.ok) { const e = await r.json().catch(() => ({})); throw new ApiError(r.status, e.error, e.message || "Couldn't get it"); }
    let bytes; try { bytes = await unlock(key, await r.arrayBuffer()); } catch { throw new ApiError(-1, 'bad_key', 'That key doesn’t open this one'); }
    show({ kind: i.kind, type: i.type, bytes });
  });
  const send = (body, says) => session.guarded(async () => { await api.post(`/v1/safety/holds/${id}`, body); show(null); for (const k of ['holds', 'reports']) session.kept.delete(k); await load(); session.say(says); });
  const report = () => session.show(({ close }) => {
    const [no, set] = useState('');
    return html`<${SheetBody} title="You reported it" about="First send the report at report.cybertip.org. Then type its number here. Deivox closes the account, deletes what was public, and keeps the locked copy for a year."><div class="pad col"><${Labeled} label="The report's number" value=${no} onInput=${set} max=${60}/><${Push} text="Close the account and keep the copy" look="danger" disabled=${no.trim().length < 3} onClick=${() => { close(); send({ do: 'report', reportNo: no.trim() }, 'Done. The copy is kept for a year'); }}/></div><//>`;
  });
  const release = () => session.show(({ close }) => {
    const [bad, set] = useState(false);
    return html`<${SheetBody} title="It isn't that?" about="It comes back as it was, and the copy is deleted now. In doubt, report it."><div class="pad col"><${SwitchRow} bare text="The report was misuse" about="After two of these, their reports no longer hide anything at once" on=${bad} onChange=${set}/><${Push} text="Put it back" onClick=${() => { close(); send({ do: 'release', misuse: bad }, "It's back"); }}/></div><//>`;
  });
  const longer = () => session.show(({ close }) => {
    const [date, set] = useState('');
    return html`<${SheetBody} title="Keep it longer" about="When the police ask for it in writing."><div class="pad col"><${Labeled} label="Until" type="date" value=${date} onInput=${set} max=${10}/><${Push} text="Keep it" disabled=${!date} onClick=${() => { close(); send({ do: 'keep', until: Date.parse(`${date}T23:59:59Z`) }, 'Kept longer'); }}/></div><//>`;
  });
  if (!h) return html`<${Page} title="Safety desk"><${Scroll}><${Empty} g="Lock" title="Only for you" body="Type your password to open this." action="Open it" onAction=${load}/><//><//>`;
  const facts = [['What', KIND[h.type] || h.type], ['Handle', h.handle], ['Account number', h.accountId], ['Joined', utc(h.joinedAt)], ['Its number', h.targetId], ['Reported to Deivox', utc(h.openedAt)], ...h.items.map((i) => [`${PART[i.kind] || i.kind}, SHA-256`, i.sha256])].filter(([, v]) => v);
  return html`<${Page} title=${KIND[h.type] || 'Safety desk'}><${Scroll} className="gaps">
    ${h.state === 'open' && html`<${Panel}><b class="title">Look once, then decide</b><p class="small">No screenshots, no downloads, and don't show it to anyone, not to the team and not to an AI. If a child is in danger now, call 911 first.</p><//>`}
    ${h.items.length > 0 && html`<${Section} text="What it is"/>${!key ? html`<${MenuRow} text="Choose your key file" g="Key" about="It stays in this window and isn't sent anywhere" onClick=${pick}/>`
      : h.items.map((i) => html`<${MenuRow} key=${i.kind} text=${PART[i.kind] || i.kind} g=${i.kind === 'text' ? 'Edit' : /audio|preview/.test(i.kind) ? 'Mic' : 'Eye'} detail=${shown?.kind === i.kind ? 'Open' : null} onClick=${() => (shown?.kind === i.kind ? show(null) : look(i))}/>`)}${shown && html`<${Shown} key=${shown.kind} x=${shown}/>`}`}
    ${!h.copied && h.state === 'open' && html`<p class="small gold pad">The copy isn't finished yet. It's tried again every ten minutes.</p>`}
    <${Section} text="For the report" action="Copy" onAction=${async () => { await copy(facts.map(([k, v]) => `${k}: ${v}`).join('\n')); session.say('Copied'); }}/><${Panel}>${facts.map(([k, v]) => html`<p key=${k} class="small" style="overflow-wrap:anywhere"><b>${k}</b><br/>${v}</p>`)}<//>
    ${h.state === 'open' && html`<div class="pad col"><${Push} text="I reported it" look="danger" onClick=${report}/><${Push} text="It isn't that" look="quiet" onClick=${release}/></div>`}
    ${h.state === 'reported' && html`<${Section} text="Kept"/><${MenuRow} text=${`Until ${day(h.keepUntil)}`} g="Lock" about=${`Report ${h.reportNo}`}/><${MenuRow} text="Keep it longer" g="Clock" about="When the police ask in writing" onClick=${longer}/>`}<div class="tail"/><//><//>`;
}
function Shown({ x }) {
  const [clear, setClear] = useState(false), [url] = useState(() => (x.kind === 'text' ? null : URL.createObjectURL(new Blob([x.bytes], { type: x.type }))));
  useEffect(() => () => { if (url) URL.revokeObjectURL(url); }, []);
  if (x.kind === 'text') { const t = JSON.parse(new TextDecoder().decode(x.bytes)); return html`<${Panel}><pre class="small" style="white-space:pre-wrap;overflow-wrap:anywhere;margin:0">${JSON.stringify({ ...t.it, reports: t.reports, around: t.around }, null, 2)}</pre><//>`; }
  const no = (e) => e.preventDefault();
  if (/^audio|ogg/.test(x.type)) return html`<${Panel}><audio controls controlslist="nodownload noplaybackrate" src=${url} onContextMenu=${no} style="width:100%"/><//>`;
  return html`<${Panel}><img src=${url} alt="Covered until you uncover it" draggable=${false} onContextMenu=${no} style=${`width:100%;border-radius:12px;pointer-events:none;filter:grayscale(1)${clear ? '' : ' blur(28px)'}`}/><${TextAction} text=${clear ? 'Cover it' : 'Uncover it'} onClick=${() => setClear(!clear)}/><//>`;
}
