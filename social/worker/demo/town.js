// A small town of invented artists with a couple of weeks of life in it, made
// through the Worker's own calls, so what the app is shown is what the server
// would really say. Used by the app's screen tests and to try the app by hand.

import { createHash } from 'node:crypto';
import { world, keyOf } from '../test/harness.js';
import { FakeD1, oggOpus } from '../test/fakes.js';
import { cover, face, peaks } from './paint.js';
import { dayOf, weekOf } from '../src/util.js';
import { model, FACTS, HEARD } from './barvis.js';
import { work } from '../src/barvis.js';
import { catchUp } from '../src/music/profile.js';

const MIN = 60_000, HOUR = 60 * MIN, DAY = 24 * HOUR;

const PEOPLE = [
  ['sots', 'SotS the Artist', '#3a1c71', '#d76d77', { bio: 'Be like water. Independent, from the bay.', city: 'Bay City, MI', links: [{ kind: 'youtube', url: 'youtube.com/@sotstheartist' }, { kind: 'site', url: 'example.com' }] }],
  ['kaylo', 'Kay Lo', '#ff7a45', '#7a1fa2', { bio: 'Hooks for hire.', city: 'Atlanta' }],
  ['versace_v', 'Verse', '#1fb7a6', '#3a6bff', { bio: 'Two verses a day.', city: 'Detroit' }],
  ['minaray', 'Mina Ray', '#ee6bb0', '#3a3f8f', { bio: 'Melodies first.', city: 'Oakland' }],
  ['oldtown_jay', 'Oldtown Jay', '#f2b13c', '#7d2b12', { bio: 'Boom bap or nothing.', city: 'Queens' }],
  ['beatdoctor', 'Beat Doctor', '#38bccb', '#101626', { bio: 'Beats every morning.', city: 'Memphis' }],
  ['nova_slate', 'Nova Slate', '#9e8cff', '#22304f', { bio: 'Night writer.', city: 'Chicago' }],
  ['rookiemarz', 'Rookie Marz', '#5dbb74', '#1b2a20', { bio: '', city: '' }],
  ['big_lenox', 'Big Lenox', '#e5484d', '#2a0e12', { bio: 'Loud on purpose.', city: 'Harlem' }],
  ['quietstorm', 'Quiet Storm', '#45a6f5', '#0c1120', { bio: 'Soft voice, heavy pen.', city: 'Toronto' }],
];

/** The first day: the owner's account from before the update, without a password, and nobody else. */
export function firstDay(realNow = Date.now()) {
  const token = 'a-token-from-before';
  const DB = new FakeD1((file, db) => {
    if (!file.startsWith('0005')) return;
    db.prepare(`INSERT INTO users (id, handle, display_name, role, created_at, recovery_hash) VALUES ('u_1', 'sots', 'SotS the Artist', 'admin', ?, 'old')`).run(realNow - 5 * HOUR);
    db.prepare(`INSERT INTO sessions (token_hash, user_id, created_at, last_seen) VALUES (?, 'u_1', ?, ?)`).run(createHash('sha256').update(token).digest('hex'), realNow - 5 * HOUR, realNow - 5 * HOUR);
  });
  const w = world({ DB, OWNER_CODE: undefined, TAKEDOWN_CONTACT: '' });
  w.env.random = Math.random;
  w.set(realNow);
  return { w, people: { sots: { token } } };
}

export async function town(realNow = Date.now()) {
  const w = world();
  const { env } = w;
  env.random = Math.random;
  w.set(realNow - 60 * DAY);
  /** Moves on to [ms] before the present, never back. */
  const at = (ms) => w.set(Math.max(w.now(), realNow - ms));
  const p = {};
  const must = async (r) => { const x = await r; if (x.status >= 300) throw new Error(`${x.status} ${JSON.stringify(x.body)}`); return x.body; };
  const send = (path, u, bytes, type) => must(w.call('PUT', path, { token: u.token, bytes, headers: { 'content-type': type } }));
  const pic = (path, u, png) => send(path, u, png, 'image/png');

  for (const [i, [handle, name, a, b, more]] of PEOPLE.entries()) {
    if (handle === 'rookiemarz') continue; // comes later, so he is new
    const u = p[handle] = await w.user(handle);
    await must(w.patch('/v1/me', u, { displayName: name, ...more }));
    await pic('/v1/me/avatar', u, face(a, b, i + 1));
    if (i < 4) await pic('/v1/me/banner', u, cover(['hills', 'sun', 'city', 'smoke'][i], a, b, i + 2, 750, 280));
    w.advance(20 * MIN);
  }
  const all = () => Object.values(p);
  const owner = p.sots;
  await must(w.post('/v1/admin/verify', owner, { handle: 'kaylo' }));
  await must(w.post('/v1/admin/verify', owner, { handle: 'beatdoctor' }));
  await must(w.post('/v1/me/confirm', owner, { key: keyOf('test-pass-123') }));
  await must(w.put('/v1/admin/editorial/quietstorm', owner, { kind: 'permission', key: 'curator', enabled: true }));
  for (const handle of ['versace_v', 'big_lenox']) await must(w.post('/v1/admin/membership', owner, { handle, days: 90 }));
  const strangers = ['quietstorm', 'nova_slate', 'big_lenox']; // to him, though they follow him
  for (const a of all()) for (const b of all()) if (a !== b && !(a === owner && strangers.includes(b.handle))) await must(w.put(`/v1/users/${b.handle}/follow`, a));

  // Crews
  const crew = (u, name, slug, about, more = {}) => must(w.post('/v1/crews', u, { name, slug, about, joining: 'ask', ...more }));
  await crew(owner, 'Unity Among Humans', 'unity', 'Crafting lyricism at its finest', { hiring: true });
  await pic('/v1/crews/unity/picture', owner, cover('crown', '#1a1030', '#7c5cff', 3, 320));
  await pic('/v1/crews/unity/banner', owner, cover('city', '#2b1055', '#7597de', 5, 750, 280));
  for (const u of [p.kaylo, p.minaray, p.beatdoctor, p.nova_slate]) {
    await must(w.post('/v1/crews/unity/request', u, { note: 'Let me in' }));
    await must(w.post(`/v1/crews/unity/requests/${u.handle}`, owner, { yes: true }));
  }
  for (const [h, title] of [['sots', 'The Pen'], ['kaylo', 'Hook Man'], ['beatdoctor', 'The Doctor'], ['minaray', 'First Lady']]) await must(w.post(`/v1/crews/unity/members/${h}`, owner, { title }));
  await must(w.post('/v1/crews/unity/members/kaylo', owner, { role: 'mod' }));
  await crew(p.big_lenox, 'Loud Lenox Ent.', 'loud-lenox', 'If they can hear it, it counts', { joining: 'open' });
  await pic('/v1/crews/loud-lenox/picture', p.big_lenox, cover('smoke', '#e5484d', '#ffc145', 4, 320));
  await crew(p.quietstorm, 'Night School', 'night-school', 'Homework is sixteen bars', { hiring: true });
  await pic('/v1/crews/night-school/picture', p.quietstorm, cover('record', '#45a6f5', '#0b2a4a', 4, 320));
  await must(w.post('/v1/crews/loud-lenox/request', p.oldtown_jay));

  // Beats
  const beat = async (u, title, bpm, genre, kind, a, b, key = '') => {
    const { id } = await must(w.post('/v1/beats', u, { title, durationMs: 150_000 + bpm * 300, bpm, genre, key, about: 'Leave room for the hook.', peaks: peaks(bpm), rightsOk: true }));
    await send(`/v1/beats/${id}/audio`, u, oggOpus(4000), 'audio/ogg');
    await pic(`/v1/beats/${id}/cover`, u, cover(kind, a, b, bpm, 320));
    await must(w.post(`/v1/beats/${id}/publish`, u));
    w.advance(3 * HOUR);
    return id;
  };
  const beats = {
    porch: await beat(p.beatdoctor, 'Porch Light', 88, 'boom-bap', 'hills', '#f2b13c', '#5b2a86', 'Am'),
    booming: await beat(p.beatdoctor, 'Hard Booming', 142, 'trap', 'record', '#ff4e50', '#1a1a2e', 'F#m'),
    tape: await beat(p.beatdoctor, 'Tape Hiss', 74, 'lo-fi', 'sun', '#41295a', '#ff9068', 'Dm'),
    drill: await beat(p.kaylo, 'Cold Block', 140, 'drill', 'city', '#0f2027', '#4ca1af', 'Gm'),
    choir: await beat(p.minaray, 'Choir Boy', 96, 'gospel', 'smoke', '#f7bb97', '#7c5cff', 'C'),
  };
  await must(w.put(`/v1/beats/${beats.booming}/save`, owner));
  await must(w.put(`/v1/beats/${beats.porch}/save`, owner));

  // Songs
  at(12 * DAY);
  const songs = {};
  const song = async (key, u, title, more = {}, art = null) => {
    const { id } = await must(w.post('/v1/tracks', u, { title, durationMs: 150_000 + title.length * 5000, peaks: peaks(title.length * 1.7), ...more }));
    await send(`/v1/tracks/${id}/audio`, u, oggOpus(5000), 'audio/ogg');
    await send(`/v1/tracks/${id}/preview`, u, oggOpus(900), 'audio/ogg');
    if (art) await pic(`/v1/tracks/${id}/cover`, u, cover(...art));
    await must(w.post(`/v1/tracks/${id}/publish`, u));
    songs[key] = id;
    return id;
  };
  await song('wicked', owner, 'South Wicked', { description: 'Wrote this one on the back porch. #southwicked #369', genre: 'boom-bap', explicit: true, beatId: beats.porch, lyrics: 'Dust on the dash and a prayer in the glove box\nMama said walk like you know where the road stops\nI been the storm and the roof and the raindrop\nStill got a verse for the day that the pain stops' }, ['hills', '#ff512f', '#240b36', 2]);
  w.advance(9 * HOUR);
  await song('gold', p.kaylo, 'Gold Teeth', { genre: 'trap', feats: ['sots'], beatId: beats.booming, description: 'Hook of the summer #goldteeth' }, ['crown', '#2c1a04', '#c98a1b', 3]);
  w.advance(12 * HOUR);
  await song('mecca', p.oldtown_jay, 'Cypher on 5th', { genre: 'boom-bap', feats: ['sots', 'versace_v'], description: 'Three pens, one mic. #cypher #boombap @sots @versace_v', explicit: true }, ['city', '#42275a', '#ff9068', 8]);
  for (const u of [p.sots, p.versace_v]) await must(w.post(`/v1/tracks/${songs.mecca}/feat`, u));
  w.advance(14 * HOUR);
  await song('night', p.versace_v, 'Night Shift', { genre: 'drill', guests: ['Lil Hollow'], beatId: beats.drill, description: 'Clocked in at 2 am.' }, ['city', '#0f2027', '#2c7da0', 3]);
  w.advance(20 * HOUR);
  await song('porch', p.minaray, 'Still Raining', { genre: 'melodic', beatId: beats.choir }, ['smoke', '#ee6bb0', '#45a6f5', 6]);
  w.advance(18 * HOUR);
  await song('lenox', p.big_lenox, 'Loud Pack', { genre: 'trap', beatId: beats.booming, explicit: true }, ['record', '#ff4e50', '#f9d423', 2]);
  w.advance(20 * HOUR);
  await song('storm', p.quietstorm, 'Barometer', { genre: 'conscious', description: 'Pressure drops before the rain does. #pen' }); // no picture: the app draws one
  w.advance(16 * HOUR);
  await song('moving', owner, 'Keep Moving On', { genre: 'conscious', description: 'For anybody carrying more than they say.', beatId: beats.tape }, ['sun', '#1e3c72', '#ff7e5f', 1]);
  at(5 * DAY);
  p.rookiemarz = await w.user('rookiemarz');
  await must(w.patch('/v1/me', p.rookiemarz, { displayName: 'Rookie Marz' }));
  await pic('/v1/me/avatar', p.rookiemarz, face('#5dbb74', '#1b2a20', 8));
  for (const u of [owner, p.kaylo]) await must(w.put(`/v1/users/${u.handle}/follow`, p.rookiemarz));
  await song('rookie', p.rookiemarz, 'First Day', { genre: 'freestyle' });
  w.advance(6 * HOUR);

  // Battles
  const verse = async (key, u, title, art, beatId) => song(key, u, title, { battle: true, beatId }, art);
  const fight = async (a, b, ta, tb, title, artA, artB) => {
    const one = await verse(`v1${title}`, a, ta, artA, beats.drill);
    const { battle } = await must(w.post('/v1/battles', a, { trackId: one, to: b.handle, title }));
    w.advance(3 * HOUR);
    const two = await verse(`v2${title}`, b, tb, artB, beats.drill);
    await must(w.post(`/v1/battles/${battle.id}/answer`, b, { trackId: two }));
    return battle.id;
  };
  const listen = async (id, u, side) => {
    for (const s of ['by', 'to']) { await w.post(`/v1/battles/${id}/heard`, u, { side: s, ms: 0 }); w.advance(45_000); await w.post(`/v1/battles/${id}/heard`, u, { side: s, ms: 44_000 }); }
    await must(w.post(`/v1/battles/${id}/vote`, u, { side }));
  };
  const over = await fight(owner, p.versace_v, 'Ring Walk', 'No Towel', 'Bay against Detroit', ['smoke', '#3a1c71', '#ffaf7b', 2], ['city', '#134e5e', '#71b280', 4]);
  for (const [i, u] of [p.kaylo, p.minaray, p.oldtown_jay, p.big_lenox, p.quietstorm].entries()) await listen(over, u, i < 4 ? 'by' : 'to');
  w.advance(49 * HOUR);
  await w.get('/v1/pulse', owner); // the vote is counted

  // Ears, thumbs and judges
  const HOMES = { kaylo: 'Georgia', versace_v: 'Michigan', minaray: 'California', oldtown_jay: 'New York', beatdoctor: 'Tennessee', nova_slate: 'Illinois', big_lenox: 'New York' };
  const from = (u) => (u === p.quietstorm ? { country: 'CA', region: 'Ontario' } : { country: 'US', region: HOMES[u.handle] || 'Michigan' });
  at(60 * HOUR);
  const ids = Object.entries(songs).filter(([k]) => !/^v\d/.test(k)).map(([, id]) => id);
  for (let d = 0; d < 3; d++) {
    for (const [i, u] of all().entries()) for (const [k, id] of ids.entries()) {
      if ((i * 7 + k * 3 + d) % 4 === 0) continue;
      await w.call('POST', `/v1/tracks/${id}/play`, { token: u.token, json: { source: 'organic' }, cf: from(u) });
      if (d === 0 && (i + k) % 3) await w.put(`/v1/tracks/${id}/like`, u);
      if (d === 0 && (i + 2 * k) % 4 === 1) await w.put(`/v1/tracks/${id}/react/${['fire', 'bars', 'goat', 'dope'][(i + k) % 4]}`, u);
    }
    w.advance(16 * HOUR);
  }
  const WORDS = ['The switch at the second verse is the whole song. Turn the hats down a little and it breathes.', 'Pen is serious. The hook could land harder if you doubled it.', 'Real delivery. I believed every bar of it.', 'Beat and voice sit right together. Watch the breath before the last eight.'];
  for (let r = 0; r < 3; r++) for (const [i, u] of all().entries()) {
    if (u === owner && r > 0) continue;
    const n = await w.post('/v1/judge/next', u);
    const a = n.body.assignment;
    if (!a) continue;
    w.advance(a.needMs + 2000);
    await w.post(`/v1/judge/${a.id}/ping`, u, { positionMs: a.needMs + 500 });
    await must(w.post(`/v1/judge/${a.id}/rate`, u, { bars: 7 + (i + r) % 4, delivery: 6 + (i * 2 + r) % 4, impression: 7 + (i + 2 * r) % 3, comment: WORDS[(i + r) % 4] }));
  }
  // Some of them have judged for longer than this town stands.
  for (const [u, ear] of [[p.kaylo, 'golden'], [p.minaray, 'sharp'], [p.beatdoctor, 'good'], [p.oldtown_jay, 'fair']]) w.sql(`UPDATE judgments SET ear = ? WHERE judge_id = ? RETURNING id`, ear, u.id);
  const say = (id, u, body, parentId) => must(w.post(`/v1/tracks/${id}/comments`, u, { body, parentId }));
  const c1 = await say(songs.wicked, p.kaylo, 'This one is my favorite you ever did. Played it four times in the car.');
  w.advance(20 * MIN);
  await say(songs.wicked, owner, 'Appreciate you, that means a lot', c1.id);
  await say(songs.wicked, p.oldtown_jay, 'That last bar. @sots you wrong for that one');
  await must(w.put(`/v1/comments/${c1.id}/like`, owner));
  await must(w.put(`/v1/comments/${c1.id}/like`, p.minaray));
  await must(w.put(`/v1/comments/${c1.id}/pin`, owner));
  await must(w.post('/v1/admin/feature', p.quietstorm, { trackId: songs.mecca }));
  w.sql(`UPDATE tracks SET plays_n = plays_n + 2410 WHERE id = ? RETURNING id`, songs.mecca);
  w.sql(`UPDATE tracks SET plays_n = plays_n + 1040 WHERE id = ? RETURNING id`, songs.wicked);
  // The weeks before, for the owner's statistics: his link went round, and people came by his page.
  for (let d = 45; d > 2; d--) for (let i = 0; i < 2 + ((d * 7) % 11) + (d % 7 === 1 ? 6 : 0); i++) {
    const t = realNow - d * DAY - i * 40 * MIN;
    w.sql(`INSERT INTO plays (track_id, user_id, day, week, source, created_at) VALUES (?, ?, ?, ?, 'link', ?) RETURNING day`, i % 3 ? songs.mecca : songs.wicked, `web:${d}-${i}`, dayOf(t), weekOf(t), t);
  }
  for (const u of all()) if (u !== owner) await must(w.get('/v1/users/sots', u));

  // A flyer
  at(11 * HOUR);
  const flyer = await must(w.post('/v1/tracks', p.big_lenox, { kind: 'photo', description: 'Friday at the Lenox. Bring your own sixteen. #openmic' }));
  await pic(`/v1/tracks/${flyer.id}/cover`, p.big_lenox, cover('sun', '#200122', '#ff512f', 4, 400, 480));
  await must(w.post(`/v1/tracks/${flyer.id}/publish`, p.big_lenox));
  w.advance(5 * HOUR);

  at(9 * HOUR);
  const live = await fight(p.kaylo, p.big_lenox, 'Teeth Marks', 'Volume Knob', 'Loud against smooth', ['crown', '#41295a', '#ff6a88', 2], ['record', '#e5484d', '#ffc145', 5]);
  for (const [i, u] of [p.minaray, p.oldtown_jay, p.quietstorm, p.versace_v].entries()) await listen(live, u, i % 2 ? 'by' : 'to');
  await must(w.post(`/v1/battles/${live}/comments`, p.minaray, { body: 'Kay floated on this. Lenox had the bars though' }));
  const call = await verse('call', p.nova_slate, 'Your Move', ['hills', '#9e8cff', '#0c1120', 5], beats.booming);
  const { battle: called } = await must(w.post('/v1/battles', p.nova_slate, { trackId: call, to: 'sots', title: 'Night pen' }));
  const wanted = await verse('wanted', p.quietstorm, 'Anybody Home', ['smoke', '#45a6f5', '#1b2a49', 3], beats.tape);
  await must(w.post('/v1/battles', p.quietstorm, { trackId: wanted, title: 'Whoever wants it', blind: true }));

  // Contest, beat of the day, news, playlists
  const contest = await must(w.post('/v1/admin/contests', owner, { title: 'Flip the Porch Light', rules: 'One verse and one hook, made this week. Keep the beat as it is.\nThe three highest from the judges win.', prize: 'A studio day in Bay City', startsAt: w.now() - DAY, endsAt: realNow + 4 * DAY, beatTitle: 'Porch Light', bpm: 88, beatCleared: true }));
  await send(`/v1/admin/contests/${contest.id}/beat`, owner, oggOpus(3000), 'audio/ogg');
  await pic(`/v1/admin/contests/${contest.id}/banner`, owner, cover('hills', '#f2b13c', '#5b2a86', 88, 750, 280));
  const midnight = realNow - realNow % DAY;
  at(Math.min(4 * HOUR, realNow - midnight - MIN));
  await song('entry1', p.minaray, 'Swing on the Porch', { contestId: contest.id, genre: 'boom-bap' }, ['hills', '#ee6bb0', '#5b2a86', 7]);
  await song('entry2', p.quietstorm, 'Screen Door', { contestId: contest.id, genre: 'boom-bap' }, ['sun', '#0c1120', '#f2b13c', 7]);
  await must(w.post('/v1/admin/news', owner, { title: 'Flip the Porch Light is open', body: 'One beat, one verse, one hook. The best three win, and the first gets a studio day.', target: `contest:${contest.id}`, pinned: true }));
  await must(w.post('/v1/admin/news', owner, { title: 'Battles are here', body: 'Call somebody out from their page. You both get the same beat, and people vote once they heard both of you.', target: '' }));
  await must(w.post('/v1/admin/beatday', owner, { beatId: beats.booming, day: new Date(realNow).toISOString().slice(0, 10) }));
  await song('today', p.versace_v, 'Boom Goes', { beatId: beats.booming, genre: 'trap' }, ['record', '#ff4e50', '#1a1a2e', 9]);
  await song('debut', p.beatdoctor, 'The Last Bus', { genre: 'boom-bap' }, ['hills', '#3a1c71', '#ff9068', 4]);
  await song('today2', p.big_lenox, 'Hard Hat', { beatId: beats.booming, genre: 'trap' }, ['sun', '#3a1c71', '#ff512f', 9]);
  for (const u of [p.kaylo, p.minaray, owner]) { await w.put(`/v1/tracks/${songs.today}/like`, u); await w.post(`/v1/tracks/${songs.today}/play`, u, { source: 'organic' }); }
  const list = async (u, title, tracks, official, about) => {
    const { playlist } = await must(w.post('/v1/playlists', u, { title, official, about }));
    for (const t of tracks) await must(w.put(`/v1/playlists/${playlist.id}/tracks/${t}`, u));
    return playlist.id;
  };
  const lists = {
    pens: await list(owner, 'Serious Pens', [songs.storm, songs.night], true, 'Writers first. No skips.'),
    gym: await list(owner, 'Loud Mornings', [songs.lenox, songs.today, songs.night], true),
    mine: await list(p.kaylo, 'Hooks I wish I wrote', [songs.porch, songs.gold, songs.moving, songs.rookie], false),
  };
  await must(w.post(`/v1/tracks/${songs.night}/push`, p.versace_v));

  // Talk
  at(50 * MIN);
  const dm = (a, b, body, attach) => must(w.post(`/v1/messages/${b.handle}`, a, { body, attach }));
  const mail = async (a, b, lines) => { for (const [who, body, attach] of lines) { await dm(who === 0 ? a : b, who === 0 ? b : a, body, attach); w.advance(2 * MIN); } };
  await mail(owner, p.minaray, [[0, 'That new one is heavy. Can I get on it?'], [1, 'I was hoping you would ask'], [1, 'Here is the beat again', `beat:${beats.choir}`], [0, 'Say less. Sending a verse tonight'], [1, 'Take your time, just leave the last eight for me']]);
  await mail(owner, p.kaylo, [[1, 'You see Nova called you out?'], [0, 'I see it. Writing now']]);
  await must(w.get('/v1/messages/kaylo', owner));
  await mail(owner, p.oldtown_jay, [[1, 'Cypher part two?', `track:${songs.mecca}`]]);
  const unity = (await must(w.get('/v1/crews/unity/room', owner))).room;
  const inRoom = async (id, u, body, more = {}) => { const r = await must(w.post(`/v1/rooms/${id}/messages`, u, { body, ...more })); w.advance(MIN); return r.id; };
  await inRoom(unity.id, p.beatdoctor, 'Two new beats up this morning');
  const hook = await inRoom(unity.id, p.kaylo, 'The hook on Porch Light is crazy, leave the ad-libs in');
  await must(w.put(`/v1/rooms/${unity.id}/messages/${hook}/like`, owner));
  await must(w.put(`/v1/rooms/${unity.id}/messages/${hook}/like`, p.minaray));
  await inRoom(unity.id, owner, 'They stay. Mixing it tonight', { replyTo: hook });
  await inRoom(unity.id, p.minaray, 'Put my harmony a little lower please');
  const rooms = (await must(w.get('/v1/rooms', owner))).rooms;
  const plaza = rooms.find((r) => r.official) ?? rooms[0];
  for (const u of all()) await must(w.post(`/v1/rooms/${plaza.id}/join`, u));
  const L = [[p.big_lenox, 'Who is up in here tonight'], [p.versace_v, 'Detroit is up'], [p.quietstorm, 'Happy holidays to everybody writing through it'], [p.rookiemarz, 'First week here. Where do I start?'], [p.kaylo, '@rookiemarz judge five songs. People judge you back'], [p.oldtown_jay, 'And battle somebody, it goes fast'], [p.minaray, 'New one is up if anybody wants to hear it', { attach: `track:${songs.porch}` }], [p.nova_slate, 'Who wants to collab']];
  for (const [i, [u, body, more]] of L.entries()) { const id = await inRoom(plaza.id, u, body, more); for (let k = 0; k < (i * 5) % 4; k++) await must(w.put(`/v1/rooms/${plaza.id}/messages/${id}/like`, all()[(i + k + 1) % 9])); }

  // Two things that went wrong for people
  await must(w.post('/v1/problems', p.kaylo, { id: 'p_demo00000001', kind: 'told', what: 'My headphones went quiet when I plugged in the interface. Unplugging it brought them back.', details: 'In: usb:M-Track Duo, 2 channels\nOut: usb:M-Track Duo\nTracks: 6', app: '0.1.0-alpha.23 (23)', phone: 'Google Pixel 9a, Android 16' }));
  await must(w.call('POST', '/v1/problems', { headers: { 'cf-connecting-ip': '192.0.2.8' }, json: { id: 'p_demo00000002', kind: 'crash', details: 'The sound engine stopped 25 Dec, 20:14\nSIGSEGV SEGV_MAPERR in AudioTrack\n  libpaw-engine.so 1a2b4 AudioEngine::render(float*, int)+120\n  libaudioclient.so 99', app: '0.1.0-alpha.23 (23)', phone: 'samsung SM-S911U, Android 16' } }));

  // Working together
  const col = async (a, b, title) => (await must(w.post('/v1/collabs', a, { partner: b.handle, title }))).collab.id;
  const remix = await col(p.minaray, owner, 'Still Raining remix');
  await must(w.call('PUT', `/v1/collabs/${remix}/files?kind=beat&name=${encodeURIComponent('choir boy 96bpm.wav')}`, { token: p.minaray.token, bytes: new Uint8Array(2_400_000), headers: { 'content-type': 'audio/wav' } }));
  await must(w.call('PUT', `/v1/collabs/${remix}/files?kind=take&name=${encodeURIComponent('mina hook take 3.wav')}`, { token: p.minaray.token, bytes: new Uint8Array(1_100_000), headers: { 'content-type': 'audio/wav' } }));
  await must(w.post(`/v1/collabs/${remix}/pass`, p.minaray));
  await must(w.post('/v1/crews/unity/request', p.rookiemarz, { note: 'I write every day. Looking for people who do too' }));
  await must(w.post(`/v1/career/checkin`, owner));
  for (const u of [p.kaylo, p.quietstorm, p.rookiemarz]) { await w.put(`/v1/tracks/${songs.moving}/like`, u); w.advance(7 * MIN); }

  // The team: a mod, what they picked for the radio, two reports, and a judge session under way
  await must(w.post('/v1/me/confirm', owner, { key: keyOf('test-pass-123') }));
  await must(w.post('/v1/admin/roles', owner, { handle: 'quietstorm', role: 'mod' }));
  const mod = p.quietstorm;
  await must(w.put(`/v1/radio/${songs.porch}`, mod, { note: 'That harmony in the second hook' }));
  await must(w.put(`/v1/radio/${songs.rookie}`, mod, { note: 'First week here, and already this' }));
  w.advance(4 * MIN);
  await must(w.put(`/v1/radio/${songs.night}`, owner, {}));
  // The owner has a part in these, so the mod picks them.
  await must(w.put(`/v1/radio/${songs.mecca}`, mod, { note: 'Five blocks, five verses' }));
  for (const t of [songs.mecca, songs.wicked, songs.moving]) await must(w.put(`/v1/playlists/${lists.pens}/tracks/${t}`, mod));
  await must(w.put(`/v1/playlists/${lists.gym}/tracks/${songs.gold}`, mod));
  await must(w.put(`/v1/playlists/${lists.gym}/tracks/${songs.porch}`, mod));
  const spam = await say(songs.gold, p.big_lenox, 'FOLLOW ME I FOLLOW BACK FOLLOW ME');
  await must(w.post('/v1/admin/actions', mod, { action: 'hide', targetType: 'comment', targetId: spam.id, reason: 'spam', note: 'Once under your own song is enough' }));
  await must(w.post('/v1/reports', p.oldtown_jay, { targetType: 'track', targetId: songs.gold, reason: 'copyright', note: 'That hook is off an old record of my uncle’s' }));
  await must(w.post('/v1/reports', p.kaylo, { targetType: 'comment', targetId: (await say(songs.porch, p.big_lenox, 'This is trash and so are you')).id, reason: 'harassment' }));
  w.sql(`INSERT INTO hearings (id, user_id, track_id, wants, got, each, created_at, due_at) VALUES ('hg_demo', ?, ?, 25, 9, 9, ?, ?) RETURNING id`, owner.id, songs.wicked, w.now() - 30 * HOUR, w.now() + 42 * HOUR);

  // Reviews by the team: one the owner got, one with its song on the shortlist, one being written and two that wait.
  const review = env.DB.db.prepare(`INSERT INTO team_reviews (id, track_id, user_id, cost, status, created_at, due_at, by_id, taken_at, heard_ms, ping_at, kind, said, done_at, shortlist) SELECT ?, id, user_id, 200, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ? FROM tracks WHERE id = ?`);
  const reviewed = (words, marks, moments, best, fix) => JSON.stringify({ words: Object.fromEntries(['writing', 'delivery', 'flow', 'beat', 'mix', 'replay'].map((k, i) => [k, words[i]])), marks: Object.fromEntries(['writing', 'delivery', 'flow', 'beat', 'mix', 'replay'].map((k, i) => [k, marks[i]])), moments, best, fix });
  const REVIEWED = [
    reviewed(['The second verse has a street in it, with a name and a smell. The first one could be about anybody', 'You start careful and open up at "half a mile". From there on I believe every word', 'You sit right behind the snare for the whole song, and one switch before the last hook would wake it up', 'Your low voice fills just the space the guitar leaves', 'The voice gets lost when the bass comes in at the hook. Two decibels and it is out front', 'I played the second half again on the way home'], [3, 4, 3, 5, 2, 4],
      [{ at: 38_000, text: 'the guitar drops out and it is only you' }, { at: 71_000, text: 'the bass covers the first line of the hook' }], 'The second verse. Somebody who has never been on that street can see it', 'Bring the voice up over the bass in the hook'),
    reviewed(['Plain words, no line wasted, and the rain in it means something every time', 'Close to the microphone and never pushed', 'Late on purpose, and it works', 'Made for each other', 'The harmony on the right could be a touch louder', 'All day'], [4, 5, 4, 5, 4, 5], [{ at: 64_000, text: 'the harmony comes in' }], 'The harmony in the second hook', 'Give the last hook four more bars before it ends')];
  const rv = (id, status, track, asked, more = {}) => review.run(id, status, w.now() - asked, w.now() - asked + 72 * HOUR, more.by ?? null, more.by ? w.now() - HOUR : null, more.heard ?? 0, more.by ? w.now() : null, more.said ? 'rap' : '', more.said ?? '', more.said ? w.now() - 2 * HOUR : null, more.list ?? 0, track);
  rv('tr_demo1', 'done', songs.moving, 26 * HOUR, { by: mod.id, said: REVIEWED[0], list: 1 });
  rv('tr_demo2', 'done', songs.porch, 40 * HOUR, { by: owner.id, said: REVIEWED[1], list: 1 });
  rv('tr_demo3', 'taken', songs.night, 30 * HOUR, { by: mod.id, heard: 9e8 });
  rv('tr_demo4', 'waiting', songs.gold, 20 * HOUR);
  rv('tr_demo5', 'waiting', songs.rookie, 4 * HOUR);
  env.DB.db.exec(`UPDATE users SET credits = credits + 240 WHERE id = '${owner.id}'`);

  // Barvis has listened to one song of the owner's, and read it line by line.
  env.AI = model;
  await must(w.patch(`/v1/tracks/${songs.wicked}`, owner, { sound: ['southern'], writing: ['storytelling'], goingFor: 'Front porch, no gloss' }));
  env.DB.db.prepare(`UPDATE tracks SET facts = ? WHERE id = ?`).run(JSON.stringify(FACTS), songs.wicked);
  const note = env.DB.db.prepare(`INSERT INTO barvis_notes (id, track_id, user_id, kind, why, heard, created_at, due_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`);
  note.run('bv_demo1', songs.wicked, owner.id, 'short', 'first', JSON.stringify(HEARD), w.now(), w.now());
  note.run('bv_demo2', songs.wicked, owner.id, 'full', 'free', '', w.now() + 1, w.now());
  await work(env); await work(env);
  w.advance(3 * MIN);

  // What the artists say of their songs, so that there is something to look through and to go by.
  for (const [key, u, sound, writing, music] of [
    ['wicked', owner, ['southern', 'boom bap'], ['storytelling'], { mood: ['warm', 'nostalgic'], voice: ['rapped'], instrument: ['bass guitar'], energy: 2, bpm: 90, key: 'Am', language: ['english'] }],
    ['gold', p.kaylo, ['trap', 'southern'], ['party'], { mood: ['confident', 'hype'], voice: ['rapped', 'ad-libs'], instrument: ['808'], energy: 4, moment: ['workout'], bpm: 142 }],
    ['mecca', p.oldtown_jay, ['boom bap'], ['lyrical'], { mood: ['dark'], voice: ['rapped'], instrument: ['sampled record'], energy: 3, bpm: 92 }],
    ['night', p.versace_v, ['drill'], ['street'], { mood: ['dark', 'aggressive'], voice: ['rapped'], instrument: ['808'], energy: 4, moment: ['late night'], bpm: 142 }],
    ['porch', p.minaray, ['melodic', 'r&b'], ['heartbreak'], { mood: ['sad', 'dreamy'], voice: ['sung'], instrument: ['piano'], energy: 2, moment: ['late night'], bpm: 78 }],
    ['lenox', p.big_lenox, ['trap'], ['hustle'], { mood: ['hype'], voice: ['rapped'], instrument: ['808'], energy: 5, moment: ['workout'], bpm: 146 }],
    ['storm', p.quietstorm, ['lo-fi'], ['conscious', 'personal'], { mood: ['calm', 'sad'], voice: ['spoken word'], energy: 1, moment: ['late night'], bpm: 72 }],
    ['moving', owner, ['lo-fi', 'boom bap'], ['conscious'], { mood: ['hopeful', 'calm'], voice: ['rapped'], instrument: ['piano'], energy: 2, moment: ['late night'], bpm: 84 }],
  ]) await must(w.patch(`/v1/tracks/${songs[key]}`, u, { sound, writing, music }));
  await catchUp(env, 200);

  // From here on the clock is the real one.
  env.clock = () => Date.now();
  await must(w.post('/v1/admin/spotlight', mod, { trackId: songs.porch, note: 'Listen for the harmony that comes in on the second hook.' }));
  await must(w.post('/v1/admin/spotlight', owner, { trackId: songs.rookie, note: 'A debut freestyle with a sharp change of pace halfway through.' }));
  // Two cyphers: the owner's, nearly full, and one with room that the owner is wanted on.
  const rap = (id, u, ms, n) => send(`/v1/cyphers/${id}/verse?ms=${ms}`, u, oggOpus(n), 'audio/ogg');
  const round = (await must(w.post('/v1/cyphers', owner, { title: 'Porch cypher', beatId: beats.porch, bpm: 90, introBars: 4, bars: 16, spots: 5, invite: ['oldtown_jay'] }))).cypher.id;
  for (const u of [p.kaylo, p.minaray, p.versace_v]) await must(w.post(`/v1/cyphers/${round}/join`, u));
  await rap(round, p.kaylo, 52_000, 2100); await rap(round, p.minaray, 52_000, 2300); await rap(round, owner, 52_000, 2200);
  const loud = (await must(w.post('/v1/cyphers', p.big_lenox, { title: 'Loudest wins', beatId: beats.booming, bpm: 140, introBars: 0, bars: 8, spots: 4, invite: ['sots'] }))).cypher.id;
  await must(w.post(`/v1/cyphers/${loud}/join`, p.rookiemarz)); await rap(loud, p.rookiemarz, 20_000, 1800);
  // Songs made together: the owner's, with Mina in the studio and words waiting, one the owner is wanted on, and one that looks for somebody.
  const bar = 48_000 * 60 * 4 / 86, phone = (u) => `the-phone-of-${u.handle}`, turn = (id, u) => must(w.post(`/v1/shared/${id}/studio`, u, { token: phone(u) }));
  const project = (tracks, lyrics = '') => JSON.stringify({ sampleRate: 48_000, tempoBpm: 86, beatsPerBar: 4, lyrics, renders: {}, tracks: tracks.map(([uid, name, take, from, bars]) => ({ uid, name, clips: [{ take: `audio/${take}`, start: Math.round(from * bar), length: Math.round(bars * bar) }], samples: [] })) });
  const keep = async (id, u, base, takes, tracks, lyrics) => {
    await turn(id, u);
    for (const x of takes) await must(w.call('PUT', `/v1/shared/${id}/files/${x}?token=${phone(u)}&frames=960000&channels=1&gain=1`, { token: u.token, bytes: oggOpus(2400), headers: { 'content-type': 'audio/ogg' } }));
    await must(w.post(`/v1/shared/${id}/versions`, u, { token: phone(u), base, project: project(tracks, lyrics), leave: true }));
    await must(w.call('PUT', `/v1/shared/${id}/mix?version=${base + 1}&ms=94000`, { token: u.token, bytes: oggOpus(4000), headers: { 'content-type': 'audio/ogg' } }));
  };
  const night = (await must(w.post('/v1/shared', owner, { title: 'Night shift', needs: ['A verse', 'A hook', 'Guitar'], anyone: true, invite: ['minaray', 'versace_v', 'oldtown_jay'] }))).song.id;
  await must(w.post(`/v1/shared/${night}/join`, p.minaray, { what: 'A hook' })); await must(w.post(`/v1/shared/${night}/join`, p.versace_v));
  const beatOf = ['b', 'Beat', 'beat.wav', 0, 32], verseOf = ['v', 'Verse', 'verse.wav', 0, 16];
  await keep(night, owner, 0, ['beat.wav', 'verse.wav'], [beatOf, verseOf], '[Verse: SotS]\nClocking in while the city turns over\nHeadlights painting the ceiling again');
  await keep(night, p.minaray, 1, ['hook.wav'], [beatOf, verseOf, ['h', 'Hook', 'hook.wav', 16, 8]], '[Verse: SotS]\nClocking in while the city turns over\nHeadlights painting the ceiling again\n\n[Hook: Mina Ray]\nNight shift, we don\'t sleep\nNight shift, we just keep');
  await must(w.put(`/v1/shared/${night}/words`, p.versace_v, { heading: 'Verse', body: 'Coffee gone cold on the dash since eleven\nRadio low and the streetlights are kin\nEverybody I know is a number I\'ll text in the morning\nTell them I made it again' }));
  await must(w.post(`/v1/shared/${night}/join`, p.kaylo, { what: 'Guitar' }));
  await turn(night, p.minaray);
  env.DB.db.exec(`UPDATE shared_songs SET in_seen = ${Date.now() + 86_400_000} WHERE id = '${night}'`); // she stays in there however long the pictures take
  const rivers = (await must(w.post('/v1/shared', p.big_lenox, { title: 'Two rivers', needs: ['A verse'], invite: ['sots'] }))).song.id;
  const looking = (await must(w.post('/v1/shared', p.rookiemarz, { title: 'First snow', needs: ['A hook', 'Keys'], anyone: true }))).song.id;
  env.DB.db.exec(`DELETE FROM cache`);
  await w.get('/v1/top/songs?when=now', owner); // places in the chart show on the songs
  return { w, people: p, songs, beats, contest: contest.id, live, over, called: called.id, lists, remix, unity: unity.id, plaza: plaza.id, flyer: flyer.id, cypher: round, loud, night, rivers, looking };
}

export { keyOf };
