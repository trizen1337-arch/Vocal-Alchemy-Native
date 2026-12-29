// Speech belongs to the platform. Only the locale preference survives a session.
const Rec = globalThis.SpeechRecognition || globalThis.webkitSpeechRecognition;
const OURS = ['Barvis', 'Deivox', 'autotune', 'ad-libs', '808', 'BPM', 'mastering', 'stems', 'Mix for me', 'reverb', 'boom bap', 'trap beat', 'lo-fi'];
const nothing = "I didn't hear anything. Try again, or type";
const key = 'dvx.barvis.locale';
const preferred = globalThis.navigator?.languages?.find(l => /^en-/i.test(l)) || 'en-US';
export const locales = [...new Set([preferred, 'en-US', 'en-GB', 'en-AU', 'en-CA', 'en-IN', 'en-IE', 'en-NZ', 'en-ZA', 'en-NG', 'en-JM'])];
let locale = preferred, now = null, local = null;
try { const saved = localStorage.getItem(key); if (locales.includes(saved)) locale = saved; } catch { /* private browsing */ }

export const ears = {
  here: !!Rec && globalThis.navigator?.standalone !== true,
  get language() { return locale; },
  set language(tag) {
    if (now || !locales.includes(tag)) return;
    locale = tag;
    try { localStorage.setItem(key, tag); } catch { /* session only */ }
    askDevice();
  },
  get note() { return (now ? now.local : local === locale) ? null : 'Your browser writes this down. It may send the sound to its maker.'; },
  alternatives: [],
  listen(part, done, trouble) {
    this.stop();
    this.alternatives = [];
    if (!this.here) return trouble('Speech is unavailable here. Type your command instead.');
    let r;
    try {
      r = new Rec();
      r.lang = locale;
      r.interimResults = true;
      r.maxAlternatives = 4;
      r.continuous = true;
      if (local === locale) {
        r.processLocally = true;
        try { r.phrases = OURS.map(p => new globalThis.SpeechRecognitionPhrase(p, 3)); } catch { /* optional */ }
      }
    } catch { return trouble('Speech could not start. Try again or type.'); }
    const mine = now = { r, local: local === locale };
    let final = '';
    const finish = callback => {
      if (now !== mine) return;
      now = null;
      clearTimeout(mine.pause);
      clearTimeout(mine.limit);
      callback();
    };
    const fail = why => finish(() => {
      try { r.abort(); } catch { /* already stopped */ }
      trouble(why);
    });
    mine.stop = () => {
      if (now !== mine || mine.stopping) return;
      mine.stopping = true;
      clearTimeout(mine.limit);
      mine.limit = setTimeout(() => fail(nothing), 4000);
      try { r.stop(); } catch { fail(nothing); }
    };
    mine.limit = setTimeout(mine.stop, 30000);
    r.onspeechstart = () => clearTimeout(mine.pause);
    r.onresult = event => {
      if (now !== mine) return;
      clearTimeout(mine.pause);
      const rows = Array.from(event.results);
      const join = (index = -1, alt = 0) => rows.map((row, i) => row[i === index ? alt : 0].transcript).join(' ').replace(/\s+/g, ' ').trim();
      const draft = join();
      if (draft) part(draft);
      // Never submit an interim fragment, even after an earlier final segment.
      final = rows.every(row => row.isFinal) ? draft : '';
      if (!final) return;
      const choices = new Set([final]);
      for (let i = rows.length - 1; i >= 0; i--)
        for (let j = 1; j < rows[i].length && choices.size < 4; j++) choices.add(join(i, j));
      this.alternatives = [...choices].slice(1);
      mine.pause = setTimeout(mine.stop, 1800);
    };
    r.onerror = e => fail({
      'not-allowed': 'Microphone access denied. Allow it in settings or type instead.',
      'service-not-allowed': 'Speech is disabled here. Try dictation settings or type instead.',
      network: 'Speech service unavailable. Try again or type.',
      'audio-capture': 'Microphone unavailable. Check the input or type instead.',
      'language-not-supported': 'Try another English region or type instead.',
    }[e.error] || nothing);
    r.onend = () => finish(() => final ? done(final) : trouble(nothing));
    try { r.start(); } catch { fail('Speech could not start. Try again or type.'); }
  },
  enough() { now?.stop(); },
  stop() {
    const n = now;
    now = null;
    clearTimeout(n?.pause);
    clearTimeout(n?.limit);
    try { n?.r.abort(); } catch { /* already stopped */ }
  },
};

// Avoid the availability probe in Chromium hosts without the speech service.
export async function askDevice() {
  const tag = locale;
  if (local === tag || !Rec?.available || !globalThis.navigator?.userAgentData?.brands?.some(b => b.brand === 'Google Chrome')) return;
  try {
    if (await Rec.available({ langs: [tag], processLocally: true }) === 'available' && tag === locale) local = tag;
  } catch { /* browser default */ }
}
