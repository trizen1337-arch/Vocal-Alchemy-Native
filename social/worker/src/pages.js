// The pages anyone can read without an account: the house rules, what Deivox
// keeps about people, and how to have something taken down. What the privacy
// page says has to stay true: whoever stores something new says so there, and
// moves the date.

import { json } from './util.js';
import { hasContact } from './moderation.js';
import { RULES } from './rules.js';

const RULES_DATE = 'December 25, 2026';
const PRIVACY_DATE = 'December 25, 2026';
const TERMS_DATE = 'December 25, 2026';
const SAFETY_DATE = 'December 26, 2026';

const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const contact = (env) => (hasContact(env) ? env.TAKEDOWN_CONTACT : null);
const write = (env) => (contact(env) ? `<a href="mailto:${esc(contact(env))}">${esc(contact(env))}</a>` : 'the contact listed in the app');

const LINKS = [['/rules', 'House rules'], ['/privacy', 'Privacy'], ['/terms', 'Buying on Deivox'], ['/takedown', 'Takedown requests'], ['/child-safety', 'Child safety'], ['/delete-account', 'Delete your account']];

const page = (path, title, inside) => new Response(`<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title}, Deivox</title><style>
:root{color-scheme:dark}*{box-sizing:border-box}body{margin:0;background:#0f0e14;color:#d9d5e6;font:17px/1.6 system-ui,sans-serif}
main{max-width:38em;margin:0 auto;padding:32px 20px 64px}h1{font-size:30px;line-height:1.15;color:#f4f2fa;margin:0 0 4px}h2{font-size:20px;line-height:1.3;color:#f4f2fa;margin:34px 0 6px}
p{margin:0 0 12px}ul{margin:0 0 12px;padding-left:1.2em}li{margin:0 0 7px}a{color:#a496ff}.date{color:#a9a4bd;font-size:15px;margin-bottom:22px}nav{margin-top:44px;display:flex;flex-wrap:wrap;gap:8px 22px;font-size:15px}
</style></head><body><main><h1>${title}</h1>${inside}
<nav>${LINKS.filter(([p]) => p !== path).map(([p, name]) => `<a href="${p}">${name}</a>`).join('')}</nav></main></body></html>`, {
  headers: {
    'content-type': 'text/html; charset=utf-8',
    'cache-control': 'public, max-age=300',
    'content-security-policy': "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'",
    'x-content-type-options': 'nosniff',
    'referrer-policy': 'no-referrer',
  },
});

/** GET /rules */
export const rules = (env) => page('/rules', 'House rules', `
<p class="date">Last changed ${RULES_DATE}</p>
<p>Deivox is for people who make music and want to be heard fairly. These rules hold everywhere in it: songs, beats, pictures, names, battles, comments and chats.</p>
<h2>Post what’s yours</h2>
<p>Post songs, beats and pictures you made or are allowed to use. On someone else’s beat you need their okay, and they get the credit. Your work stays yours. Posting it lets Deivox store it and play it to people here, until you delete it.</p>
<h2>Go after the bars, not the person</h2>
<p>Battles can be hard. These things have no place in them or anywhere else here:</p>
<ul>
<li>Threats, or telling someone to hurt themselves</li>
<li>Hate against people for their race, religion, origin, sex, gender, sexuality or disability</li>
<li>Following someone around to wear them down</li>
<li>Anyone’s address, phone number or private pictures</li>
<li>Porn, and anything sexual that involves someone under 18</li>
</ul>
<h2>Judge honestly</h2>
<p>Listen, then say what you heard. No second accounts, no trading votes, no paying for plays, and no pretending to be someone else.</p>
<h2>Credits, crowns and membership</h2>
<p>You earn credits and crowns by taking part, and credits can also be <a href="/terms">bought</a>. They aren’t money: they can’t be sold to someone else, swapped or paid out. Whoever makes them up with second accounts loses them. Membership and credits get your music in front of more ears. They never change what a judge gives you, and what they pay for counts for no chart.</p>
<h2>No spam</h2>
<p>Share your song where it fits. Don’t send the same message to everyone.</p>
<h2>You’re 13 or older</h2>
<p>Deivox isn’t for anyone younger.</p>
<h2>What happens when a rule is broken</h2>
<p>Anyone can report something from the three dots next to it, and the person isn’t told who did. When ${['zero', 'one', 'two', 'three', 'four', 'five'][RULES.autoHideReports] ?? RULES.autoHideReports} different people report the same song, comment or message, it’s hidden until someone on the team has looked at it. The team can put it back, hide it or take it down, warn someone, stop them from posting for a while, or close the account. You’re told what happened to you and why. Nobody on the team decides about their own things.</p>
<p>If you think we got it wrong, write to ${write(env)}. If someone is in danger, call your local emergency number first.</p>`);

/** GET /privacy */
export const privacy = (env) => page('/privacy', 'Privacy', `
<p class="date">Last changed ${PRIVACY_DATE}</p>
<p>No ads, no trackers, and nothing about you is sold. What you make in the studio stays on your phone until you post it. What you post is on Deivox’s server until you delete it.</p>
<p>Deivox is made and run by an independent artist. For anything about your data, write to ${write(env)}.</p>
<h2>What stays on your phone</h2>
<p>Your studio songs, takes, lyrics and sounds. The microphone is on only while a song is open in the studio. Deivox doesn’t ask for your location, contacts or photo library; it gets the one picture you pick.</p>
<h2>What Deivox keeps when you have an account</h2>
<ul>
<li>Your handle, artist name, and whatever you add to your page: picture, motto, city, links</li>
<li>Your songs, beats, pictures, lyrics, comments and messages</li>
<li>What you do here: who you follow and block, likes, listens, judging, votes, contests, crews, credits, membership, and whose pages you visit</li>
<li>Who invited you, when you joined and when you were last around</li>
<li>What the team did about something of yours, and why</li>
<li>The model of each phone you’re signed in on, so you can sign it out</li>
<li>A scrambled form of your password and recovery code. The password itself never leaves your phone</li>
</ul>
<h2>Who sees what</h2>
<p>People here see your page, what you post, your counts, and a green dot when you’re around. You can turn the dot off. Artists never learn who judged their song. Nobody is told that you visited their page, only how many people did.</p>
<p>A song can be heard outside Deivox only if you turn on its link.</p>
<p>Messages aren’t encrypted from end to end. They’re for the people in the chat, and the team reads one when it’s reported.</p>
<h2>Where you are</h2>
<p>When you play a song, the state or country your connection comes from is added to that artist’s total for the month. It isn’t kept with your name. Artists see it only from ${RULES.placesFrom} listeners a month.</p>
<h2>Your internet address</h2>
<p>It’s kept only in scrambled form, and only for three things: stopping someone from guessing passwords (one day), counting a listen on a shared link once (as long as the listen counts), and limiting problem reports from people who aren’t signed in.</p>
<h2>When you report a problem</h2>
<p>You see everything that goes along before you send it: what you wrote, the app’s version, your phone’s model and Android version, and where the app stopped if it did. Never your songs. Reports are deleted ${RULES.keepDoneProblemsDays} days after we’re done with them, and after ${RULES.keepProblemsDays} days in any case.</p>
<h2>When you buy something</h2>
<p>You pay on a page of Stripe, a payment company. Your card number never reaches Deivox. We tell Stripe your account’s number here and what you’re buying. Stripe tells us that it’s paid, and we keep what you bought, when and for how much. <a href="https://stripe.com/privacy">What Stripe does with your data</a> is on its own page.</p>
<h2>Who else is involved</h2>
<p>Deivox runs on Cloudflare, which stores the data and handles every connection, internet addresses included, on our behalf. Stripe handles payments, if you make one. Nobody else gets it, unless the law makes us hand something over.</p>
<h2>How long it’s kept</h2>
<p>As long as you have your account. Page visits go after ${Math.round(RULES.keepVisitsDays / 30.4)} months. A song or beat the team takes down is kept for ${RULES.keepRemovedDays} days, in case that was a mistake.</p>
<p>You can delete your account in Settings, and it happens right away. Your page, songs, beats, pictures, comments and messages are gone for good. A crew or chat room you ran goes on with whoever has been in it longest. A membership stops renewing. What’s left says “Deleted account”: ratings, votes and listens you gave, so other people’s results stay right, reports about broken rules and what the team did about them, and what you bought, for the books. Safety copies of the database are gone within 30 days.</p>
<h2>What you can ask for</h2>
<p>A copy of what Deivox has about you, or that something wrong is put right or deleted. Write from anywhere; we may ask you something to be sure it’s you.</p>
<h2>Under 13</h2>
<p>Deivox isn’t for children under 13. If a child you look after has an account, write to us and we’ll delete it.</p>
<h2>When this page changes</h2>
<p>The date at the top changes with it, and anything that matters is told in the app’s news first.</p>`);

const money = (cents) => `$${(cents / 100).toFixed(2)}`;

/** GET /terms: what can be bought, and what holds when someone does. */
export const terms = (env) => page('/terms', 'Buying on Deivox', `
<p class="date">Last changed ${TERMS_DATE}</p>
<p>Everything you need to make, post, battle and be judged is free. Buying something helps pay for the servers. ${env.SELLER_NAME ? `The seller is ${esc(env.SELLER_NAME)}.` : 'Nothing is for sale yet.'} You can reach us at ${write(env)}.</p>
<h2>What there is</h2>
<ul>
<li>Membership: ${money(RULES.shop.memberCents)} a month. It gives you ${RULES.member.sendsPerWeek} free days in Hot a week, more room for your songs, and what else is listed under Membership</li>
${RULES.shop.packs.map((p) => `<li>${p.credits.toLocaleString('en-US')} credits: ${money(p.cents)}, once</li>`).join('\n')}
</ul>
<p>Prices are in US dollars. You see the full amount before you pay.</p>
<h2>Membership renews until you stop it</h2>
<p>You pay for a month at a time, and it renews by itself every month at the same price. You can stop it whenever you like with one tap on the page you bought it on, and you stay a member until the paid month is over. If the price ever goes up, we tell you at least 30 days before, and you can stop first.</p>
<h2>What credits are</h2>
<p>Credits are for spending on Deivox: a day in Hot, a judge session, extra listens, or membership. The ones you buy and the ones you earn are the same, and they don’t run out. They aren’t money, they have no cash value, and they can’t be passed on or paid out.</p>
<h2>What money doesn’t buy</h2>
<p>A better rating, a place in a chart, a win or a crown. A judge session brings you judges, not marks: they aren’t told that you paid, and they judge you like anyone. If fewer judges than you paid for hear your song within ${RULES.hearing.hours} hours, you get the credits for the missing ones back by themselves.</p>
<h2>Getting your money back</h2>
<p>Write to us within 14 days of paying. Credits you haven’t spent, and a month of membership you’ve hardly used, are refunded, no reasons needed. After that we still look at every case, and if something didn’t work we put it right. Whatever rights the law gives you where you live come on top.</p>
<h2>Your account</h2>
<p>You need to be 18 to buy, or have a parent’s okay. If your account is closed because of the <a href="/rules">house rules</a>, membership stops renewing, and what was left on the account goes with it. If you delete your account, credits you still have are gone, so spend them or ask for a refund first.</p>
<h2>When this page changes</h2>
<p>The date at the top changes with it. What you’ve already bought stays as it was when you bought it.</p>`);

/** GET /takedown: copyright and abuse requests. */
export const takedown = (env) => page('/takedown', 'Takedown requests', `
<p class="date">For anyone, with or without an account</p>
<p>To report a song that uses your work without permission, or anything else that breaks the law or the <a href="/rules">house rules</a>, write to ${write(env)}.</p>
<p>Say:</p>
<ul>
<li>Which song or profile it is: its name and the artist’s handle, or its link</li>
<li>What work of yours it uses</li>
<li>That you own that work or act for its owner</li>
<li>How to reach you</li>
</ul>
<p>If your song was taken down and you think that was wrong, write to the same address.</p>
${env.COPYRIGHT_AGENT ? `<p>Designated copyright agent: ${esc(env.COPYRIGHT_AGENT)}</p>` : ''}`);

/** GET /delete-account: Google Play wants one that anyone can open, app or no app, and that names the app. */
export const deleteAccount = (env) => page('/delete-account', 'Delete your Deivox account', `
<p class="date">For the Deivox app and the Deivox website. They share one account</p>
<h2>Do it yourself, right away</h2>
<ul>
<li><b>In the app:</b> Me, then Settings, then “Delete my account” at the very bottom.</li>
<li><b>Without the app:</b> ${env.SITE_URL ? `open <a href="${esc(env.SITE_URL)}/settings">Settings on the Deivox website</a>` : 'open Settings on the Deivox website'}, sign in, and tap “Delete my account” at the very bottom.</li>
</ul>
<h2>If you can’t sign in</h2>
<p>Write to ${write(env)} with your handle. We may ask you something to be sure it’s you.</p>
<h2>What is deleted</h2>
<p>Your page, songs, beats, pictures, lyrics, comments, messages, who you follow, and how you sign in. It’s gone for good, and nobody can bring it back. A membership stops renewing.</p>
<h2>What is kept</h2>
<p>Under the name “Deleted account”: ratings, votes and listens you gave, so other people’s results stay right, reports about broken rules and what the team did about them, and what you bought, for the books. Safety copies of the database are gone within 30 days.</p>
<p>Songs in the studio are on your phone, not on Deivox’s server. They stay there until you delete them.</p>
<h2>Only some of it</h2>
<p>You can also delete one song, beat, picture, comment or message and keep your account: tap the three dots next to it.</p>`);

/** GET /child-safety: the published standards Google Play asks social apps for. */
export const childSafety = (env) => page('/child-safety', 'Child safety on Deivox', `
<p class="date">Last changed ${SAFETY_DATE}</p>
<p>Deivox does not allow child sexual abuse and exploitation (CSAE) in any form, and it does not allow child sexual abuse material (CSAM). That holds for songs, lyrics, beats, pictures, names, comments, chat rooms and private messages, whether it’s real, drawn, written or made by a computer.</p>
<h2>What that covers</h2>
<ul>
<li>Anything that shows or describes someone under 18 in a sexual way</li>
<li>Approaching someone under 18 to win their trust for something sexual, asking them for pictures, or threatening them with any</li>
<li>Offering, asking for or linking to such material, or making light of it</li>
</ul>
<h2>How to tell us</h2>
<p>In the app and on the website, tap the three dots next to a song, comment, message, room or person and pick Report. For anything else, use Settings, “Report a problem”, or write to ${write(env)}. Nobody is told who reported them.</p>
<h2>What we do</h2>
<ul>
<li>A person looks at each report. When we know of such material, it’s taken down and the account behind it is closed.</li>
<li>We report confirmed material to the National Center for Missing and Exploited Children (NCMEC) in the US, or to the authority where it belongs, and keep what the law tells us to keep for them.</li>
<li>We follow the child safety laws that apply to us.</li>
</ul>
<h2>Who to write to</h2>
<p>The contact for child safety on Deivox is ${write(env)}.</p>
<p>If a child is in danger right now, call your local emergency number first. In the US you can also report to NCMEC’s CyberTipline at report.cybertip.org or 1-800-843-5678.</p>`);

/** GET /v1/legal */
export const legal = (env) => json({ takedownContact: contact(env), takedownPage: '/takedown', rulesPage: '/rules', privacyPage: '/privacy', termsPage: '/terms', minimumAge: 13 });
