import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { closest, ways, fold, apart, sound } from '../src/find.js';

const NAMES = ['Fortune500', 'SonOfTheSouth', 'WickedP', 'Thesis', 'Kaydence', 'Kay Flow', 'K4Y', 'Trizen3Ɛnergy', 'Lil Phoenix', '$avage Son', 'Xzibit A', '50 Cent Tribute', 'Two Tone', 'Midnight Oil', 'DJ Knightmare', 'Señor Beats', 'A$AP Kenny', 'Ghost Writer', 'Rhyme Syndicate', 'Forty Below', '𝕹𝖔𝖛𝖆 Kid', 'B£NT$', '808', 'Da Hypeman', 'UrWetDream7', 'EmKō'];
const find = (q) => closest(q, NAMES, (n) => [[n, 1]]);

test('the right one comes first, however it is typed', () => {
  for (const [name, ...typed] of [
    ['Fortune500', 'Fortune 500', 'fortune500', 'FORTUNE-500', 'fortune5', 'fortunes 500', 'fourtune 500', 'forutne', 'frotune500', 'fortune five hundred', 'fortune 5 double 0', '500 fortune', 'f0rtune 500', 'fo'],
    ['SonOfTheSouth', 'son of the south', 'sonofsouth', 'sun of the south', 'son of da south', 'sonofthesuoth', 'south son'],
    ['WickedP', 'wicked p', 'wikid p', 'wickd'], ['Thesis', 'thesus', 'thisis', 'tehsis'], ['Kaydence', 'kadence', 'kaydense', 'cadence'], ['Kay Flow', 'kayflow', 'key flow', 'kay_flow'],
    ['Trizen3Ɛnergy', 'trizen energy', 'trizenenergy', 'trizen3e'], ['Lil Phoenix', 'little phoenix', 'fenix', 'phoneix'], ['$avage Son', 'savage', 'savage son', 'savag son'], ['Xzibit A', 'exhibit', 'xibit'],
    ['50 Cent Tribute', 'fifty cent', '50cent', '50 cnet'], ['Two Tone', '2 tone', '2tone', 'to tone'], ['Midnight Oil', 'midnite oil', 'midnight', 'midnigt oli'], ['DJ Knightmare', 'nightmare', 'dj nightmare'],
    ['Señor Beats', 'senor beats', 'senor beets'], ['A$AP Kenny', 'asap', 'asap keny', 'a$ap'], ['Ghost Writer', 'ghostwriter', 'gost writer'], ['Rhyme Syndicate', 'rime sindicate'], ['Forty Below', '40 below', 'fortybelow'], ['𝕹𝖔𝖛𝖆 Kid', 'nova kid', 'nova', 'nvoa'],
    ['B£NT$', 'bents', 'bent$', 'bentz'], ['808', '808', 'eight oh eight', 'eight o eight'], ['Da Hypeman', 'hype man', 'the hypeman', 'dahypman'], ['UrWetDream7', 'your wet dream', 'dream'], ['EmKō', 'emko', 'em ko'],
  ]) for (const q of typed) assert.equal(find(q)[0], name, `“${q}” gave ${find(q).slice(0, 3)}`);
});

test('what is typed right isn’t buried in guesses, and nonsense finds nothing', () => {
  assert.deepEqual(find('thesis'), ['Thesis']);
  assert.ok(find('kay').length <= 3);
  for (const q of ['zzzz', 'drake', 'hello world', 'xylophone', '!!!', '   ', '900', '🔥']) assert.deepEqual(find(q), [], q);
  for (const q of ['((((', '%', "'; DROP TABLE users;--", '\\', 'a'.repeat(60), '1'.repeat(60)]) find(q);
});

test('the parts', () => {
  assert.equal(fold('Ünïcödé Ɛ Кay'), 'unicode e kay');
  assert.ok(ways('five hundred and two').some((w) => w.all.startsWith('500')) || ways('five hundred').some((w) => w.all === '500'));
  assert.ok(ways('twenty one').some((w) => w.all === '21'));
  assert.ok(ways('triple 6').some((w) => w.all === '666'));
  assert.ok(apart('fortune', 'fotrune') < 1 && apart('fortune', 'fortunne') <= 0.5 && apart('kay', 'xylophone', 2) > 2);
  assert.equal(sound('phoenix'), sound('fenix'));
  assert.equal(sound('knight'), sound('nite'));
});

test('three thousand names are looked through in no time', () => {
  const many = Array.from({ length: 3000 }, (_, i) => `${NAMES[i % NAMES.length]} ${String.fromCharCode(97 + (i % 26))}${(i * 7919).toString(36)}`);
  closest('warm up', many, (n) => [[n, 1]]);
  const t = performance.now();
  for (const q of ['fortune 500', 'son of the south', 'midnite oil', 'wikid p', 'kay']) closest(q, many, (n) => [[n, 1]]);
  assert.ok(performance.now() - t < 1500);
});

test('every search box takes it: artists, songs, beats, battles, crews, playlists, rooms, @names', async () => {
  const w = world(), boss = await w.user('boss'), a = await w.user('fortune'), b = await w.user('sonofthesouth'), c = await w.user('kaydence');
  await w.patch('/v1/me', a, { displayName: 'Fortune500' });
  await w.patch('/v1/me', b, { displayName: 'SotS the Artist' });
  const song = await w.track(b, 'Spirit of the Tribe', 60_000, { description: '#Lofi', lyrics: 'I just wanna swim\nwith the spirits in the sky', guests: ['WickedP'], feats: ['kaydence'] });
  await w.post(`/v1/tracks/${song}/feat`, c);
  const other = await w.track(c, 'Blue Hour', 60_000);
  const find = async (q, kind) => (await w.get(`/v1/search?q=${encodeURIComponent(q)}&in=${kind}`, boss)).body[kind];
  for (const q of ['Fortune 500', 'Fortune500', 'fortun 500', '@fortune', 'forutne500']) assert.equal((await find(q, 'artists'))[0]?.handle, 'fortune', q);
  assert.equal((await find('sun of the south', 'artists'))[0].handle, 'sonofthesouth');
  for (const q of ['spirit of tribe', 'sprit of the tribe', 'spirits in the sky', 'sots spirit', 'wicked p', 'kaydence tribe', '#lofi', 'tribe']) assert.equal((await find(q, 'songs'))[0]?.id, song, q);
  assert.equal((await find('kaydense', 'songs'))[0].id, other, 'the artist’s own song before one they are on');
  assert.deepEqual(await find('#metalcore', 'songs'), []);
  // Nobody who is blocked, hidden or gone comes up.
  await w.put('/v1/users/boss/block', a);
  assert.deepEqual(await find('fortune 500', 'artists'), []);
  await w.del('/v1/users/boss/block', a);
  await w.del(`/v1/tracks/${other}`, c);
  assert.deepEqual((await find('blue hour', 'songs')).map((t) => t.id), []);

  await w.post('/v1/crews', b, { name: 'Trizen Studios', slug: 'trizen', about: 'We make beats' });
  await w.post('/v1/playlists', boss, { title: 'Late Night Drive', trackId: song, official: true });
  const beat = (await w.post('/v1/beats', b, { title: 'Dusty Crates', durationMs: 60_000, genre: 'boom-bap', rightsOk: true })).body.id;
  await w.call('PUT', `/v1/beats/${beat}/audio`, { token: b.token, bytes: (await import('./fakes.js')).oggOpus(3000), headers: { 'content-type': 'audio/ogg' } });
  await w.post(`/v1/beats/${beat}/publish`, b);
  assert.equal((await find('trizenstudio', 'crews'))[0].slug, 'trizen');
  assert.equal((await find('latenite drive', 'playlists'))[0].title, 'Late Night Drive');
  for (const q of ['dusty crate', 'dustycrates', 'boom bap', 'boombap']) assert.equal((await find(q, 'beats'))[0]?.id, beat, q);
  assert.equal((await w.get('/v1/beats?q=dsuty%20crates', boss)).body.beats[0].id, beat);
  assert.equal((await w.get('/v1/crew-list?q=trizen%20studio', boss)).body.crews[0].slug, 'trizen');
  await w.post('/v1/rooms', b, { kind: 'public', name: 'Beat Makers', topic: 'Swap loops' });
  assert.equal((await w.get('/v1/rooms?q=beatmaker', boss)).body.rooms[0].name, 'Beat Makers');
  assert.deepEqual((await w.get('/v1/rooms?q=zzzz', boss)).body.rooms, []);
  // A mention begun with a slip still finds who was meant, and "all" has a few of each.
  assert.equal((await w.get('/v1/suggest?q=kaidence', boss)).body.users[0].handle, 'kaydence');
  const all = (await w.get('/v1/search?q=trizen', boss)).body;
  assert.deepEqual(Object.keys(all), ['artists', 'songs', 'battles', 'beats', 'crews', 'playlists']);
  assert.equal(all.crews.length, 1);
});
