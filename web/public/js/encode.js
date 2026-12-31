// Turns a finished song into what the social side takes, the same as the
// Android app does: Ogg Opus at 128 kbps for the song and a 30-second preview
// at 96 kbps, and the song's shape for the waveform everyone sees.
import { oggToCaf } from './caf.js';
import { hitsOf } from './hits.js';

export const RATE = 48_000;
const SONG_BITRATE = 128_000, PREVIEW_BITRATE = 96_000, PREVIEW_FRAMES = 30 * RATE, BARS = 120;
/** What the encoder writes as pre-skip, and how much of it the encoder itself is late: 312 for Opus, 24 for the filter in front of it. */
const PRE_SKIP = 3840, LATE = 336;
/** The encoder. It never changes under this name, so the copy a phone has is as good as ours. */
const ENCODER = '/js/vendor/opus-encoder.js', QUIET_LINE = 15_000, GIVE_UP = 5 * 60_000;
/** Always this many samples at once: the encoder takes the first piece's length for all of them. Eight make a page. */
const PIECE = 960 * 5;
/** So long the measuring may keep a song waiting that is ready to go. */
const LATE_MS = 15_000;

/** There is no line, or one so bad that nothing comes through. Worth another try later. */
export class NoLine extends Error {}
/** What [p] gives, or [words] once it took [seconds]. A phone that sleeps in between doesn't count. */
function within(p, seconds, words) {
  return new Promise((ok, no) => {
    let n = 0;
    const t = setInterval(() => { if (++n >= seconds) { clearInterval(t); no(new Error(words)); } }, 1000);
    p.then(ok, no).finally(() => clearInterval(t));
  });
}
/** A file from the server. A line that goes quiet in the middle ends it, instead of keeping it waiting for good. */
async function fetched(url) {
  const stop = new AbortController(), parts = []; let t;
  const alive = () => { clearTimeout(t); t = setTimeout(() => stop.abort(), QUIET_LINE); };
  alive();
  try {
    const r = await fetch(url, { signal: stop.signal });
    if (!r.ok) throw new Error(`${url}: ${r.status}`);
    for (const from = r.body.getReader(); ;) { alive(); const { done, value } = await from.read(); if (done) break; parts.push(value); }
    return new Blob(parts, { type: 'text/javascript' });
  } finally { clearTimeout(t); }
}
let encoder = null, badLine = false;
const waiting = new Set();
const line = (bad) => { badLine = bad; for (const f of waiting) f(bad); };
/** Where the encoder is on this device. Fetched once and asked for again as long as only the line is in the way; [weak] hears about that. */
export function encoderHere(weak = () => {}) {
  waiting.add(weak);
  encoder ||= (async () => {
    const kept = await globalThis.caches?.match(ENCODER).catch(() => null);
    if (kept?.ok) return URL.createObjectURL(await kept.blob());
    const since = Date.now();
    for (let pause = 1000; ; pause = Math.min(15_000, pause * 2)) {
      try { return URL.createObjectURL(await fetched(ENCODER)); } catch (e) {
        console.warn('no encoder yet', e);
        if (Date.now() - since > GIVE_UP) throw new NoLine("The part that makes your song small enough didn't load");
        line(true);
        await new Promise((ok) => setTimeout(ok, pause));
      }
    }
  })();
  const mine = encoder;
  if (badLine) weak(true);
  mine.catch(() => { if (encoder === mine) encoder = null; }).then(() => { line(false); waiting.clear(); });
  return mine;
}
/** Any sound file as stereo at 48 kHz: {left, right, frames}. */
export async function decode(blob) {
  const bytes = await within(blob.arrayBuffer(), 90, "Couldn't open that file. If it's in a cloud folder, save it on this device first");
  // One frame long: it only lends its decoder, which brings everything to 48 kHz.
  const Ctx = window.OfflineAudioContext || window.webkitOfflineAudioContext, ctx = new Ctx(2, 1, RATE);
  const read = (b) => new Promise((ok, no) => { const p = ctx.decodeAudioData(b, ok, (e) => no(e || new Error('no decoder'))); p?.catch?.(no); });
  let buf;
  try { buf = await read(bytes.slice(0)); } catch (e) {
    // Older iPhones know Opus, but not the Ogg around it.
    const head = new Uint8Array(bytes, 0, Math.min(4, bytes.byteLength));
    if (String.fromCharCode(...head) !== 'OggS') throw e;
    buf = await read((await new Blob([oggToCaf(new Uint8Array(bytes))]).arrayBuffer()));
  }
  const left = buf.getChannelData(0);
  return { left, right: buf.numberOfChannels > 1 ? buf.getChannelData(1) : left, frames: buf.length };
}
/** How loud the song is in 120 equal stretches, against its loudest. */
export function shapeOf(left, frames) {
  const total = frames * 2;
  if (total < BARS) return '';
  const loud = new Float64Array(BARS), n = new Float64Array(BARS);
  for (let f = 0; f < frames; f += 4) { const b = Math.min(BARS - 1, Math.floor((f * 2 * BARS) / total)); loud[b] += left[f] * left[f]; n[b]++; }
  const rms = [...loud].map((x, i) => (n[i] ? Math.sqrt(x / n[i]) : 0)), top = Math.max(1e-6, ...rms);
  return rms.map((x) => Math.min(35, Math.max(0, Math.round((x / top) * 35))).toString(36)).join('');
}
export const previewStart = (frames) => (frames <= PREVIEW_FRAMES ? 0 : Math.min(Math.trunc(frames * 0.3), frames - PREVIEW_FRAMES));

const CRC = new Uint32Array(256).map((_, i) => { let r = i << 24; for (let j = 0; j < 8; j++) r = r & 0x80000000 ? (r << 1) ^ 0x04c11db7 : r << 1; return r >>> 0; });
export function pageSum(p) { let c = 0; for (let i = 0; i < p.length; i++) c = ((c << 8) ^ CRC[((c >>> 24) ^ p[i]) & 255]) >>> 0; return c; }
/** Says on the last page where the song really ends, so nothing is played after it. */
export function endAt(page, granule) {
  const v = new DataView(page.buffer, page.byteOffset);
  page[5] |= 4;
  v.setUint32(6, granule >>> 0, true); v.setUint32(10, Math.floor(granule / 2 ** 32), true); v.setUint32(22, 0, true);
  v.setUint32(22, pageSum(page), true);
  return page;
}
/** The samples as the encoder wants them: a little silence first for what a player skips, and enough after to push the end out. */
export function feeder(left, right, from, frames, fade = 0) {
  const lead = PRE_SKIP - LATE, all = Math.ceil((lead + frames + LATE) / PIECE) * PIECE;
  return { all, take(at, n) {
    const l = new Float32Array(n), r = new Float32Array(n), a = Math.max(0, lead - at), b = Math.min(n, lead + frames - at);
    for (let i = a; i < b; i++) {
      const f = at + i - lead;
      let g = 1;
      if (fade) g = Math.min(1, f / fade, (frames - 1 - f) / fade);
      const x = left[from + f] * g, y = right[from + f] * g;
      l[i] = x > 1 ? 1 : x < -1 ? -1 : x; r[i] = y > 1 ? 1 : y < -1 ? -1 : y;
    }
    return [l, r];
  } };
}
/** One Opus file. [open] makes the encoder's worker; tests bring their own. */
export function encode(feed, frames, bitrate, { progress = () => {}, signal, open = () => new Worker(ENCODER) } = {}) {
  return new Promise((ok, no) => {
    const w = open(), pages = [];
    let at = 0, back = 0, still = 0;
    const over = (f, x) => { clearInterval(watch); w.terminate(); f(x); };
    // It answers many times a second. Counted in seconds the page was awake for.
    const watch = setInterval(() => { if (++still >= 60) over(no, new Error('the encoder went quiet')); }, 1000);
    signal?.addEventListener('abort', () => over(no, new DOMException('Cancelled', 'AbortError')));
    const more = () => {
      // A few pages ahead of the encoder and no more, or a long song would sit in memory twice.
      while (at < feed.all && at / PIECE - back * 8 < 48) { const b = feed.take(at, PIECE); at += PIECE; w.postMessage({ command: 'encode', buffers: b }, b.map((x) => x.buffer)); if (at >= feed.all) w.postMessage({ command: 'done' }); }
    };
    w.onerror = (e) => over(no, new Error(e.message || 'the encoder stopped'));
    w.onmessage = ({ data: d }) => {
      still = 0;
      if (d.message === 'ready') { w.postMessage({ command: 'getHeaderPages' }); more(); return; }
      if (d.message === 'page') { pages.push(d.page); if (pages.length > 2) { back++; progress(Math.min(1, d.samplePosition / feed.all)); more(); } return; }
      if (d.message === 'done') { if (!pages[pages.length - 1][26]) pages.pop(); endAt(pages[pages.length - 1], PRE_SKIP + frames); over(ok, new Blob(pages, { type: 'audio/ogg' })); }
    };
    w.postMessage({ command: 'init', encoderApplication: 2049, encoderBitRate: bitrate, encoderFrameSize: 20, encoderComplexity: 10, encoderSampleRate: RATE, originalSampleRate: RATE, maxFramesPerPage: 40, numberOfChannels: 2 });
  });
}
/** The app's own code for measuring. [again]: some browsers remember that a file didn't load, unless it is asked for by another name. */
async function measurer(again) {
  const { id } = await (await fetch('/studio/build.json', again ? { cache: 'reload' } : {})).json();
  await import(`/studio/v/${id}/barvis.js${again ? '?again' : ''}`);
  return { id, open: () => globalThis.deivoxSongFacts() };
}
/** These don't get better by trying again: nothing to hear, a broken file, a device that is too slow. */
const FINAL = ['short', 'silent', 'damaged', 'time'];
/**
 * What can be measured of the song, for Barvis: {facts, why, tries, app}. [facts] is null where that can't be had, and
 * [why] says in a word why the sound map isn't there (SongMeasure.kt has the words, "load" is this page's own). It is
 * tried twice at most, and [late] ends it wherever it is: a song goes up without it. Only a cancelled post throws.
 */
export async function hear(left, right, frames, { signal, late = new Promise(() => {}), load = measurer } = {}) {
  let over = false, app = '', best = null, why = 'code', tries = 0;
  late.then(() => { over = true; });
  const once = async () => {
    const got = await Promise.race([load(tries > 1), late.then(() => null)]);
    if (!got) return 'time';
    app = got.id;
    const m = got.open(), n = RATE / 4, both = new Float32Array(n * 2);
    let t = performance.now();
    for (let at = 0; at < frames && !m.why(); at += n) {
      const c = Math.min(n, frames - at);
      for (let i = 0; i < c; i++) { both[i * 2] = left[at + i]; both[i * 2 + 1] = right[at + i]; }
      m.add(both, c);
      // Between two pieces the page gets to draw.
      if (performance.now() - t > 20) { await new Promise((ok) => setTimeout(ok, 0)); signal?.throwIfAborted?.(); if (over) return 'time'; t = performance.now(); }
    }
    const facts = JSON.parse(m.json());
    if (facts) best = facts;
    return m.why() || (facts?.map ? null : 'code');
  };
  while (tries < 2) {
    tries++;
    try { why = await once(); } catch (e) {
      if (e?.name === 'AbortError') throw e;
      console.warn('not measured', e);
      why = app ? (/memory|allocation|array length/i.test(e?.message) ? 'memory' : 'code') : 'load';
    }
    if (!why || over || FINAL.includes(why)) break;
  }
  return { facts: best, why, tries, app };
}
/** The whole job for one song. [stage] hears what it is at: read, encoder, make, done; [weak] whether the line holds it up. */
export async function make(blob, withPreview = true, { progress = () => {}, signal, stage = () => {}, weak = () => {} } = {}) {
  let pcm;
  const code = encoderHere(weak);
  code.catch(() => {});
  stage('read');
  try { pcm = await within(decode(blob), 240, "Couldn't read that song. Try a WAV or MP3"); } catch (e) { throw /^Couldn't/.test(e?.message) ? e : new Error("Couldn't read that song. Try a WAV or MP3"); }
  const { left, right, frames } = pcm;
  if (frames < RATE) throw new Error("Couldn't read that song: it is shorter than a second");
  signal?.throwIfAborted?.();
  stage('encoder');
  const url = await code, n = Math.min(PREVIEW_FRAMES, frames), from = previewStart(frames), open = () => new Worker(url);
  signal?.throwIfAborted?.();
  stage('make');
  // A phone short of memory can stop a worker without a word. Once more is worth it.
  const sure = (feed, length, rate, more) => encode(feed(), length, rate, { signal, open, ...more }).catch((e) => { if (e?.name === 'AbortError') throw e; console.warn('once more', e); return encode(feed(), length, rate, { signal, open, ...more }); });
  let done; const late = new Promise((ok) => { done = () => setTimeout(ok, LATE_MS); });
  const facts = withPreview ? hear(left, right, frames, { signal, late }) : null;
  facts?.catch(() => {});
  const [song, preview] = await Promise.all([
    sure(() => feeder(left, right, 0, frames), frames, SONG_BITRATE, { progress: (p) => progress(p * 0.98) }),
    withPreview ? sure(() => feeder(left, right, from, n, RATE / 2), n, PREVIEW_BITRATE) : null,
  ]);
  done();
  const known = await facts;
  progress(1); stage('done');
  return { song, preview, durationMs: Math.floor((frames * 1000) / RATE), peaks: shapeOf(left, frames), hits: hitsOf(left, right, frames), facts: known?.facts ?? null, mapped: known && { why: known.why || '', tries: known.tries, app: known.app, on: 'web' } };
}
