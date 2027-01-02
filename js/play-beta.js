import { html, useState } from './vendor/preact.js';
import { api, session, useLoad, useSession } from './core.js';
import { GOOGLE_OVER } from './account.js';
import { Labeled, MenuRow, Page, Panel, Push, Ready, Scroll, Section } from './look.js';

const next = {
  pending: 'Your request is waiting for owner approval.',
  approved: 'Approved. Wait for confirmation that you were added in Google Play Console.',
  enrolled: 'Your access was confirmed. Open the link with the same Google account.',
  declined: 'This request was declined.',
  withdrawn: 'You withdrew from the Android beta.',
  waitlisted: 'You are on the waitlist.',
};

function PlayQueue({ queue }) {
  const [email, setEmail] = useState(''), [fromInventory, setFrom] = useState(false);
  const [capacity, setCapacity] = useState(null), [external, setExternal] = useState(null);
  const send = (action, fields) => session.guarded(async () => {
    await api.post('/v1/play-beta/manage', { action, ...fields });
    await queue.again();
  });
  return html`<${Ready} load=${queue}>${({ pool, entries }) => html`
    <${Section} text="Play Console queue"/>
    <${Panel}>
      <p>Reconcile existing Play testers before approving requests. Count testers without a listed entry in External seats.</p>
      <${Labeled} label="Tester capacity" value=${String(capacity ?? pool.capacity)} onInput=${setCapacity} mode="numeric"/>
      <${Labeled} label="External seats" value=${String(external ?? pool.external_seats)} onInput=${setExternal} mode="numeric"/>
      <${Push} text="Save reconciled capacity" onClick=${() => send('inventory', {
        capacity: Number(capacity ?? pool.capacity), externalSeats: Number(external ?? pool.external_seats), inventoryReady: true,
      })}/>
      <a class="push quiet" href="/v1/play-beta/export" download>Export approved addresses</a>
      <${Labeled} label="Email already added in Play Console" value=${email} onInput=${setEmail}/>
      <label><input type="checkbox" checked=${fromInventory} onChange=${e => setFrom(e.target.checked)}/> Already counted in External seats</label>
      <${Push} text="Confirm manual enrollment" disabled=${!email} onClick=${() => send('manual', {
        email, fromInventory, confirmed: true,
      })}/>
    <//>
    ${entries.map(e => html`<${Panel} key=${e.email}>
      <p><strong>${e.email}</strong> · ${e.status}${e.holds_seat ? ' · Seat reserved' : ''}</p>
      ${['pending', 'waitlisted'].includes(e.status) && html`
        <${Push} text="Approve if a seat is available" onClick=${() => send('approve', { email: e.email })}/>
        <${Push} text="Decline" look="quiet" onClick=${() => send('decline', { email: e.email })}/>`}
      ${e.status === 'pending' && html`<${Push} text="Waitlist" look="quiet" onClick=${() => send('waitlist', { email: e.email })}/>`}
      ${e.status === 'approved' && html`<${Push} text="Confirm added in Play Console" onClick=${() => send('enroll', { email: e.email, confirmed: true })}/>`}
      ${['approved', 'enrolled'].includes(e.status) && html`<${Push} text="Mark withdrawn" look="quiet" onClick=${() => send('withdraw', { email: e.email })}/>`}
      ${e.status === 'withdrawn' && e.holds_seat && html`<${Push} text="Confirm absent from Play Console" onClick=${() => send('release', { email: e.email, confirmed: true })}/>`}
    <//>`)}
  `}<//>`;
}

export function PlayBetaPage() {
  useSession();
  const status = useLoad('my-play-beta', () => api.get('/v1/play-beta'));
  const queue = useLoad(status.value?.owner ? 'play-beta-queue' : null, () => api.get('/v1/play-beta/manage'));
  const google = useLoad('google-availability', () => api.get('/v1/google')).value;
  const [consent, setConsent] = useState(false), [birthday, setBirthday] = useState('');
  const [flow, setFlow] = useState(null), [busy, setBusy] = useState(false), [message, say] = useState('');
  const submit = async action => {
    setBusy(true); say('');
    try {
      if (action === 'start') setFlow(await api.post('/v1/google/start', { beta: true, consent }));
      else if (action === 'withdraw') { await api.post('/v1/play-beta/withdraw', {}); await status.again(); }
      else {
        const result = await api.post('/v1/google/finish', { state: flow.state, poll: flow.poll, consent, dateOfBirth: birthday });
        if (result.pending) say('Finish in the Google tab, then try again.');
        else { setFlow(null); setBirthday(''); await status.again(); }
      }
    } catch (e) { if (GOOGLE_OVER.includes(e.code)) setFlow(null); say(e.message); }
    finally { setBusy(false); }
  };
  return html`<${Page} title="Android beta"><${Scroll} className="gaps"><${Ready} load=${status}>${data => {
    const state = data.application?.status;
    return html`
      <${Panel}>
        <p>Google Play testing is optional. Browser, Windows, APK and Studio access are separate.</p>
        ${state && html`<p role="status"><strong>${state}</strong> · ${next[state]}</p>`}
        ${data.application?.email && html`<p>${data.application.email}</p>`}
        ${data.optIn && html`<a class="push main" href=${data.optIn} target="_blank" rel="noopener">Join on Google Play</a>`}
        ${!state || state === 'withdrawn' ? html`
          ${data.needsBirthday && html`<label>Date of birth <input class="input" type="date" value=${birthday} onInput=${e => setBirthday(e.target.value)}/></label>`}
          <label><input type="checkbox" checked=${consent} onChange=${e => setConsent(e.target.checked)}/> Use my verified Google email for the Android testing list.</label>
          ${flow ? html`<a class="push quiet" href=${flow.url} target="_blank" rel="noopener noreferrer">Open Google</a>
            <${Push} text="Finish beta request" disabled=${busy || !consent} onClick=${() => submit('finish')}/>
            <${Push} text="Start over" look="quiet" disabled=${busy} onClick=${() => setFlow(null)}/>`
            : html`<${Push} text="Request Android beta access" disabled=${busy || !consent || !google?.enabled || (data.needsBirthday && !birthday)} onClick=${() => submit('start')}/>`}
          ${google && !google.enabled && html`<p>Google verification is unavailable right now.</p>`}`
          : state !== 'declined' && html`<${Push} text="Withdraw beta request" look="quiet" disabled=${busy} onClick=${() => submit('withdraw')}/>`}
        ${message && html`<p role="alert">${message}</p>`}
      <//>
      ${data.owner && html`<${Panel}><${Push} text="Unlock owner queue" onClick=${() => session.guarded(async () => { await api.get('/v1/play-beta/manage'); await queue.again(); })}/><//><${PlayQueue} queue=${queue}/>`}`;
  }}<//><//><//>`;
}
