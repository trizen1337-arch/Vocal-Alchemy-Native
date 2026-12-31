// How fair and how varied the suggestions are, over many listeners of a made-up
// town, and what they cost. It says nothing about taste: that takes real people.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { dress, choose, tasteOf, reason } from '../src/music/dmie.js';
import { familiesOf } from '../src/music/taxonomy.js';

const SOUNDS = ['trap', 'uk drill', 'boom bap', 'melodic trap', 'alternative r&b', 'neo soul', 'gospel', 'indie folk', 'house', 'metalcore', 'country rap', 'afrobeats', 'jazz rap', 'dream pop', 'reggaeton', 'ambient'];
const MOODS = ['dark', 'calm', 'happy', 'sad', 'warm', 'hype', 'dreamy', 'confident'];
const dice = (seed) => { let s = seed; return () => (s = (s * 16807) % 2147483647) / 2147483647; };

/** 400 artists; a few of them have nearly all the plays, as everywhere. Every tenth song has nothing known about it. */
function town(r, n = 1600) {
  const rows = [];
  for (let i = 0; i < n; i++) {
    const a = Math.floor(400 * r() ** 1.6), known = r() > 0.1, plays = Math.floor(4000 / (a + 1) ** 1.1 * r());
    rows.push({ id: `t${i}`, by: `a${a}`, plays, quiet: plays < 40 && a > 60, explicit: false, p: known ? { x: { sound: { [SOUNDS[a % SOUNDS.length]]: 0.9 }, mood: { [MOODS[Math.floor(r() * 8)]]: 0.9 } }, n: { bpm: [70 + Math.floor(r() * 80), 0.8, 'artist'], energy: [1 + Math.floor(r() * 5), 0.6, 'artist'] } } : { x: {}, n: {} } });
  }
  return rows;
}

test('two hundred listeners, thirty-six songs each: the unheard are heard, nobody takes over, and no two in a row', () => {
  const r = dice(11), rows = town(r), pool = dress(rows), shown = new Map(), by = new Map(), at = new Map(rows.map((x) => [x.id, x])); let all = 0, quiet = 0, ms = 0, near = 0, fits = 0, bridges = 0;
  for (let l = 0; l < 200; l++) {
    const home = SOUNDS[l % 16], heard = rows.filter((x) => x.p.x.sound?.[home]).slice(0, 12), taste = tasteOf(heard.map((x) => ({ p: x.p, by: x.by, weight: 2 }))), not = new Set(), list = [];
    for (let k = 0; k < 3; k++) {
      const t = performance.now(), got = choose(pool, { target: taste, not, from: not.size, random: r, before: list.slice(-5).map((x) => x.by) }); ms += performance.now() - t;
      assert.equal(got.length, 12);
      for (const g of got) { assert.ok(!not.has(g.id), 'never twice'); not.add(g.id); list.push(g); if (g.seat === 'M') { near++; const f = familiesOf(home); if (Object.keys(g.song.p.x.sound ?? {}).some((s) => familiesOf(s).some((x) => f.includes(x)))) fits++; } if (g.seat === 'B') bridges++; }
    }
    for (let i = 1; i < list.length; i++) assert.ok(!list.slice(Math.max(0, i - 4), i).some((x) => x.by === list[i].by), 'five apart');
    for (const g of list) { all++; shown.set(g.id, (shown.get(g.id) ?? 0) + 1); by.set(g.by, (by.get(g.by) ?? 0) + 1); if (at.get(g.id).quiet) quiet++; }
  }
  const top = [...by.values()].sort((a, b) => b - a), known = rows.filter((x) => x.plays > 1000).map((x) => x.id), famous = known.reduce((n, id) => n + (shown.get(id) ?? 0), 0);
  const out = { songs: rows.length, shownOnce: shown.size / rows.length, artistsShown: by.size, quietShare: quiet / all, quietInTown: rows.filter((x) => x.quiet).length / rows.length, topTenArtists: top.slice(0, 4).reduce((a, b) => a + b, 0) / all, famousShare: famous / all, famousInTown: known.length / rows.length, inTheirSound: fits / near, bridges: bridges / all, msEach: ms / 600 };
  console.log(JSON.stringify(Object.fromEntries(Object.entries(out).map(([k, v]) => [k, Math.round(v * 1000) / 1000]))));
  assert.ok(out.quietShare >= 0.2, 'a fifth or more of all seats go to songs hardly anybody has heard');
  assert.ok(out.shownOnce > 0.6, 'most songs come up for somebody');
  assert.ok(out.topTenArtists < 0.06, 'no four artists have the town');
  assert.ok(out.famousShare < out.famousInTown * 1.5, 'being played a lot gets a song no more seats');
  assert.ok(out.inTheirSound > 0.75, 'what is meant to match, matches');
  assert.ok(out.bridges > 0.05 && out.msEach < 120);
});

test('plays, likes and what was paid for aren’t read: the same dice give the same songs whatever they are', () => {
  const rows = town(dice(3), 500), target = rows.find((x) => x.p.x.sound).p;
  const line = (l) => choose(dress(l), { target, random: dice(9) }).map((g) => g.id);
  assert.deepEqual(line(rows), line(rows.map((x) => ({ ...x, plays: 1e6 - x.plays, boosted: true, member: true, rating: 10 }))));
});

test('with hardly any songs it still plays, and a reason is only given where it is true', () => {
  const one = [{ id: 't1', by: 'a', quiet: false, p: { x: {}, n: {} } }, { id: 't2', by: 'a', quiet: false, p: { x: { sound: { trap: 0.9 } }, n: {} } }], pool = dress(one), target = { x: { sound: { drill: 1 } }, n: {} };
  const got = choose(pool, { target });
  assert.equal(got.length, 2);
  const why = Object.fromEntries(got.map((g) => [g.id, reason({ ...g, seat: 'M' }, pool, { profile: target, words: 'like that' }).text]));
  assert.deepEqual(why, { t1: null, t2: 'Hip hop, like that' });
  assert.deepEqual(choose(dress([]), { target }), []);
  assert.equal(tasteOf([]), null);
});

test('where hardly anybody is new, those who are still get their seats', () => {
  const r = dice(5), rows = town(r).map((x, i) => ({ ...x, quiet: i % 12 === 0 })), pool = dress(rows); let quiet = 0, all = 0;
  for (let l = 0; l < 60; l++) for (const g of choose(pool, { target: rows[l * 7].p, random: r })) { all++; if (g.song.quiet) quiet++; }
  assert.ok(quiet / all >= 0.2, `${quiet / all}: more than twice their share of the town`);
});
