// What people do, done in a real browser over the demo town: joining, signing
// in again, posting a song from a file, judging, voting, talking.
//   node web/test/flows.js [webkit|chromium] [only]
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [kind = 'webkit', only = ''] = process.argv.slice(2);
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT, args: ['--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream'] } : {});
const town = await start(), here = town;
const call = (who, method, path, body) => fetch(`http://127.0.0.1:${town.town}${path}`, { method, headers: { authorization: `Bearer ${town.tokens[who]}`, 'content-type': 'application/json' }, body: body && JSON.stringify(body) }).then(async (r) => ({ status: r.status, ...(await r.json().catch(() => ({}))) }));
const later = (ms) => fetch(`http://127.0.0.1:${town.town}/demo/later`, { method: 'POST', body: JSON.stringify({ ms }) });
async function person(as, at = '/', grown = true, town = here) {
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true }), page = await ctx.newPage(), errors = [];
  if (grown) await ctx.addInitScript(() => { try { localStorage.setItem('dvx.grown', 'true'); } catch { /* not a page */ } });
  page.on('pageerror', (e) => errors.push(e.message));
  page.setDefaultTimeout(12_000);
  await page.goto(as ? `${town.url}/dev/as/${as}?to=${encodeURIComponent(at)}` : town.url + at);
  const see = (t) => page.getByText(t).locator('visible=true').first();
  return { ctx, page, errors, see, press: (name, exact = true) => page.getByRole('button', { name, exact }).locator('visible=true').first().click(), field: (name) => page.getByLabel(name, { exact: true }).locator('visible=true').first(), async done() { assert.deepEqual(errors, []); await ctx.close(); } };
}
/** Ten seconds of a tune as a WAV file. */
function wav(seconds = 10, rate = 44100) {
  const n = seconds * rate, b = Buffer.alloc(44 + n * 4);
  b.write('RIFF', 0); b.writeUInt32LE(b.length - 8, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(2, 22); b.writeUInt32LE(rate, 24); b.writeUInt32LE(rate * 4, 28); b.writeUInt16LE(4, 32); b.writeUInt16LE(16, 34); b.write('data', 36); b.writeUInt32LE(n * 4, 40);
  for (let i = 0; i < n; i++) { const x = Math.round(Math.sin((i * 2 * Math.PI * 330) / rate) * 12000 * (i > n / 2 ? 1 : 0.4)); b.writeInt16LE(x, 44 + i * 4); b.writeInt16LE(x, 46 + i * 4); }
  return b;
}
const pick = async (p, press, file) => { const [c] = await Promise.all([p.page.waitForEvent('filechooser'), press()]); await c.setFiles(file); };

const FLOWS = {
  async 'Role navigation: artist Feed Radio and listener home'() {
    const a = await person('sots');
    const nav = (p) => p.page.locator('.bottombar .barhalf button');
    const labels = (p) => nav(p).evaluateAll(items => items.map(x => x.getAttribute('aria-label')));
    const tabs = (p) => p.page.locator('.layer:not([hidden]) .tabs').first();
    await a.see('Judge now').waitFor();
    assert.deepEqual(await labels(a), ['Feed', 'Studio', 'Discover', 'Me']);
    assert.deepEqual(await tabs(a).getByRole('tab').allTextContents(), ['Hot', 'Recent', 'Following', 'News', 'Radio']);
    for (const width of [320, 390, 720, 1280]) {
      await a.page.setViewportSize({ width, height: 900 });
      const plus = await a.page.locator('.bottombar .plus').boundingBox();
      for (const button of await nav(a).all()) {
        const b = await button.boundingBox();
        assert.ok(b.x + b.width <= plus.x + 1 || b.x >= plus.x + plus.width - 1 ||
          b.y + b.height <= plus.y + 1 || b.y >= plus.y + plus.height - 1, 'Bottom navigation overlaps + at ' + width);
      }
      assert.equal(await a.page.evaluate(() => document.body.scrollWidth), width);
    }
    await a.page.setViewportSize({ width: 390, height: 844 });
    await tabs(a).getByRole('tab', { name: 'Radio' }).click();
    await a.page.waitForURL('**/radio');
    assert.equal(await tabs(a).getByRole('tab', { name: 'Radio' }).getAttribute('aria-selected'), 'true');
    assert.equal(await a.page.locator('.bottombar button[aria-label="Feed"]').getAttribute('aria-current'), 'page');
    await tabs(a).getByRole('tab', { name: 'Recent' }).click();
    await a.page.waitForURL(town.url + '/');
    assert.equal(await tabs(a).getByRole('tab', { name: 'Recent' }).getAttribute('aria-selected'), 'true');
    await a.done();
    const prior = (await call('kaylo', 'GET', '/v1/me')).user.hereFor;
    try {
      assert.equal((await call('kaylo', 'PATCH', '/v1/me', { hereFor: 'listen' })).status, 200);
      const l = await person('kaylo');
      await l.page.waitForURL('**/radio');
      await l.page.getByRole('heading', { name: 'Radio', exact: true }).waitFor();
      assert.deepEqual(await labels(l), ['Radio', 'Feed', 'Discover', 'Me']);
      assert.equal(await l.page.locator('.bottombar button[aria-label="Radio"]').getAttribute('aria-current'), 'page');
      await l.press('Feed');
      await tabs(l).getByRole('tab', { name: 'Hot' }).waitFor();
      assert.deepEqual(await tabs(l).getByRole('tab').allTextContents(), ['Hot', 'Recent', 'Following', 'News']);
      await l.press('Radio');
      await l.page.waitForURL('**/radio');
      await l.done();
      const shared = await person('kaylo', '/track/' + town.songs.night);
      assert.match(shared.page.url(), /\/track\//);
      await shared.page.locator('.layer:not([hidden])').waitFor();
      await shared.done();
    } finally {
      assert.equal((await call('kaylo', 'PATCH', '/v1/me', { hereFor: prior })).status, 200);
    }
  },
  async 'A song on a bad line: it comes in pieces, and what came through is not sent again'() {
    const p = await person('big_lenox', '/post'), size = wav(90), seen = []; let sent = 0, n = 0;
    await p.page.route(/\/audio\/piece\?at=/, async (r) => {
      const long = r.request().postDataBuffer()?.length ?? 0; n++;
      if (n === 2) { seen.push('cut'); return r.abort('connectionreset'); }
      sent += long;
      if (n === 4) { await r.fetch(); seen.push('unheard'); return r.abort('connectionreset'); }
      seen.push(new URL(r.request().url()).searchParams.get('at')); return r.continue();
    });
    let whole = 0; p.page.on('request', (r) => { if (r.method() === 'PUT' && /\/audio$/.test(r.url())) whole++; });
    await pick(p, () => p.page.getByText('A file on this phone').click(), { name: 'Slow road.wav', mimeType: 'audio/wav', buffer: size });
    await p.field('Name').fill('Slow road');
    await p.press('Post it');
    await p.see(/Posted, and up for judging/).waitFor({ timeout: 60_000 });
    const t = (await call('big_lenox', 'GET', '/v1/users/big_lenox/tracks')).tracks.find((x) => x.title === 'Slow road'), bytes = (await (await fetch(`http://127.0.0.1:${town.town}/v1/media/${t.id}/audio`, { headers: { authorization: `Bearer ${town.tokens.big_lenox}` } })).arrayBuffer()).byteLength;
    assert.ok(seen.includes('cut') && seen.includes('unheard'), String(seen));
    // Safari's engine doesn't show what a request carries; where each piece starts it does show, and no start may come twice.
    if (sent) assert.equal(sent, bytes, `sent ${sent} for ${bytes}: ${seen}`);
    const at = seen.map(Number).filter((x) => x >= 0); assert.deepEqual(at, [...new Set(at)].sort((a, b) => a - b), String(seen)); assert.equal(whole, 0);
    await p.done();
  },
  async 'Barvis listens: posted with tags of its own and measured in the browser, read, answered, switched off'() {
    const p = await person('kaylo', '/post'), words = 'the kettle sings at seven every morning\nmy mother folds the paper by the door\nI count the coins for coffee and a ticket\nand leave the rest of heaven on the floor';
    await pick(p, () => p.page.getByText('A file on this phone').click(), { name: 'Kettle.wav', mimeType: 'audio/wav', buffer: wav(12) });
    await p.field('Name').fill('Kettle'); await p.field('Lyrics').fill(words);
    await p.see('Automatic feedback, free on your first song').waitFor();
    const sound = p.page.getByRole('group', { name: 'How does it sound?' }), writing = p.page.getByRole('group', { name: 'What kind of writing is it?' });
    await sound.getByRole('checkbox', { name: 'Hip hop', exact: true }).click(); await sound.getByRole('button', { name: 'All 233' }).click();
    const all = p.page.getByRole('dialog'), find = all.getByPlaceholder('Type to find one'); await find.fill('Velvet drill'); await all.getByRole('button', { name: 'Add “velvet drill”' }).click();
    for (const k of ['Trap', 'Boom bap', 'Drill']) { await find.fill(k); await all.getByRole('checkbox', { name: k, exact: true }).first().click(); }
    await p.see('4 is the most').waitFor(); await all.getByRole('button', { name: 'Done' }).click(); await writing.getByRole('checkbox', { name: 'Storytelling' }).click();
    await p.page.getByLabel('What were you going for?').fill('Quiet on purpose'); await p.press('Post it');
    await p.page.waitForURL(/\/track\//); await p.see('Barvis is listening').waitFor();
    const id = p.page.url().split('/').pop(), t = (await call('kaylo', 'GET', `/v1/tracks/${id}`)).track;
    assert.deepEqual([t.sound, t.writing, t.goingFor], [['hip hop', 'velvet drill', 'trap', 'boom bap'], ['storytelling'], 'Quiet on purpose']);
    await fetch(`http://127.0.0.1:${town.town}/demo/barvis`, { method: 'POST' });
    await p.page.reload(); await p.see('Automatic feedback, now').click(); await p.page.waitForURL(/\/listened\//);
    // A tune at 330 Hz has no low end: only what was measured in this browser can tell.
    await p.see(/About \d+% of the measured energy is below 120 Hz\. If weight is part of your aim, audition one low-register change at a time\./).waitFor();
    await p.see(/Read it for \d+ credits/).waitFor();
    const offer = (await call('kaylo', 'GET', `/v1/tracks/${id}/barvis`)).barvis.offer;
    assert.deepEqual([offer.open, offer.why, offer.free], [true, null, false]);
    await p.press("That's on purpose"); await p.see("You said that's on purpose").waitFor(); await p.press('No'); await p.see('Thank you. He learns from that').waitFor();
    const note = (await call('kaylo', 'GET', `/v1/tracks/${id}/barvis`)).barvis.short.note; assert.deepEqual([note.useful, note.fix.some((x) => x.meant)], [false, true]);
    assert.ok(note.fix.some((x) => x.id === 'thin_low' && x.meant && /^About \d+% of the measured energy is below 120 Hz\./.test(x.text)));
    await p.press('Show me how').catch(() => {});
    // Nobody else hears of it, and it can be switched off.
    const other = await person('nova_slate', `/track/${id}`); await other.see('Kettle').waitFor(); assert.equal(await other.page.getByText('Barvis').count(), 0); await other.done();
    await p.page.goto(`${town.url}/edit/${id}`); await p.page.getByRole('switch', { name: /Let Barvis listen/ }).click(); await p.press('Save'); await p.see('Saved').waitFor();
    await p.page.goto(`${town.url}/track/${id}`); await p.see('Lyrics').waitFor(); assert.equal(await p.page.getByText('Barvis listened').count(), 0);
    // Without lyrics, the full read explains what it needs and takes nobody's credits.
    await p.page.goto(`${town.url}/listened/${town.songs.gold}`);
    await p.see('Add lyrics for a full review. If there are none, start your song’s goal with “Instrumental”.').waitFor();
    const bare = (await call('kaylo', 'GET', `/v1/tracks/${town.songs.gold}/barvis`)).barvis.offer;
    assert.deepEqual([bare.open, bare.why], [false, 'lyrics']);
    await p.press('Add lyrics'); await p.page.waitForURL(new RegExp(`/edit/${town.songs.gold}(?:[/?#]|$)`)); await p.done();
  },
  async 'A song on a line that goes dead: it says so, asks again, and never waits for Barvis'() {
    const p = await person('big_lenox', '/post'); let asked = 0;
    // The first try gets no answer at all, neither a yes nor a no.
    await p.page.route('**/js/vendor/opus-encoder.js', (r) => (asked++ ? r.continue() : undefined));
    await p.page.route('**/studio/build.json', () => {});
    await pick(p, () => p.page.getByText('A file on this phone').click(), { name: 'Dead air.wav', mimeType: 'audio/wav', buffer: wav(20) });
    await p.field('Name').fill('Dead air');
    await p.press('Post it');
    await p.see('Weak connection, still trying').first().waitFor({ timeout: 30_000 });
    await p.see(/Posted, and up for judging/).waitFor({ timeout: 60_000 });
    assert.ok(asked >= 2, String(asked));
    const said = await p.page.evaluate(() => JSON.parse(localStorage.getItem('dvx.postlog')).join(' | '));
    assert.match(said, /picked, .* read .* encoder .*weak line .* make .* ready, .* up/); assert.ok(!said.includes('Dead air'));
    await p.done();
  },
  async 'Deivox Radio: a mod picks a song, everyone hears the same line, and the artist is told'() {
    const m = await person('quietstorm', '/radio-picks');
    await m.see('First week here, and already this').waitFor(); await m.press('Add a song');
    await m.page.getByPlaceholder('Song or artist').fill('Loud Pack'); await m.page.getByRole('dialog').getByText('Loud Pack').click();
    await m.page.getByPlaceholder('Listeners see it while it plays').fill('Wake the block'); await m.press('Put it on'); await m.see('“Wake the block”').waitFor(); await m.done();
    const [a, b] = [await call('kaylo', 'GET', '/v1/radio'), await call('nova_slate', 'GET', '/v1/radio')];
    assert.deepEqual(a.line.map((t) => t.id), b.line.map((t) => t.id));
    const p = await person('kaylo', '/radio'); await p.see('Coming up').waitFor(); assert.equal(await p.page.getByLabel("The team's picks").count(), 0);
    const title = () => p.page.locator('.rdsong a.h1').textContent(), first = await title();
    await p.press('Next'); await p.page.waitForFunction((t) => document.querySelector('.rdsong a.h1').textContent !== t, first); await p.done();
    const l = await person('big_lenox', '/activity'); await l.see('is on Deivox Radio').waitFor(); await l.done();
  },
  async 'on somebody\'s song: they ask, a yes puts it on both pages, and a song that is long up gets its people'() {
    const p = await person('sots', '/activity'); await p.page.getByText('Invites (').click(); await p.see("Kay Lo says you're on Gold Teeth").waitFor();
    await p.press('Put me on it'); await p.see("You're on it. It's on your page now").waitFor();
    assert.ok((await call('sots', 'GET', '/v1/users/sots/tracks')).tracks.some((t) => t.id === town.songs.gold));
    const k = await person('kaylo', '/activity'); await k.see('is on Gold Teeth now').waitFor(); await k.done();
    await p.page.goto(`${town.url}/track/${town.songs.wicked}`); await p.page.getByRole('button', { name: 'More' }).first().click(); await p.page.getByText('Edit', { exact: true }).click(); await p.see('Collaborators').waitFor();
    const who = p.page.getByPlaceholder('A name or a @handle'); await who.fill('nova'); await p.page.getByText('@nova_slate').click(); await who.fill('Big Unc'); await p.page.getByText('Add “Big Unc” as a name').click();
    await p.press('Save'); await p.see('Saved').waitFor(); await p.done();
    const t = (await call('sots', 'GET', `/v1/tracks/${town.songs.wicked}`)).track; assert.deepEqual([t.feats.length, t.asked.map((u) => u.handle), t.guests], [0, ['nova_slate'], ['Big Unc']]);
    const n = await person('nova_slate', `/track/${town.songs.wicked}`); await n.see("SotS the Artist says you're on this song").waitFor(); await n.press('No'); await n.see('All right, you stay off it').waitFor(); await n.done();
    assert.deepEqual((await call('sots', 'GET', `/v1/tracks/${town.songs.wicked}`)).track.asked, []);
  },
  async 'the team hides a song, its artist hears why, and it comes back'() {
    const id = town.songs.moving, m = await person('quietstorm', `/track/${id}`);
    await m.press('Team tools'); await m.see('Pick it').waitFor(); assert.equal(await m.page.getByText('Take it down for good').count() + await m.page.getByText('Hide it').count(), 0, 'not for a mod');
    assert.match(await m.page.getByRole('dialog').textContent(), /Only the owner can do that|They’re on the team too/, 'nor something of the owner’s');
    await m.page.goto(`${town.url}/track/${town.songs.night}`); await m.press('Team tools'); await m.page.getByRole('button', { name: /^Hide it/ }).click(); await m.page.getByRole('radio', { name: 'Something else' }).click();
    await m.page.getByPlaceholder('A word to them').fill('Ask the producer first'); await m.page.getByRole('dialog').getByRole('button', { name: 'Hide it', exact: true }).click(); await m.see("It's hidden").waitFor();
    assert.equal((await call('kaylo', 'GET', `/v1/tracks/${town.songs.night}`)).status, 404);
    const v = await person('versace_v', '/activity'); await v.see('Ask the producer first').waitFor(); await v.done();
    await m.press('Team tools'); await m.page.getByRole('button', { name: /^Put it back/ }).click(); await m.see("It's back up").waitFor(); await m.done();
    assert.equal((await call('kaylo', 'GET', `/v1/tracks/${town.songs.night}`)).status, 200);
    const k = await person('kaylo', `/track/${town.songs.night}`); await k.see('Night Shift').waitFor(); assert.equal(await k.page.getByLabel('Team tools').count(), 0); await k.done();
  },
  async 'the team takes one picture off a page, whose it is hears why, and it comes back'() {
    const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64');
    const put = await fetch(`http://127.0.0.1:${town.town}/v1/me/avatar`, { method: 'PUT', headers: { authorization: `Bearer ${town.tokens.kaylo}`, 'content-type': 'image/png' }, body: png }), at = (await put.json()).user.avatar;
    const status = async () => (await fetch(town.url + at)).status;
    assert.equal(await status(), 200);
    const m = await person('quietstorm', '/u/kaylo'); await m.press('Team tools'); await m.see('Profile picture').waitFor();
    assert.ok(await m.page.locator('.teampic img').first().evaluate((i) => i.decode().then(() => i.naturalWidth > 0)), 'the team sees it');
    await m.page.locator('.teampic').first().getByText('Take it off').click(); await m.page.getByRole('radio', { name: 'Something else' }).click(); await m.press('Take it off'); await m.see("It's off").waitFor();
    assert.equal(await status(), 404);
    const k = await person('kaylo', '/activity'); await k.see(/The team took down your profile picture: Something else/).waitFor(); await k.done();
    await m.press('Team tools'); await m.see('Off. Its file is deleted after 30 days').waitFor(); assert.ok(await m.page.locator('.teampic img').first().evaluate((i) => i.decode().then(() => i.naturalWidth > 0)), 'and still does');
    await m.page.locator('.teampic').first().getByText('Put it back').click(); await m.see("It's back up").waitFor(); assert.equal(await status(), 200); await m.done();
  },
  async 'Leagues and Battle Radio: in for a week, out again, and what is on air'() {
    const p = await person('kaylo', '/battles?tab=4'); await p.see('Acapella · voice only').waitFor(); await p.see('On Beat · same beat').waitFor();
    await p.page.getByRole('button', { name: 'Join · 1 round · 0 signed up' }).first().click(); await p.page.getByRole('dialog').getByRole('button', { name: 'Join', exact: true }).click(); await p.see('Entered · 1 round · 1 signed up').waitFor();
    await p.page.getByText('Pause next week').click(); await p.see('Entered · 1 round · 1 signed up').waitFor({ state: 'hidden' });
    await p.page.goto(`${town.url}/battles?tab=5`); await p.see('Battle Radio').waitFor(); await p.see(/Play the lineup|No battles on air yet/).waitFor(); await p.done();
    // A server that is older than the site says so, and doesn't show a number.
    const o = await person('kaylo', '/'); await o.page.route('**/v1/leagues', (r) => r.fulfill({ status: 404, contentType: 'application/json', body: '{"error":"not_found"}' }));
    await o.page.goto(`${town.url}/battles?tab=4`); await o.see(/isn't ready yet/).waitFor(); await o.done();
  },
  async 'buying credits and membership, with a stand-in for the payment company'() {
    const p = await person('kaylo', '/shop'), had = (await call('kaylo', 'GET', '/v1/me')).user.credits, open = (site) => fetch(`http://127.0.0.1:${town.town}/demo/shop`, { method: 'POST', body: JSON.stringify({ site }) });
    await p.see('Nothing for sale yet').waitFor(); await open(town.url); await p.page.reload();
    await p.page.getByRole('button', { name: /550/ }).click(); await p.see('550 credits for $4.99, once').waitFor(); await p.press("That's fine, go to pay");
    await p.see('Thank you. 550 credits are yours').waitFor(); assert.equal((await call('kaylo', 'GET', '/v1/me')).user.credits, had + 550);
    await p.press('Be a member for $3.99 a month'); await p.see('every month until you stop it').waitFor(); await p.press("That's fine, go to pay"); await p.see("Thank you. You're a member").waitFor();
    await p.press('Stop renewing'); await p.press('Stop it'); await p.see("It won't renew").waitFor(); await p.press('Keep it going'); await p.press('Stop renewing');
    await p.page.goto(`${town.url}/terms`); await p.see('Membership renews until you stop it').waitFor(); await open(null); await p.done();
  },
  async 'out of free sends: for credits, and for those who are short, a pack and back again'() {
    const open = (site) => fetch(`http://127.0.0.1:${town.town}/demo/shop`, { method: 'POST', body: JSON.stringify({ site }) }), S = town.songs; await open(town.url);
    // Somebody else's song, with one's own free send; the artist hears who it was.
    const p = await person('oldtown_jay', `/track/${S.gold}`); await p.page.getByRole('button', { name: 'Send it to Hot' }).first().click(); await p.see('Kay Lo hears that it was you').waitFor(); await p.press("Use this week's free send"); await p.see('Gold Teeth is in Hot').waitFor();
    const k = await person('kaylo', '/activity'); await k.page.getByText('sent Gold Teeth to Hot').waitFor(); await k.done();
    // The next one costs credits, and there aren't enough: on a Monday the week's prizes are out, and with one there would be.
    await fetch(`http://127.0.0.1:${town.town}/demo/credits`, { method: 'POST', body: JSON.stringify({ handle: 'oldtown_jay', credits: 12 }) });
    await p.page.goto(`${town.url}/track/${S.porch}`); await p.page.getByRole('button', { name: 'Send it to Hot' }).first().click(); await p.see('Your free send is used').waitFor(); await p.page.getByText(/credits are missing/).waitFor();
    await p.press('Get 60 credits for $0.99'); await p.press("That's fine, go to pay"); await p.see('Thank you. 60 credits are yours').waitFor();
    await p.page.goto(`${town.url}/track/${S.porch}`); await p.page.getByRole('button', { name: 'Send it to Hot' }).first().click(); await p.press('Send it for 20 credits'); await p.see('Still Raining is in Hot').waitFor();
    await open(null); await p.done();
  },
  async 'membership for somebody else, with credits and by card'() {
    const open = (site) => fetch(`http://127.0.0.1:${town.town}/demo/shop`, { method: 'POST', body: JSON.stringify({ site }) }); await open(town.url);
    const p = await person('sots', '/u/versace_v'), gift = async () => { await p.page.getByRole('button', { name: 'More', exact: true }).first().click(); await p.page.getByText('Give membership', { exact: true }).click(); };
    await gift(); await p.press('A week for 120 credits'); await p.press('Give it'); await p.page.getByText('is a member now').waitFor();
    await p.page.reload(); await gift(); await p.page.getByRole('switch', { name: 'Leave my name out' }).click(); await p.press('A month for $3.99'); await p.press("That's fine, go to pay"); await p.see('Thank you. @versace_v is a member now').waitFor();
    const v = await person('versace_v', '/activity'); await v.page.getByText('gave you a week of membership').waitFor(); await v.page.getByText('Somebody gave you a month of membership').waitFor(); await v.done();
    await open(null); await p.done();
  },
  async 'a review by the team: paid for, heard to its end, written, read'() {
    const S = town.songs, later = (ms) => fetch(`http://127.0.0.1:${town.town}/demo/later`, { method: 'POST', body: JSON.stringify({ ms }) });
    await fetch(`http://127.0.0.1:${town.town}/demo/credits`, { method: 'POST', body: JSON.stringify({ handle: 'sots', credits: 392 }) });
    const { credits } = (await call('sots', 'GET', '/v1/me')).user;
    const p = await person('sots', `/track/${S.wicked}`); await p.press('Get feedback'); await p.press('Get a review for 200 credits'); await p.press('Send it'); await p.see("It's in the line").waitFor();
    assert.equal((await call('sots', 'GET', '/v1/me')).user.credits, credits - 200);
    // The mod has one in hand already: gives it back, then takes this one.
    const m = await person('quietstorm', '/team'); await m.page.getByRole('link', { name: /Team reviews/ }).click(); await m.press('Go on'); await m.page.getByRole('button', { name: 'More', exact: true }).locator('visible=true').first().click(); await m.page.getByText('Give it back', { exact: true }).click(); await m.page.getByRole('dialog').getByRole('button', { name: 'Give it back' }).click();
    await m.see('Waiting, the oldest first').waitFor(); await m.page.locator('.row', { hasText: 'South Wicked' }).getByRole('button', { name: 'Take it' }).click(); await m.see('Hear all of it first').waitFor();
    assert.equal(await m.page.getByText('Rapped', { exact: true }).count(), 0, 'nothing to write on before it is heard');
    const id = /review\/(\w+)/.exec(m.page.url())[1]; let ms = 0, form = null;
    for (let i = 0; i < 30 && !form; i++) { await later(25_000); ms += 25_000; form = (await call('quietstorm', 'POST', `/v1/team/reviews/${id}/ping`, { positionMs: Math.min(ms, 210_000) })).form; }
    await m.page.reload(); await m.see('Rapped').waitFor();
    const SAY = ['The glove box line tells you who he is in six words', 'You talk the verse and only sing where it hurts', 'You wait for the snare every time, change that once before the last hook', 'The steel guitar leaves a hole just as wide as your voice', 'The low end of the guitar covers your first words in every verse', 'I would play it again on a long drive, for the second verse'];
    for (const [i, box] of (await m.page.getByPlaceholder('About this song, in a sentence or two').all()).entries()) { await m.page.getByRole('radiogroup').nth(i + 1).getByRole('radio').nth(3).click(); await box.fill(SAY[i]); }
    await m.page.getByRole('button', { name: /^Mark / }).click(); await m.page.getByPlaceholder('What happens there').fill('the slide guitar answers you');
    await m.page.getByPlaceholder('So they keep it').fill('The second verse, from the porch to the road'); await m.page.getByPlaceholder('Something they can do').fill('Turn the guitar down where you start to talk');
    // What is written is still there after the phone went off.
    await m.page.reload(); await m.see('Rapped').waitFor(); assert.equal(await m.page.getByPlaceholder('Something they can do').inputValue(), 'Turn the guitar down where you start to talk');
    await m.page.getByRole('switch', { name: 'Put this up for featuring?' }).click(); await m.page.getByRole('button', { name: /^Send it to/ }).click(); await m.page.getByText('has your review').waitFor(); await m.done();
    await p.page.goto(`${town.url}/activity`); await p.page.getByText('shortlist for featuring').first().click(); await p.see('Turn the guitar down where you start to talk').waitFor(); await p.see('Shortlisted for featuring').waitFor();
    await p.press('Read all 6 parts'); await p.see(SAY[4]).waitFor(); await p.press('It did'); await p.see('You said it helped. They hear about that.').waitFor(); await p.done();
  },
  async 'join, write the code down, leave, come back'() {
    const { code } = await call('sots', 'POST', '/v1/invites', {});
    const p = await person(null, `/account?invite=${code}`);
    await p.field('Handle').fill('@Fresh_One'); await p.field('Artist name').fill('Fresh One'); await p.field('Password').fill('four words in here'); await p.field('Confirm password').fill('four words in here');
    assert.equal(await p.field('Invite code').inputValue(), code);
    await p.field('Date of birth').fill('1990-01-01'); await p.press('Join');
    await p.see('Write this down').waitFor(); await p.press('I have it somewhere safe');
    await p.see('Judge now').waitFor();
    assert.equal(await p.page.evaluate(() => document.cookie), '', 'No script can read the sign-in');
    assert.ok(!(await p.page.evaluate(() => JSON.stringify({ ...localStorage }))).includes('Bearer'));
    await p.page.goto(`${town.url}/settings`); await p.press('Sign out'); await p.see('Sign out on this phone?').waitFor(); await p.page.getByRole('dialog').getByRole('button', { name: 'Sign out', exact: true }).click();
    await p.page.getByRole('button', { name: 'Feed', exact: true }).click(); await p.see('Good to see you').waitFor();
    await p.field('Handle or email').fill('fresh_one'); await p.field('Password').fill('not that one at all'); await p.press('Sign in');
    await p.page.getByRole('alert').waitFor();
    await p.field('Password').fill('four words in here'); await p.press('Sign in'); await p.see('Judge now').waitFor();
    await p.page.reload(); await p.see('Judge now').waitFor();
    await p.done();
  },
  async 'a song from a file goes up, plays, and is an Opus file as the app makes them'() {
    const p = await person('mina' in town.tokens ? 'mina' : 'minaray', '/post');
    await pick(p, () => p.page.getByRole('button', { name: /A file on this phone/ }).click(), { name: 'Porch_Swing 92bpm.wav', mimeType: 'audio/wav', buffer: wav() });
    await p.see(/^Ready, /).waitFor();
    assert.equal(await p.field('Name').inputValue(), 'Porch Swing 92bpm');
    await p.field('Name').fill('Porch Swing'); await p.field('About it').fill('Made on the website #porch'); await p.press('Post it');
    await p.see('Posted, and up for judging').waitFor(); await p.page.waitForURL(/\/track\//);
    const id = p.page.url().split('/').pop(), t = (await call('minaray', 'GET', `/v1/tracks/${id}`)).track;
    assert.equal(t.title, 'Porch Swing'); assert.equal(t.status, 'live'); assert.ok(Math.abs(t.durationMs - 10_000) <= 1); assert.equal(t.peaks.length, 120);
    const bytes = Buffer.from(await (await fetch(`http://127.0.0.1:${town.town}${new URL(t.audio, 'http://x').pathname}${new URL(t.audio, 'http://x').search}`, { headers: { authorization: `Bearer ${town.tokens.minaray}` } })).arrayBuffer());
    assert.equal(bytes.toString('latin1', 0, 4), 'OggS'); assert.equal(bytes.toString('latin1', 28, 36), 'OpusHead'); assert.equal(bytes[37], 2);
    if (!spawnSync('ffprobe', ['-version']).error) assert.match(spawnSync('ffprobe', ['-v', 'error', '-show_entries', 'stream=codec_name,channels', '-of', 'csv=p=0', '-'], { input: bytes }).stdout.toString(), /opus,2/);
    await p.press('Play Porch Swing');
    await p.page.waitForFunction(() => document.querySelector('.songbar .num')?.textContent.includes('/'), null, { timeout: 8000 });
    await p.done();
  },
  async 'a song that was refused comes back to its form'() {
    const p = await person('kaylo', '/post');
    await pick(p, () => p.page.getByRole('button', { name: /A file on this phone/ }).click(), { name: 'broken.mp3', mimeType: 'audio/mpeg', buffer: Buffer.from('this is not a song at all') });
    await p.see("Couldn't read that song").waitFor();
    assert.ok(await p.page.getByRole('button', { name: 'Post it' }).isDisabled());
    await p.done();
  },
  async 'judging: blind, three marks, and whose it was after'() {
    const p = await person('rookiemarz', '/judge');
    await p.press('Go'); await p.see('Impression').waitFor();
    const a = (await call('rookiemarz', 'POST', '/v1/judge/next')).assignment;
    assert.ok(!(await p.page.locator('.layer:not([hidden])').innerText()).includes('@'));
    for (const [k, n] of [['Bars', 9], ['Delivery', 7], ['Impression', 8]]) { const s = p.page.getByRole('slider', { name: k }), b = await s.boundingBox(); await p.page.mouse.click(b.x + 14 + ((b.width - 28) * (n - 1)) / 9, b.y + b.height / 2); assert.equal(await s.getAttribute('aria-valuenow'), String(n)); }
    await later(200_000); await call('rookiemarz', 'POST', `/v1/judge/${a.id}/ping`, { positionMs: a.needMs + 1000 });
    await p.page.getByPlaceholder('What works, and what would make it better?').fill('The hook comes in late, bring it up to the first 20 seconds');
    await p.press('Rate it'); await p.see("You've earned").waitFor(); await p.see('+1 credit').waitFor(); await p.see('It was').waitFor();
    await p.done();
  },
  async 'an open battle and a call-out are answered from the card'() {
    const p = await person('rookiemarz', '/battles?tab=1');
    await p.see('Opens when answered').waitFor(); await p.see("Blind: both verses open once it's answered.").waitFor(); await p.see('Check it out').waitFor();
    await p.press('Respond'); await p.see("The verse you're answering. Blind until you do").waitFor(); await p.see('Or send what you have').waitFor(); await p.done();
    const s = await person('sots', '/battles?tab=2'); await s.press('Answer it'); await s.see("The verse you're answering").waitFor(); await s.done();
  },
  async 'voting only after both were heard'() {
    const p = await person('rookiemarz', `/battle/${town.live}`);
    await p.press('Vote for Kay Lo', false); await p.see('Hear both verses first').waitFor();
    for (const side of ['by', 'to']) { await call('rookiemarz', 'POST', `/v1/battles/${town.live}/heard`, { side, ms: 0 }); await later(60_000); await call('rookiemarz', 'POST', `/v1/battles/${town.live}/heard`, { side, ms: 60_000 }); }
    await p.page.reload(); await p.see('Who took it?').waitFor(); await p.press('Vote for Kay Lo', false);
    await p.see('%').waitFor(); assert.equal((await call('rookiemarz', 'GET', `/v1/battles/${town.live}`)).battle.yourVote, 'by');
    await p.done();
  },
  async 'talking, both ways, without reloading'() {
    const a = await person('sots', '/chat/minaray'), b = await person('minaray', '/chat/sots');
    await a.see('leave the last eight').waitFor(); await b.see('leave the last eight').waitFor();
    await a.page.getByLabel('Message', { exact: true }).fill('From the website'); await a.press('Send'); await a.see('From the website').waitFor(); await b.see('From the website').waitFor();
    await b.page.getByLabel('Message', { exact: true }).fill('Got it, from the other one'); await b.press('Send'); await a.see('Got it, from the other one').waitFor();
    await a.done(); await b.done();
  },
  async 'liking, throwing one, saying something'() {
    const p = await person('nova_slate', `/track/${town.songs.storm}`), was = (await call('nova_slate', 'GET', `/v1/tracks/${town.songs.storm}`)).track;
    await p.see('Barometer').waitFor(); await p.press(was.youLiked ? 'Liked' : 'Like'); await p.press('React'); await p.press('GOAT');
    await p.page.getByLabel('Write to Quiet Storm').fill('The pen on this'); await p.press('Send'); await p.see('The pen on this').waitFor();
    const now = (await call('nova_slate', 'GET', `/v1/tracks/${town.songs.storm}`)).track;
    assert.equal(!!now.youLiked, !was.youLiked); assert.equal(now.comments, (was.comments || 0) + 1); assert.notEqual((now.yourReactions || []).includes('goat'), (was.yourReactions || []).includes('goat'));
    await p.done();
  },
  async 'holding the like down opens every reaction, and a tap still only likes'() {
    const p = await person('nova_slate', `/track/${town.songs.storm}`), mine = async () => (await call('nova_slate', 'GET', `/v1/tracks/${town.songs.storm}`)).track, was = await mine();
    await p.see('Barometer').waitFor(); const like = p.page.getByRole('button', { name: was.youLiked ? 'Liked' : 'Like', exact: true }), box = await like.boundingBox();
    await p.page.mouse.move(box.x + box.width / 2, box.y + box.height / 2); await p.page.mouse.down(); await p.page.locator('.picker').waitFor(); await p.page.mouse.up();
    const edge = await p.page.locator('.picker').boundingBox(), wide = p.page.viewportSize().width; assert.ok(edge.x >= 0 && edge.x + edge.width <= wide && edge.y >= 0, 'all of it is on the screen');
    assert.equal(await p.page.locator('.picker button').count(), 6); await p.press('Smooth'); await p.page.locator('.picker').waitFor({ state: 'detached' });
    for (let i = 0; i < 40 && (await mine()).yourReactions?.includes('smooth') === !!was.yourReactions?.includes('smooth'); i++) await p.page.waitForTimeout(100);
    const now = await mine(); assert.notEqual(!!now.yourReactions?.includes('smooth'), !!was.yourReactions?.includes('smooth')); assert.equal(!!now.youLiked, !!was.youLiked);
    await p.press('React'); await p.page.locator('.picker').waitFor(); await p.page.keyboard.press('Escape'); await p.page.locator('.picker').waitFor({ state: 'detached' });
    await p.press('React'); await p.press('Smooth'); await p.done();
  },
  async 'Barvis opens the place, leaves the tap to them, and learns only with a yes'() {
    const p = await person('sots', '/'), card = p.page.getByRole('dialog'), box = card.getByRole('textbox');
    const open = async () => { if (!(await card.count())) { await p.press('Make something'); await p.page.getByText('Ask Barvis').click(); } await card.getByText("Let's go record").waitFor(); };
    const ask = async (l) => { await box.fill(l); await box.press('Enter'); };
    await p.see('Judge now').waitFor(); await open(); await ask('open the charts'); await p.page.waitForURL(/charts\/songs/); await p.see('Top charts').waitFor(); await card.waitFor({ state: 'detached' });
    await p.page.goto(town.url); await open(); await ask('pull up kay lo'); await p.page.waitForURL(/\/u\/kaylo/);
    // Following, writing, sending to Hot: shown, never done.
    const before = (await call('sots', 'GET', '/v1/users/dre_sleep')).user;
    await p.page.goto(town.url); await open(); await ask('text nova slate that i love the song'); await p.see('That one is yours to tap').waitFor(); await p.press('Show me'); await p.page.waitForURL(/\/chat\/nova_slate/);
    assert.equal(await p.page.locator('textarea, .inputbar input').first().inputValue(), '', 'nothing is written for them');
    assert.deepEqual((await call('sots', 'GET', '/v1/users/dre_sleep')).user?.youFollow, before?.youFollow);
    // A question, an answer, and what isn't there.
    await p.page.goto(town.url); await open(); await ask('how do i earn credits'); await card.getByText('Judge songs: words that name').waitFor();
    // Cleared, the next words go straight in.
    await p.press('Clear the words'); await p.page.keyboard.type('turn the voice up'); await box.press('Enter'); await card.getByText('Open a song first').waitFor();
    // He learns from a line only when they say so.
    const told = async () => (await call('sots', 'GET', '/v1/admin/problems')).problems.filter((x) => /Barvis misheard/.test(x.what));
    const had = (await told()).length;
    await ask('asdf qwer'); await p.see("That's not what I meant").click(); await p.see('Only this line and what he made of it go out').waitFor(); await card.getByRole('button', { name: 'No', exact: true }).click(); assert.equal((await told()).length, had);
    await ask('zxcv poiu'); await p.see("That's not what I meant").click(); await card.getByRole('button', { name: 'Send it' }).click(); await p.see('He learns from it').waitFor();
    await p.page.waitForTimeout(800); const now = await told(); assert.equal(now.length, had + 1); assert.match(now[0].what, /zxcv poiu/); assert.doesNotMatch(now[0].details, /zxcv/);
    await p.done();
  },
  async 'Barvis works without an account, and says when a place needs one'() {
    const p = await person(null, '/'); await p.press('Make something'); await p.page.getByText('Ask Barvis').click(); const box = p.page.getByRole('dialog').getByRole('textbox'); await p.see("Let's go record").waitFor();
    await box.fill('open my chats'); await box.press('Enter'); await p.page.waitForURL(/account/); await p.done();
  },
  async 'whoever joined when it was 13 is asked once whether they are 18'() {
    const p = await person('sots', '/', false); await p.see('Are you 18 or older?').waitFor();
    await p.press("I'm 18 or older"); await p.see('Are you 18 or older?').waitFor({ state: 'hidden' }); await p.page.reload(); await p.see('Swing on the Porch').waitFor(); assert.equal(await p.page.getByText('Are you 18 or older?').count(), 0); await p.done();
    const no = await person('kaylo', '/', false); await no.see('Are you 18 or older?').waitFor(); const left = no.page.waitForResponse((r) => r.url().endsWith('/v1/signout')); await no.press('Sign out'); await left; await no.see('Are you 18 or older?').waitFor({ state: 'hidden' }); assert.equal((await no.page.evaluate(() => fetch('/v1/me').then((r) => r.status))), 401); await no.done();
  },
  async 'back goes where it should, and closes a sheet first'() {
    const p = await person('sots', '/');
    await p.see('Swing on the Porch').waitFor(); await p.press('Discover'); await p.see('Get recognized').waitFor(); await p.page.getByRole('link', { name: 'Charts' }).click(); await p.see('Top charts').waitFor();
    await p.page.locator('a[href^="/track/"]:visible').first().click(); /* whichever leads: on a Monday the town's older plays are last week's */ await p.page.waitForURL(/track/); await p.press('Share'); await p.see('Send in a chat').waitFor();
    await p.page.goBack(); await p.see('Send in a chat').waitFor({ state: 'hidden' }); assert.match(p.page.url(), /track/);
    await p.page.goBack(); await p.see('Top charts').waitFor(); await p.press('Back'); await p.see('Get recognized').waitFor(); await p.press('Feed'); await p.see('Judge now').waitFor();
    await p.done();
  },
  async 'a photo and a crew'() {
    const p = await person('big_lenox', '/photo');
    const png = await p.page.evaluate(async () => { const c = document.createElement('canvas'); c.width = 600; c.height = 400; c.getContext('2d').fillStyle = '#c84'; c.getContext('2d').fillRect(0, 0, 600, 400); return c.toDataURL('image/png').split(',')[1]; });
    await pick(p, () => p.page.getByRole('button', { name: /Pick a photo/ }).click(), { name: 'flyer.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64') });
    await p.page.getByRole('button', { name: 'Change it' }).waitFor(); await p.field('Say something').fill('Friday'); await p.press('Post it'); await p.page.waitForURL(/track/); await p.see('Friday').waitFor();
    await p.page.goto(`${town.url}/crew-new`); await p.field('Name').fill('Web Heads'); await p.press('Start it'); await p.page.waitForURL(/crew\/web-heads/); await p.see('Crew chat').waitFor();
    await p.done();
  },
  async 'titles: told once, worn in an order of their own, seen by others, taken off again, and given by an admin'() {
    const town = await start({ args: ['--titles'] }), ask = (who, method, path, body) => fetch(`http://127.0.0.1:${town.town}${path}`, { method, headers: { authorization: `Bearer ${town.tokens[who]}`, 'content-type': 'application/json' }, body: body && JSON.stringify(body) }).then((r) => r.json());
    try {
      const p = await person('nova_slate', '/discover', true, town);
      await p.see('titles are yours').waitFor(); await p.press('Pick what you wear'); await p.page.waitForURL(/\/titles/);
      const tile = (t) => p.page.getByRole('button', { name: t }).locator('visible=true').first(), worn = async (want) => { let w; for (let i = 0; i < 50; i++) { w = (await ask('nova_slate', 'GET', '/v1/me/titles')).worn; if (String(w) === String(want)) return; await p.page.waitForTimeout(100); } assert.deepEqual(w, want); };
      await tile('First W').click(); await worn(['first_w']); await tile('Locked In').click(); await worn(['first_w', 'locked_in']);
      assert.equal((await ask('kaylo', 'GET', '/v1/users/nova_slate')).user.title.name, 'First W');
      await p.page.reload(); await p.see('Yours').waitFor(); assert.equal(await p.see('titles are yours').count(), 0, 'told once'); await p.press('Wear none'); await worn([]); await p.done();
      const a = await person('sots', '/u/oldtown_jay', true, town); await a.press('Team tools'); await a.page.getByText('Give a title').click(); await a.page.getByText('Ambassador', { exact: true }).click(); await a.press('Give it'); await a.see('has it now').waitFor();
      assert.ok((await ask('oldtown_jay', 'GET', '/v1/me/titles')).have.some((t) => t.id === 'ambassador')); await a.done();
    } finally { town.stop(); }
  },
};
let bad = 0;
for (const [name, run] of Object.entries(FLOWS)) {
  if (!name.includes(only)) continue;
  const t = Date.now();
  try { await run(); console.log(`FLOW ok   ${name} (${((Date.now() - t) / 1000).toFixed(1)} s)`); } catch (e) { bad++; console.log(`FLOW FAIL ${name}: ${String(e.stack || e).slice(0, 1200)}`); for (const c of browser.contexts()) { for (const g of c.pages()) console.log('  THERE', g.url(), (await g.evaluate(() => (document.querySelector('.over-all.on') || document.body).innerText).catch(() => '')).replace(/\s+/g, ' ').slice(0, 500)); await c.close(); } }
}
console.log(`FLOWS ${kind}: ${bad ? `${bad} failed` : 'all good'}`);
await browser.close(); town.stop();
process.exit(bad ? 1 : 0);
