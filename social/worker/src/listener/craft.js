// Validate the model's evidence against the supplied text. Readings remain
// interpretations. Optional tests are presented as experiments, never defects.
import { readCritique } from '../critique.js';
import { dishonest } from './check.js';
import { rhymes, soundOf, wordsIn } from './words.js';

const normalize = (s) => s.trim().replace(/\s+/g, ' ');
const asserted = /\b(?:proves?|clearly intended|the artist must|every listener|listeners? will|your (?:childhood|trauma|diagnosis|intention was)|you (?:clearly )?(?:wanted|intended)|objectively)\b/i;
const actionable = /\b(?:compare|contrast|read|try|draft|repeat|replace|move|swap|cut|keep|leave|put|bring|return|carry|change|remove|add|delay|test|extend|shorten|reverse|shift|write)\b/i;
const generic = /^(?:(?:try to )?(?:improve|polish|tighten|strengthen|work on) (?:the |your )?(?:song|lyrics|writing|delivery|wordplay)|(?:try to )?(?:add|use) more (?:detail|emotion|imagery|variety|depth)(?: to (?:the|these|your) lyrics)?|(?:try to )?(?:make|keep) it (?:better|clearer|stronger))[.! ]*$/i;
const unsupportedAudio = /\b(?:lufs|bpm|hertz|khz|decibels?|compressor|microphone|frequenc\w*|autotune|vocal delivery|rhythmic timing|offbeat|on beat)\b/i;
const identity = /\b(?:he|him|his|himself|she|her|hers|herself)\b/i;

// Now and then the model puts a sentence where the 1 belongs. The insights are what counts, and each is checked.
export const craftReply = (r) => r?.craft !== undefined && Array.isArray(r.insights);

function exactAnchor(anchor, lyrics) {
  if (!Number.isInteger(anchor?.line) || typeof anchor.quote !== 'string') return null;
  const line = lyrics.lines[anchor.line - 1], quote = normalize(anchor.quote);
  if (!line || quote.length > 120 || wordsIn(quote).length < 2) return null;
  const match = normalize(line.text).match(new RegExp(
    `(?<![\\p{L}\\p{N}])${quote.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?![\\p{L}\\p{N}])`, 'iu',
  ));
  return match ? { line: line.n, quote: match[0], block: line.block, repeated: line.first || line.n } : null;
}

function checkedText(value, lyrics, max) {
  if (typeof value !== 'string') return null;
  const text = normalize(value);
  return text.length >= 24 && text.length <= max && !asserted.test(text) && !identity.test(text) && !unsupportedAudio.test(text)
    && !dishonest([text], lyrics, { interpretation: true }) && !['insult', 'hate'].includes(readCritique(text).kind) ? text.replace(/[.!?]+$/, '') + '.' : null;
}

/** As many whole sentences from the start as fit. A long reading is cut, never lost for its length. */
function fitting(value, max) {
  if (typeof value !== 'string') return value;
  let text = normalize(value);
  while (text.length > max) {
    const end = Math.max(...['. ', '! ', '? '].map((mark) => text.lastIndexOf(mark, text.length - 2)));
    if (end < 0) break;
    text = text.slice(0, end + 1);
  }
  return text;
}

/** Two quotes at most. Of more, the first is kept with the last, for a relationship the last one from another part. */
function chosen(anchors, arc) {
  if (anchors.length < 3) return anchors;
  const [first, ...rest] = anchors;
  return [first, (arc && rest.findLast((a) => a.block !== first.block)) || rest.at(-1)];
}

function insight(item, lyrics, { arc = false, local = false, typed }) {
  if (!Array.isArray(item?.anchors) || item.anchors.length < 1 || item.anchors.length > 12) return null;
  const exact = item.anchors.map((anchor) => exactAnchor(anchor, lyrics));
  if (exact.some((a) => !a)) return null;
  const anchors = chosen(exact, arc);
  const [first, second] = anchors;
  if (second?.line === first.line || (local && second && second.block !== first.block)
      || (arc && (!second || second.block === first.block))) return null;
  const reading = checkedText(fitting(item.reading, 280), lyrics, 280);
  if (!reading) return null;
  const possible = typed && checkedText(item.test, lyrics, 260);
  const test = possible && actionable.test(possible) && !generic.test(possible) ? possible : null;
  const cue = typed ? 'This is one reading.' : 'If I heard those words right, this is one possible reading.';
  const evidence = second ? `Read it alongside “${second.quote}”${typed ? ` (line ${second.line})` : ''}. ` : '';
  return { ...first, say: `${evidence}${cue} ${reading}`, test };
}

export function checkCraft(raw, { lyrics, typed = true, full = false, goal }) {
  const selected = [], seen = new Set();
  for (const entry of raw.insights.slice(0, 8)) {
    const p = insight(entry, lyrics, { typed, local: full });
    const reading = p && normalize(entry.reading).toLowerCase().replace(/[^\p{L}\p{N}\s]/gu, '');
    if (!p || seen.has(p.repeated) || seen.has(reading)) continue;
    seen.add(p.repeated);
    seen.add(reading);
    selected.push(p);
    if (selected.length === (full ? 4 : 2)) break;
  }

  const arc = full && !selected.some((p) => p.say.endsWith(normalize(String(raw.arc?.reading || '')).replace(/[.!?]+$/, '') + '.'))
    ? insight(raw.arc, lyrics, { arc: true, typed }) : null;
  const unique = new Set();
  const trials = [...selected, ...(arc ? [arc] : [])].filter((p) => {
    if (!p.test || unique.has(p.test.toLowerCase())) return false;
    unique.add(p.test.toLowerCase());
    return true;
  }).slice(0, full ? 2 : 1);
  const trialText = (p) => `${p.test} ${goal ? 'Keep the change only if it serves your stated aim.' : 'Keep whichever version gives the effect you want.'}`;
  if (!full) {
    return {
      craft: true, about: null, details: [], weak: [],
      good: selected.map((p) => ({ ...p, say: trials.includes(p) ? `${p.say} ${trialText(p)}` : p.say })),
    };
  }

  const parts = [...Map.groupBy(lyrics.lines, (l) => l.block)].map(([block, lines], i) => {
    const [best, also] = selected.filter((p) => p.block === block);
    return { number: i + 1, from: lines[0].n, to: lines.at(-1).n, name: lines[0].part, best, also };
  });
  return {
    craft: true, parts,
    path: arc ? `From “${arc.quote}” (line ${arc.line}). ${arc.say}` : null,
    next: trials.map((p, i) => `${i ? 'Then, if useful, on' : 'Start with'} “${p.quote}” (line ${p.line}). ${trialText(p)}`).join(' ') || null,
  };
}

// Only named dictionary pronunciations are used for illustrative pairs.
// Approximate rhyme counts already exist, but cannot establish vocal delivery.
const known = (word) => { const sound = soundOf(word); return sound && !sound.guessed; };
export function rhymeDetail(lines) {
  for (const line of lines) {
    if (line.first) continue;
    const words = line.words.slice(0, 48).filter((w) => w.length >= 3 && known(w));
    for (const [i, word] of words.entries()) {
      const tail = soundOf(word).tail.replace(/s$/, '');
      const pair = words.slice(i + 1).find((w) => soundOf(w).tail.replace(/s$/, '') === tail && rhymes([word], [w]));
      if (pair) return `On the page, “${word}” and “${pair}” echo within line ${line.n}. Try reading it with stress on each word in turn to see which puts the meaning you want in front.`;
    }
  }
  for (let i = 0; i + 3 < lines.length; i++) {
    const run = lines.slice(i, i + 4);
    const [a, b, c, d] = run.map((l) => l.words.at(-1));
    if (run.some((l) => l.first || l.block !== run[0].block) || ![a, b, c, d].every(known)) continue;
    if (rhymes([a], [c]) && rhymes([b], [d]) && !rhymes([a], [b])) {
      return `The written endings alternate across lines ${run[0].n}–${run[3].n}: “${a}” answers “${c}” and “${b}” answers “${d}”. Each ending leaves a line of distance before its reply.`;
    }
  }
  const pair = lines.find((l) => !l.first && l.rhyme && l.rhymesWith > l.n
    && lines.some((r) => !r.first && r.n === l.rhymesWith && known(l.words.at(-1)) && known(r.words.at(-1))));
  if (!pair) return null;
  const next = lines.find((l) => l.n === pair.rhymesWith);
  return `On the page, “${pair.words.at(-1)}” answers “${next.words.at(-1)}” across lines ${pair.n} and ${next.n}. ${next.n - pair.n > 1 ? 'The echo carries across the intervening line.' : 'The adjacent endings give those lines a shared landing.'}`;
}

/** Written syllable contrast, with no claim about timing or a recorded take. */
export function phrasingDetail(lines) {
  for (const [i, line] of lines.entries()) {
    const next = lines[i + 1];
    if (!next || line.first || next.first || next.block !== line.block
        || ![...line.words, ...next.words].every(known)) continue;
    const [a, b] = [line.syllables, next.syllables];
    if (Math.abs(a - b) < 5 || Math.max(a, b) < Math.min(a, b) * 1.6) continue;
    return `On the page, line ${line.n} has about ${a} syllables and line ${next.n} about ${b}. Try reading the pair once with a pause between them and once straight through. Compare where the main thought lands.`;
  }
  return null;
}
