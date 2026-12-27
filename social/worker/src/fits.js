// Who could fit on a song. While somebody looks for people to ask onto one,
// Barvis brings up three: each with a song to hear and why, in words. No
// numbers, no ranking anybody could see or climb, and one of the three spots
// is for somebody not many have heard yet. He never writes to them: asking is
// up to whoever is looking.

import { json, now, DAY } from './util.js';
import { requireUser } from './auth.js';
import { hiddenFromSql } from './graph.js';
import { kindsOf } from './kinds.js';
import { person, personCols, trackViews } from './views.js';
import { turn } from './feeds.js';
import { RULES } from './rules.js';

const F = RULES.fits;
const listed = (l) => (l.length > 1 ? `${l.slice(0, -1).join(', ')} and ${l.at(-1)}` : l[0]);
const first = (s) => s[0].toUpperCase() + s.slice(1);

/** GET /v1/fits?on=shared:<id>|cypher:<id>: people for that song, or for the next one. */
export async function fits(request, env, url) {
  const user = await requireUser(request, env), t = now(env);
  const [, kind, id] = /^(shared|cypher):([\w-]{1,40})$/.exec(url.searchParams.get('on') || '') || [];
  const [songs, mine, met, follows, not] = (await env.DB.batch([
    env.DB.prepare(
      `SELECT t.id, t.user_id, t.genre, t.sound_tags, t.writing_tags, t.live_at, t.rate_sw, t.rate_w, t.plays_n, u.created_at joined, u.last_active, u.followers_n
         FROM tracks t JOIN users u ON u.id = t.user_id
        WHERE t.status = 'live' AND t.kind = 'song' AND t.battle_only = 0 AND t.is_calibration = 0 AND t.user_id != ?1
          AND u.banned = 0 AND u.deleted = 0 AND u.no_fits = 0 AND u.muted_until <= ?2 AND MAX(u.last_active, u.created_at) > ?2 - ?3
          ${hiddenFromSql('u.id').replaceAll('?', '?1')}
        ORDER BY t.live_at DESC LIMIT 500`,
    ).bind(user.id, t, F.aroundDays * DAY),
    env.DB.prepare(
      `SELECT t.genre, t.sound_tags, t.writing_tags FROM tracks t WHERE t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0
          AND (t.user_id = ?1 OR EXISTS (SELECT 1 FROM track_feats f WHERE f.track_id = t.id AND f.user_id = ?1)) ORDER BY t.live_at DESC LIMIT 12`,
    ).bind(user.id),
    // Everybody who was on a song with somebody: the poster and the guests.
    env.DB.prepare(
      `WITH together AS (SELECT t.id song, t.user_id who FROM tracks t WHERE t.status = 'live' AND EXISTS (SELECT 1 FROM track_feats f WHERE f.track_id = t.id)
                         UNION SELECT f.track_id, f.user_id FROM track_feats f JOIN tracks t ON t.id = f.track_id AND t.status = 'live')
       SELECT DISTINCT a.who one, b.who other, u.handle, u.display_name name FROM together a JOIN together b ON b.song = a.song AND b.who != a.who JOIN users u ON u.id = b.who AND u.deleted = 0 AND u.banned = 0
        WHERE b.who IN (SELECT y.who FROM together x JOIN together y ON y.song = x.song WHERE x.who = ?1) ${hiddenFromSql('b.who').replaceAll('?', '?1')} LIMIT 2000`,
    ).bind(user.id),
    env.DB.prepare(`SELECT follower_id a, followee_id b FROM follows WHERE follower_id = ?1 OR followee_id = ?1 LIMIT 4000`).bind(user.id),
    // On it already, or asked; and whoever said no to this artist lately isn't put before them again.
    env.DB.prepare(
      `SELECT user_id FROM shared_people WHERE song_id = ?2 OR (state = 'no' AND created_at > ?3 AND song_id IN (SELECT id FROM shared_songs WHERE host_id = ?1))
       UNION SELECT user_id FROM cypher_spots WHERE cypher_id = ?2 OR (state = 'no' AND created_at > ?3 AND cypher_id IN (SELECT id FROM cyphers WHERE host_id = ?1))`,
    ).bind(user.id, kind ? id : '', t - F.afterNoDays * DAY),
  ])).map((r) => r.results);

  const out = new Set(not.map((x) => x.user_id));
  const tagsOf = (row) => { const k = kindsOf(row); return [...k.sound, ...k.writing]; };
  // What this artist makes: a tag that is on more of their songs counts more.
  const own = new Map();
  for (const m of mine) for (const g of tagsOf(m)) own.set(g, (own.get(g) ?? 0) + 1 / mine.length);
  // One that everybody uses says little about two people.
  const users = new Set(songs.map((s) => s.user_id)), use = new Map();
  for (const g of new Set(songs.flatMap((s) => tagsOf(s).map((g) => `${s.user_id} ${g}`)))) { const tag = g.slice(g.indexOf(' ') + 1); use.set(tag, (use.get(tag) ?? 0) + 1); }
  const rare = (g) => Math.log2(1 + (users.size + 1) / ((use.get(g) ?? 0) + 1));
  const most = [...own].reduce((n, [g, x]) => n + x * rare(g), 0) || 1;

  const theyFollow = new Set(follows.filter((x) => x.b === user.id).map((x) => x.a)), youFollow = new Set(follows.filter((x) => x.a === user.id).map((x) => x.b));
  const friends = new Map();
  for (const m of met) if (m.other !== user.id && m.one !== user.id) friends.set(m.one, [...(friends.get(m.one) ?? []), m]);
  const with_ = new Set(met.filter((m) => m.one === user.id).map((m) => m.other));

  const people = new Map();
  for (const s of songs) {
    if (out.has(s.user_id)) continue;
    const p = people.get(s.user_id) ?? { id: s.user_id, n: 0, plays: 0, same: new Map(), song: null, best: -1, row: s };
    p.n++; p.plays += s.plays_n;
    let alike = 0;
    for (const g of tagsOf(s)) if (own.has(g)) { const x = own.get(g) * rare(g); alike += x; p.same.set(g, Math.max(p.same.get(g) ?? 0, x)); }
    // Judged by enough, and well. It lifts somebody up and holds nobody down, and nobody is told.
    const liked = s.rate_w >= F.judged && s.rate_sw / s.rate_w >= F.liked;
    const good = alike / most + (liked ? 0.3 : 0) + 0.15 / (1 + (t - s.live_at) / (14 * DAY));
    if (good > p.best) Object.assign(p, { best: good, song: s, liked });
    people.set(s.user_id, p);
  }
  // The same few people at the top would be asked by everybody: they take turns, another way each day and for each one looking.
  const today = Math.floor(t / DAY);
  const all = [...people.values()].map((p) => {
    const mutual = (friends.get(p.id) ?? []).filter((m) => !with_.has(p.id) && m.other !== p.id)[0];
    const alike = [...p.same.values()].reduce((a, b) => a + b, 0) / most;
    const score = (2 * alike + (p.liked ? 0.5 : 0) + (mutual ? 0.5 : 0) + (theyFollow.has(p.id) ? 0.4 : 0) + (youFollow.has(p.id) ? 0.2 : 0) + (with_.has(p.id) ? 0.2 : 0)
      + (p.row.last_active > t - 7 * DAY ? 0.4 : 0) + 0.2) * turn(`${user.id}:${p.id}:${today}`, today * DAY);
    return { ...p, mutual, score, newer: p.row.joined > t - RULES.rookieDays * DAY && p.n <= F.newerSongs };
  }).sort((a, b) => b.score - a.score || (a.id < b.id ? -1 : 1));

  const picks = all.slice(0, F.people - 1);
  const rest = all.slice(F.people - 1);
  // The last spot: somebody newer who fits, and if nobody is new, the one of the next few whom fewest have heard.
  const last = rest.find((p) => p.newer && p.same.size) ?? rest.find((p) => p.newer) ?? rest.slice(0, 6).sort((a, b) => a.plays - b.plays)[0];
  if (last) picks.push({ ...last, last: true });
  const why = (p, v) => {
    const said = [], same = [...p.same].sort((a, b) => b[1] - a[1]).slice(0, 2).map(([g]) => g);
    if (same.length) said.push(`${first(listed(same))}, like yours`);
    if (with_.has(p.id)) said.push('You’ve made a song together before');
    else if (p.mutual) said.push(`You’ve both made songs with ${p.mutual.name || `@${p.mutual.handle}`}`);
    if (theyFollow.has(p.id)) said.push(youFollow.has(p.id) ? 'You follow each other' : 'Follows you');
    // Only what anybody can see. How a song was judged is between the judges and its artist.
    if (said.length < 2 && v.featured) said.push('Picked by the team');
    else if (said.length < 2 && v.rank && v.rank <= 10) said.push('In this week’s top ten');
    if (p.newer && said.length < 2) said.push('New here, and already at it');
    else if (p.last && said.length < 2) said.push('Not many have heard them yet');
    if (!said.length) said.push(p.row.last_active > t - 7 * DAY ? 'Around this week' : 'Makes their own thing');
    return said.slice(0, 2);
  };
  const ids = picks.map((p) => p.song.id), [views, rows] = await Promise.all([
    ids.length ? trackViews(env, ids, user.id) : [],
    env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id IN (SELECT value FROM json_each(?))`).bind(JSON.stringify(picks.map((p) => p.id))).all(),
  ]);
  const track = new Map(views.map((v) => [v.id, v])), who = new Map(rows.results.map((r) => { const p = person(r, 'u', t); return [p.id, p]; }));
  return json({ people: picks.filter((p) => track.has(p.song.id) && who.has(p.id)).map((p) => ({ person: who.get(p.id), track: track.get(p.song.id), why: why(p, track.get(p.song.id)) })) });
}
