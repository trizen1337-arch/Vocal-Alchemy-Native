// The test songs, and under which styles each is read. The words are ours, the
// voices a computer's, the music the beat maker's or drawn by a script: no
// member's song is in here.
import fs from 'node:fs';
import { readStyle, yardstick } from '../../src/listener/style.js';
const at = new URL('.', import.meta.url);
const answers = JSON.parse(fs.readFileSync(new URL('styles-answers.json', at), 'utf8'));
export const styleOf = (name, kind = 'Style') => readStyle(name, answers[`${kind}: ${name}`]);
export const yard = (c, meant = []) => yardstick({ sound: (c.sound || []).map((n) => styleOf(n)), writing: (c.writing || []).map((n) => styleOf(n, 'Kind of writing')), meant });
export const CASES = {
  'kitchen conscious': { song: 'kitchen', words: 'kitchen-light', sound: ['boom bap'], writing: ['conscious rap'], goal: 'the true story of the kitchen I grew up in' },
  'kitchen as club rap': { song: 'kitchen', words: 'kitchen-light', sound: ['club rap'] },
  'two-step club rap': { song: 'two-step', words: 'two-step', sound: ['club rap'] },
  'two-step as conscious': { song: 'two-step', words: 'two-step', sound: ['boom bap'], writing: ['conscious rap'] },
  'grind with faults': { song: 'grind-deep', words: 'generic-grind', sound: ['trap'], writing: ['lyrical rap'] },
  'grind clean': { song: 'grind-clean', words: 'generic-grind', sound: ['trap'], writing: ['lyrical rap'] },
  'slow glass shoegaze': { song: 'slow-glass', words: 'slow-glass', sound: ['shoegaze'] },
  'slow glass as pop punk': { song: 'slow-glass', words: 'slow-glass', sound: ['pop punk'] },
  'slow glass pop punk, meant': { song: 'slow-glass', words: 'slow-glass', sound: ['pop punk'], goal: 'pop punk but washed out, I kept the vocals low on purpose so it feels like a dream' },
  'garage punk': { song: 'garage', words: 'garage', sound: ['garage punk'] },
  'garage as arena rock': { song: 'garage', words: 'garage', sound: ['arena rock'] },
  'county country': { song: 'county', words: 'county-line', sound: ['traditional country'] },
  'told to': { song: 'told-to', words: 'told-to', sound: ['boom bap'] },
  'worship': { song: null, words: 'river', sound: ['contemporary christian'], writing: ['christian worship'] },
  'jazz standard': { song: null, words: 'two-chairs', sound: ['vocal jazz standards'] },
  'opera aria': { song: null, words: 'northern-gate', sound: ['opera aria'] },
  'underground testimony': { song: null, words: 'church-van', sound: ['underground hip hop'], writing: ['underground conscious rap'], goal: 'a Christian testimony without preaching at anybody' },
  'spiritual chant': { song: null, words: 'breath', writing: ['spiritual mantra'] },
};
export const lyricsOf = (c) => fs.readFileSync(new URL(`songs/${c.words}.txt`, at), 'utf8');
const read = (f) => JSON.parse(fs.readFileSync(new URL(f, at), 'utf8'));
/** What the model wrote for each, word for word, on 26 December 2026; "first" and "second" are answers to earlier wordings of the question. */
export const WROTE = read('words-answers.json');
/** SongFacts of each test song, and what Whisper large-v3-turbo made of it. */
export const MEASURED = read('heard-and-measured.json');
export const wroteFor = (n) => WROTE[{ 'grind with faults': 'grind', 'grind clean': 'grind', 'slow glass as pop punk': 'slow glass pop punk', 'slow glass pop punk, meant': 'slow glass pop punk' }[n] || n];
