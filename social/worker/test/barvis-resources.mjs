// Baseline and optional candidate directories must point to Social Workers.
// Use --craft to exercise the V2-B/C reply schema against a V2-A baseline.
// Both implementations get the same fake D1, R2, clock and provider fixtures.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const LYRICS = 'the kettle sings at seven every morning\nmy mother folds the paper by the door\nI count the coins for coffee and a ticket\nand leave the rest of heaven on the floor\n\nthe river never asked me for a reason\nit carries every summer to the sea';
const segments = LYRICS.split('\n').filter(Boolean).map((text, i) => ({ start: i, end: i + 0.8, text }));
const audio = readFileSync(new URL('./listener/songs/short.opus', import.meta.url));
const craft = process.argv.includes('--craft');
const [baseDir, nextDir] = process.argv.slice(2).filter((arg) => arg !== '--craft');
assert.ok(baseDir, 'Provide the baseline Social Worker directory as the first argument');
const current = nextDir ? pathToFileURL(resolve(nextDir) + '/') : new URL('../', import.meta.url);
const baseline = pathToFileURL(resolve(baseDir) + '/');
const { neurons } = await import(new URL('src/ai.js', baseline));
const fixtures = [
  { name: 'Tagged short' },
  { name: 'Untagged short', tags: false },
  { name: 'Audio-only short', lyrics: '' },
  { name: 'Long track, no transcription', durationMs: 481_000 },
  { name: 'Full with an artist goal', full: true, goal: 'To tell a story about leaving' },
  { name: 'Short then full, shared transcription', both: true },
  { name: 'Provider timeout then retry', timeout: true },
  { name: 'Interrupted publication then retry', interrupt: true, tags: false, goal: 'A story about leaving' },
];

const bytes = (data) => Buffer.byteLength(JSON.stringify(data), 'utf8');
const opening = {
  anchors: [{ line: 1, quote: 'the kettle sings at seven' }],
  reading: 'The kettle gives the daily routine a fixed hour before the narrator leaves, making time feel like an obligation',
  test: 'Read a draft without the hour and compare whether leaving still feels like a break from a repeated obligation',
};
const river = {
  anchors: [{ line: 5, quote: 'the river never asked me' }],
  reading: 'The river is given the ability to ask but chooses no question, so leaving can feel free of the explanations people might demand',
};
const crossing = {
  anchors: [opening.anchors[0], river.anchors[0]],
  reading: 'The fixed time in the kitchen gives way to a river that needs no explanation, turning departure from a scheduled task into a possible release',
};

function provider(fixture, counters) {
  return { async run(model, input) {
    const i = ++counters.calls;
    counters.inputBytes += bytes(input);
    counters.textInputBytes += input.messages ? bytes(input.messages) : 0;
    let result;
    if (model.includes('whisper')) {
      result = { segments, transcription_info: { duration: 8.02, language: 'en' } };
    } else if (model.includes('clef')) {
      result = { answers: {} };
    } else {
      const prompt = input.messages[1].content;
      const value = /^(Style|Kind of writing): "/.test(prompt) ? { known: 'yes', cares: ['story'], takes: {} }
        : prompt.startsWith("The artist's line") ? { meant: [] }
        : craft && prompt.includes('{"craft":1') ? (prompt.includes('Part 1\n')
          ? { craft: 1, insights: [opening, river], arc: crossing }
          : { craft: 1, insights: [opening] })
        : prompt.includes('Part 1\n') ? { about: 'leaving', parts: [
          { part: 1, does: 'It puts you in the kitchen before anything happens.', best: { line: 1, quote: 'the kettle sings at seven', why: 'It puts a time on the day, and says every day is this one.' } },
          { part: 2, does: 'It leaves the house and hands the talking to the river.', best: { line: 5, quote: 'the river never asked me', why: 'It says who did ask without naming them.' } },
        ] }
        : { about: 'leaving', strong: [{ line: 1, quote: 'the kettle sings at seven', why: 'It puts a time on the day and makes the routine specific.' }], weak: [] };
      const response = JSON.stringify(value);
      result = { response, usage: {
        prompt_tokens: Math.ceil(input.messages.reduce((n, m) => n + m.content.length, 0) / 3.5),
        completion_tokens: Math.ceil(response.length / 3.5),
      } };
    }
    counters.outputBytes += bytes(result);
    counters.textOutputBytes += result.response ? Buffer.byteLength(result.response, 'utf8') : 0;
    counters.neurons += neurons(model, input, result);
    if (fixture.timeout && i === 1) throw new Error('mock timeout after inference');
    return result;
  } };
}

function instrument(w, counters, fixture) {
  const db = w.env.DB, prepare = db.prepare.bind(db), batch = db.batch.bind(db);
  let interrupt = fixture.interrupt;
  function count(sql) {
    counters[/^\s*SELECT\b/i.test(sql) ? 'd1Reads' : 'd1Writes']++;
  }
  db.prepare = (sql) => {
    function wrap(statement) {
      return {
        statement,
        bind: (...args) => wrap(statement.bind(...args)),
        ...Object.fromEntries(['all', 'first', 'run'].map((method) => [method, (...args) => {
          count(sql);
          counters.d1Trips++;
          return statement[method](...args);
        }])),
      };
    }
    return wrap(prepare(sql));
  };
  db.batch = (stmts) => {
    counters.d1Trips++;
    const statements = stmts.map((s) => s.statement);
    for (const stmt of statements) count(stmt.sql);
    if (interrupt && statements.some((s) => s.sql.includes("SET state = 'done', result"))) {
      interrupt = false;
      throw new Error('mock D1 interruption before publication');
    }
    return batch(statements);
  };
  for (const [method, key] of [['get', 'r2Gets'], ['head', 'r2Heads'], ['put', 'r2Puts'], ['delete', 'r2Deletes']]) {
    const original = w.env.MEDIA[method].bind(w.env.MEDIA);
    w.env.MEDIA[method] = (...args) => { counters[key]++; return original(...args); };
  }
  return () => { db.prepare = prepare; db.batch = batch; };
}

async function measure(root, fixture) {
  const { world } = await import(new URL('test/harness.js', root));
  const { work } = await import(new URL('src/barvis.js', root));
  const counters = { calls: 0, neurons: 0, inputBytes: 0, outputBytes: 0, textInputBytes: 0, textOutputBytes: 0, d1Reads: 0, d1Writes: 0, d1RowsChanged: 0, d1Trips: 0, storedReviewBytes: 0, r2Gets: 0, r2Heads: 0, r2Puts: 0, r2Deletes: 0 };
  const w = world({ AI: provider(fixture, counters) }), user = await w.user('artist');
  w.sql('UPDATE users SET credits = 100 WHERE id = ?', user.id);
  const c = await w.post('/v1/tracks', user, {
    title: fixture.name, durationMs: fixture.durationMs ?? 60_000, lyrics: fixture.lyrics ?? LYRICS, goingFor: fixture.goal,
    ...(fixture.tags === false ? {} : { sound: ['boom bap'], writing: ['storytelling'] }),
  });
  assert.equal(c.status, 201);
  const path = `/v1/tracks/${c.body.id}`;
  const upload = await w.call('PUT', `${path}/audio`, { token: user.token, bytes: audio, headers: { 'content-type': 'audio/ogg' } });
  assert.equal(upload.status, 200);
  assert.equal((await w.post(`${path}/publish`, user)).status, 200);

  const askFull = async () => assert.equal((await w.post(`${path}/barvis`, user, { kind: 'full', with: 'credits' })).status, 201);
  if (fixture.full) {
    w.sql("DELETE FROM barvis_notes WHERE kind = 'short'");
    await askFull();
  }
  const process = async () => {
    const changes = w.env.DB.db.prepare('SELECT total_changes() AS n');
    const before = changes.get().n;
    const restore = instrument(w, counters, fixture);
    try {
      await work(w.env);
      if (fixture.interrupt) {
        w.advance(20 * 60_000);
        await work(w.env);
      }
    } finally {
      restore();
      counters.d1RowsChanged += changes.get().n - before;
    }
  };
  await process();
  if (fixture.both) {
    await askFull();
    await process();
  }
  const expected = fixture.both ? 2 : 1;
  const notes = w.env.DB.db.prepare("SELECT kind, result FROM barvis_notes WHERE state = 'done' ORDER BY kind").all();
  assert.equal(notes.length, expected, fixture.name);
  counters.storedReviewBytes = notes.reduce((sum, note) => sum + Buffer.byteLength(note.result, 'utf8'), 0);
  return { counters, notes };
}

const rows = [], illustrations = {};
for (const fixture of fixtures) {
  const old = await measure(baseline, fixture);
  const next = await measure(current, fixture);
  if (!craft) assert.deepEqual(next.notes, old.notes, fixture.name);
  assert.ok(next.counters.calls <= old.counters.calls, fixture.name);
  if (craft && ['Tagged short', 'Full with an artist goal'].includes(fixture.name)) {
    illustrations[fixture.name] = { old: JSON.parse(old.notes[0].result), next: JSON.parse(next.notes[0].result) };
  }
  rows.push({ fixture: fixture.name, old: old.counters, next: next.counters });
}

function summary(revision) {
  const out = {};
  for (const key of Object.keys(rows[0][revision])) {
    const values = rows.map((r) => r[revision][key]).sort((a, b) => a - b);
    const total = values.reduce((a, b) => a + b, 0);
    out[key] = { total, mean: total / values.length, p95: values[Math.ceil(values.length * 0.95) - 1] };
  }
  return out;
}
const old = summary('old'), next = summary('next');
assert.ok(next.neurons.mean <= old.neurons.mean);
assert.ok(next.neurons.p95 <= old.neurons.p95);
console.log(JSON.stringify({ rows, old, next, ...(craft ? { illustrations } : {}) }, null, 2));
