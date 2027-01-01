// Draws the website's screens in a real browser over the demo town, the same
// ones and under the same names as the Android app's own pictures
// (app/src/test/.../SocialScreens.kt), so the two can be held side by side.
//   node web/test/look.js <folder> [webkit|chromium] [only-names-with-this] [wide]
import { mkdir } from 'node:fs/promises';
import path from 'node:path';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [out, kind = 'webkit', only = '', wide = ''] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start(), first = await start({ args: ['--first-day'] }), titled = await start({ args: ['--titles'] });
const browser = await playwright[kind].launch();
const PHONE = { viewport: { width: 412, height: 924 }, deviceScaleFactor: 2, isMobile: kind === 'chromium' || undefined, hasTouch: true, userAgent: 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.6 Mobile/15E148 Safari/604.1' };
const DESK = { viewport: { width: 1280, height: 800 }, deviceScaleFactor: 1 };
const S = town.songs, B = town.beats, L = town.lists;
const tap = (t) => (p) => p.getByText(t, { exact: true }).locator('visible=true').first().click();
const to = (t) => async (p) => { const x = p.getByText(t).locator('visible=true').first(); await x.scrollIntoViewIfNeeded(); };
const btn = (t) => (p) => p.getByRole('button', { name: t }).locator('visible=true').first().click();
/** The same mixes the app's pictures have. */
const mixes = (p) => p.evaluate(async () => {
  const now = Date.now(), wav = new Uint8Array(44 + 48000 * 4 * 3), v = new DataView(wav.buffer);
  const w = (o, s) => [...s].forEach((c, i) => { wav[o + i] = c.charCodeAt(0); });
  w(0, 'RIFF'); v.setUint32(4, wav.length - 8, true); w(8, 'WAVEfmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, 2, true); v.setUint32(24, 48000, true); v.setUint32(28, 192000, true); v.setUint16(32, 4, true); v.setUint16(34, 16, true); w(36, 'data'); v.setUint32(40, wav.length - 44, true);
  for (let i = 0; i < 48000 * 3; i++) { const x = Math.sin(i / 20) * 9000 * (0.4 + 0.6 * Math.abs(Math.sin(i / 9000))); v.setInt16(44 + i * 4, x, true); v.setInt16(46 + i * 4, x, true); }
  // Where the studio keeps its songs: names in one table, pieces of 256 KB in another.
  const d = await new Promise((ok) => { const r = indexedDB.open('deivox-studio', 1); r.onupgradeneeded = () => { r.result.createObjectStore('names', { keyPath: 'id' }); r.result.createObjectStore('bytes'); }; r.onsuccess = () => ok(r.result); }), t = d.transaction(['names', 'bytes'], 'readwrite');
  let id = 0;
  const put = (path, bytes, time = now) => { id++; t.objectStore('names').put({ id, dir: !bytes, size: bytes?.length || 0, time, path }); for (let c = 0; bytes && c * 262144 < bytes.length; c++) { const b = new Uint8Array(262144); b.set(bytes.subarray(c * 262144, (c + 1) * 262144)); t.objectStore('bytes').put(b.buffer, [id, c]); } };
  const text = (o) => new TextEncoder().encode(JSON.stringify(o)), root = '/Documents/VocalAlchemyAlpha';
  put('/Documents'); put(root);
  for (const [song, ago, lyrics, note] of [['South Wicked', 20, 'Dust on the dash', { beat: { id: 'e_1', title: 'Porch Light', by: 'beatdoctor', name: 'Beat Doctor' } }], ['Answer to Nova', 50, '', { goal: 'answer', battle: 'w_1', who: 'nova_slate' }], ['Night Shift', 3000, '', null]]) {
    const dir = `${root}/${song}`;
    put(dir); put(`${dir}/project.json`, text({ name: song, lyrics, tracks: [] })); if (note) put(`${dir}/deivox.json`, text(note)); put(`${dir}/mixdowns`); put(`${dir}/mixdowns/${song} 2026-12-25.wav`, wav, now - ago * 60e3);
  }
  await new Promise((ok) => { t.oncomplete = ok; }); d.close();
});
const SHOTS = [
  ['social-home', '/', 'Hot'], ['social-home-battle', '/', 'Hot', to('Loud against smooth')], ['social-home-photo', '/', 'Recent', async (p) => { await tap('Recent')(p); await p.getByText('Friday at the Lenox').waitFor(); await to('Friday at the Lenox')(p); }], ['social-news', '/', 'News', async (p) => { await tap('News')(p); await p.getByText('Battles are here').waitFor(); }], ['social-plus', '/', 'Hot', btn('Make something')],
  ['social-my-song', `/track/${S.wicked}`, 'Send to Hot'], ['social-comments', `/track/${S.wicked}`, 'Send to Hot', to('you wrong for that one')], ['social-feat-song', `/track/${S.mecca}`, 'Three pens'], ['social-stats', `/numbers/${S.wicked}`, 'Plays by day'], ['social-hot', `/track/${S.wicked}`, 'Send to Hot', btn('Send to Hot')],
  ['social-mystats', '/stats', 'Total plays'], ['social-mystats-2', '/stats', 'Total plays', to('Visited your page')], ['social-mystats-3', '/stats', 'Total plays', to('Charts count each listener')],
  ['social-battle', `/battle/${town.live}`, 'Hear both verses'], ['social-battle-called', `/battle/${town.called}`, 'Answer it'], ['social-get-verse', `/verse?answer=${town.called}&vs=nova_slate`, 'Record on Hard Booming', null, { mixes }], ['social-battle-start', '/verse?call=', 'Who are you calling out?', null, { mixes }],
  ['social-battles', '/battles?tab=1', 'Start a battle'], ['social-battle-over', `/battle/${town.over}`, 'You took it'], ['social-beats', '/beats?call=kaylo', 'Cold Block'], ['social-beat', `/beat/${B.porch}`, 'Record on it'], ['social-beatday', '/beatday', "Today's songs"],
  ['social-charts', '/charts/songs', 'Top charts'], ['social-charts-battles', '/charts/battles', 'Kay Lo vs'], ['social-charts-crews', '/charts/crews', 'Start a crew'], ['social-contests', '/contests', 'Flip the Porch Light'], ['social-contest', `/contest/${town.contest}`, 'Record on it'],
  ['social-judge', '/judge', 'judged today', null, { as: 'rookiemarz' }], ['social-judge-song', '/judge', 'judged today', async (p) => { await btn('Go')(p); await p.getByText('Impression').waitFor(); for (const [k, n] of [['Bars', 9], ['Delivery', 7], ['Impression', 8]]) { const m = p.getByRole('slider', { name: k }), b = await m.boundingBox(); await p.mouse.click(b.x + 14 + ((b.width - 28) * (n - 1)) / 9, b.y + b.height / 2); } }, { as: 'rookiemarz' }], ['social-feedback', '/feedback', 'Helpful'], ['social-career', '/career', 'Show up every day'],
  ['social-discover', '/discover', 'Get recognized'], ['social-discover-more', '/discover', 'Get recognized', to('Artists to hear')], ['social-search', '/search?q=night', 'Night School'], ['social-playlist', `/playlist/${L.pens}`, 'Writers first'], ['social-share', `/track/${S.wicked}`, 'Send to Hot', async (p) => { await btn('Share')(p); await p.getByText('Send in a chat').click(); await p.getByPlaceholder('Say something with it').waitFor(); await p.getByText('Mina Ray').last().waitFor(); }],
  ['social-me', '/me', 'Keep Moving On'], ['social-me-mixes', '/me', 'Not posted', async (p) => { await tap('Not posted')(p); await p.getByText('Answers @nova_slate').waitFor(); }, { mixes }], ['social-someone', '/u/kaylo', 'Gold Teeth'], ['social-edit', '/edit-page', 'Artist name'], ['social-crews', '/crews', 'Night School'],
  ['social-crew', '/crew/unity', 'Crew chat'], ['social-crew-members', '/crew/unity', 'Crew chat', to('Beat Doctor')], ['social-crew-chat', `/room/${town.unity}`, 'harmony'], ['social-public', `/room/${town.plaza}`, 'Who wants to collab'], ['social-dm', '/chat/minaray', 'leave the last eight'],
  ['social-chats', '/chats', 'Mina Ray'], ['social-activity', '/activity', 'calls you out'], ['social-invites', '/activity', 'Invites (', async (p) => { await p.getByText('Invites (').click(); await p.getByText('Still Raining remix').waitFor(); }], ['social-collab', `/collab/${town.remix}`, 'mina hook take 3'],
  ['social-collabs', '/collabs', 'Porch cypher'], ['social-together', `/collab/${town.night}`, 'Hear it so far'], ['social-together-words', `/collab/${town.night}`, 'Listen in the studio', async (p) => { await tap('Write lyrics')(p); await p.getByPlaceholder('Write your part').waitFor(); }, { as: 'versace_v' }], ['social-together-asked', `/collab/${town.rivers}`, "I'm in"], ['social-together-open', `/collab/${town.looking}`, 'Ask to join'], ['social-together-new', '/collab/new', 'Start it'],
  ['social-asked', '/activity', 'Invites (', async (p) => { await p.getByText('Invites (').click(); await p.getByText("Kay Lo says you're on Gold Teeth").waitFor(); }], ['social-post-pick', '/post', 'Answers @nova_slate', null, { mixes }], ['social-post', '/post', 'Answers @nova_slate', async (p) => { await p.getByText('South Wicked', { exact: true }).click(); await p.getByRole('button', { name: 'Post it' }).waitFor(); await p.getByText('Ready,').waitFor(); }, { mixes }], ['social-settings', '/settings', 'Sign-in and safety'], ['social-security', '/security', 'This phone'], ['social-team', '/team', 'Look after it'],
  ['social-radio-2', '/radio', 'Coming up', to('Look around')], ['social-radio-3', '/listen', 'Coming up', to('Open the studio')], ['social-radio-on', '/radio', 'Coming up', async (p) => { await p.getByRole('radio', { name: 'Your station' }).click(); await p.getByText('More about this station').waitFor(); await btn('Play the radio')(p); await p.locator('.mini').waitFor(); }], ['social-station', '/station/you', 'It starts with'], ['social-station-word', '/station/mood:dark', 'More of this'], ['social-explore', '/explore', 'Trap'], ['social-word', '/explore/sound:trap', 'Next to it'],
  ['social-playing', '/station/you', 'It starts with', async (p) => { await btn('Play the station')(p); await p.locator('.mini').waitFor(); await p.getByLabel('Open the player').click(); await p.getByText('Up next').waitFor(); }], ['social-liked', '/liked', 'Songs you like'], ['social-history', '/history', 'Only you can see this'], ['social-listening', '/listening', 'What it goes by'],
  ['social-music', `/track/${S.wicked}`, "What it's like", async (p) => { await btn("What it's like")(p); await to('Goes with it')(p); }], ['social-tags', `/edit/${S.wicked}`, 'How does it sound?', async (p) => { await btn('All 233')(p); await p.getByPlaceholder('Type to find one').fill('dril'); await p.getByRole('checkbox', { name: 'Drill', exact: true }).last().waitFor(); }], ['social-tags-all', `/edit/${S.wicked}`, 'How does it sound?', btn('All 233')], ['social-tags-more', `/edit/${S.wicked}`, 'How does it sound?', async (p) => { await btn('Say more about it')(p); await to('How much energy')(p); }], ['social-beats-like', `/beats-like?of=${B.porch}`, 'Beats that go with it'],
  ['social-radio', '/radio', 'Coming up'], ['social-radio-picks', '/radio-picks', 'First week here'], ['social-judges', `/track/${S.moving}`, 'Send to Hot', async (p) => { await btn('More')(p); await tap('Get more judges')(p); await p.getByText('Extra listens').first().waitFor(); }], ['social-judges-on', `/track/${S.wicked}`, 'Send to Hot', async (p) => { await btn('More')(p); await tap('Get more judges')(p); await p.getByText('9 of 25 judges').waitFor(); }],
  ['social-team-more', '/team', 'Look after it', to('Joining')], ['social-team-mod', '/team', "You're a mod", null, { as: 'quietstorm' }], ['social-money', '/money', 'Before the shop can open'], ['social-helpers', '/helpers', 'Quiet Storm'], ['social-helper', '/helper/kaylo', 'Their roles in the music'], ['social-reports', '/reports', 'off an old record'], ['social-team-log', '/team-log', 'Quiet Storm'],
  ['social-tools-song', `/track/${S.gold}`, 'Gold Teeth', async (p) => { await btn('Team tools')(p); await p.getByText('Take it down for good').waitFor(); }], ['social-tools-mod', `/track/${S.porch}`, 'Still Raining', async (p) => { await btn('Team tools')(p); await p.getByText('Hide it').waitFor(); }, { as: 'quietstorm' }],
  ['social-tools-person', '/u/big_lenox', 'Loud Pack', async (p) => { await btn('Team tools')(p); await p.getByText('Give membership').waitFor(); }], ['social-told', '/activity', 'The team hid', null, { as: 'big_lenox' }],
  ['social-settings-help', '/settings', 'Sign-in and safety', to('Delete my account')], ['social-problem', '/problem', 'What went wrong?', async (p) => { await p.locator('textarea').fill('The beat went silent when I opened the mixer'); await p.getByText('See what goes along').click(); }], ['social-problem-out', '/problem', "You're not signed in", null, { as: 'nobody' }], ['social-credits', '/credits', 'Built on PAW'], ['social-license', '/license?name=GPL%203.0&files=deivox-GPL-3.0.txt', 'GNU GENERAL PUBLIC LICENSE'], ['social-join', '/account', 'Get heard by people', null, { as: 'nobody' }], ['social-join-links', '/account', 'Get heard by people', to("Something isn't working"), { as: 'nobody' }],
  ['social-mystats-4', '/stats', 'Total plays', async (p) => { await tap(new Date(new Date().getFullYear(), new Date().getMonth() - 1, 1).toLocaleString('en', { month: 'long' }))(p); await p.getByText('Hottest songs in').waitFor(); await to('Hottest songs in')(p); }],
  ['social-post-change', '/post', 'Answers @nova_slate', async (p) => { await p.getByText('South Wicked', { exact: true }).click(); await p.getByText('Ready,').waitFor(); await p.locator('textarea').first().fill('Made last night'); await tap('Change')(p); await p.getByText('Pick another song').waitFor(); }, { mixes }],
  ['social-post-changed', '/post', 'Answers @nova_slate', async (p) => { await p.getByText('South Wicked', { exact: true }).click(); await p.getByText('Ready,').waitFor(); await p.locator('textarea').first().fill('Made last night'); await tap('Change')(p); await p.getByText('Pick another song').waitFor(); await p.getByText('Night Shift', { exact: true }).last().click(); await p.getByText('Ready,').waitFor(); }, { mixes }],
  ['social-get-feedback', `/get-feedback/${S.wicked}`, 'Team review'], ['social-team-review', `/get-feedback/${S.moving}`, 'Fix this first', async (p) => { await p.getByText('Read all 6 parts').click(); await to('Flow and timing')(p); }], ['social-review-queue', '/reviews', 'Waiting, the oldest first', null, { as: 'quietstorm' }], ['social-shortlist', '/reviews?tab=shortlist', 'Feature it'],
  ['social-write-review', '/review/tr_demo3', 'Rapped', (p) => p.getByRole('radio', { name: 'Clear, and some lines land' }).click(), { as: 'quietstorm' }], ['social-gift', '/u/kaylo', 'Gold Teeth', async (p) => { await btn('More')(p); await tap('Give membership')(p); await p.getByText('Leave my name out').waitFor(); }],
  ['social-hot-other', `/track/${S.gold}`, 'Gold Teeth', async (p) => { await btn('Send it to Hot')(p); await p.getByText('It counts as your send').waitFor(); }],
  ['social-reactions', `/track/${S.gold}`, 'Gold Teeth', async (p) => { await btn('React')(p); await p.locator('.picker').waitFor(); await p.waitForTimeout(300); }],
  ['social-offline', '/', 'Hot', async (p) => { await p.route('**/v1/**', (r) => r.abort()); await tap('Following')(p); await p.getByText("Didn't load").waitFor(); }],
  ['social-plus-barvis', '/', 'Hot', async (p) => { await p.getByLabel('Make something').click(); await p.getByText('Ask Barvis').waitFor(); }],
  ...[['', null], ['-how', 'how do i earn credits'], ['-yours', 'follow nova slate'], ['-lost', 'asdf qwer'], ['-next', 'what do i do next']].map(([n, line]) => [`social-barvis${n}`, '/', 'Hot', async (p) => {
    await p.getByLabel('Make something').click(); await p.getByText('Ask Barvis').click(); await p.getByText("Let's go record").waitFor();
    if (line) { const b = p.getByRole('dialog').getByRole('textbox'); await b.fill(line); await b.press('Enter'); await p.getByText("That's not what I meant").waitFor(); }
  }]),
  ['social-problem-sent', '/problem', 'What went wrong?', async (p) => { await p.locator('textarea').fill('The beat went silent when I opened the mixer'); await tap('Send')(p); await p.getByText('Thank you').waitFor(); }],
  ['social-problems', '/problems', 'Tried twice'.slice(0, 0) || 'Open'], ['social-release', '/new-release', 'Tell everyone'],
  ...[['home', '/', "It's quiet in here"], ['discover', '/discover', 'Get recognized'], ['me', '/me', 'Nothing posted yet'], ['judge', '/judge', 'Hear one, get heard'], ['charts', '/charts/songs', 'Nobody on it yet'], ['battles', '/battles', 'Nothing to vote on'], ['beats', '/beats', 'No beats yet'], ['beatday', '/beatday', 'No beat today'], ['contests', '/contests', 'No contest right now'], ['activity', '/activity', 'Nothing yet'], ['chats', '/chats', 'Messages'], ['crews', '/crews', 'Yours'.slice(0, 0) || 'Start a crew'], ['news', '/', 'Hot', async (p) => { await tap('News')(p); await p.getByText('No news yet').waitFor(); }], ['judge-nothing', '/judge', 'Hear one, get heard', async (p) => { await btn('Go')(p); await p.getByText("You've heard everything").waitFor(); }], ['room', '/chats', 'Messages', async (p) => { await tap('Public')(p); await tap('Public chat')(p); await p.getByText('Nothing here yet').waitFor(); }], ['career', '/career', 'Show up every day'], ['post', '/post', 'From the studio'], ['team', '/team', 'Right now'], ['mystats', '/stats', 'Total plays']].map(([n, p, w, then]) => [`first-${n}`, p, w, then || null, { first: true }]),
];
const call = (who, method, path, body) => fetch(`http://127.0.0.1:${town.town}${path}`, { method, headers: { authorization: `Bearer ${town.tokens[who]}`, 'content-type': 'application/json' }, body: body && JSON.stringify(body) }).then((r) => r.json());
const later = (ms) => fetch(`http://127.0.0.1:${town.town}/demo/later`, { method: 'POST', body: JSON.stringify({ ms }) });
// These change something, so they come after the others, one by one.
const LAST = [
  ['get-deivox', '/get', 'On Android'],
  ['social-uploads', '/', 'Judge now', (p) => p.evaluate(async () => { const { uploads } = await import('/js/uploads.js'); await new Promise((r) => setTimeout(r, 800)); /* what was kept is looked for at the start, and would send these */ const one = (title, x) => ({ key: title, title, progress: 0, step: 'Getting it ready', refused: false, failed: null, ...x }); uploads.all = [one('Night Shift', { failed: 'The connection was lost' }), one('Gold Teeth', { refused: true, failed: 'You can add @kaylo once you follow each other or share a crew' }), one('Porch Light', { step: 'Sending', progress: 0.42 })]; uploads.emit(); })],
  ['social-problem-crash', '/', 'Hot', async (p) => { await p.evaluate(() => import('/js/core.js').then(({ session }) => session.open(`/problem?with=${session.hand({ fault: { at: Date.now() - 60_000, kind: 'engine', details: 'Aborted()\n  engine.wasm AudioEngine::render' }, sound: 'In: mic, 1 channels\nOut: phone' })}`))); await p.getByText('What were you doing?').waitFor(); await p.getByText('See what goes along').click(); }],
  ['social-battle-voted', `/battle/${town.live}`, 'Hear both verses', async (p) => { for (const side of ['by', 'to']) { await call('sots', 'POST', `/v1/battles/${town.live}/heard`, { side, ms: 0 }); await later(60_000); await call('sots', 'POST', `/v1/battles/${town.live}/heard`, { side, ms: 60_000 }); } await p.reload(); await p.getByText('Who took it?').first().waitFor(); await call('sots', 'POST', `/v1/battles/${town.live}/vote`, { side: 'by' }); await p.reload(); await p.getByText('%').first().waitFor(); }],
  ['social-judge-done', '/judge', 'judged today', async (p) => { await btn('Go')(p); await p.getByText('Impression').waitFor(); for (const [k, n] of [['Bars', 9], ['Delivery', 7], ['Impression', 8]]) { const m = p.getByRole('slider', { name: k }), b = await m.boundingBox(); await p.mouse.click(b.x + 14 + ((b.width - 28) * (n - 1)) / 9, b.y + b.height / 2); } const { assignment: a } = await call('rookiemarz', 'POST', '/v1/judge/next'); await later(200_000); await call('rookiemarz', 'POST', `/v1/judge/${a.id}/ping`, { positionMs: a.needMs + 1000 }); await p.getByPlaceholder('What works, and what would make it better?').fill('The hook comes in late, bring it up to the first 20 seconds'); await p.getByText('Rate it', { exact: true }).click(); await p.getByText("You've earned").waitFor(); }, { as: 'rookiemarz' }],
  ['social-recovery', '/account', 'Join Deivox', async (p) => { await p.getByRole('button', { name: 'Create a username-based account' }).click(); const { code } = await call('sots', 'POST', '/v1/invites', {}); for (const [k, v] of [['Handle', 'fresh_face'], ['Artist name', 'Fresh Face'], ['Password', 'three words here'], ['Confirm password', 'three words here'], ['Invite code', code]]) await p.getByLabel(k, { exact: true }).fill(v); await p.getByLabel('Date of birth', { exact: true }).fill('1990-01-01'); await p.getByRole('button', { name: 'Join', exact: true }).click(); await p.getByText('Write this down').waitFor(); }, { as: 'nobody' }],
  ...[['social-titles', '/titles', 'Yours'], ['social-titles-2', '/titles', 'Yours', to('Hidden')], ['social-titles-feed', '/', 'Judge now', to('Vocal of the Week')], ['social-titles-page', '/u/kaylo', 'Stepped Up'], ['social-titles-week', '/u/minaray', 'Vocal of the Week'], ['social-titles-year', '/u/sots', 'Song of the Year 2026'],
    ['social-titles-give', '/u/kaylo', 'Stepped Up', async (p) => { await btn('Team tools')(p); await tap('Give a title')(p); await p.getByText('Ambassador', { exact: true }).waitFor(); }]].map(([n, at, shows, then, o]) => [n, at, shows, then, { titled: true, ...o }]),
  ['social-titles-new', '/discover', 'Pick what you wear', null, { titled: true, as: 'nova_slate' }],
  ['first-code', '/password', 'Once more', async (p) => { for (const f of await p.locator('input').all()) await f.fill('three words here'); await p.getByText('Set it', { exact: true }).click(); await p.getByText('Write this down').waitFor(); }, { first: true }],
];
let bad = 0;
async function one([name, at, shows, then, { as = 'sots', first: day, titled: worn, mixes: fill } = {}]) {
  const s = day ? first : worn ? titled : town, ctx = await browser.newContext(wide ? DESK : PHONE), page = await ctx.newPage(), said = [];
  // An offer the app has no reason to make; it has a picture of its own.
  await ctx.addInitScript(() => { try { localStorage.setItem('dvx.grown', 'true'); } catch { /* not a page */ } });
  if (name !== 'web-install') await ctx.addInitScript(() => { try { localStorage.setItem('dvx.flag.install', 'true'); } catch { /* not a page */ } });
  page.on('pageerror', (e) => said.push(`error: ${e.message}`));
  page.on('console', (m) => { if (m.type() === 'error' && !/401|favicon|interactive-widget/.test(m.text())) said.push(`console: ${m.text()}`); });
  try {
    if (fill) { await page.goto(`${s.url}/dev/as/${as}?to=/credits`); await page.getByText('Built on PAW').waitFor(); await fill(page); }
    await page.goto(`${s.url}/dev/as/${day ? Object.keys(s.tokens)[0] : as}?to=${encodeURIComponent(at)}`);
    await page.getByText(shows).locator('visible=true').first().waitFor({ timeout: 10_000 });
    if (then) await then(page);
    await page.waitForLoadState('networkidle').catch(() => {});
    await page.waitForTimeout(350);
    // The town's songs are only names, so none plays here.
    await page.getByText("didn't play").waitFor({ state: 'hidden', timeout: 8000 }).catch(() => {});
  } catch (e) { said.push(e.message.split('\n')[0]); }
  await page.screenshot({ path: path.join(out, `${name}.png`) });
  const spill = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
  if (spill > 0) said.push(`${spill}px too wide`);
  if (said.length) { bad++; console.log(`LOOK ${name}: ${said.join(' ; ').slice(0, 500)}`); }
  await ctx.close();
}
const list = SHOTS.filter((s) => s[0].includes(only)), lanes = 4;
await Promise.all(Array.from({ length: lanes }, async () => { while (list.length) await one(list.shift()); }));
for (const s of LAST) if (s[0].includes(only)) await one(s);
console.log(`LOOK done in ${kind}: ${bad} with something to say`);
await browser.close(); town.stop(); first.stop(); titled.stop();
process.exit(0);
