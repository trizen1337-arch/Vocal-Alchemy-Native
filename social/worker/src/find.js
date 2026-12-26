// Finding things by what somebody typed, which is rarely what they are called:
// "fortune 500" for Fortune500, "sun of the south" for Son of the South, "kay"
// for K4Y. Names are brought to one shape, compared word by word and as a
// whole, and every hit gets a score from 0 to 1, so the best stands first and
// the far-fetched ones only come up when there is nothing better.

// One shape ------------------------------------------------------------------

// Letters that look like others, which names are full of: "Trizen3Ɛnergy", "ƧotS".
const LOOKS = new Map();
for (const pair of ('aαаᴀλ bβвʙ cсᴄƈ dԁᴅđðδ eеεɛɜɘэᴇξєсe fғꜰ gɡɢց hнʜһ iіιıɪї jјᴊ kкκᴋ lłʟӏ mмᴍ nηпɴŋи oоοøᴏσөθ pрρᴘþ qզ rгʀя sѕꜱƨʂ tтτᴛŧ uυᴜцս vνᴠѵ wωᴡшщ xхχ yуүʏγ zᴢƶ').split(' ')) {
  const [to, ...from] = [...pair]; for (const c of from) if (!LOOKS.has(c)) LOOKS.set(c, to);
}
LOOKS.set('с', 'c').set('ß', 'ss').set('æ', 'ae').set('œ', 'oe').set('&', ' n ').set('+', ' n ');

/** Small letters without accents, frills or look-alikes. "$" and the like stay, for they may stand for letters. */
export const fold = (s) => [...String(s ?? '').normalize('NFKD').replace(/\p{M}+/gu, '')
  // "SonOfTheSouth" is five words, before the capitals are gone.
  .replace(/(\p{Ll})(\p{Lu})/gu, '$1 $2').toLowerCase()].map((c) => LOOKS.get(c) ?? c).join('').replace(/['’‘`´]/g, '');

const LEET = { 0: 'o', 1: 'i', 3: 'e', 4: 'a', 5: 's', 7: 't', 8: 'b', 9: 'g', $: 's', '@': 'a', '!': 'i', '€': 'e', '|': 'l' };
const UNIT = { zero: 0, one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9, ten: 10, eleven: 11, twelve: 12, thirteen: 13, fourteen: 14, fifteen: 15, sixteen: 16, seventeen: 17, eighteen: 18, nineteen: 19, twenty: 20, thirty: 30, forty: 40, fifty: 50, sixty: 60, seventy: 70, eighty: 80, ninety: 90 };
const BIG = { hundred: 100, hunnid: 100, thousand: 1000 };
/** Words that are one word here. */
const SAME = { you: 'u', yu: 'u', to: '2', too: '2', two: '2', for: '4', four: '4', and: 'n', da: 'the', tha: 'the', thee: 'the', your: 'ur', ya: 'ur', yo: 'ur', youre: 'ur', are: 'r', little: 'lil', young: 'yung', big: 'big', brother: 'bro', cause: 'because', cuz: 'because', coz: 'because', with: 'w', dj: 'dj', mister: 'mr', doctor: 'dr', saint: 'st', love: 'luv', ok: 'okay', gonna: 'going', wanna: 'want', be: 'b', see: 'c', why: 'y', thug: 'thug', boy: 'boi', girl: 'gurl', girls: 'gurlz' };
const same = new Map(Object.entries(SAME)), one = (w) => same.get(w) ?? w;
const SMALL = new Set('the a an of n in on my ur 2 4 is it me da tha u ft feat'.split(' '));

/** "five hundred" is 500, "double 0" is 00, "eight oh eight" is 808. */
function numbers(words) {
  const out = [];
  for (let i = 0; i < words.length; i++) {
    const twice = { double: 2, triple: 3 }[words[i]], next = words[i + 1];
    if (twice && next !== undefined && (/^\d$/.test(next) || UNIT[next] < 10)) { out.push(String(UNIT[next] ?? next).repeat(twice)); i++; continue; }
    // "eight oh eight" and "three one three" are said digit by digit.
    let said = ''; for (let k = i; UNIT[words[k]] < 10 || (said && /^oh?$/.test(words[k]) && UNIT[words[k + 1]] < 10); k++) said += UNIT[words[k]] ?? 0;
    if (said.length > 1) { out.push(said); i += said.length - 1; continue; }
    if (!(words[i] in UNIT) && !(/^\d+$/.test(words[i]) && next in BIG)) { out.push(words[i]); continue; }
    let n = 0, part = words[i] in UNIT ? UNIT[words[i]] : Number(words[i]);
    while (words[i + 1] !== undefined) {
      const w = words[i + 1];
      if (w in BIG) { part = (part || 1) * BIG[w]; if (BIG[w] === 1000) { n += part; part = 0; } } else if (w in UNIT && part >= 20 && UNIT[w] < part && part % 10 === 0) part += UNIT[w]; else break;
      i++;
    }
    out.push(String(n + part));
  }
  return out;
}

const readings = new Map();
/** The ways a name can be read: [{words, all, bare}], [all] being the words without the gaps, [bare] that without a "the" in the middle. */
export function ways(text) {
  const kept = readings.get(text);
  if (kept) return kept;
  const s = fold(text), out = [], add = (words) => { const w = words.filter(Boolean); if (w.length && !out.some((o) => o.words.join(' ') === w.join(' '))) out.push({ words: w, all: w.join(''), bare: w.join('').replace(/the(?!.{0,3}$)/g, '') }); };
  const split = (x) => x.split(/[^\p{L}\p{N}]+/u).flatMap((w) => w.match(/\p{L}+|\p{N}+/gu) ?? []);
  add(split(s));
  // Digits and signs between letters may be letters: "k4y", "$ots", "m1dnight". A 1 is an I or an L, a £ an E or an L.
  if (/[0-9$@!€£|]/.test(s)) for (const [i, e] of ['ie', 'll']) {
    const read = s.split(/[\s_.\-/\\]+/).map((w) => (/\p{L}/u.test(w) ? w.replace(/[0-9$@!€£|]/g, (c, at) => (/[!|]/.test(c) && at === w.length - 1 ? '' : c === '1' ? i : c === '£' ? e : LEET[c] ?? c)) : w)).join(' ');
    add(split(read));
    if (!/[1£]/.test(s)) break;
  }
  if (out[0]) add(numbers(out[0].words));
  if (readings.size > 30_000) readings.clear();
  readings.set(text, out);
  return out;
}

// How alike two words are ----------------------------------------------------

const ROWS = ['qwertyuiop', 'asdfghjkl', 'zxcvbnm'], AT = {};
ROWS.forEach((r, y) => [...r].forEach((c, x) => { AT[c] = [x + y * 0.5, y]; }));
const VOWEL = /[aeiouy]/;
/** What it costs to take one letter for another: less where a thumb slips or an ear can't tell. */
const slip = (a, b) => {
  if (AT[a] && AT[b] && Math.hypot(AT[a][0] - AT[b][0], AT[a][1] - AT[b][1]) < 1.2) return 0.6;
  if (VOWEL.test(a) && VOWEL.test(b)) return 0.6;
  return /^(ck|kc|cs|sc|sz|zs|kq|qk|dt|td|bp|pb|fv|vf|gj|jg|mn|nm)$/.test(a + b) ? 0.6 : 1;
};

const SLIPS = new Float64Array(26 * 26);
for (let i = 0; i < 26; i++) for (let j = 0; j < 26; j++) SLIPS[i * 26 + j] = i === j ? 0 : slip(String.fromCharCode(97 + i), String.fromCharCode(97 + j));

let up = new Float64Array(64), above = new Float64Array(64), here = new Float64Array(64);
/** Typing mistakes between two words. Swapped neighbours are one; a letter doubled, or not, is half of one. Stops past [most]. */
export function apart(a, b, most = 3) {
  const n = a.length, m = b.length;
  if (Math.abs(n - m) > most * 2 || n > 60 || m > 60) return most + 1;
  for (let j = 0; j <= m; j++) above[j] = j;
  for (let i = 1; i <= n; i++) {
    here[0] = i;
    const x = a.charCodeAt(i - 1), w = i > 1 ? a.charCodeAt(i - 2) : 0, leave = x === w ? 0.5 : 1, known = x >= 97 && x <= 122, row = (x - 97) * 26 - 97;
    let least = i;
    for (let j = 1; j <= m; j++) {
      const y = b.charCodeAt(j - 1), v = j > 1 ? b.charCodeAt(j - 2) : 0;
      let c = above[j - 1] + (x === y ? 0 : known && y >= 97 && y <= 122 ? SLIPS[row + y] : 1);
      const d = above[j] + leave, e = here[j - 1] + (y === v ? 0.5 : 1);
      if (d < c) c = d;
      if (e < c) c = e;
      if (i > 1 && j > 1 && x === v && y === w) { const t = up[j - 2] + 0.7; if (t < c) c = t; }
      here[j] = c;
      if (c < least) least = c;
    }
    if (least > most) return most + 1;
    const t = up; up = above; above = here; here = t;
  }
  return above[m];
}
/** Which letters are in a word, as bits. A letter that is missing takes at least half a mistake, so most words needn't be compared at all. */
const bits = new Map();
function letters(w) {
  let b = bits.get(w);
  if (b === undefined) { b = 0; for (let i = 0; i < w.length; i++) { const c = w.charCodeAt(i) - 97; if (c >= 0 && c < 26) b |= 1 << c; } if (bits.size > 50_000) bits.clear(); bits.set(w, b); }
  return b;
}
const count = (x) => { x -= (x >>> 1) & 0x55555555; x = (x & 0x33333333) + ((x >>> 2) & 0x33333333); return (((x + (x >>> 4)) & 0x0f0f0f0f) * 0x01010101) >>> 24; };
const allowed = (n) => (n < 3 ? 0 : n <= 4 ? 1 : n <= 6 ? 1.6 : n <= 9 ? 2.2 : 3);

const heardAs = new Map();
/** A word by its sound: "phoenix" and "fenix", "wicked" and "wikid", "xzibit" and "exhibit". */
export function sound(word) {
  let s = heardAs.get(word);
  if (s !== undefined) return s;
  s = word.replace(/[^a-z]/g, '').replace(/^(kn|gn|pn)/, 'n').replace(/^wr/, 'r').replace(/^e?x[zh]?(?=[a-z])/, 'eks')
    .replace(/ph/g, 'f').replace(/tch/g, 'C').replace(/ch/g, 'C').replace(/sh/g, 'S').replace(/th/g, 'T').replace(/gh(?=t|$)/g, '').replace(/dge?/g, (m) => (m === 'd' ? 'd' : 'j'))
    .replace(/ck/g, 'k').replace(/c(?=[eiy])/g, 's').replace(/[cq]/g, 'k').replace(/x/g, 'ks').replace(/z/g, 's').replace(/v/g, 'f').replace(/d(?=$)/, 't').replace(/wh/g, 'w')
    .replace(/(.)\1+/g, '$1').replace(/(?!^)[aeiouyhw]+/g, '').replace(/^[aeiouy]+/, 'a').replace(/(.)\1+/g, '$1');
  if (heardAs.size > 20_000) heardAs.clear();
  heardAs.set(word, s);
  return s;
}

/** Words are cut where digits begin, so the first one tells. The words taken together may be both, and are letters here if they begin with one. */
const digit = (w) => { const c = w.charCodeAt(0); return c >= 48 && c <= 57; };
/** How well a typed word goes with one of a name, 0 to 1. [open]: it is the last one, so there may be more of it to come. */
export function alike(q, w, open = false) {
  if (q === w) return 1;
  if (one(q) === one(w)) return 0.95;
  const n = q.length, m = w.length;
  // Numbers are right or they aren't; half of one is only half of one.
  if (digit(q) || digit(w)) return open && digit(w) && w.startsWith(q) ? 0.8 : 0;
  if (w.startsWith(q) && (open || n >= 3)) return 0.8 + 0.15 * (n / m) - (open ? 0 : 0.08);
  if (q.startsWith(w) && m >= 4) return 0.72 + 0.2 * (m / n);
  let best = n >= 3 && w.includes(q) ? 0.68 + 0.1 * (n / m) : 0;
  const most = Math.min(allowed(n), allowed(Math.max(4, m)));
  // Each letter only one of them has has to be typed, left out or taken for another.
  const mine = most ? letters(q) : 0, its = most ? letters(w) : 0;
  if (most && count(mine & ~its) * 0.6 <= most) {
    // Three letters are soon something else, so there a slip counts for more.
    const cost = (d) => (1 - (d + (q[0] === w[0] ? 0 : 0.5)) / Math.max(4, n)) * (n === 3 && d ? 0.86 : 1);
    const d = count(its & ~mine) * 0.6 <= most ? apart(q, w, most) : most + 1;
    if (d <= most) best = Math.max(best, 0.95 * cost(d));
    // Still typing, with a mistake in it already.
    if (open && m > n + 1 && n >= 4) for (const k of [n, n + 1, n - 1]) { const e = apart(q, w.slice(0, k), most); if (e <= most) best = Math.max(best, 0.85 * cost(e)); }
  }
  if (best < 0.72 && n >= 4 && m >= 4) { const a = sound(q), b = sound(w); if (a.length >= 2 && a === b) best = Math.max(best, a.length > 2 ? 0.74 : 0.66); }
  return best;
}

/**
 * How well what was typed goes with something, 0 to 1. [fields]: [[ways, weight]], the name itself first and heaviest.
 * As a whole within one field, which gaps can't break; and word by word over all of them, so "midnight kay" finds
 * Kay's "Midnight Oil".
 */
export function score(asked, fields) {
  let best = 0;
  for (const q of asked) {
    for (const [forms, weight] of fields) for (const f of forms) {
      let s = 0;
      if (q.all === f.all) s = 1;
      else if (q.all.length >= 2 && f.all.startsWith(q.all)) s = 0.84 + 0.13 * (q.all.length / f.all.length);
      else if (q.all.length >= 4) { s = alike(q.all, f.all, true) * 0.97; if (q.words.length > 1 && f.all.includes(q.all)) s = Math.max(s, 0.84); }
      // "sonofsouth" for the one with a "the" in it.
      if (s < 0.9 && q.bare.length >= 6 && q.bare === f.bare) s = 0.9;
      best = Math.max(best, s * weight);
    }
    // Word by word. What is missing counts by how much it says: "the" hardly, "tribe" a lot.
    let sum = 0, all = 0, real = 0;
    q.words.forEach((w, i) => {
      const worth = SMALL.has(one(w)) && q.words.length > 1 ? 0.25 : Math.min(1.6, 0.6 + w.length / 6);
      let hit = 0;
      for (const [forms, weight] of fields) for (const f of forms) for (const x of f.words) hit = Math.max(hit, alike(w, x, i === q.words.length - 1) * weight);
      if (hit < 0.5) hit = 0; else if (worth > 0.3) real = Math.max(real, hit);
      sum += hit * worth; all += worth;
    });
    if (real || q.words.every((w) => SMALL.has(one(w)))) best = Math.max(best, (sum / all) * 0.97);
  }
  return best;
}

const LEAST = 0.56;
/**
 * The rows that go with [q], best first. [fields] gives [[text, weight]] of a row, [liked] 0 to 1 how much it is
 * likely to be the one meant, which only decides between equals.
 */
export function closest(q, rows, fields, liked = () => 0) {
  const asked = ways(q);
  if (!asked.length) return [];
  const hits = [];
  for (const row of rows) {
    const s = score(asked, fields(row).filter(([t]) => t).map(([t, weight]) => [ways(t), weight]));
    if (s >= LEAST) hits.push({ row, s, at: s + 0.05 * liked(row) });
  }
  hits.sort((a, b) => b.at - a.at);
  // Next to a sure hit the guesses only get in the way.
  const top = hits.reduce((m, h) => Math.max(m, h.s), 0), least = top >= 0.8 ? Math.max(LEAST, top - 0.24) : LEAST;
  return hits.filter((h) => h.s >= least).map((h) => h.row);
}

/** 0 to 1 for a count of anything, so that a thousand isn't a thousand times one. */
export const much = (n) => Math.min(1, Math.log10(1 + (n || 0)) / 4);
