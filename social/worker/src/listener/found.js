// Which of the traits a song has, by its numbers. Where the line lies is set
// wide on purpose: what is only a little so isn't mentioned at all.

const sum = (dbs) => 10 * Math.log10(dbs.reduce((s, x) => s + 10 ** (x / 10), 0) || 1e-12);

/**
 * {trait: what was measured}. [f] facts, [l] lyrics as read, [h] what was heard against them. Without [typed] lyrics the
 * lines are where the recognizer paused, so nothing is counted that hangs on where a line ends.
 */
export function find(f, l, h, typed = true) {
  const out = {};
  if (f) {
    const [sub, bass, , mids, , treble, air] = f.bands, low = sum([sub, bass]), top = sum([treble, air]);
    if (f.clipped.length >= f.seconds * 0.1) out.distorted = { seconds: f.clipped.length, of: Math.round(f.seconds), at: worstStretch(f.clipped) };
    // An MP3 has lost the flat tops that would show it was clipped, but not how loud it is.
    if ((f.lufs >= -7 && f.spread < 4.5) || f.lufs >= -5.5) out.flat_loud = { lufs: f.lufs, spread: f.spread };
    if (f.spread >= 14) out.quiet_parts = { spread: f.spread };
    if (top - mids <= -24) out.dark = { db: mids - top };
    if (top >= -5) out.bright = { share: Math.round(10 ** (top / 10) * 100) };
    if (low >= -0.8) out.big_low = { share: Math.round(10 ** (low / 10) * 100) };
    if (low <= -16) out.thin_low = { share: Math.round(10 ** (low / 10) * 100) };
    if (f.sideDb <= -28) out.narrow = { db: f.sideDb };
    if (f.endDb > -8 && f.silentEnd < 0.2) out.cut_end = { at: f.seconds };
    if (f.seconds > 360) out.long = { at: f.seconds };
    if (f.seconds < 120) out.short = { at: f.seconds };
  }
  if (l && !l.short && l.english) {
    if (l.repeated >= 0.4) out.repeats = { share: l.repeated, line: l.mostRepeated?.line, times: l.mostRepeated?.times };
    if (typed && l.longRhymes >= 0.5 && l.fresh >= 8) out.dense_rhymes = { share: l.longRhymes, run: l.bestRun };
    if (typed && l.endRhymes < 0.35 && l.fresh >= 8) out.few_rhymes = { share: l.endRhymes, of: l.fresh };
    if (typed && l.uneven >= 0.4 && l.fresh >= 8) { const s = l.lines.filter((x) => x.syllables).sort((a, b) => a.syllables - b.syllables); out.uneven_lines = { short: s[0], long: s.at(-1) }; }
    if (typed && !l.hook && l.lines.length >= 12) out.no_hook = {};
    if (f && l.count / (f.seconds / 60) < 25) out.few_words = { count: l.count };
  }
  if (h?.words >= 8) {
    if (h.first >= 30) out.late_voice = { at: h.first };
    const hook = l?.hook && h.at?.[l.hook.line];
    if (hook >= 60) out.late_hook = { at: hook };
    if (h.of >= 30 && h.share < 0.65) out.buried_voice = { got: Math.round(h.share * h.of), of: h.of, share: h.share };
  }
  return out;
}

/** What is a slip in any style: silence, a side missing. */
export function slips(f, h) {
  const out = [];
  if (!f) return out;
  if (f.silentStart >= 2) out.push({ id: 'silent_start', s: f.silentStart });
  for (const [a, b] of f.gaps) if (b - a >= 2) out.push({ id: 'gap', from: a, to: b });
  if (f.silentEnd >= 5) out.push({ id: 'silent_end', s: f.silentEnd });
  if (Math.abs(f.leftRight) >= 4) out.push({ id: 'one_sided', side: f.leftRight > 0 ? 'left' : 'right', db: Math.abs(f.leftRight) });
  if (f.corr < -0.1) out.push({ id: 'cancels' });
  if (h?.dip) {
    // Where other words are sung or rapped than were typed, the typed ones can't come through. That is no fault of the voice.
    const at = h.at[h.dip.from] ?? null, other = h.untyped && at !== null && at >= h.untyped.from - 5 && at <= h.untyped.to + 5;
    if (!other) out.push({ id: 'dip', ...h.dip, at });
  }
  return out;
}

/** The 10 seconds with the most of it. */
function worstStretch(seconds) {
  let best = [0, 0];
  for (const s of seconds) { const n = seconds.filter((x) => x >= s && x < s + 10).length; if (n > best[1]) best = [s, n]; }
  return best[0];
}
