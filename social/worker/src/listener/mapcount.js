// How often the sound map comes out, for the owner. A number a day for each way it
// can go, with the app it came from. Nothing in it says which song or whose.
import { runAll } from '../notices.js';
import { DAY, now } from '../util.js';

const KEEP = 90, SHOWN = 30;
/** One more of [o] (map.js, outcomeOf). It never stands in the way of a post. */
export async function countMap(env, o) {
  const day = Math.floor(now(env) / DAY);
  if (o.state === 'failed') console.warn(JSON.stringify({ at: 'soundmap', event: 'failed', why: o.why, app: o.app, platform: o.platform }));
  try {
    await runAll(env, [
      env.DB.prepare(`INSERT INTO sound_maps (day, state, why, app, platform, n) VALUES (?, ?, ?, ?, ?, 1) ON CONFLICT (day, state, why, app, platform) DO UPDATE SET n = n + 1`).bind(day, o.state, o.why, o.app, o.platform),
      env.DB.prepare(`DELETE FROM sound_maps WHERE day < ?`).bind(day - KEEP),
    ]);
  } catch { console.error(JSON.stringify({ at: 'soundmap', event: 'not_counted' })); }
}

const WORDS = {
  time: 'took too long', memory: 'ran out of memory', damaged: 'the file is damaged', code: 'the measuring broke off', load: "the measuring part didn't load",
  shape: 'came through garbled', length: "didn't fit the song's length", implausible: "didn't fit what else was measured",
  'older app': 'an app from before there were maps', short: 'under five seconds', silent: 'silence',
};
/** The last 30 days: {days, worked, failed, missing, why: [{state, text, from, n}]}, the most common first. */
export async function mapCounts(env) {
  const rows = (await env.DB.prepare(`SELECT state, why, app, platform, SUM(n) n FROM sound_maps WHERE day > ? GROUP BY state, why, app, platform ORDER BY n DESC LIMIT 200`).bind(Math.floor(now(env) / DAY) - SHOWN).all()).results;
  const all = (s) => rows.filter((r) => r.state === s).reduce((n, r) => n + r.n, 0), on = { android: 'Android', web: 'website' };
  return { days: SHOWN, worked: all('worked'), failed: all('failed'), missing: all('missing'),
    why: rows.filter((r) => r.why).sort((a, b) => (a.state === b.state ? b.n - a.n : a.state === 'failed' ? -1 : 1)).slice(0, 6).map((r) => ({ state: r.state, text: WORDS[r.why] ?? r.why, from: [on[r.platform], r.app].filter(Boolean).join(' '), n: r.n })) };
}
