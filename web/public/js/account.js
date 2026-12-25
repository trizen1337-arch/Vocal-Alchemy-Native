// Getting in, staying in and keeping others out.
import { html, useState } from './vendor/preact.js';
import { session, useSession, useLoad, api, ago, copy, ApiError } from './core.js';
import { cx, Icon, Push, TextAction, Page, Scroll, Input, Labeled, PasswordInput, Empty, Ready, Tag, MenuRow, SwitchRow, Section, Panel, Bar, ask, act, SheetBody } from './look.js';
import { PersonRow } from './cards.js';
import { block } from './actions.js';
import { MIN_PASSWORD } from './password.js';
import { studio } from './door.js';
import { useInstall, install, standalone, isApple } from './install.js';
import { VERSION } from './version.js';

const LONG = `At least ${MIN_PASSWORD} characters. A few words in a row are hard to guess and easy to keep`;
/** Pages the server has: they open beside the app, not in it. */
export const beside = (path) => window.open(path, '_blank', 'noopener');
/** Joining, signing in, or getting back in with the code that was written down. */
export function AccountScreen({ params }) {
  const [way, setWay] = useState('join');
  const [f, set] = useState({ handle: '', name: '', invite: params?.get('invite') || '', password: '', code: '' });
  const [needCode, setNeed] = useState(false), [old, setOld] = useState(false), [busy, setBusy] = useState(false), [wrong, setWrong] = useState(null);
  const on = (k) => (v) => set((o) => ({ ...o, [k]: v })), to = (w) => { setWay(w); setWrong(null); if (w !== 'join') on('code')(''); };
  const h = f.handle.trim().replace(/^@/, '').toLowerCase(), join = way === 'join', into = way === 'in', back = way === 'back';
  const ready = h.length >= 3 && f.password.length >= MIN_PASSWORD && (join ? old : into ? !needCode || f.code.length >= 6 : !!f.code.trim());
  const go = async () => {
    if (!ready || busy) return;
    setBusy(true); setWrong(null);
    try {
      if (join) await session.signup({ handle: h, name: f.name.trim(), invite: f.invite.trim(), password: f.password }); else if (into) await session.login(h, f.password, f.code.trim()); else await session.claim(h, f.password, f.code.trim());
    } catch (e) { if (e.code === 'code_needed') setNeed(true); else setWrong(e instanceof ApiError && e.status ? e.message : e instanceof ApiError ? "Can't reach Deivox right now. The studio still works offline" : session.trouble(e)); }
    setBusy(false);
  };
  return html`<div class="page account"><${Scroll}><form class="accountform" onSubmit=${(e) => { e.preventDefault(); go(); }}><${Wordmark} width=${150}/>
    <h1 class="h1">${join ? 'Get heard by people who write too' : into ? 'Good to see you' : 'Get back in'}</h1>
    <p class="dim">${join ? 'Every song you post is judged without your name on it. Battle, collab and run with a crew.' : into ? 'Your studio works without this. Signing in is for the rest.' : 'With the recovery code you wrote down when you joined, or a reset code from the team.'}</p>
    <${Labeled} label="Handle" value=${f.handle} onInput=${(v) => { on('handle')(v); setNeed(false); }} placeholder="yourname" max=${21} name="username" autocomplete="username" hint=${join ? 'Letters, numbers and _. This is how people find you' : null}/>
    ${join && html`<${Labeled} label="Artist name" value=${f.name} onInput=${on('name')} placeholder="How it's written on a cover" max=${40} capitals/>`}${back && html`<${Labeled} label="Code" value=${f.code} onInput=${on('code')} placeholder="XXXX-XXXX-XXXX-XXXX" max=${40}/>`}
    <${PasswordInput} label=${back ? 'New password' : 'Password'} value=${f.password} onInput=${on('password')} fresh=${!into} hint=${into ? null : LONG} onDone=${into ? go : null}/>
    ${into && needCode && html`<${Labeled} label="Six digits" value=${f.code} onInput=${(x) => on('code')(x.replace(/\D/g, ''))} placeholder="From your authenticator app" max=${6} mode="numeric" autocomplete="one-time-code"/>`}
    ${join && html`<${Labeled} label="Invite code" value=${f.invite} onInput=${on('invite')} placeholder="From whoever told you" max=${16} hint="Deivox is invite-only for now"/><button type="button" role="checkbox" aria-checked=${old} class="tickbox" onClick=${() => setOld(!old)}><i class=${old ? 'on' : ''}>${old && html`<${Icon} g="Check" size=${17}/>`}</i>I'm 13 or older</button>`}
    ${wrong && html`<p class="wrong" role="alert">${wrong}</p>`}
    <${Push} type="submit" className="tall" text=${busy ? 'One moment' : join ? 'Join' : into ? 'Sign in' : 'Set the password and sign in'} disabled=${!ready || busy}/>
    ${join ? html`<${Push} text="I have an account" look="quiet" onClick=${() => to('in')}/>` : into ? html`<${Push} text="Join instead" look="quiet" onClick=${() => to('join')}/><${TextAction} className="middle" text="I lost my password" onClick=${() => to('back')}/>` : html`<${TextAction} className="middle" text="Back to signing in" onClick=${() => to('in')}/>`}
    ${join && html`<p class="tiny mid">Your password never leaves this phone; only a scrambled key made from it does.</p><p class="tiny mid">Joining means you keep to the house rules.</p>`}
    <p class="rulelinks">${[['House rules', '/rules'], ['Privacy', '/privacy'], ['Takedowns', '/takedown']].map(([t, p]) => html`<a key=${p} href=${p} target="_blank" rel="noopener">${t}</a>`)}</p>
    <${TextAction} className="middle" text="Something isn't working" onClick=${() => session.open('/problem')}/></form><//></div>`;
}
/** The name as the app draws it. */
export const Wordmark = ({ width = 150 }) => html`<img class="wordmark" src="/icons/wordmark.svg" width=${width} alt="Deivox"/>`;

// Settings -------------------------------------------------------------------

export function SettingsPage() {
  useSession();
  const p = session.me, offer = useInstall();
  const set = (body) => act(async () => { session.me = (await api.patch('/v1/me', body)).user; session.emit(); });
  const used = p.storageUsed || 0, limit = Math.max(1, p.storageLimit || 0);
  return html`<${Page} title="Settings"><${Scroll}>${!p.hasPassword && html`<button type="button" class="warning" onClick=${() => session.open('/password')}><${Icon} g="Key" size=${26}/><span class="grow"><b class="title">Your account has no password</b><span class="small">If you lose this phone or uninstall the app, you're locked out. Set one now.</span></span><${Icon} g="Right" size=${20}/></button>`}
    <${Section} text="You"/><${MenuRow} text="Your page" g="Person" about="Picture, name, motto, links" arrow href="/edit-page"/><${MenuRow} text="Sign-in and safety" g="Shield" about=${p.twoStep ? 'Two-step sign-in is on' : 'Password, two-step sign-in, devices'} arrow href="/security"/>
    <${SwitchRow} text="Show when I'm around" on=${!p.hideOnline} about="The green dot on your picture" g="Eye" onChange=${(x) => set({ hideOnline: !x })}/><${SwitchRow} text="Take messages from anyone" on=${p.messagesFrom === 'requests'} about="First messages wait as requests. Off, only people you follow back can write" g="Chat" onChange=${(x) => set({ messagesFrom: x ? 'requests' : 'connected' })}/>
    <${MenuRow} text="Blocked people" g="Block" arrow href="/blocked"/>
    <${Section} text="Space"/><${Panel}><p class="line"><span class="title grow">${size(used)} of ${size(limit)}</span>${p.premium && html`<${Tag} text="Premium" color="var(--warn)"/>`}</p><${Bar} value=${used / limit} color=${used > limit * 0.9 ? 'var(--red)' : 'var(--on)'} height=${7}/><p class="small">Songs, previews, beats, pictures and files you share. The studio's own songs are on your phone and don't count.</p><//>
    <${Section} text="App"/><${MenuRow} text="Studio settings" g="Settings" about="Sound, latency, screen" arrow onClick=${studio.settings}/><${MenuRow} text="Premium and boosts" g="Rocket" arrow href="/store"/>
    ${!standalone() && (offer || isApple()) && html`<${MenuRow} text="Put Deivox on your Home Screen" g="Download" about="It opens full screen, like an app" tint="var(--on)" onClick=${install}/>`}
    <${Section} text="Help"/><${MenuRow} text="Report a problem" g="Info" about="Something broke, or isn't right" arrow href="/problem"/><${MenuRow} text="House rules" g="Shield" onClick=${() => beside('/rules')}/><${MenuRow} text="Privacy" g="Lock" about="What Deivox keeps about you, and what it doesn't" onClick=${() => beside('/privacy')}/><${MenuRow} text="Have something taken down" g="Flag" about="Copyright and abuse" onClick=${() => beside('/takedown')}/><${MenuRow} text="Credits and licenses" g="Heart" about=${`Version ${VERSION}`} arrow href="/credits"/>
    <div class="gap18"/><${MenuRow} text="Sign out" g="Leave" onClick=${() => (p.hasPassword ? ask('Sign out on this phone?', 'Your studio and your songs stay.', 'Sign out', session.signout, false) : ask('Sign out without a password?', "This account has none, so you couldn't get back in. Set one first.", 'Set a password', () => session.open('/password'), false))}/>
    <${MenuRow} text="Delete my account" g="Trash" color="#FF8A8F" onClick=${() => ask('Delete your account?', 'Your page, songs, beats, comments and messages are deleted for good. Nobody can bring them back. The songs in your studio stay on this phone.', 'Delete it all', session.deleteAccount)}/><div class="tail"/><//><//>`;
}
const size = (b) => (b >= 2 ** 30 ? `${(b / 2 ** 30).toFixed(1)} GB` : `${Math.floor(b / 1048576)} MB`);
export function SecurityPage() {
  useSession();
  const p = session.me, devices = useLoad('devices', async () => (await api.get('/v1/me/devices')).devices);
  return html`<${Page} title="Sign-in and safety"><${Scroll}><${MenuRow} text=${p.hasPassword ? 'Change the password' : 'Set a password'} g="Key" about=${p.hasPassword ? 'Every other phone is signed out' : "Without one you can't sign in anywhere else"} arrow tint=${p.hasPassword ? undefined : 'var(--warn)'} href="/password"/>
    <${MenuRow} text="Two-step sign-in" g="Shield" about="Six digits from an app on top of the password" detail=${p.twoStep ? 'On' : 'Off'} arrow href="/two-step"/>
    <${MenuRow} text="New recovery code" g="Refresh" about="Gets you back in if you lose the password. The old one stops working" onClick=${() => ask('Make a new recovery code?', 'The one you wrote down before stops working.', 'Make a new one', session.newRecoveryCode, false)}/>
    <${Section} text="Where you're signed in"/><${Ready} load=${devices} rows=${2}>${(l) => html`${l.map((d) => { const seen = ago(d.seen); return html`<div class="row" key=${d.id}><${Icon} g="Phone" color=${d.here ? 'var(--green)' : 'var(--dim)'}/><span class="grow"><span class="title">${d.device?.trim() || 'A phone'}</span><span class="small" style=${d.here ? 'color:var(--green)' : ''}>${d.here ? 'This phone' : `Last seen ${seen === 'now' ? 'just now' : seen}`}</span></span>${!d.here && html`<${TextAction} text="Sign out" color="#FF8A8F" onClick=${() => session.guarded(async () => { await api.delete(`/v1/me/devices/${d.id}`); devices.again(); session.say('Signed out there'); })}/>`}</div>`; })}
      ${l.length > 1 && html`<div class="pad col"><${Push} text="Sign out everywhere else" look="quiet" onClick=${() => ask('Sign out everywhere else?', 'Only this phone stays signed in.', 'Sign them out', () => session.guarded(async () => { await api.delete('/v1/me/devices'); devices.again(); session.say('Only this phone is signed in'); }))}/></div>`}`}<//><//><//>`;
}
export function NewPasswordPage() {
  useSession();
  const [one, setOne] = useState(''), [two, setTwo] = useState(''), [busy, setBusy] = useState(false);
  const go = async () => { setBusy(true); await session.guarded(async () => { await session.newPassword(one); session.back(); session.say('Set. Every other phone is signed out'); }); setBusy(false); };
  return html`<${Page} title=${session.me?.hasPassword === false ? 'Set a password' : 'New password'} close><${Scroll} className="form"><${PasswordInput} label="New password" value=${one} onInput=${setOne} fresh hint=${LONG}/><${PasswordInput} label="Once more" value=${two} onInput=${setTwo} fresh/>${two && one !== two && html`<p class="small" style="color:var(--warn)">They don't match yet.</p>`}<//>
    <div class="bottom"><${Push} text=${busy ? 'One moment' : 'Set it'} disabled=${busy || one.length < MIN_PASSWORD || one !== two} onClick=${go}/></div><//>`;
}
/** Turning on six digits from an authenticator app, or turning them off. */
export function TwoStepPage() {
  useSession();
  const on = !!session.me?.twoStep, [s, setS] = useState(null), [code, setCode] = useState('');
  return html`<${Page} title="Two-step sign-in"><${Scroll} className="form twostep"><span class=${cx('bigspot', on && 'good')}><${Icon} g=${on ? 'Check' : 'Shield'} size=${34}/></span>
    ${on ? html`<h2 class="h1 mid">It's on</h2><p class="dim mid">Signing in on a new phone asks for the password and six digits from your authenticator app. Your recovery code still gets you in if you lose the app.</p><${Push} text="Turn it off" look="quiet" onClick=${() => ask('Turn it off?', 'The password alone will be enough to get in.', 'Turn it off', () => session.guarded(async () => { await api.delete('/v1/me/two-step'); await session.refreshMe(); session.say("It's off"); }))}/>`
      : !s ? html`<h2 class="h2 mid">Even with your password, nobody gets in without your phone</h2><p class="dim mid">It uses any authenticator app: Google Authenticator, Aegis, Microsoft Authenticator or your password manager. You'll need one on this phone or another.</p><${Push} text="Set it up" onClick=${() => session.guarded(async () => setS(await api.post('/v1/me/two-step')))}/>`
      : html`<p class="title">1. Add Deivox to your authenticator app</p><${Push} text="Open my authenticator app" look="quiet" onClick=${() => { if (/^otpauth:/.test(s.link)) location.href = s.link; }}/><p class="small">Or type this key into it:</p><button type="button" class="secret" onClick=${() => { copy(s.secret); session.say('Copied'); }}>${s.secret.match(/.{1,4}/g).join(' ')}</button><p class="title">2. Type the six digits it shows</p><${Input} value=${code} onInput=${(x) => setCode(x.replace(/\D/g, ''))} placeholder="000000" max=${6} mode="numeric" autocomplete="one-time-code"/>
          <${Push} text="Turn it on" disabled=${code.length !== 6} onClick=${() => session.guarded(async () => { await api.put('/v1/me/two-step', { code }); await session.refreshMe(); setS(null); setCode(''); session.say('Two-step sign-in is on'); })}/>`}<//><//>`;
}
export function BlockedPage() {
  useSession();
  const load = useLoad(`blocked-${session.blockTurn}`, async () => (await api.get('/v1/me/blocks')).users);
  return html`<${Page} title="Blocked"><${Scroll}><${Ready} load=${load}>${(l) => (l.length ? l.map((p) => html`<${PersonRow} key=${p.handle} person=${p} follow=${false} trail=${html`<${TextAction} text="Unblock" onClick=${() => block(p.handle, false)}/>`}/>`) : html`<${Empty} g="Block" title="Nobody blocked" body="Block someone from their page and you won't see or hear each other."/>`)}<//><//><//>`;
}
/** The password again, before something that can't be taken back. */
session.askPassword = (then) => session.show(({ close }) => {
  const [p, set] = useState(''), [busy, setBusy] = useState(false), [wrong, setWrong] = useState(null);
  const go = async () => { if (!p || busy) return; setBusy(true); try { await session.confirm(p); close(); then(); } catch (e) { setWrong(session.trouble(e)); } setBusy(false); };
  return html`<${SheetBody} title="Your password" about="To make sure it's you."><div class="pad col"><${PasswordInput} label="Password" value=${p} onInput=${(x) => { set(x); setWrong(null); }} onDone=${go}/>${wrong && html`<p class="small" style="color:var(--red)">${wrong}</p>`}<${Push} text=${busy ? 'Checking' : 'Go on'} disabled=${busy || !p} onClick=${go}/></div><//>`;
});

// Paying, once it opens ------------------------------------------------------

const WARES = [['premium_monthly', 'Premium', '5 GB of space and a gold ring on your picture. It never buys judges, plays or places in the charts.'], ['boost_24h', 'Boost for a day', "A marked place in the Hot feed. Boosted plays don't count for the charts."], ['boost_72h', 'Boost for three days', 'The same, for longer.'], ['boost_7d', 'Boost for a week', 'The same, for a week.'], ['pro_review', 'A written review', 'An experienced reviewer writes at least 200 words about your song within seven days.']];
export function StoreScreen() {
  const load = useLoad('store', () => api.get('/v1/store'));
  return html`<${Page} title="Premium and boosts"><${Scroll} className="gaps"><${Ready} load=${load}>${(s) => html`${!s.enabled && html`<${Panel}><p class="title">Nothing is for sale yet</p><p class="dim">Everything in Deivox works without paying, and being heard never costs money: judges, one send to Hot a week, and more for credits you earn by judging.</p><//>`}
    ${WARES.map(([id, title, about]) => { const p = (s.products || []).find((x) => x.id === id); return p && html`<${Panel} key=${id}><p class="line"><span class="title grow">${title}</span>${p.suggestedPrice && html`<span class="title gold">${p.suggestedPrice}</span>`}</p><p class="small">${about}</p><//>`; })}`}<//><//><//>`;
}
