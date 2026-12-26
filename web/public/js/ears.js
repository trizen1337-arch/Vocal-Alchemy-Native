// The browser's own way of writing down speech, while the button is lit and at
// no other time. Where a browser does it on the device, it does it there; where
// it sends the sound to its maker, that is said beside the button.
const Rec = globalThis.SpeechRecognition || globalThis.webkitSpeechRecognition;
const OURS = ['Barvis', 'Deivox', 'autotune', 'ad-libs', '808', 'BPM', 'mastering', 'stems', 'Mix for me', 'reverb', 'boom bap', 'trap beat', 'lo-fi'];
// A site on an iPhone's Home Screen has the button of it and nothing behind it.
const homeScreen = globalThis.navigator?.standalone === true;
let now = null, onDevice = false;
const nothing = "I didn't hear anything. Try again, or type";

export const ears = {
  here: !!Rec && !homeScreen,
  get note() { return onDevice ? null : 'Your browser writes this down. It may send the sound to its maker.'; },
  /** One of [done] and [trouble] comes exactly once, unless it is stopped. */
  listen(part, done, trouble) {
    this.stop();
    const r = new Rec(), mine = (now = { r }); let text = '', why = null;
    r.lang = 'en-US'; r.interimResults = true; r.maxAlternatives = 1; r.continuous = false;
    if (onDevice) { r.processLocally = true; try { r.phrases = OURS.map((p) => new globalThis.SpeechRecognitionPhrase(p, 3)); } catch { /* it knows no such hints */ } }
    const end = (say) => { if (now === mine) { now = null; say(); } };
    r.onresult = (e) => { if (now !== mine) return; text = [...e.results].map((x) => x[0].transcript).join(' ').replace(/\s+/g, ' ').trim(); if (text) part(text); };
    r.onerror = (e) => { why = { 'not-allowed': "He can't hear you without the microphone. You can type instead", 'service-not-allowed': 'Your browser keeps this switched off. On an iPhone, turn Siri or dictation on', network: "Your browser's speech service can't be reached. You can type instead", 'audio-capture': 'The microphone is busy. Try again in a moment', 'no-speech': nothing, aborted: nothing, 'language-not-supported': 'Your browser has no English for this yet. You can type instead' }[e.error] || "That didn't work. Try again, or type"; };
    r.onend = () => end(() => (text && !why ? done(text) : text && why === nothing ? done(text) : trouble(why || nothing)));
    try { r.start(); } catch { end(() => trouble("That didn't work. Try again, or type")); }
  },
  /** Takes what was heard as the line. */
  enough() { now?.r.stop(); },
  stop() { const n = now; now = null; try { n?.r.abort(); } catch { /* it had stopped */ } },
};
/** Whether it can stay on the device. Only Google's own Chrome is asked, and only once he is opened: a Chromium without the service goes down over the question. */
export async function askDevice() {
  if (onDevice || !Rec?.available || !globalThis.navigator?.userAgentData?.brands?.some((b) => b.brand === 'Google Chrome')) return;
  try { onDevice = await Rec.available({ langs: ['en-US'], processLocally: true }) === 'available'; } catch { /* then it goes the usual way */ }
}
