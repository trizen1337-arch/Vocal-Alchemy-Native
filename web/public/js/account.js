// Getting in, staying in and keeping others out.
import { html, useRef, useState, useEffect } from './vendor/preact.js';
import { useFeatures } from './quiet.js';
import { session, useSession, useLoad, keep, api, ago, copy, count, shortDay, longDay, ApiError, device } from './core.js';
import { moves, letMove } from './beat.js';
import { cx, Face, Icon, Push, TextAction, Page, Scroll, Input, Labeled, PasswordInput, Empty, Ready, Tag, MenuRow, SwitchRow, Section, Panel, Bar, ask, act, SheetBody } from './look.js';
import { PersonRow } from './cards.js';
import { block } from './actions.js';
import { dollars } from './shop.js';
import { MIN_PASSWORD, passwordKey } from './password.js';
import { studio } from './door.js';
import { useInstall, install, standalone, isApple } from './install.js';
import { VERSION } from './version.js';
import { useLessonsOn } from './lessons.js';

const handleHint = 'Your @name here. 3 to 20 letters, numbers or underscores, without spaces.';
const handleWrong = 'Only letters, numbers and underscores work, 3 to 20 of them. No spaces or dashes.';
/** The nearest handle to what was typed, like sots_the_artist for SotS the Artist. */
export const handleLike = (typed) => typed.normalize('NFKD').replace(/[\u0300-\u036f'’.]/g, '').toLowerCase().replace(/[^a-z0-9_]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 20).replace(/_+$/, '');
const handleNotEmail = 'A code belongs to a handle. Type your handle here, not your email.';
const signupField = { email_taken: 'mail', bad_email_code: 'mail', email_expired: 'mail', bad_handle: 'handle', handle_taken: 'handle', bad_invite: 'invite', invite_required: 'invite', bad_referral: 'referral', age_required: 'dateOfBirth' };
// Fixed categories only. Never include entered values or raw network errors.
function authMessage(e, operation) {
  if (e.code === 'google_expired') return 'Google sign-in expired. Start again. [DX-GOOGLE-EXPIRED]';
  if (e.status === 426 || e.code === 'update_app') return 'Update Deivox and sign in again. [DX-UPDATE]';
  if (!(e instanceof ApiError) || e.passing) {
    const kind = e.status === 0 ? 'NETWORK' : 'SERVICE';
    if (operation === 'JOIN') return `Could not confirm registration. Try signing in with the same handle before joining again. [DX-JOIN-${kind}]`;
    if (operation === 'RESET') return `Could not confirm reset. Try signing in with the new password before retrying. [DX-RESET-${kind}]`;
    if (operation === 'GOOGLE') return 'Check your connection and retry Google sign-in. [DX-GOOGLE]';
    return `Could not confirm sign-in. Check your connection and retry. [DX-LOGIN-${kind}]`;
  }
  return e.message || (operation === 'GOOGLE' ? 'Check your sign-in details.' : 'Check the form and retry.');
}
const LONG = `At least ${MIN_PASSWORD} characters. A few words in a row are hard to guess and easy to keep`;
/** Pages the server has: they open beside the app, not in it. */
export const beside = (path) => window.open(path, '_blank', 'noopener');
/** Joining, signing in, or getting back in with the code that was written down. */
export function AccountScreen({ params }) {
  // Somebody with an invitation is past choosing, and whoever was signed in here before comes back. Everybody else picks a way first.
  const [way, setWay] = useState(params?.get('invite') || params?.get('referral') ? 'join' : session.knownHere ? 'in' : 'pick'), [via, setVia] = useState(null), googleFlow = useState(null), [note, setNote] = useState('');
  const [f, set] = useState({ handle: '', name: '', invite: params?.get('invite') || '', referral: params?.get('referral') || '', password: '', confirm: '', code: '', dateOfBirth: '', email: '', mailCode: '', hereFor: 'both' });
  const [needCode, setNeed] = useState(false), [busy, setBusy] = useState(false), [wrong, setWrong] = useState(null);
  const [hasInvite, setHasInvite] = useState(!!params?.get('invite')), submitting = useRef(false);
  const on = (k) => (v) => { setWrong(null); set((o) => ({ ...o, [k]: v })); }, to = (w, by = null) => { setWay(w); setVia(by); setNote(''); setWrong(null); setNeed(false); set(o => ({ ...o, confirm: '', code: '' })); };
  const h = f.handle.trim().replace(/^@/, '').toLowerCase(), join = way === 'join', into = way === 'in', back = way === 'back', pick = way === 'pick';
  // Under 18 goes on with a username, whatever was picked. What they typed stays.
  const byName = (e) => { if (e.code !== 'young_password') return false; to('join'); setNote(e.message); set((o) => ({ ...o, email: '', mailCode: '' })); return true; };
  const ages = useFeatures().ages, enrollment = useLoad(join || pick ? 'enrollment' : null, () => api.get('/v1/enrollment'));
  // While joining is open to everybody the code is one box less, for whoever has none.
  const closed = enrollment.value ? !enrollment.value.open : !!enrollment.failed;
  const handleError = join && f.handle.trim() && !/^[a-z0-9_]{3,20}$/i.test(h) ? handleWrong : back && h.includes('@') ? handleNotEmail : null;
  const fieldError = (field) => wrong?.field === field ? wrong.message : null;
  const signupError = (e) => {
    if (byName(e)) return true;
    const field = join && signupField[e.code];
    if (!field) return false;
    setWrong({ field, message: e.message });
    return true;
  };
  const mismatch = !into && f.confirm && f.confirm !== f.password;
  // Said beside the button for as long as it is grey. Somebody on a phone doesn't see the boxes further up.
  const missing = [
    !h ? (into ? 'your handle or email' : 'a handle') : (h.length < 3 || handleError) && (join ? 'a handle with 3 to 20 letters, numbers or underscores' : 'your whole handle'),
    back && !f.code.trim() && 'the code',
    !f.password ? (into ? 'your password' : 'a password') : f.password.length < MIN_PASSWORD && `a password with at least ${MIN_PASSWORD} characters`,
    !into && f.password.length >= MIN_PASSWORD && f.confirm !== f.password && (f.confirm ? 'the same password in both boxes' : 'the password a second time, under Confirm password'),
    into && needCode && f.code.length < 6 && 'the six digits from your authenticator app',
    join && enrollment.value && closed && !f.invite.trim() && !f.referral.trim() && 'an invite code',
    join && !f.dateOfBirth && 'your whole date of birth',
  ].filter(Boolean);
  const ready = !missing.length, still = !ready && !busy && (!into || f.handle || f.password) && html`<p class="small mid" role="status" id="still-missing">Still missing: ${missing.join(', ')}.</p>`;
  const go = async () => {
    if (!ready || submitting.current) return;
    if (navigator.cookieEnabled === false) {
      setWrong({ message: 'Allow cookies for Deivox and retry. Your session needs a cookie. [DX-COOKIES]' });
      return;
    }
    submitting.current = true;
    setBusy(true); setWrong(null);
    try {
      if (join) await session.signup({ handle: h, name: f.name.trim(), invite: f.invite.trim(), referral: f.referral.trim(), password: f.password, dateOfBirth: f.dateOfBirth, hereFor: f.hereFor, ...(via === 'mail' && { email: f.email.trim().toLowerCase(), emailCode: f.mailCode }) }); else if (into) await session.login(h, f.password, f.code.trim()); else await session.claim(h, f.password, f.code.trim());
    } catch (e) {
      if (e.code === 'code_needed') setNeed(true);
      else if (!signupError(e)) {
        const field = ['bad_code', 'no_claim'].includes(e.code) ? 'code' : e.code === 'bad_login' ? 'handle' : null;
        setWrong({ field, message: authMessage(e, join ? 'JOIN' : back ? 'RESET' : 'LOGIN') });
      }
    } finally { submitting.current = false; setBusy(false); }
  };
  const links = html`<p class="rulelinks">${[['House rules', '/rules'], ['Privacy', '/privacy'], ['Takedowns', '/takedown']].map(([t, p]) => html`<a key=${p} href=${p} target="_blank" rel="noopener">${t}</a>`)}</p>
    <${TextAction} className="middle" text="Something isn't working" onClick=${() => session.open('/problem')}/>`;
  const google = (signup) => html`<${GoogleEntry} held=${googleFlow} available=${!busy && (!join || ready)} onSignupError=${signupError} onNew=${() => { to('join', 'google'); setNote('One more step: pick a handle, and a password for when Google isn’t around.'); }} signup=${signup}/>`;
  if (pick) return html`<div class="page account"><${Scroll}><div class="accountform joinways"><${Wordmark} width=${150}/>
    <h1 class="h1">Join Deivox</h1><p class="dim">Create. Connect. Be heard.</p>
    ${google(null)}
    ${enrollment.value?.email && html`<${Push} className="tall" look="quiet" icon="Mail" text="Continue with email" onClick=${() => to('mail')}/>`}
    <${Push} className="tall" icon="Person" text="Create a username-based account" onClick=${() => to('join')}/>
    <p class="small mid">Already a member?</p><${Push} className="tall" look="quiet" text="Sign in" onClick=${() => to('in')}/><${TextAction} className="middle" text="Recover your account" onClick=${() => to('back')}/>
    ${ages?.shelf && html`<${TextAction} className="middle" text="Hear songs without an account" onClick=${() => session.open('/shelf')}/>`}
    ${links}</div><//></div>`;
  if (way === 'mail') return html`<div class="page account"><${Scroll}><div class="accountform"><${Wordmark} width=${150}/><${MailStep} f=${f} on=${on} taken=${() => to('in')} young=${byName} byName=${() => to('join')} done=${() => to('join', 'mail')}/>
    <${TextAction} className="middle" text="Back" onClick=${() => to('pick')}/>${links}</div><//></div>`;
  return html`<div class="page account"><${Scroll}><form class="accountform" onSubmit=${(e) => { e.preventDefault(); go(); }}><${Wordmark} width=${150}/>
    <h1 class="h1">${join ? (f.hereFor === 'listen' ? 'Hear new artists first' : 'Get heard by people who write too') : into ? 'Good to see you' : 'Get back in'}</h1>
    <p class="dim">${join ? (f.hereFor === 'listen' ? 'Radio without ads, playlists, battles to vote on, and chats with the people behind the songs.' : 'Every song you post is judged without your name on it. Battle, collab and run with a crew.') : into ? 'Your studio works without this. Signing in is for the rest.' : 'With the recovery code you wrote down when you joined, or a reset code from the team.'}</p>
    ${note && html`<p class="small" role="status">${note}</p>`}${join && via === 'mail' && html`<p class="small">${f.email.trim()} is yours. You can sign in with it or with your handle.</p>${fieldError('mail') && html`<p class="wrong" role="alert">${fieldError('mail')} <${TextAction} text="Back to the code" onClick=${() => to('mail')}/></p>`}`}
    ${join && html`<${HereFor} value=${f.hereFor} onChange=${on('hereFor')}/>`}
    <${Labeled} label=${into ? "Handle or email" : "Handle"} value=${f.handle} onInput=${(v) => { on('handle')(v); setNeed(false); }} placeholder="yourname" max=${into ? 254 : 40} name="username" autocomplete="username" hint=${join ? handleHint : null} error=${handleError || fieldError('handle')} errorId="signup-handle-error"/>
    ${join && handleError && handleLike(f.handle).length >= 3 && html`<${TextAction} text=${`Use ${handleLike(f.handle)}`} onClick=${() => on('handle')(handleLike(f.handle))}/>`}
    ${join && html`<${Labeled} label=${f.hereFor === 'listen' ? 'Name' : 'Artist name'} value=${f.name} onInput=${on('name')} placeholder=${f.hereFor === 'listen' ? 'How people see you' : "How it's written on a cover"} max=${40} capitals hint="Optional display name. Spaces and punctuation are welcome."/>`}${back && html`<${Labeled} label="Code" value=${f.code} onInput=${on('code')} placeholder="XXXX-XXXX-XXXX-XXXX" max=${40} error=${fieldError('code')} errorId="claim-code-error"/>`}
    <${PasswordInput} label=${back ? 'New password' : 'Password'} value=${f.password} onInput=${on('password')} fresh=${!into} hint=${into ? null : LONG} onDone=${into ? go : null}/>
    ${!into && html`<${Labeled} label="Confirm password" type="password" autocomplete="new-password" max=${128} value=${f.confirm} onInput=${on('confirm')} error=${mismatch ? 'Passwords differ. Type the same password in both fields.' : null} errorId="confirm-error"/>`}
    ${into && needCode && html`<${Labeled} label="Six digits" value=${f.code} onInput=${(x) => on('code')(x.replace(/\D/g, ''))} placeholder="From your authenticator app" max=${6} mode="numeric" autocomplete="one-time-code" error=${fieldError('code')} errorId="two-step-error"/>`}
    ${join && html`${closed || hasInvite || f.invite || fieldError('invite') ? html`<${Labeled} label="Invite code" value=${f.invite} onInput=${on('invite')} placeholder="From whoever told you" max=${16} hint=${closed ? 'Deivox is invite-only for now' : 'Optional'} error=${fieldError('invite')} errorId="signup-invite-error"/>`
      : enrollment.value && html`<${TextAction} text="I have an invite code" onClick=${() => setHasInvite(true)}/>`}
      ${(enrollment.value?.referrals || f.referral || fieldError('referral')) && html`<${Labeled} label="Referral code" hint="Optional" value=${f.referral} onInput=${on('referral')} max=${16} error=${fieldError('referral')} errorId="signup-referral-error"/>`}
      ${/^R-[0-9A-F]{14}$/i.test(f.referral) && html`<a class="small" href=${`deivox://referral/${f.referral}`}>Continue in the Android app</a>`}
      <${Birthday} value=${f.dateOfBirth} onInput=${on('dateOfBirth')} error=${fieldError('dateOfBirth')}/>`}
    ${wrong && !wrong.field && html`<p class="wrong" role="alert">${wrong.message}</p>`}
    ${wrong?.field === 'dateOfBirth' && ages?.shelf && html`<${Push} text="Hear songs without an account" look="quiet" onClick=${() => session.open('/shelf')}/>`}
    ${still}${!(join && via === 'google') && html`<${Push} type="submit" className="tall" text=${busy ? 'One moment' : join ? 'Join' : into ? 'Sign in' : 'Set the password and sign in'} disabled=${!ready || busy}/>`}
    ${!back && via !== 'mail' && google(join ? async () => ({
      handle: h, displayName: f.name.trim(), inviteCode: f.invite.trim(), referralCode: f.referral.trim(), dateOfBirth: f.dateOfBirth, hereFor: f.hereFor,
      key: await passwordKey(h, f.password), device: device(),
    }) : null)}
    ${join ? html`<${Push} text="I have an account" look="quiet" onClick=${() => to('in')}/><${TextAction} className="middle" text="Back" onClick=${() => to('pick')}/>` : into ? html`<${Push} text="Join instead" look="quiet" onClick=${() => to('pick')}/><${TextAction} className="middle" text="I lost my password" onClick=${() => to('back')}/>` : html`<${TextAction} className="middle" text="Back to signing in" onClick=${() => to('in')}/>`}
    ${join && html`<p class="tiny mid">Your password never leaves this phone; only a scrambled key made from it does.</p><p class="tiny mid">You’ll be asked to accept the house rules before posting.</p>`}
    ${links}</form><//></div>`;
}
/**
 * A birthday typed as numbers. A phone's own calendar can't be typed in, and it starts at today, a long way from
 * any birthday. Goes out as 2012-04-27, or empty while it isn't a whole day. Kept nowhere.
 */
export function typedDay(text) {
  const iso = /^(\d{4})-(\d\d)-(\d\d)$/.exec(text.trim()), ends = /\D$/.test(text);
  // 4/27/2012 counts as well as 04272012, where what doesn't fit one part goes on in the next.
  const [m = '', day = '', y = ''] = iso ? [iso[2], iso[3], iso[1]] : text.split(/\D+/).filter(Boolean).slice(0, 3).reduce((out, part, i) => {
    let rest = part;
    for (let k = i; k < 3 && rest; k++) { const room = k < 2 ? 2 : 4; rest = (out[k] ?? '') + rest; out[k] = rest.slice(0, room); rest = rest.slice(room); }
    return out;
  }, []);
  const at = new Date(Date.UTC(+y, +m - 1, +day)), whole = y.length === 4 && +y >= 1900 && at.getUTCMonth() === +m - 1 && at.getUTCDate() === +day;
  return {
    shown: [m, day, y].filter(Boolean).join('/') + (ends && m && !y ? '/' : ''),
    day: whole ? `${y}-${m.padStart(2, '0')}-${day.padStart(2, '0')}` : '',
    at: whole ? at : null,
    wrong: !whole && (y.length === 4 || +m > 12 || +day > 31),
  };
}
function Birthday({ value, onInput, error }) {
  const [text, setText] = useState(value || ''), d = typedDay(text), said = error || (d.wrong ? 'There is no such day. Type the month first, then the day, then the year.' : null);
  return html`<${Labeled} label="Date of birth" value=${d.shown} placeholder="MM/DD/YYYY" mode="numeric" max=${10} error=${said} errorId="signup-date-error"
    hint=${d.at ? d.at.toLocaleDateString('en-US', { timeZone: 'UTC', year: 'numeric', month: 'long', day: 'numeric' }) : 'Month, day, year, like 04/27/2001'}
    onInput=${(v) => { setText(v); onInput(typedDay(v).day); }}/>`;
}
/** An address and a birthday, then the code from the mail. The birthday comes first because under 18 no address is kept (emailJoin.js on the server). */
function MailStep({ f, on, done, taken, young, byName }) {
  const [sent, setSent] = useState(false), [busy, setBusy] = useState(false), [wrong, setWrong] = useState(null), email = f.email.trim().toLowerCase();
  const go = (block) => async () => { setBusy(true); setWrong(null); try { await block(); } catch (e) { if (!young(e)) setWrong({ taken: e.code === 'email_taken', full: e.code === 'mail_full', message: authMessage(e, 'JOIN') }); } finally { setBusy(false); } };
  const send = go(async () => { await api.post('/v1/email/start', { email, dateOfBirth: f.dateOfBirth }); on('mailCode')(''); setSent(true); });
  const check = go(async () => { await api.post('/v1/email/check', { email, emailCode: f.mailCode }); done(); });
  return html`<h1 class="h1">${sent ? 'Look in your mail' : 'Join with your email'}</h1>
    ${sent ? html`<p class="dim">We sent six digits to ${email}. They work for 15 minutes. The mail can land in your spam folder.</p>
      <${Labeled} label="Six digits from the mail" value=${f.mailCode} onInput=${(x) => on('mailCode')(x.replace(/\D/g, ''))} max=${6} mode="numeric" autocomplete="one-time-code"/>`
    : html`<${Labeled} label="Email" type="email" placeholder="you@example.com" value=${f.email} onInput=${on('email')} max=${254} autocomplete="email"/>
      <${Birthday} value=${f.dateOfBirth} onInput=${on('dateOfBirth')}/>`}
    ${wrong && html`<p class="wrong" role="alert">${wrong.message}</p>`}${wrong?.taken && html`<${Push} text="Sign in" look="quiet" onClick=${taken}/>`}${wrong?.full && html`<${Push} className="tall" text="Join with a username" onClick=${byName}/>`}
    ${sent ? html`<${Push} className="tall" text="Next" disabled=${busy || f.mailCode.length !== 6} onClick=${check}/><${TextAction} className="middle" text="Send a new one" onClick=${busy ? undefined : send}/>`
    : html`<${Push} className="tall" text=${busy ? 'One moment' : 'Send me a code'} disabled=${busy || !f.dateOfBirth || !/^\S+@\S+\.\S+$/.test(email)} onClick=${send}/>`}`;
}
/** What brings somebody here. It decides what the app shows first, and Settings changes it. */
const HERE_FOR = [['listen', 'Listener', 'A simpler app: listen, vote and chat, without the studio. You can change this in Settings.'], ['make', 'Artist', 'The studio, beats, battles and your own page.'], ['both', 'Both', 'Everything Deivox has.']];
const HereFor = ({ value, onChange }) => html`<div class="labeled" role="radiogroup" aria-label="What are you here as?"><span class="small">What are you here as?</span><div class="herefor">${HERE_FOR.map(([id, name]) => html`<button type="button" role="radio" key=${id} aria-checked=${value === id} class=${value === id ? 'on' : ''} onClick=${() => onChange(id)}>${name}</button>`)}</div><span class="tiny">${HERE_FOR.find((x) => x[0] === value)[2]}</span></div>`;
/** The name as the app draws it. */
export const Wordmark = ({ width = 150 }) => html`<img class="wordmark" src="/icons/wordmark.svg" width=${width} alt="Deivox"/>`;

// Settings -------------------------------------------------------------------

export function SettingsPage() {
  useSession();
  const [, redraw] = useState(0), p = session.me, offer = useInstall(), him = useLoad('barvis', () => api.get('/v1/barvis')).value, quiet = useLoad('quiet', () => api.get('/v1/quiet')).value, lessons = useLessonsOn();
  const set = (body) => act(async () => { session.me = (await api.patch('/v1/me', body)).user; session.emit(); });
  const used = p.storageUsed || 0, limit = Math.max(1, p.storageLimit || 0);
  return html`<${Page} title="Settings"><${Scroll}>${!p.hasPassword && html`<button type="button" class="warning" onClick=${() => session.open('/password')}><${Icon} g="Key" size=${26}/><span class="grow"><b class="title">Your account has no password</b><span class="small">If you lose this phone or uninstall the app, you're locked out. Set one now.</span></span><${Icon} g="Right" size=${20}/></button>`}
    <${Section} text="You"/><${MenuRow} text="Your page" g="Person" about="Picture, name, motto, links" arrow href="/edit-page"/>${p.titlesOn && html`<${MenuRow} text="Titles" g="Award" about="What you've earned, and what you wear" arrow href="/titles"/>`}<${MenuRow} text="Sign-in and safety" g="Shield" about=${p.twoStep ? 'Two-step sign-in is on' : 'Password, two-step sign-in, devices'} arrow href="/security"/>
    <${SwitchRow} text="Listener mode" on=${p.hereFor === 'listen'} about="A simpler app without the studio. Nothing is deleted, and you can switch back anytime" g="Headphones" onChange=${(x) => set({ hereFor: x ? 'listen' : 'both' })}/>
    <${SwitchRow} text="Show when I'm around" on=${!p.hideOnline} about="The green dot on your picture" g="Eye" onChange=${(x) => set({ hideOnline: !x })}/><${SwitchRow} text="Take messages from anyone" on=${p.messagesFrom === 'requests'} about="First messages wait as requests. Off, only people you follow back can write" g="Chat" onChange=${(x) => set({ messagesFrom: x ? 'requests' : 'connected' })}/>
    ${!session.listener && html`<${SwitchRow} text="Others can send my songs to Hot" on=${p.othersMaySend !== false} about="With their own free sends or credits. You hear who it was" g="Rocket" onChange=${(x) => set({ othersMaySend: x })}/>`}
    <${SwitchRow} text="Covers move with the music" on=${moves()} about="On this device" g="Disc" onChange=${(x) => { letMove(x); redraw((n) => n + 1); }}/>
    ${!session.listener && html`<${SwitchRow} text="Barvis can suggest me" on=${p.suggestMe !== false} about="When somebody looks for people to make a song with. They see one of your songs, and he writes to nobody" g="Follow" onChange=${(x) => set({ suggestMe: x })}/>`}
    ${him?.here && !session.listener && html`<${SwitchRow} text="Barvis listens to my songs" on=${!p.barvisOff} about="Automatic feedback. Off, he leaves all of them alone, and what he said is hidden" g="Ear" onChange=${(x) => set({ barvisOff: !x }).then(() => { for (const k of [...session.kept.keys()]) if (k.startsWith('barvis')) session.kept.delete(k); })}/>`}
    ${quiet?.on && quiet.invited && html`<${MenuRow} text="Quiet pages" g="Lock" about="Songs only people with your link can hear" arrow href="/quiet"/>`}<${MenuRow} text="Blocked people" g="Block" arrow href="/blocked"/>
    <${Section} text="Space"/><${Panel}><p class="line"><span class="title grow">${size(used)} of ${size(limit)}</span>${p.premium && html`<${Tag} text="Member" color="var(--warn)"/>`}</p><${Bar} value=${used / limit} color=${used > limit * 0.9 ? 'var(--red)' : 'var(--on)'} height=${7}/><p class="small">Songs, previews, beats, pictures and files you share. The studio's own songs are on your phone and don't count.</p><//>
    <${Section} text="App"/>${!session.listener && html`<${MenuRow} text="Studio settings" g="Settings" about="Sound, latency, screen" arrow onClick=${studio.settings}/>`}<${MenuRow} text="Membership" g="Star" about="More sends to Hot, more space" detail=${p.memberUntil && `Until ${shortDay(p.memberUntil)}`} arrow href="/membership"/>
    ${!standalone() && (offer || isApple()) && html`<${MenuRow} text="Put Deivox on your Home Screen" g="Download" about="It opens full screen, like an app" tint="var(--on)" onClick=${install}/>`}
    ${device().startsWith('Android') && html`<${MenuRow} text="Get the Android app" g="Phone" about="The studio at full speed, with your account" arrow href="/get"/>`}
    <${Section} text="Help"/>${lessons && html`<${MenuRow} text="Lessons" g="Help" about="How to use Deivox, in pictures" arrow href="/lessons"/>`}<${MenuRow} text="Android beta" g="Info" href="/beta"/><${MenuRow} text="Report a problem" g="Info" about="Something broke, or isn't right" arrow href="/problem"/><${MenuRow} text="House rules" g="Shield" onClick=${() => beside('/rules')}/>${p.rulesAccepted !== undefined && (p.rulesAccepted
      ? html`<${MenuRow} text="Take back my agreement" g="Block" about="You agreed to the house rules. Without that you can't post" onClick=${() => ask('Take back your agreement?', "You can't post, comment or send messages until you agree to the house rules again. What you already posted stays.", 'Take it back', () => act(async () => { await api.delete('/v1/me/rules'); session.me = { ...session.me, rulesAccepted: false }; session.emit(); session.say("Taken back. You can't post until you agree again"); }))}/>`
      : html`<${MenuRow} text="Agree to the house rules" g="Check" about="You need to before you can post" onClick=${session.askForRules}/>`)}<${MenuRow} text="Privacy" g="Lock" about="What Deivox keeps about you, and what it doesn't" onClick=${() => beside('/privacy')}/><${MenuRow} text="Have something taken down" g="Flag" about="Copyright and abuse" onClick=${() => beside('/takedown')}/><${MenuRow} text="Credits and licenses" g="Heart" about=${`Version ${VERSION}`} arrow href="/credits"/>
    <div class="gap18"/><${MenuRow} text="Sign out" g="Leave" onClick=${() => (p.hasPassword ? ask('Sign out on this phone?', 'Your studio and your songs stay.', 'Sign out', session.signout, false) : ask('Sign out without a password?', "This account has none, so you couldn't get back in. Set one first.", 'Set a password', () => session.open('/password'), false))}/>
    <${MenuRow} text="Delete my account" g="Trash" color="#FF8A8F" onClick=${() => ask('Delete your account?', 'Your page, songs, beats, comments and messages are deleted for good. Nobody can bring them back. The songs in your studio stay on this phone.', 'Delete it all', session.deleteAccount)}/><div class="tail"/><//><//>`;
}
const size = (b) => (b >= 2 ** 30 ? `${(b / 2 ** 30).toFixed(1)} GB` : `${Math.floor(b / 1048576)} MB`);
export const GOOGLE_OVER = ['google_cancelled', 'google_expired'];
function GoogleEntry({ available = true, signup = null, link = false, onChanged = () => {}, onSignupError = () => false, onNew = null, held }) {
  const status = useLoad(link ? 'google-link-status' : 'google-availability', () => api.get('/v1/google'));
  const enabled = status.value?.enabled && (!link || status.value.canLink);
  // Joining keeps it, because its screens come and go while Google is open.
  const own = useState(null), [flow, setFlow] = held ?? own, [busy, setBusy] = useState(false);
  const [error, setError] = useState(''), [code, setCode] = useState(''), [needCode, setNeedCode] = useState(false);
  // What was wrong was about the other one of joining and signing in.
  useEffect(() => setError(''), [!!signup]);
  const unlink = link && status.value?.linked && html`<${MenuRow} text="Unlink Google sign-in" g="Lock" onClick=${() => session.guarded(async () => {
    await api.delete('/v1/me/google'); status.again(); onChanged(); session.say('Google sign-in unlinked');
  })}/>`;
  if (!enabled) return unlink || null;
  const start = async () => {
    if (navigator.cookieEnabled === false) {
      setError('Allow cookies for Deivox and retry. Your session needs a cookie. [DX-COOKIES]');
      return;
    }
    setBusy(true); setError('');
    try {
      if (link) await session.guarded(async () => setFlow(await api.post('/v1/google/start', { link })));
      else setFlow(await api.post('/v1/google/start', { link }));
    }
    catch (e) { setError(authMessage(e, 'GOOGLE')); }
    finally { setBusy(false); }
  };
  const finish = async () => {
    setBusy(true); setError('');
    try {
      const result = await api.post('/v1/google/finish', {
        state: flow.state, poll: flow.poll, code, device: device(), signup: signup ? await signup() : undefined,
      });
      if (result.pending) setError('Finish in the Google tab, then try again.');
      else if (result.signupRequired) onNew();
      else {
        if (link && !result.linked) throw new ApiError(502, 'incomplete', 'Incomplete Google response');
        setFlow(null);
        if (link) { status.again(); onChanged(); session.say('Google sign-in linked'); }
        else {
          if (signup && result.user && result.recoveryCode) session.sayGrown();
          session.arrive(result);
        }
      }
    } catch (e) {
      if (e.code === 'code_needed') setNeedCode(true);
      // Choosing an account at Google can take longer than a typed password counts for.
      else if (link && e.code === 'confirm_first') session.askPassword(finish);
      else if (!signup || !onSignupError(e)) {
        // Nothing is left to finish: back to where it starts.
        if (GOOGLE_OVER.includes(e.code)) { setFlow(null); setNeedCode(false); setCode(''); }
        setError(authMessage(e, signup ? 'JOIN' : 'GOOGLE'));
      }
    } finally { setBusy(false); }
  };
  return html`<div class="barvisways">
    ${unlink}
    ${flow ? html`<a class="push quiet" href=${flow.url} target="_blank" rel="noopener noreferrer">Open Google</a>
      ${needCode && html`<${Labeled} label="Authenticator code" value=${code} onInput=${setCode} max=${6}/>`}
      <${Push} look="quiet" text="Finish Google sign-in" disabled=${busy || !available} onClick=${finish}/>
      <${TextAction} text="Cancel Google sign-in" onClick=${() => { setFlow(null); setNeedCode(false); setCode(''); setError(''); }}/>`
      : html`<${Push} look="quiet" text=${link ? (status.value?.linked ? 'Verify Google email' : 'Link Google sign-in') : 'Continue with Google'} disabled=${busy || !available} onClick=${start}/>`}
    ${error && html`<p role="status" class="small">${error}</p>`}
  </div>`;
}

function EmailIdentity({ identity }) {
  const [password, setPassword] = useState(''), [error, setError] = useState(''), [busy, setBusy] = useState(false);
  const value = identity.value;
  if (!value || (!value.verifiedEmail && !value.canVerifyEmail)) return null;
  const enable = async () => {
    setBusy(true); setError('');
    try {
      await session.enableEmailSignIn(value.verifiedEmail, password);
      setPassword(''); identity.again();
    } catch (e) { setError(e.message); }
    finally { setBusy(false); }
  };
  return html`<${Section} text="Email sign-in"/>
    ${!value.verifiedEmail ? html`<p class="small">Link or verify a Gmail or Google Workspace account to add a verified email.</p>` : html`
      <p class="small">${value.verifiedEmail}</p>
      ${value.emailSignIn ? html`<p class="small">You can sign in with this email and your Deivox password.</p>` : html`
        <${PasswordInput} label="Current password" value=${password} onInput=${setPassword}/>
        <${Push} text="Enable email sign-in" disabled=${busy || !password} onClick=${enable}/>`}
      <${MenuRow} text="Remove verified email" g="Close" onClick=${() => session.guarded(async () => {
        await api.delete('/v1/me/email'); setPassword(''); identity.again();
      })}/>`}
    ${error && html`<p role="alert" class="small">${error}</p>`}`;
}

export function SecurityPage() {
  const identity = useLoad('my-identity', () => api.get('/v1/me/identity'));
  useSession();
  const p = session.me, devices = useLoad('devices', async () => (await api.get('/v1/me/devices')).devices);
  return html`<${Page} title="Sign-in and safety"><${Scroll}><${GoogleEntry} link onChanged=${() => identity.again()}/><${EmailIdentity} identity=${identity}/><${MenuRow} text=${p.hasPassword ? 'Change the password' : 'Set a password'} g="Key" about=${p.hasPassword ? 'Every other phone is signed out' : "Without one you can't sign in anywhere else"} arrow tint=${p.hasPassword ? undefined : 'var(--warn)'} href="/password"/>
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

// Membership -----------------------------------------------------------------

/** What a member has, and what everyone has, in words. Nothing for what a newer server made up. */
const GIVES = {
  sends: (g) => [`${count(g.to, 'free send')} to Hot a week`, `Everyone has ${g.from}`, 'Fire'], space: (g) => [`${Math.floor(g.to / 2 ** 30)} GB for what you post`, `Everyone has ${Math.floor(g.from / 2 ** 30)} GB`, 'Upload'],
  uploads: (g) => [`Up to ${g.to} songs a day`, `Everyone can post ${g.from}`, 'Music'], checkin: () => ['Double credits for checking in', null, 'Calendar'], barvis: (g,m) => [`Up to ${g.to} short Barvis reviews per day`, `Barvis also includes ${count(m.memberFullPerWeek ?? 1, "full review")} every 7 days. Everyone gets feedback on their first song.`, 'Ear'], ring: () => ['A gold ring with your own sound wave', 'Around your picture, wherever people see it', 'Star'],
};
const EARNS = {
  judge: (e) => ['Judge a song', `Up to ${e.most} a day`, 'Gem', '/judge'], helpful: () => ['An artist finds your words helpful', null, 'Comment', '/judge'],
  contest: (e) => ['Win a contest', `Second and third get some too, and ${e.least} go to everyone who was judged`, 'Trophy', '/contests'], battle: (e) => ['Win a battle', `Up to ${e.most} a day`, 'Battle', '/battles'],
  chart: () => ["Top the week's chart", 'Second and third get some too', 'Chart', '/charts/songs'], beatday: () => ['Win the beat of the day', 'Second and third get some too', 'Beat', '/beatday'],
  clash: () => ['Win the crew clash', 'For everyone in the crew', 'Group', '/charts/crews'], beatUsed: () => ['An artist makes a song on your beat', 'Once for each artist', 'Disc', '/post-beat'],
  friend: () => ['A friend you invited posts a first song', null, 'Follow', '/career'], week: () => ["Finish the week's tasks", null, 'Check', '/career'], checkin: () => ['Check in seven days in a row', 'Less on the days before', 'Calendar', '/career'],
};
const Line = ({ text, about, g, trail, to }) => html`<div class=${`row ${to ? 'press' : ''}`} onClick=${to && (() => session.open(to))}><span class="spot small-spot"><${Icon} g=${g} size=${19} color="var(--warn)"/></span><span class="grow"><span class="title">${text}</span>${about && html`<span class="small">${about}</span>`}</span>${trail && html`<span class="title gold">${trail}</span>`}</div>`;
export function MembershipPage() {
  // Whether there is something to buy as well. Only here on the website.
  const shop = useLoad('shop', () => api.get('/v1/shop')).value;
  const load = useLoad('membership', async () => (await api.get('/v1/membership')).membership);
  return html`<${Page} title="Membership"><${Scroll}><${Ready} load=${load}>${(m) => {
    const w = m.week;
    const you = html`<div class="yourring"><${Face} person=${{ ...session.me, online: false, member: true }} size=${84}/><p class="small">${m.until ? 'Your ring. The wave around it is drawn from your handle, so nobody else has it.' : 'This ring would be yours. The wave around it is drawn from your handle, so nobody else has it.'}</p></div>`;
    return html`<div class="inset"><div class="wealth col">${you}${m.until ? html`<h1 class="h1">You're a member</h1><p class="dim">Until ${longDay(m.until)}. What you've posted stays when it ends.</p>` : html`<h1 class="h1">More room on Deivox</h1><p class="dim">You pay for it with credits, and you earn those by taking part.</p>`}
        ${shop?.open && !shop.renews?.on && html`<${Push} look="fame" icon="Star" text=${`Be a member for ${dollars(shop.member.cents)} a month`} onClick=${() => session.open('/shop')}/>`}
        ${w.open && html`${[m.month, w].filter(Boolean).map((x, i) => html`<${Push} key=${x.days} look=${i || (shop?.open && !shop.renews?.on) ? 'quiet' : 'fame'} icon="Star" disabled=${m.credits < x.credits} text=${m.until ? `Another ${count(x.days, 'day')} for ${x.credits} credits` : `${count(x.days, 'day')} for ${x.credits} credits`} onClick=${() => ask(`Spend ${x.credits} credits?`, `You'll have ${m.credits - x.credits} left.`, 'Be a member', () => act(async () => { await api.post('/v1/membership', { with: 'credits', days: x.days }); load.again(); session.refreshMe(); session.say("You're a member"); }), false)}/>`)}<p class="small">You have ${count(m.credits, 'credit')}. ${shop?.open && html`<a class="accent" href="/shop">Get more</a>`}</p>`}</div></div>
      <${Section} text="What members get"/>${m.gives.filter((g) => GIVES[g.id]).map((g) => { const [text, about, icon] = GIVES[g.id](g,m); return html`<${Line} key=${g.id} text=${text} about=${about} g=${icon}/>`; })}
      <${Section} text="The same for everyone"/><${Panel}><p>Ratings, charts, wins and crowns. Neither membership nor credits can buy them.</p><p class="dim">Recording, your own beats, every effect, exports and saving are free.</p><//>
      <${Section} text="What credits are for"/><${Line} text="A review by the team" about="A person hears your song and writes to you about it. Under Get feedback on your song" g="Shield"/><${Line} text="A judge session" about="So many judges within three days, or credits back. In the menu of your song" g="Gem"/><${Line} text="A boost in Hot" about="When your free send for the week is used. For your song or somebody else's" g="Rocket"/><${Line} text="Membership for somebody else" about="In the menu on their page" g="Star"/><${Line} text="Extra listens" about="One credit, one more judge" g="Headphones"/>
      <${Section} text="How to earn credits"/>${m.earns.filter((e) => EARNS[e.id]).map((e) => { const [text, about, icon, to] = EARNS[e.id](e); return html`<${Line} key=${e.id} text=${text} about=${about} g=${icon} trail=${`+${e.credits}`} to=${to}/>`; })}<div class="tail"/>`;
  }}<//><//><//>`;
}
