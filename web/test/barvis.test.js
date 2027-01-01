// Barvis answers the same on the website as in the app: what he hears and says
// is the app's own code, and every place it can lead to has a door here.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const text = (f) => readFile(new URL(f, import.meta.url), 'utf8');
const acts = [...(await text('../../app/src/main/kotlin/org/paw/app/barvis/Acts.kt')).matchAll(/^ {4}(\w+)\(Kind\.(\w+), "([^"]+)", (true|false)/gm)].map(([, name, kind, title, inSong]) => ({ id: name.replace(/(?<!^)([A-Z])/g, '_$1').toLowerCase(), kind, title, inSong: inSong === 'true' }));
const page = await text('../public/js/barvis.js'), table = page.slice(page.indexOf('export const DOORS = {'), page.indexOf('\n};', page.indexOf('export const DOORS = {')));
const doors = new Set([...table.replace(/'[^']*'|`[^`]*`|"[^"]*"/g, "''").matchAll(/(?:^|[{,]\s*|\n\s*)([a-z_]+): (?:async )?\(/g)].map((m) => m[1]));

test('there is a door for every place outside a song, and none too many', () => {
  assert.ok(acts.length > 80, `${acts.length} acts`);
  assert.deepEqual(acts.filter((a) => !a.inSong && !doors.has(a.id)).map((a) => a.id), []);
  const outside = new Set(acts.filter((a) => !a.inSong).map((a) => a.id));
  assert.deepEqual([...doors].filter((d) => !outside.has(d)), []);
});
test('what works without an account is the same as in the app', async () => {
  const app = (await text('../../app/src/main/kotlin/org/paw/app/social/BarvisSocial.kt')).match(/setOf\(((?:\s*Act\.\w+,?)+)\s*\)/)[1].match(/Act\.(\w+)/g).map((x) => x.slice(4).replace(/(?<!^)([A-Z])/g, '_$1').toLowerCase());
  const site = page.match(/const FREE = new Set\(\[([^\]]+)\]/)[1].match(/[a-z_]+/g);
  assert.deepEqual([...site].sort(), [...app].sort());
});
test('he never posts, sends, follows, blocks, deletes or spends', () => {
  assert.doesNotMatch(page, /api\.(post|put|del|delete|patch)\b/);
});

// The compiled part, where the site was built.
const id = await text('../public/studio/build.json').then((t) => JSON.parse(t).id, () => null);
const modulePath = process.env.BARVIS_TEST_MODULE;
const built = modulePath ? await readFile(new URL('../../app/src/main/assets/barvis/ear.bin', import.meta.url)) : id && await readFile(new URL(`../public/studio/v/${id}/ear.bin`, import.meta.url)).catch(() => null);
test('he hears here what he hears in the app', { skip: !built && 'the site is not built here' }, async () => {
  await import(modulePath || `../public/studio/v/${id}/barvis.js`);
  const b = globalThis.deivoxBarvis(new Int8Array(built)), ask = (l, at = 'app', taking = false) => b.reply(l, at, [], null, taking);
  assert.deepEqual(b.acts.map((a) => a.id), acts.map((a) => a.id));
  for (const phrase of ['yo, Jarvis, pull up my feet!', 'um... please open the feed?', 'hey bar vis could you show me the feed']) {
    const preview = b.spoken(phrase, [], null);
    assert.deepEqual(preview.go, []);
    assert.equal(preview.buttons[0].steps[0].id, 'feed');
  }
  for (const phrase of ["don't record", 'no, stop', 'do not delete my song']) {
    const preview = b.spoken(phrase, [], null);
    assert.deepEqual([preview.go, preview.buttons], [[], []]);
  }
  for (const enabled of [false, true, false]) {
    if (enabled) globalThis.deivoxVst3 = { control() {} };
    else delete globalThis.deivoxVst3;
    for (const line of ['can I use vst3', 'how do i use vst plugins', 'open VST 3']) {
      const r = ask(line);
      assert.equal(r.took, 'cant:Plugins');
      assert.equal(r.text.includes('Keys → VST3'), enabled);
      assert.deepEqual([r.go, r.buttons], [[], []]);
    }
  }
  // The same lines as in the app's TalkTest.
  assert.deepEqual(ask('open the feed').go.map((s) => s.id), ['feed']); assert.equal(ask('charts').took, 'charts');
  const how = ask('how do I tune my voice?'); assert.equal(how.title, 'Tune your voice'); assert.equal(how.buttons[0].steps[0].id, 'tune');
  for (const l of ['delete my song', 'send my song to hot', 'follow lil parsnip', "text lil parsnip that i'm late", 'sign me out', 'block that guy', 'delete my account', 'unpost my last song']) for (const at of ['app', 'song']) assert.ok(ask(l, at).go.every((s) => s.kind !== 'Yours'), l);
  for (const l of ['turn the voice up', 'open the feed', 'undo', 'what now', 'blah']) { const r = ask(l, 'song', true); assert.ok(!r.go.length && !r.buttons.length && r.text.startsWith("You're recording"), l); }
  assert.deepEqual(ask('stop', 'song', true).go.map((s) => s.id), ['stop']);
  const did = []; let waits = ''; const said = b.run(ask('new song, 92 bpm, then record').go, (s) => { did.push(s.id); return s.inSong ? null : { say: null }; }, (rest) => { waits = b.pack(rest); });
  assert.deepEqual([did, waits, said.not], [['new_song'], 'set_tempo\t92\nrecord\t', undefined]);
  const ran = [];
  const partial = b.run(b.unpack('set_tempo\t92\nmute\tghost\nrecord\t'), (s) => {
    ran.push(s.id);
    return s.id === 'mute' ? { not: 'Which track?' } : { say: '92 BPM.' };
  }, () => assert.fail('unexpected handoff'));
  assert.deepEqual(ran, ['set_tempo', 'mute']);
  assert.equal(partial.not, '92 BPM. Which track?');
  assert.deepEqual(b.unpack('bogus\t\nrecord\t'), []);
  // Every kept line comes to what the app takes it for.
  const kept = (await text('../../app/src/test/resources/barvis/heard.txt')).split('\n').filter(Boolean).map((l) => l.split('\t')); assert.ok(kept.length > 430);
  const other = kept.map(([at, l, took, slots]) => { const r = ask(l, at.toLowerCase()); return [l, took, r.took, slots, r.go.map((s) => s.slot).join('+')]; }).filter((x) => x[1] !== x[2] || x[3] !== x[4]);
  assert.deepEqual(other, []);
});
