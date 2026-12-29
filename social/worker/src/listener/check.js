// Nothing a model wrote is shown until it has been through here. A point that
// can't be held against the lyrics or the yardstick is dropped, not repaired.

import { readCritique } from '../critique.js';
import { wordsIn } from './words.js';

const SOUND = /\b(sounds?|sounding|hear|heard|hearing|listen\w*|voice|vocals?|flow|deliver\w*|cadence|beat|beats|mix|melod\w*|808s?|drums?|bass|tempo|sung|singing|production|instrumental|pitch|key|tone of voice|ad-?libs?)\b/i;
const PERSON = /\b(I (?:felt|feel|cried|love|loved|remember|was|grew|got|can relate)|gave me|made me|my (?:heart|ears|skin|life|own)|chills|goosebumps|as a (?:human|person|fan|listener|rapper|artist)|we all)\b/i;
const HYPE = /\b(amazing|incredible|masterpiece|perfect|perfectly|brilliant|genius|stunning|breathtaking|flawless|unforgettable|10 ?\/ ?10|ten out of ten|world[- ]class|next level|truly|tapestry|testament)\b/i;
/** Nobody's gender is guessed: he and she only where the quoted line has them. */
const HE = /\b(he|him|his|himself|she|her|hers|herself)\b/gi, KIN = /\b(son|daughter|man|woman|boy|girl|guy|he|him|his|she|her)\b/i;
const SHE = /^(she|her|hers|herself|mama|momma|mom|moms|mommy|mother|mothers|ma|madre|grandma|granny|nana|sister|sis|daughter|girl|girls|woman|women|wife|aunt|auntie|queen|lady|miss|mrs|ms)$/, HIM = /^(he|him|his|himself|dad|daddy|pops|papa|father|fathers|grandpa|granddad|brother|bro|son|sons|boy|man|men|husband|uncle|unc|king|mister|mr)$/;
/** What a weakness is about, by its words, so that one the style has nothing against can't come in under another name. */
const ABOUT = { repeats: /\brepeti\w*|\brepeat\w*|\bredundan\w*|\bsame (?:line|phrase|word)/i, plain_words: /\bsimpl(?:e|istic)\b|\bbasic\b|\btoo plain\b|\bcommon phras\w*|\bfamiliar phras\w*/i, few_rhymes: /\brhym\w*/i, vague: /\bvague\b|\bspecific\w*|\bconcrete\b|\babstract\b|\bgeneric\b|\bgeneral\b|\bdetails?\b/i, uneven_lines: /\bsyllab\w*|\blonger than\b|\bshorter than\b/i };
/** A worn phrase is a matter of plain and vague words, which some styles want. */
const UNDER = { cliche: ['plain_words', 'vague'] };
/** What is counted (words.js) is said by the count. The models called lines rhymeless that rhyme, and found rhymes that aren't there. */
const COUNTED = ['repeats', 'few_rhymes', 'uneven_lines', 'no_hook'];

const joined = (s) => wordsIn(s).join(' ');

/** What a sentence says that it can't know, or null. */
export function dishonest(texts, lyrics, { interpretation = false } = {}) {
  const said = texts.join(' '), sung = new Set(lyrics.lines.flatMap((l) => l.words));
  // A bass that is in the lyrics may be named.
  const soundClaims = interpretation ? said.replace(/\blisteners?\b/gi, 'reader') : said;
  if ([...soundClaims.matchAll(new RegExp(SOUND, 'gi'))].some((m) => !sung.has(m[0].toLowerCase()))) return 'speaks of the sound';
  if (/\brhym\w*/i.test(said)) return 'speaks of rhyme, which is counted';
  if (PERSON.test(said)) return 'speaks as a person';
  if (HYPE.test(said)) return 'hype';
  if (/\d/.test(said)) return 'a number that nobody measured';
  for (const m of said.matchAll(/["“”]([^"“”]+)["“”]|(?:^|\s)'([^']{4,})'(?=[\s.,;]|$)/g)) if (!joined(lyrics.lines.map((l) => l.text).join(' ')).includes(joined(m[1] || m[2]))) return 'quotes what isn’t there';
  return null;
}

export function check(raw, { lyrics, style }) {
  const good = [], weak = [], dropped = [];
  const drop = (p, why) => { dropped.push({ why, quote: p?.quote, say: p?.why }); return null; };
  const at = (p) => {
    const q = joined(String(p?.quote ?? '')), line = lyrics.lines.find((l) => l.n === Number(p?.line));
    if (!q || q.split(' ').length < 2) return null;
    // The number may be off by a line; the words may not.
    return line && joined(line.text).includes(q) ? line : lyrics.lines.find((l) => joined(l.text).includes(q)) || null;
  };
  const taken = new Set();
  const usable = (p, texts) => {
    const line = at(p);
    if (!line) return drop(p, 'the quote isn’t in the lyrics');
    const bad = dishonest(texts, lyrics);
    if (bad) return drop(p, bad);
    // Whoever the line itself calls "mama" is a she.
    const are = new Set(line.words.flatMap((w) => (SHE.test(w) ? ['s'] : HIM.test(w) ? ['h'] : [])));
    if ([...texts.join(' ').matchAll(HE)].some((m) => !are.has(/^(she|her|hers|herself)$/i.test(m[0]) ? 's' : 'h'))) return drop(p, 'guesses at he or she');
    if (texts.some((t) => String(t).split(/\s+/).length > 40 || String(t).trim().length < 15)) return drop(p, 'too long or too short');
    if (taken.has(line.first || line.n)) return drop(p, 'that line was named already');
    return line;
  };
  for (const p of Array.isArray(raw?.strong) ? raw.strong.slice(0, 3) : []) {
    const line = usable(p, [p?.why]);
    if (!line) continue;
    // The same rules that say what a judge's comment is worth.
    const mark = readCritique(`The line "${p.quote}" works because ${p.why}`, { lyrics: line.text });
    if (['insult', 'hate', 'generic'].includes(mark.kind)) { drop(p, `reads as ${mark.kind}`); continue; }
    taken.add(line.first || line.n);
    good.push({ line: line.n, quote: String(p.quote).trim().replace(/\s+/g, ' '), say: tidy(p.why) });
  }
  for (const p of Array.isArray(raw?.weak) ? raw.weak.slice(0, 2) : []) {
    // Of a line he can't place only that is said, not what to do about it.
    const line = usable(p, p?.what === 'unclear' ? [p?.why] : [p?.why, p?.try]);
    if (!line) continue;
    if (COUNTED.includes(p.what)) { drop(p, `${p.what} is counted, not guessed`); continue; }
    const said = `${p.why} ${p.try}`, main = UNDER[p.what] || (style.takes[p.what] ? [p.what] : []), name = style.name || 'a song nobody named the style of';
    // Only what the style's own listeners hear as a mistake counts against somebody. "It depends" isn't enough.
    if (main.length && !main.some((k) => style.takes[k] === 'wrong')) { drop(p, `${main[0]} is no fault in ${name}`); continue; }
    const under = [...main, ...Object.keys(ABOUT).filter((k) => ABOUT[k].test(said))].find((k) => (main.includes(k) ? ['wanted', 'fine'].includes(style.takes[k]) : style.takes[k] !== 'wrong'));
    if (under) { drop(p, `${under} is no fault in ${name}`); continue; }
    taken.add(line.first || line.n);
    weak.push({ line: line.n, quote: String(p.quote).trim().replace(/\s+/g, ' '), what: p.what, say: tidy(p.why), do: p.what === 'unclear' ? '' : tidy(p.try) });
  }
  const all = joined(lyrics.lines.map((l) => l.text).join(' '));
  const details = (Array.isArray(raw?.details) ? raw.details : []).filter((d) => typeof d === 'string' && joined(d) && all.includes(joined(d))).slice(0, 4);
  const about = typeof raw?.about === 'string' && !KIN.test(raw.about) && !dishonest([raw.about], lyrics) && raw.about.split(/\s+/).length <= 16 ? raw.about.trim().replace(/\.$/, '') : null;
  const soundsLike = typeof raw?.sounds_like === 'string' && raw.sounds_like.length <= 40 && !/[<>{}\d]/.test(raw.sounds_like) ? raw.sounds_like.trim() : null;
  return { good, weak, details, about, soundsLike, fits: ['yes', 'partly', 'no'].includes(raw?.fits) ? raw.fits : null, dropped };
}
const tidy = (s) => { const t = String(s).trim().replace(/\s+/g, ' ').replace(/ [—–-] /g, ', '); return `${t[0].toUpperCase()}${t.slice(1)}${/[.!?]$/.test(t) ? '' : '.'}`; };

/** The same for the full read: each part's line has to stand in that part, and at most three things to work on are named in all. */
export function checkDeep(raw, { lyrics, style }) {
  const blocks = [...new Set(lyrics.lines.map((l) => l.block))], dropped = [], say = (t) => {
    if (typeof t !== 'string' || t.trim().length < 15 || t.split(/\s+/).length > 45) return null;
    // "Part 4" is a number it was given.
    const bad = dishonest([t.replace(/\bparts? (\d+|\w+)\b/gi, 'part')], lyrics) || (/\b(he|him|his|she|her|hers)\b/i.test(t) && 'guesses at he or she');
    if (bad) { dropped.push({ why: bad, say: t }); return null; }
    return tidy(t);
  };
  const parts = blocks.map((block, i) => {
    const lines = lyrics.lines.filter((l) => l.block === block), p = (Array.isArray(raw?.parts) ? raw.parts : []).find((x) => Number(x?.part) === i + 1) || {};
    const one = check({ strong: p.best ? [p.best] : [], weak: p.work ? [p.work] : [] }, { lyrics: { ...lyrics, lines }, style });
    dropped.push(...one.dropped);
    return { from: lines[0].n, to: lines.at(-1).n, name: lines[0].part || null, does: say(p.does), best: one.good[0] || null, work: one.weak[0] || null };
  });
  let left = 3; for (const p of parts) if (p.work && p.work.what !== 'unclear' && --left < 0) p.work = null;
  const { about } = check({ about: raw?.about }, { lyrics, style });
  return { about, path: say(raw?.path), parts, next: say(raw?.next), dropped };
}
