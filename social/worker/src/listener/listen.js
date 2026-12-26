// One song in, Barvis's feedback out. What is said about the sound is written
// here, around numbers that were measured; what is said about the words comes
// from a model and has been through check.js.

import { find, slips } from './found.js';

const time = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const secs = (s) => (s < 10 ? s.toFixed(1).replace(/\.0$/, '') : Math.round(s));
const list = (xs) => (xs.length < 2 ? xs.join('') : `${xs.slice(0, -1).join(', ')} and ${xs.at(-1)}`);

const minus = (n) => String(n).replace('-', '−');
const SLIP = {
  silent_start: (d) => `Nothing happens for the first ${secs(d.s)} seconds. Cut that off, or people will think it isn’t playing.`,
  gap: (d) => `It goes fully silent from ${time(d.from)} to ${time(d.to)}. If that’s a leftover from the edit, close it.`,
  silent_end: (d) => `There are ${secs(d.s)} seconds of silence after the song. Trim them.`,
  one_sided: (d) => `The ${d.side} side is ${secs(d.db)} dB louder than the other one all the way through. Check the panning and the export.`,
  cancels: () => `Left and right work against each other, so parts of it vanish on a phone speaker. Look for a widener or a flipped side.`,
  dip: (d) => `I lost you in lines ${d.from} to ${d.to}${d.at === null ? '' : ` (around ${time(d.at)})`}: ${d.share < 0.1 ? 'hardly a word' : `about ${Math.round(d.share * 100)}% of the words`} came through, against ${Math.round(d.rest * 100)}% in the rest. Hold the voice there against the parts before and after.`,
};

// [wrong]: said when the style hears a mistake. [wanted]: said when it is part of it.
const MEANT = (id, d) => `You said the ${{ buried_voice: 'voice is meant to sit that deep', distorted: 'distortion is meant', cut_end: 'hard stop is meant', repeats: 'repeating is the point', no_hook: 'missing hook is on purpose', quiet_parts: 'jump from quiet to loud is meant', dark: 'dark sound is meant' }[id] || `${id.replace('_', ' ')} is on purpose`}, so I left that alone${id === 'buried_voice' ? `. For the record, ${d.got} of ${d.of} words came through to me` : ''}.`;

const SAY = {
  distorted: { wrong: (d) => `The tops are cut off flat in ${d.seconds} of ${d.of} seconds, most around ${time(d.at)}. Turn the mix down before the last limiter and export again.`, wanted: () => `The whole mix runs hot enough to flatten its tops, and here that’s the point. Leave it.` },
  flat_loud: { wrong: (d) => `It’s very loud (${minus(Math.round(d.lufs))} LUFS)${d.spread < 4.5 ? ` and hardly moves, ${secs(d.spread)} dB from its quiet spots to its loud ones` : ''}. Ease off the limiter so the big moments get bigger.` },
  quiet_parts: { wrong: (d) => `Quiet and loud parts are ${secs(d.spread)} dB apart, so people will reach for the volume. Bring the quiet ones up.`, wanted: (d) => `You left ${secs(d.spread)} dB between the quiet parts and the loud ones, so the loud ones land.` },
  dark: { wrong: () => `There’s hardly anything up high, so it comes across as if through a blanket. Open up everything over 5 kHz.` },
  bright: { wrong: (d) => `${d.share}% of the energy sits over 5 kHz, which gets sharp on earbuds. Take some off the hats and the s sounds.` },
  big_low: { wrong: (d) => `${d.share}% of the energy is under 120 Hz, so the bass covers the rest. Turn it down or thin it out.`, wanted: (d) => `The low end carries it: ${d.share}% of the energy is under 120 Hz.` },
  thin_low: { wrong: (d) => `Only ${d.share}% of the energy is under 120 Hz. It will feel light next to other songs of the style.` },
  narrow: { wrong: () => `Almost everything sits dead center. Move some of the backing parts out to the sides.` },
  cut_end: { wrong: (d) => `It stops dead at ${time(d.at)} with the sound still at full level. If the export cut it off, give it its ending back.`, wanted: (d) => `It slams shut at ${time(d.at)} with no fade, and that suits it.` },
  long: { wrong: (d) => `It runs ${time(d.at)}. Find the part you’d miss least.` },
  short: { wrong: (d) => `It’s over after ${time(d.at)}, before it has had time to go anywhere.` },
  late_voice: { wrong: (d) => `The first words come at about ${time(d.at)}. Get to them sooner.` },
  late_hook: { wrong: (d) => `Your hook first comes at about ${time(d.at)}. Try it earlier, even once at the top.` },
  buried_voice: {
    wrong: (d) => `I could make out only ${d.got} of ${d.of} of the words you wrote. My ears aren’t a person’s, but it’s worth a check: bring the voice up a little, or make room for it in the beat between 1 and 4 kHz.`,
    wanted: (d) => `The voice sits deep in the music: I made out ${d.got} of ${d.of} of your words. In this style that’s where it belongs.`,
  },
  repeats: { wrong: (d) => `${Math.round(d.share * 100)}% of the words are lines that were there before. Give one of those rounds something new to say.`, wanted: (d, l) => `“${l.lines[d.line - 1].text}” comes round ${d.times} times and is easy to hold on to. That’s the job of it.` },
  dense_rhymes: { wrong: () => `The rhymes come so thick that they draw the eye away from the song. Let some lines end plain.`, wanted: (d, l) => { const run = d.run && l.lines.slice(d.run.from - 1, Math.min(d.run.to, d.run.from + 3)); return run ? `Lines ${run[0].n} to ${run.at(-1).n} keep one rhyme going: ${list(run.map((x) => `“${x.words.slice(-1)[0]}”`))}. ${Math.round(d.share * 100)}% of your lines rhyme on two vowels or more.` : `${Math.round(d.share * 100)}% of your lines rhyme on two vowels or more.`; } },
  few_rhymes: { wrong: (d) => `Only ${Math.round(d.share * d.of)} of ${d.of} lines rhyme with a line near them. Tie some of the loose ends together.` },
  uneven_lines: { wrong: (d) => `Line ${d.short.n} has ${d.short.syllables} syllables and line ${d.long.n} has ${d.long.syllables}. Trim the long one or give the short one more to hold.` },
  no_hook: { wrong: () => `No words come back anywhere, so there’s nothing for people to wait for. Pick your best line and let it return.` },
  few_words: { wrong: (d) => `There are only ${d.count} words in all of it. Leave less of it empty, or make each one count for more.` },
  vague: { wrong: () => `I looked for a name, a place or a thing in the words and found next to none. One detail only you would know does more than another big statement.` },
};

// Where the style goes both ways, only the artist knows. One question, and the answer is remembered for the song.
const ASK = {
  distorted: (d) => `The tops are cut off flat in ${d.seconds} of ${d.of} seconds. Is that the sound you want? If not, turn the mix down before the last limiter and export again.`,
  buried_voice: (d) => `I could make out only ${d.got} of ${d.of} of the words you wrote. Is the voice meant to sit that deep? If not, bring it up a little.`,
  cut_end: (d) => `It stops dead at ${time(d.at)} with the sound still at full level. Is that on purpose, or did the export cut it off?`,
  dark: () => `There’s hardly anything over 5 kHz. Is it meant to be that dark?`,
  flat_loud: (d) => `It’s very loud (${minus(Math.round(d.lufs))} LUFS)${d.spread < 4.5 ? ' and hardly moves' : ''}. Is that the feeling you want?`,
};

/**
 * [facts] from SongFacts, [lyrics] from readLyrics, [heard] from compare, [words] from check, [style] from yardstick.
 * Everything comes back in pieces, each with where it is from, so that the app can show it and a test can check it.
 */
export function listen({ facts, lyrics, heard, words, style, typed = true, guessed = null }) {
  const has = find(facts, lyrics, heard, typed), good = [], fix = [], unsure = [];
  if (words && typed && lyrics && lyrics.lines.length >= 8 && words.details.length < 2 && !words.failed) has.vague = {};
  if (words?.failed) delete has.vague;
  for (const s of slips(facts, heard)) fix.push({ id: s.id, text: SLIP[s.id](s), at: s.from ?? s.at ?? null });
  for (const [id, d] of Object.entries(has)) {
    const take = style.takes[id], say = SAY[id]?.[take];
    if (style.meant.includes(id)) { if (ASK[id] || SAY[id]?.wrong) good.push({ id, meant: true, text: MEANT(id, d) }); continue; }
    // A hook that is quoted already isn't named again.
    if (id === 'repeats' && take === 'wanted' && words?.good.some((p) => (lyrics.lines[p.line - 1].first || p.line) === d.line)) continue;
    if (say) (take === 'wrong' ? fix : good).push({ id, text: say(d, lyrics) });
  }
  const open = Object.keys(ASK).find((id) => has[id] && style.takes[id] === 'depends' && !style.meant.includes(id));
  const ask = open && style.name ? { id: open, text: ASK[open](has[open]) } : null;
  const when = (n) => heard?.at?.[n] ?? null;
  const fromWords = (words?.good || []).map((p) => ({ id: 'words', line: typed ? p.line : null, quote: p.quote, at: when(p.line), text: p.say }));
  const kept = (words?.weak || []).filter((p) => !(p.what === 'vague' && has.vague && style.takes.vague === 'wrong')).map((p) => ({ id: p.what, line: p.line, quote: p.quote, at: when(p.line), text: p.what === 'unclear' ? p.say : `${p.say} ${p.do}` }));
  // A line he can't place is his limit first: it may be slang, or mean two things at once.
  const weak = kept.filter((p) => p.id !== 'unclear'), puzzled = kept.filter((p) => p.id === 'unclear');

  if (style.unknown.length) unsure.push(`I don’t know ${list(style.unknown.map((s) => `“${s.name}”`))} well enough to say what’s a fault in it, so I kept to what holds anywhere.`);
  if (guessed && style.name) unsure.push(`${list(guessed.map((x, i) => (i ? x : x[0].toUpperCase() + x.slice(1))))}: that’s my guess at the style, because you didn’t tag it. If it’s off, tag it and I’ll listen again.`);
  if (!style.name) unsure.push('You didn’t say what style it is, so I kept to what holds anywhere. Tag it and I’ll listen again.');
  if (!lyrics?.lines.length) unsure.push(heard?.words ? 'I had no lyrics to read.' : 'I found no words in it, so this is about the sound alone.');
  else if (!lyrics.english) unsure.push('I only read English so far, so I left the words alone.');
  else if (!typed) unsure.push('I went by the words as I made them out. I get some of them wrong, so add your lyrics and I’ll read those.');
  if (heard?.untyped) unsure.push(`From ${time(heard.untyped.from)} to ${time(heard.untyped.to)} there are words that aren’t in the lyrics you typed. Add that part and I’ll read it too.`);
  if (heard?.skipped?.length) unsure.push(`I caught nothing of lines ${heard.skipped[0]} to ${heard.skipped.at(-1)}. That can be my ears, so check that spot yourself.`);
  if (words?.failed) unsure.push('I couldn’t get to the lyrics this time.');
  if (!facts) unsure.push('I couldn’t measure the sound this time.');
  // The tag decides, always. Where the words don't go with it, that is said, and the artist can change the one or leave the other.
  const other = words?.fits === 'no' && words.soundsLike && style.name ? `You tagged it ${style.name}, so that’s what I went by. The words read more like ${words.soundsLike} to me. If that’s closer, change the tag and I’ll listen again.` : null;
  return { by: 'Barvis', wentBy: style.name, other, ask, about: words?.about || null, good: [...fromWords.slice(0, 2), ...good.slice(0, 2), ...fromWords.slice(2)].slice(0, 3), fix: [...fix, ...weak].slice(0, 3), puzzled, unsure };
}

const db = (x) => `${x < 0 ? '−' : ''}${Math.abs(x).toFixed(1).replace(/\.0$/, '')} dB`;
/** What was measured, said as it is. What of it matters, the feedback says; this is for who wants the numbers. */
function numbers(f, h) {
  if (!f) return [];
  const share = (...i) => Math.round(i.reduce((s, k) => s + 10 ** (f.bands[k] / 10), 0) * 100), out = [], over = Math.round(f.lufs + 14);
  out.push(`Loudness: ${db(f.lufs).replace(' dB', '')} LUFS, with ${db(f.spread)} between its quiet and its loud spots.${over >= 1 ? ` Spotify plays songs at about −14, so it turns yours down by about ${over} dB.` : over <= -2 ? ` Spotify plays songs at about −14, so yours will sit under the others.` : ''}`);
  if (Number.isFinite(f.peakDb)) out.push(`Highest peak: ${f.peakDb > 0 ? '+' : ''}${db(f.peakDb)}.${f.peakDb > -0.3 ? ' Leave about 1 dB of room at the top, or it can crackle once it’s made into an MP3.' : ''}`);
  out.push(`Low end: ${share(0, 1)}% of the energy is under 120 Hz, ${share(5, 6)}% over 5 kHz.`);
  out.push(f.corr < -0.1 ? 'On one speaker parts of it cancel out.' : f.sideDb <= -28 ? 'It’s close to mono.' : 'It holds up on one speaker.');
  if (h?.first !== null && h?.first !== undefined) out.push(`First words at ${time(h.first)}.${h.of >= 30 ? ` I made out ${Math.round(h.share * 100)}% of the words you typed.` : ''}`);
  return out;
}

/** The full read: every part by itself, and the numbers. [words] from checkDeep. */
export function listenDeep({ facts, lyrics, heard, words, style }) {
  const when = (n) => heard?.at?.[n] ?? null, line = (p) => p && { line: p.line, quote: p.quote, at: when(p.line), id: p.what || 'words', text: p.what && p.what !== 'unclear' ? `${p.say} ${p.do}` : p.say };
  const parts = (words?.parts || []).map((p) => {
    const mine = lyrics.lines.filter((l) => l.n >= p.from && l.n <= p.to), fresh = mine.filter((l) => !l.first), rhymed = fresh.filter((l) => l.rhyme || l.loose).length;
    const work = line(p.work), at = mine.map((l) => when(l.n)).find((x) => x !== null) ?? null;
    return { from: p.from, to: p.to, at, name: p.name, first: mine[0].text, does: p.does, rhymes: fresh.length >= 3 && lyrics.english && rhymed >= fresh.length / 2 ? `${rhymed === fresh.length ? `All ${rhymed} lines` : `${rhymed} of ${fresh.length} lines`} rhyme with one near them, loose rhymes counted in.` : null, best: line(p.best), also: line(p.also) || null, work: work?.id === 'unclear' ? null : work, puzzled: work?.id === 'unclear' ? work : null };
  });
  return { by: 'Barvis', wentBy: style.name, about: words?.about || null, path: words?.path || null, parts, next: words?.next || null, numbers: numbers(facts, heard), failed: !words };
}
/** It as plain text. */
export function deepAsText(r) {
  const where = (p) => `“${p.quote}”${p.at === null ? '' : ` (${time(p.at)})`}`;
  return [`Barvis’s full read. Went by: ${r.wentBy || 'no style named'}.${r.about ? ` ${r.about}.` : ''}`, ...(r.path ? [r.path] : []),
    ...r.parts.flatMap((p, i) => [`${p.name || `Part ${i + 1}`}${p.at === null ? '' : ` (${time(p.at)})`}: “${p.first}”`, ...[p.does, p.rhymes, p.best && `Best: ${where(p.best)}: ${p.best.text}`, p.also && `Also: ${where(p.also)}: ${p.also.text}`, p.work && `Work on: ${where(p.work)}: ${p.work.text}`, p.puzzled && `Couldn’t place: ${where(p.puzzled)}: ${p.puzzled.text}`].filter(Boolean).map((x) => `- ${x}`)]),
    ...(r.next ? [`Next draft: ${r.next}`] : []), 'In numbers', ...r.numbers.map((x) => `- ${x}`)].join('\n');
}

/** The same as plain text, for a notice, a test or a page. */
export function asText(r) {
  const where = (p) => (p.quote ? `“${p.quote}”${p.line || p.at !== null ? ` (${[p.line && `line ${p.line}`, p.at !== null && time(p.at)].filter(Boolean).join(', ')})` : ''}: ` : '');
  return [
    `Barvis listened to your song. Went by: ${r.wentBy || 'no style named'}.${r.about ? ` What I read in it: ${r.about}.` : ''}`,
    ...(r.other ? [r.other] : []),
    'What works', ...(r.good.length ? r.good.map((p) => `- ${where(p)}${p.text}`) : ['- No single line stood out to me yet.']),
    'Worth a look', ...(r.fix.length ? r.fix.map((p) => `- ${where(p)}${p.text}`) : ['- Nothing I can measure or read is in the way.']),
    ...(r.ask ? ['Is this on purpose?', `- ${r.ask.text}`] : []),
    ...(r.puzzled.length ? ['What I couldn’t place (if it has a second meaning, I missed it)', ...r.puzzled.map((p) => `- ${where(p)}${p.text}`)] : []),
    ...(r.unsure.length ? ['What I couldn’t tell', ...r.unsure.map((u) => `- ${u}`)] : []),
  ].join('\n');
}
