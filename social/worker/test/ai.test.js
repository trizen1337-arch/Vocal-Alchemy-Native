// The meter on Barvis's models: nothing goes past Cloudflare's free share.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { world } from './harness.js';
import { RULES } from '../src/rules.js';
import { neurons, used, canHear, run } from '../src/ai.js';

test('what an asking takes', () => {
  const D = '@cf/deepseek-ai/deepseek-v4.1-flash-1214', input = { messages: [{ content: 'x'.repeat(3500) }], max_tokens: 1000 }, u = { usage: { prompt_tokens: 1000, completion_tokens: 1000 } };
  assert.equal(Math.round(neurons(D, input, u)), 136);
  assert.ok(neurons(D, input, {}) >= 130); assert.ok(neurons('@cf/new/dear', input, u) > 500);
  assert.equal(Math.round(neurons('@cf/openai/whisper-large-v3-turbo', {}, { transcription_info: { duration: 180 } })), 140);
});
test('it is written down, also when it breaks off, and he stops before anything is billed', async () => {
  const w = await world();
  assert.ok(await canHear(w.env));
  w.env.AI = { run: async () => ({ answers: {} }) }; await run(w.env, '@cf/cloudflare/clef-omni', {});
  const one = (await used(w.env)).hears; assert.ok(one > 0);
  w.env.AI = { run: async () => { throw new Error('down'); } }; await assert.rejects(run(w.env, '@cf/cloudflare/clef-omni', {}));
  assert.ok((await used(w.env)).hears > one);
  await w.env.DB.prepare(`UPDATE ai_days SET hears = ?`).bind(RULES.ai.stop - RULES.ai.song + 1).run();
  assert.equal(await canHear(w.env), false);
  w.advance(86400_000); assert.ok(await canHear(w.env));
  assert.ok(RULES.ai.stop + RULES.ai.song < 10_000);
});
test('nobody asks a model past the meter', () => {
  const at = new URL('../src/', import.meta.url);
  for (const f of readdirSync(at, { recursive: true }).filter((f) => f.endsWith('.js') && f !== 'ai.js')) assert.ok(!/env\.AI\.run/.test(readFileSync(new URL(f, at), 'utf8')), f);
});
