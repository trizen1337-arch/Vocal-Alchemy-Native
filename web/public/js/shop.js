// The shop: membership and credits for money. Only on the website; the app
// sells nothing. The payment itself happens on a page of Stripe's, and only
// what Stripe tells the server brings anything.
import { html, useState, useEffect } from './vendor/preact.js';
import { session, useSession, useLoad, api, count, grouped, longDay, day } from './core.js';
import { Icon, Page, Scroll, Section, Panel, Push, TextAction, SheetBody, Ready, Empty, ask, act } from './look.js';

export const dollars = (cents) => `$${(cents / 100).toFixed(2)}`;
/** To the page to pay on, for one thing, and afterwards back to [where] they were. */
export const goPay = (item, what, where, more = {}) => session.show(({ close }) => html`<${SheetBody} title=${what}><div class="pad col"><p class="dim">You need to be 18, or have a parent's okay. You pay on a page of Stripe, and your card number never comes to us. <a class="accent" href="/terms" target="_blank" rel="noopener">What holds when you buy</a></p>
    <${Push} text="That's fine, go to pay" onClick=${() => { close(); act(async () => { const r = await api.post('/v1/shop/checkout', { item, ageOk: true, ...more }); try { sessionStorage.setItem('after-pay', where); } catch { /* then they find back themselves */ } location.href = r.url; }); }}/><${Push} text="Cancel" look="quiet" onClick=${close}/></div><//>`);
/** Not enough credits: how many are missing, the smallest pack that covers it, and that they can be earned. */
export function Missing({ cost, have, where }) {
  const shop = useLoad('shop', () => api.get('/v1/shop')).value, short = cost - have, pack = shop?.open && shop.packs.find((p) => p.credits >= short);
  return html`<p class="small gold">You have ${grouped(have)}, so ${count(short, 'credit is', 'credits are')} missing.</p>
    ${pack && html`<${Push} look="fame" icon="Wallet" text=${`Get ${grouped(pack.credits)} credits for ${dollars(pack.cents)}`} onClick=${() => goPay(pack.id, `${grouped(pack.credits)} credits for ${dollars(pack.cents)}, once`, where)}/>`}
    <${Push} look=${pack ? 'quiet' : 'main'} icon="Gem" text="Earn them by judging" onClick=${() => session.go('/judge')}/>`;
}
const nameOf = (o) => (o.item === 'gift' ? `A month of membership${o.to ? ` for @${o.to}` : ', as a gift'}` : o.item === 'member' ? 'Membership, a month' : `${grouped(o.credits)} credits`);

export function ShopPage({ params }) {
  useSession();
  const load = useLoad('shop', () => api.get('/v1/shop')), done = params?.get('done');
  const [busy, setBusy] = useState(null);
  const go = (item) => { setBusy(item); act(async () => { try { const r = await api.post('/v1/shop/checkout', { item, ageOk: true }); location.href = r.url; } catch (e) { setBusy(null); throw e; } }); };
  // What it costs, for how long, and that whoever pays is old enough, said once more before the page to pay on.
  const buy = (item, what) => session.show(({ close }) => html`<${SheetBody} title=${what}><div class="pad col"><p class="dim">You need to be 18, or have a parent's okay. You pay on a page of Stripe, and your card number never comes to us. <a class="accent" href="/terms" target="_blank" rel="noopener">What holds when you buy</a></p>
    <${Push} text="That's fine, go to pay" onClick=${() => { close(); go(item); }}/><${Push} text="Cancel" look="quiet" onClick=${close}/></div><//>`);
  return html`<${Page} title="Get more"><${Scroll} again=${load.again} busy=${load.busy}>${done && html`<${Thanks} id=${done} then=${load.again}/>`}<${Ready} load=${load}>${(s) => (s.open ? html`
    ${s.test && html`<${Panel} className="flagged"><p class="title">Only you see this</p><p class="small">The shop runs on test keys. Nothing here costs real money.</p><//>`}
    <div class="inset"><div class="wealth col"><h1 class="h1">Membership</h1><p class="dim">${dollars(s.member.cents)} a month. It renews every month until you stop it, with one tap, right here.</p>
      ${s.renews?.via === 'play' ? html`<p>You're a member${s.renews.on ? `, and it renews on ${longDay(s.renews.until)}` : ` until ${longDay(s.renews.until)}`}. You pay for it through Google Play.</p><${Push} text="Manage it in Google Play" look="quiet" onClick=${() => window.open('https://play.google.com/store/account/subscriptions?sku=member&package=com.deivox', '_blank', 'noopener')}/>`
        : s.renews?.on ? html`<p>You're a member, and it renews on ${longDay(s.renews.until)}.</p><${Push} text="Stop renewing" look="quiet" onClick=${() => ask('Stop renewing?', `You stay a member until ${longDay(s.renews.until)}, and nothing more is charged.`, 'Stop it', () => act(async () => { await api.delete('/v1/shop/renewal'); load.again(); session.say("It won't renew"); }))}/><${TextAction} text="Change the card" onClick=${() => act(async () => { location.href = (await api.post('/v1/shop/card')).url; })}/>`
        : s.renews ? html`<p>You're a member until ${longDay(s.renews.until)}. It won't renew.</p><${Push} text="Keep it going" look="fame" icon="Star" onClick=${() => act(async () => { await api.put('/v1/shop/renewal'); load.again(); session.say('It renews again'); })}/>`
          : html`<${Push} look="fame" icon="Star" text=${busy === 'member' ? 'One moment' : `Be a member for ${dollars(s.member.cents)} a month`} disabled=${!!busy} onClick=${() => buy('member', `${dollars(s.member.cents)} today, and every month until you stop it`)}/>`}
      <a class="small accent" href="/membership">What members get</a></div></div>
    <${Section} text="Credits"/><p class="small pad">For a judge session, a review by the team, Barvis's full read, a boost in Hot, extra listens or membership, for you or somebody else. They don't run out. You have ${grouped(s.credits)}.</p>
    <div class="packs">${s.packs.map((p) => html`<button type="button" class="pack" key=${p.id} disabled=${!!busy} onClick=${() => buy(p.id, `${grouped(p.credits)} credits for ${dollars(p.cents)}, once`)}><${Icon} g="Gem" size=${24} color="var(--warn)"/><b class="h2">${grouped(p.credits)}</b><span class="small">credits</span><span class="price">${busy === p.id ? 'One moment' : dollars(p.cents)}</span></button>`)}</div>
    <p class="small pad">Sold by ${s.seller}. Prices are in US dollars. You pay by card on a page of Stripe. <a class="accent" href="/terms" target="_blank" rel="noopener">What holds when you buy</a></p>
    <${Section} text="What money doesn't buy"/><${Panel}><p>A better rating, a place in a chart, a win or a crown. Judges never know who paid.</p><//>
    ${s.orders.length > 0 && html`<${Section} text="What you bought"/>${s.orders.map((o) => html`<div class="row" key=${o.id}><span class="grow"><span class="title cut">${nameOf(o)}</span><span class="small">${day(o.at)}${o.refunded ? ', refunded' : o.back ? `, ${dollars(o.back)} refunded` : ''}</span></span><span class="small num">${dollars(o.cents)}</span></div>`)}`}<div class="tail"/>`
    : html`<${Empty} g="Wallet" title="Nothing for sale yet" body="Until then, everything here can be had with credits, and you earn those by taking part." action="See how" onAction=${() => session.open('/membership')}/>`)}<//><//><//>`;
}
/** Back from paying: waits for the word that it went through. It usually takes a second or two. */
function Thanks({ id, then }) {
  const [o, set] = useState(null), [slow, setSlow] = useState(false);
  useEffect(() => {
    let live = true, n = 0;
    const look = async () => {
      const r = await session.quietly(() => api.get(`/v1/shop/orders/${encodeURIComponent(id)}`));
      if (!live) return;
      if (r?.order.paid) { set(r.order); session.refreshMe(); then(); } else if (++n < 20) setTimeout(look, n < 6 ? 1500 : 4000); else setSlow(true);
    };
    look();
    return () => { live = false; };
  }, [id]);
  const back = (() => { try { return sessionStorage.getItem('after-pay'); } catch { return null; } })();
  return html`<div class="inset paid"><div class="wealth col mid" role="status"><${Icon} g=${o ? 'Check' : 'Clock'} size=${30} color=${o ? 'var(--green)' : 'var(--warn)'}/><p class="h2">${o ? (o.item === 'gift' && !o.credits ? `Thank you. @${o.to || 'They'} ${o.to ? 'is' : 'are'} a member now` : o.item === 'member' ? "Thank you. You're a member" : `Thank you. ${count(o.credits, 'credit')} are yours`) : slow ? "It's taking longer than usual" : 'Waiting for the payment to come through'}</p>${!o && html`<p class="small">${slow ? "You don't have to stay. You get a note as soon as it's through." : 'This takes a few seconds.'}</p>`}${o && back && html`<${Push} text="Back to your song" icon="Back" onClick=${() => { try { sessionStorage.removeItem('after-pay'); } catch { /* nothing kept */ } session.swap(back); }}/>`}</div></div>`;
}
