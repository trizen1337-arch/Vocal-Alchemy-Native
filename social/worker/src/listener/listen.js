// One song in, Barvis's feedback out. What is said about the sound is written
// here, around numbers that were measured; what is said about the words comes
// from a model and has been through check.js.

import { soundIdea } from './ideas.js';
import { phrasingDetail, rhymeDetail } from './craft.js';
import { find, slips } from './found.js';
import { doubts } from './aim.js';
import { hooksOf, soundOf } from './map.js';
import { partAt, wordsAt } from './sections.js';

const time = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const secs = (s) => (s < 10 ? s.toFixed(1).replace(/\.0$/, '') : Math.round(s));
const list = (xs) => (xs.length < 2 ? xs.join('') : `${xs.slice(0, -1).join(', ')} and ${xs.at(-1)}`);

const minus = (n) => String(n).replace('-', '−');
const SLIP = {
  silent_start: (d) => `The export starts with ${secs(d.s)} seconds of measured silence. If the delay is part of the entrance, keep it. Otherwise compare an edit starting just before the first audible event.`,
  gap: (d) => `The export falls silent from ${time(d.from)} to ${time(d.to)}. Audition the return with this pause and with a shorter one. Keep the space if it makes the return feel more deliberate.`,
  silent_end: (d) => `The export leaves ${secs(d.s)} seconds of silence at the end. If the silence is part of the ending, keep it. Otherwise compare a trim that preserves the audible tail.`,
  one_sided: (d) => `The ${d.side} channel measures ${secs(d.db)} dB louder overall. Compare stereo and a mono fold-down, and check whether the focal part stays prominent. Preserve the imbalance if it serves the spatial design.`,
  cancels: () => `The channels are negatively correlated overall, which can change what stands out in mono. Compare the same passage in stereo and mono at matched level. If a focal element recedes, isolate the contributing layer before changing the width.`,
  dip: (d) => `I lost you in lines ${d.from} to ${d.to}${d.at === null ? '' : ` (around ${time(d.at)})`}: ${d.share < 0.1 ? 'hardly a word' : `about ${Math.round(d.share * 100)}% of the words`} came through, against ${Math.round(d.rest * 100)}% in the rest. Compare that passage with the ones around it, first by ear and then with the text in view. Check if the contrast serves the phrasing before changing the mix.`,
};

// [wrong]: said when the style hears a mistake. [wanted]: said when it is part of it.
const MEANT = (id, d) => `You said the ${{ buried_voice: 'voice is meant to sit that deep', distorted: 'distortion is meant', cut_end: 'hard stop is meant', repeats: 'repeating is the point', no_hook: 'missing hook is on purpose', quiet_parts: 'jump from quiet to loud is meant', dark: 'dark sound is meant' }[id] || `${id.replace('_', ' ')} is on purpose`}, so I left that alone${id === 'buried_voice' ? `. For the record, ${d.got} of ${d.of} words came through to me` : ''}.`;

const SAY = {
  distorted: { wrong: (d) => `Flat peaks show up in ${d.seconds} of ${d.of} seconds, most around ${time(d.at)}. Compare a lower-level export at matched playback volume. Keep the flattening where its texture earns the loss of peak contrast.`, wanted: () => `Flat peaks were measured. If that edge is part of the texture, a level-matched comparison can show which passages gain from it.` },
  flat_loud: { wrong: (d) => `It’s very loud (${minus(Math.round(d.lufs))} LUFS)${d.spread < 4.5 ? ` and hardly moves, ${secs(d.spread)} dB from its quiet spots to its loud ones` : ''}. If you want more contrast, compare a less dense alternate export at matched playback level and check whether transitions read more clearly.` },
  quiet_parts: { wrong: (d) => `The measured loudness spread is ${secs(d.spread)} dB. At a fixed low listening level, check if the quiet detail you want people to follow still comes through. Keep the contrast if it carries the form.`, wanted: (d) => `The measured loudness spread is ${secs(d.spread)} dB. That contrast can make a return feel more pronounced without adding layers.` },
  dark: { wrong: () => `Energy above 5 kHz sits well below the midrange. Compare one passage with a small upper-band lift at matched level. Keep the darker version if it preserves the sense of closeness or distance you want.` },
  bright: { wrong: (d) => `About ${d.share}% of the measured energy sits above 5 kHz. If anything feels sharp, locate the passage and compare at matched volume before deciding what to alter.` },
  big_low: { wrong: (d) => `About ${d.share}% of the measured energy is under 120 Hz. Compare on a small speaker with a level-matched version that slightly reduces that band. Keep the original if its weight is what makes the passage work.`, wanted: (d) => `The low end carries it: ${d.share}% of the energy is under 120 Hz.` },
  thin_low: { wrong: (d) => `About ${d.share}% of the measured energy is below 120 Hz. If weight is part of your aim, audition one low-register change at a time. Compare the sense of space before committing to it.` },
  narrow: { wrong: () => `Side energy is low across the export. If you want a wider focal contrast, audition one surrounding layer farther out and compare with mono. A centered field can be the point.` },
  cut_end: { wrong: (d) => `The export stops at ${time(d.at)} while the measured end level is still high. Compare the hard stop with a short tail and keep the one that makes the intended gesture clearer.`, wanted: (d) => `It slams shut at ${time(d.at)} with no fade, and that suits it.` },
  long: { wrong: (d) => `The export runs ${time(d.at)}. If you want a more compressed arc, audition one shorter transition and compare how the following section lands. Keep the duration if the wait is doing the work.` },
  short: { wrong: (d) => `The export ends at ${time(d.at)}. If you want the ending to feel less abrupt, compare the current cut with extra space at the last transition before adding any new material.` },
  late_voice: { wrong: (d) => `The recognizer first found words around ${time(d.at)}. Check the lead-in against the effect you want: compare the current entrance with an earlier edit and notice what each lets the listener settle into.` },
  late_hook: { wrong: (d) => `The first aligned appearance of the returning line is around ${time(d.at)}. If you want anticipation rather than surprise, try a brief hint earlier and compare how the full return lands.` },
  buried_voice: {
    wrong: (d) => `I could make out only ${d.got} of ${d.of} of the words you wrote. Check the phrase by ear before changing the mix. If you want the words foregrounded and the contrast is audible, compare a small level change on that phrase alone.`,
    wanted: (d) => `The recognizer matched ${d.got} of ${d.of} supplied words in the aligned passages. If partial clarity is part of the style you want, use that contrast selectively rather than treating it as a defect.`,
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
  distorted: (d) => `The tops are cut off flat in ${d.seconds} of ${d.of} seconds. If that edge is intentional, compare a less flattened export at matched playback level to hear what the texture is doing.`,
  buried_voice: (d) => `I could make out only ${d.got} of ${d.of} of the words you wrote. Is that a contrast you intended? Check those words by ear before making a change.`,
  cut_end: (d) => `The measured end level is still high at ${time(d.at)}. Does the abrupt stop serve the ending you intended?`,
  dark: (d) => `Energy above 5 kHz measures ${secs(d.db)} dB below the midrange. Is that balance deliberate?`,
  flat_loud: (d) => `It’s very loud (${minus(Math.round(d.lufs))} LUFS)${d.spread < 4.5 ? ' and hardly moves' : ''}. Is that the feeling you want?`,
};

/**
 * [facts] from SongFacts, [lyrics] from readLyrics, [heard] from compare, [words] from check, [style] from yardstick.
 * Everything comes back in pieces, each with where it is from, so that the app can show it and a test can check it.
 */
export function listen({ facts, lyrics, heard, words, style, typed = true, guessed = null, lead = null, segments = null, tags = null, ideas = false }) {
  const has = find(facts, lyrics, heard, typed), good = [], fix = [], unsure = [];
  if (words && !words.craft && typed && lyrics && lyrics.lines.length >= 8 && words.details.length < 2 && !words.failed) has.vague = {};
  if (words?.failed) delete has.vague;
  // Where a tag and a measurement don't go together both are named, once.
  const apart = tags ? doubts(tags, has, { facts, heard }) : [];
  for (const x of apart) { unsure.push(x.text); if (x.trait) delete has[x.trait]; }
  for (const s of slips(facts, heard)) fix.push({ id: s.id, text: SLIP[s.id](s), at: (s.id === 'dip' ? s.at : s.from) ?? null });
  for (const [id, d] of Object.entries(has)) {
    // Text patterns are useful evidence. Their absence is not a defect in
    // experimental, incomplete, or automatically transcribed writing.
    if ((words?.craft || !words) && ['repeats', 'dense_rhymes', 'few_rhymes', 'uneven_lines', 'no_hook', 'few_words'].includes(id)) continue;
    const take = style.takes[id], say = SAY[id]?.[take];
    if (style.meant.includes(id)) { if (ASK[id] || SAY[id]?.wrong) good.push({ id, meant: true, text: MEANT(id, d) }); continue; }
    // A hook that is quoted already isn't named again.
    if (id === 'repeats' && take === 'wanted' && words?.good.some((p) => (lyrics.lines[p.line - 1].first || p.line) === d.line)) continue;
    if (say && !(take === 'wrong' && (words?.craft || !words) && ['short', 'long', 'late_voice', 'late_hook', 'narrow'].includes(id))) (take === 'wrong' ? fix : good).push({ id, text: say(d, lyrics) });
  }
  const open = Object.keys(ASK).find((id) => has[id] && style.takes[id] === 'depends' && !style.meant.includes(id));
  const ask = open && style.name ? { id: open, text: ASK[open](has[open]) } : null;
  const when = (n) => heard?.at?.[n] ?? null;
  const fromWords = (words?.good || []).map((p) => ({ id: 'words', line: typed ? p.line : null, quote: p.quote, at: when(p.line), text: p.say }));
  const rhyme = typed && lyrics?.english && lyrics.fresh >= 3 && words?.craft && rhymeDetail(lyrics.lines);
  if (rhyme && fromWords.length < 2) fromWords.push({ id: 'rhyme', line: null, at: null, text: rhyme });
  // What the song does over time, where the device sent it and he may lead with it.
  const moves = lead && facts?.map ? soundOf(facts.map, { hooks: hooksOf(segments), seconds: facts.seconds }).map((m) => ({ ...m, text: m.text + withWords(m, segments) })) : [];
  if (!fromWords.length && !good.length && !moves.length && !fix.length && facts && (words?.craft || !words)) {
    good.push({ id: 'dynamics', at: null, text: `The measured loudness spread is ${db(facts.spread)}. ${facts.spread >= 8
      ? 'That range can give transitions shape at a fixed listening level.'
      : 'A compact range can keep the surface consistent. Compare how much of the form comes from other changes at a fixed listening level.'}` });
  }
  const kept = (words?.weak || []).filter((p) => !(p.what === 'vague' && has.vague && style.takes.vague === 'wrong')).map((p) => ({ id: p.what, line: p.line, quote: p.quote, at: when(p.line), text: p.what === 'unclear' ? p.say : `${p.say} ${p.do}` }));
  // A line he can't place is his limit first: it may be slang, or mean two things at once.
  const weak = kept.filter((p) => p.id !== 'unclear'), puzzled = kept.filter((p) => p.id === 'unclear');

  if (style.unknown.length) unsure.push(`I don’t know ${list(style.unknown.map((s) => `“${s.name}”`))} well enough to say what’s a fault in it, so I kept to what holds anywhere.`);
  if (guessed && style.name) unsure.push(`${list(guessed.map((x, i) => (i ? x : x[0].toUpperCase() + x.slice(1))))}: that’s my guess at the style, because you didn’t tag it. If it’s off, tag it and I’ll listen again.`);
  if (!style.name) unsure.push('You didn’t say what style it is, so I kept to what holds anywhere. Tag it and I’ll listen again.');
  if (!lyrics?.lines.length) unsure.push(heard?.words ? 'I had no lyrics to read.' : heard ? 'I made out no words in it.' : 'I had no words to read.');
  else if (!lyrics.english) unsure.push('I only read English so far, so I left the words alone.');
  else if (!typed && lead?.lead !== 'sound') unsure.push('I went by the words as I made them out. I get some of them wrong, so add your lyrics and I’ll read those.');
  if (heard?.untyped) unsure.push(`From ${time(heard.untyped.from)} to ${time(heard.untyped.to)} there are words that aren’t in the lyrics you typed. I left that stretch out of the lyric analysis. You can add it if you want it included.`);
  if (heard?.skipped?.length) unsure.push(`I caught nothing of lines ${heard.skipped[0]} to ${heard.skipped.at(-1)}. That can be my ears, so check that spot yourself.`);
  if (words?.skipped) unsure.push('I left the words alone on this one.');
  if (words?.failed) unsure.push('I couldn’t get to the lyrics this time.');
  // Without measurements the sound is left out, and nothing is said of it: that is for the owner's count (mapcount.js).
  // The tag decides, always. Where the words don't go with it, that is said, and the artist can change the one or leave the other.
  const other = words?.fits === 'no' && words.soundsLike && style.name ? `You tagged it ${style.name}, so that’s what I went by. The words read more like ${words.soundsLike} to me. If that’s closer, change the tag and I’ll listen again.` : null;
  const works = order(lead?.lead, fromWords, good, moves, lead?.parts);
  // What to try: one on the words, and one on the sound, about something he named above. A fault that was found goes first, but there is always room for an idea.
  const tries = [];
  if (ideas) {
    for (const p of words?.tries || []) tries.push({ id: 'idea', line: typed ? p.line : null, quote: p.quote, at: when(p.line), text: p.say });
    const sound = soundIdea(moves.filter((m) => works.some((w) => w.text === m.text)), { voice: (heard?.words || 0) >= 12 && !(tags?.voice || []).includes('instrumental'), meant: style.meant });
    if (sound) tries.push(sound);
  }
  if (lead?.lead === 'sound') tries.reverse();
  return { by: 'Barvis', wentBy: style.name, other, ask, about: words?.about || null, good: works, fix: [...[...fix, ...weak].slice(0, tries.length ? 2 : 3), ...tries].slice(0, 3), puzzled, unsure, ...(lead && { lead: lead.lead, ...(lead.parts?.length > 1 && { leads: lead.parts.map((p) => ({ from: Math.round(p.from), to: Math.round(p.to), how: p.how, by: p.lead })) }) }) };
}

/** Three things at most, by what the song is judged by first. [moves] is what it does over time, [good] what was measured of the whole. */
function order(lead, words, good, moves, parts) {
  if (!lead) return [...words.slice(0, 2), ...good.slice(0, 2), ...words.slice(2)].slice(0, 3);
  // In a part that is sung the words come last, and in one that is rapped what the sound does there does.
  const last = (list, by) => { const out = (p) => partAt(parts, p.at)?.lead === by; return [list.filter((p) => !out(p)), list.filter(out)]; };
  const [w, sungWords] = last(words, 'sound'), [m, rapMoves] = last(moves, 'words');
  // What a line does, or the song, goes before a bare rhyme or "it stays the same".
  const thin = (p) => p.id === 'steady' || p.id === 'rhyme', all = [...weigh(lead, w.filter((p) => !thin(p)), good, m.filter((p) => !thin(p))), ...rapMoves, ...sungWords];
  return [...all.filter((p) => !thin(p)), ...[...moves, ...words].filter(thin)].slice(0, 3);
}
function weigh(lead, words, good, moves) {
  if (lead === 'sound') return [...moves.slice(0, 2), ...good.slice(0, 1), ...moves.slice(2), ...words.slice(0, 1)].slice(0, 3);
  if (lead === 'both') return [...words.slice(0, 1), ...moves.slice(0, 1), ...good.slice(0, 1), ...moves.slice(1), ...words.slice(1)].slice(0, 3);
  return [...words.slice(0, 2), ...moves.slice(0, 1), ...good.slice(0, 2), ...moves.slice(1, 2), ...words.slice(2)].slice(0, 3);
}

/** What the words do where the sound changes, if they do something there. Only what was heard, and when. */
function withWords(m, segments) {
  if (!segments || m.at === null || !['drop', 'lift', 'thin'].includes(m.id)) return '';
  const back = m.back && wordsAt(segments, m.back), at = wordsAt(segments, m.at);
  const say = { in: (t) => ` The words start right there, at ${time(t)}.`, back: (t) => ` The words come back in right there, at ${time(t)}.`, stop: () => ' The words have just stopped there.' };
  return back === 'back' || back === 'in' ? say[back](m.back) : at ? say[at](m.at) : '';
}

const db = (x) => `${x < 0 ? '−' : ''}${Math.abs(x).toFixed(1).replace(/\.0$/, '')} dB`;
/** What was measured, said as it is. What of it matters, the feedback says; this is for who wants the numbers. */
function numbers(f, h) {
  if (!f) return [];
  const share = (...i) => Math.round(i.reduce((s, k) => s + 10 ** (f.bands[k] / 10), 0) * 100), out = [];
  out.push(`Integrated loudness measured ${db(f.lufs).replace(' dB', '')} LUFS. The measured loudness spread was ${db(f.spread)}.`);
  if (Number.isFinite(f.peakDb)) out.push(`Highest measured peak: ${f.peakDb > 0 ? '+' : ''}${db(f.peakDb)} relative to full scale.`);
  out.push(`About ${share(0, 1)}% of the measured energy was below 120 Hz and ${share(5, 6)}% above 5 kHz.`);
  out.push(`Stereo correlation was ${f.corr.toFixed(2)}. ${f.corr < -0.1 ? 'Compare a mono fold-down to check whether the focus changes.' : f.sideDb <= -28 ? 'The measured side level was low.' : 'This is a whole-track measurement.'}`);
  if (h?.first !== null && h?.first !== undefined) out.push(`First words recognized around ${time(h.first)}.${h.of >= 30 ? ` The recognizer matched ${Math.round(h.share * 100)}% of the supplied words in the compared passages.` : ''}`);
  return out;
}

/** The full read: every part by itself, and the numbers. [words] from checkDeep. */
export function listenDeep({ facts, lyrics, heard, words, style }) {
  const when = (n) => heard?.at?.[n] ?? null, line = (p) => p && { line: p.line, quote: p.quote, at: when(p.line), id: p.what || 'words', text: p.what && p.what !== 'unclear' ? `${p.say} ${p.do}` : p.say };
  const parts = (words?.parts || []).map((p) => {
    const mine = lyrics.lines.filter((l) => l.n >= p.from && l.n <= p.to), fresh = mine.filter((l) => !l.first), rhymed = fresh.filter((l) => l.rhyme || l.loose).length;
    const work = line(p.work), at = mine.map((l) => when(l.n)).find((x) => x !== null) ?? null;
    return { ...(p.number ? { number: p.number } : {}), from: p.from, to: p.to, at, name: p.name, first: mine[0].text, does: p.does || null, rhymes: words.craft ? rhymeDetail(mine) || phrasingDetail(mine) : fresh.length >= 3 && lyrics.english && rhymed >= fresh.length / 2 ? `${rhymed === fresh.length ? `All ${rhymed} lines` : `${rhymed} of ${fresh.length} lines`} rhyme with one near them, loose rhymes counted in.` : null, best: line(p.best), also: line(p.also) || null, work: work?.id === 'unclear' ? null : work, puzzled: work?.id === 'unclear' ? work : null };
  });
  const shown = words?.craft ? parts.filter((p) => p.best || p.also || p.rhymes) : parts;
  const gaps = heard?.untyped ? `Words recognized from ${time(heard.untyped.from)} to ${time(heard.untyped.to)} were outside the supplied text. This read covers the text you provided.` : null;
  const path = [words?.path, words?.craft && gaps].filter(Boolean).join(' ') || null;
  const issue = words?.craft && slips(facts, heard)[0];
  const next = [words?.next, issue && SLIP[issue.id](issue)].filter(Boolean).join(' ') || null;
  return { by: 'Barvis', wentBy: style.name, about: words?.about || null, path, parts: shown, next, numbers: numbers(facts, heard), failed: !words };
}
/** Full review backed by an artist's instrumental declaration and export measurements. */
export function instrumentalFull(facts, kinds) {
  const sections = [];
  const section = (at, name, first, does) => sections.push({ from: at, to: at, at, name, first, does,
    rhymes: null, best: null, also: null, work: null, puzzled: null });
  if (facts.silentStart >= 1 && facts.silentStart < facts.seconds) {
    section(0, 'intro', 'Opening space', `The export opens with ${secs(facts.silentStart)} seconds of measured silence. That space can make the first event feel like an arrival. Compare how much anticipation survives a shorter lead-in.`);
  }
  const gap = facts.gaps.filter(([a, b]) => a > 0 && b < facts.seconds && b - a >= 1)
    .sort(([a, b], [c, d]) => (d - c) - (b - a))[0];
  if (gap) {
    const [from, to] = gap;
    section(from, 'break', 'Return after silence', `There is measured silence from ${time(from)} to ${time(to)}. Listen across the join. Shorten the pause in a copy and compare whether the return still feels like a new event.`);
  }
  if (facts.silentEnd >= 1 && facts.silentEnd < facts.seconds) {
    section(facts.seconds - facts.silentEnd, 'outro', 'Space at the end', `The export leaves ${secs(facts.silentEnd)} seconds of silence after the audible material. Compare how the silence frames the exit on its own and when sequenced into another track.`);
  } else if (facts.silentEnd < 0.2 && facts.endDb > -8) {
    section(Math.max(0, facts.seconds - 2), 'outro', 'Abrupt ending', `The measured end level is ${db(facts.endDb)}, with almost no trailing silence. Compare the current stop with a short tail. The hard cut may give a stronger sense of interruption.`);
  }
  const traits = find(facts);
  const technical = traits.distorted ? SAY.distorted.wrong(traits.distorted)
    : facts.corr < -0.1 ? SLIP.cancels() : null;
  const next = technical || (!sections.length
    ? `At a fixed playback level, compare the quietest and loudest passages. The export has a measured spread of ${db(facts.spread)}. If a transition already has the contrast you intended, keep it as a reference for the rest.`
    : null);
  return {
    by: 'Barvis', wentBy: [...kinds.sound, ...kinds.writing].join(', ') || null, about: null,
    path: 'The suggested comparisons can help you assess the shape and contrast you intended.',
    next, parts: sections, numbers: numbers(facts, null), failed: false,
  };
}

/** It as plain text. */
export function deepAsText(r) {
  const where = (p) => `“${p.quote}”${p.at === null ? '' : ` (${time(p.at)})`}`;
  return [`Barvis’s full read. Went by: ${r.wentBy || 'no style named'}.${r.about ? ` ${r.about}.` : ''}`, ...(r.path ? [r.path] : []),
    ...r.parts.flatMap((p, i) => [`${p.name || `Part ${p.number || i + 1}`}${p.at === null ? '' : ` (${time(p.at)})`}: “${p.first}”`, ...[p.does, p.rhymes, p.best && `Best: ${where(p.best)}: ${p.best.text}`, p.also && `Also: ${where(p.also)}: ${p.also.text}`, p.work && `Work on: ${where(p.work)}: ${p.work.text}`, p.puzzled && `Couldn’t place: ${where(p.puzzled)}: ${p.puzzled.text}`].filter(Boolean).map((x) => `- ${x}`)]),
    ...(r.next ? [`Next draft: ${r.next}`] : []), 'In numbers', ...r.numbers.map((x) => `- ${x}`)].join('\n');
}

/** The same as plain text, for a notice, a test or a page. */
export function asText(r) {
  const where = (p) => (p.quote ? `“${p.quote}”${p.line || p.at !== null ? ` (${[p.line && `line ${p.line}`, p.at !== null && time(p.at)].filter(Boolean).join(', ')})` : ''}: ` : '');
  return [
    `Barvis listened to your song. Went by: ${r.wentBy || 'no style named'}.${r.about ? ` What I read in it: ${r.about}.` : ''}`,
    ...(r.other ? [r.other] : []),
    'What works', ...(r.good.length ? r.good.map((p) => `- ${where(p)}${p.text}`) : ['- No single line stood out to me yet.']),
    'Worth a look', ...(r.fix.length ? r.fix.map((p) => `- ${where(p)}${p.text}`) : ['- No specific change stood out from the evidence available.']),
    ...(r.ask ? ['Is this on purpose?', `- ${r.ask.text}`] : []),
    ...(r.puzzled.length ? ['What I couldn’t place (if it has a second meaning, I missed it)', ...r.puzzled.map((p) => `- ${where(p)}${p.text}`)] : []),
    ...(r.unsure.length ? ['What I couldn’t tell', ...r.unsure.map((u) => `- ${u}`)] : []),
  ].join('\n');
}
