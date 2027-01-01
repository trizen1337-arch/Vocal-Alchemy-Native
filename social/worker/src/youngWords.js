// What may be read and written by people under 18 in the open rooms. Strict on purpose: a line that is left out
// by mistake costs little. It knows words, not what somebody is after. It can't tell a slow approach, a code word,
// a new spelling or a grown-up who says they are 15, so people still have to be able to report, and somebody has to look.

import { hateful, plain } from './critique.js';

const any = (...w) => new RegExp(`\\b(?:${w.join('|')})\\b`);
const N = '(?:\\d{1,2}|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen)';
const DIGIT = '(?:\\d+|zero|oh|one|two|three|four|five|six|seven|eight|nine)';

const RUDE = any('\\w*fuck\\w*', 'fck\\w*', 'fuk\\w*', 'wtf', 'stfu', '\\w*shit\\w*', 'bitch\\w*', 'b i t c h', 'cunts?', 'dick(?:s|head)?', 'cock(?:s|sucker)?', 'puss(?:y|ies)', 'ass(?:hole|es)?', 'bastards?', 'whores?', 'hoes?', 'thots?', 'sluts?\\w*', 'twat', 'wank\\w*',
  'n[i1]gg\\w*', 'fag(?:s|got\\w*)?', 'dykes?', 'trann(?:y|ies)', 'retard\\w*', 'chinks?', 'spics?', 'kikes?', 'coons?',
  'sex\\w*', 'porn\\w*', 'nudes?', 'naked', 'horny', 'boobs?', 'tits?', 'titties', 'penis', 'vagina', 'cum(?:ming|shot)?', 'orgasms?', 'blow ?jobs?', 'hand ?jobs?', 'anal', 'erections?', 'boner', 'hentai', 'onlyfans', 'rap(?:e|ed|ist)', 'molest\\w*', 'sexting', 'hook ?up', 'netflix and chill', 'sugar (?:daddy|mommy|baby)', 'milf', 'dilf', 'deepthroat', 'kinky?', 'fetish\\w*',
  'weed', 'cocaine', 'crack ?head', 'meth', 'heroin', 'fentanyl', 'xanax', 'xans?', 'percs?', 'percocet', 'molly', 'ecstasy', 'lean and', 'sipping lean', 'vapes?', 'plug for',
  'suicid\\w*', 'kill (?:my|your|ur|him|her|them) ?sel(?:f|ves)', 'cut(?:ting)? my ?self', 'self harm', 'end it all', 'want to die', 'wanna die');
const ELSEWHERE = any('insta(?:gram)?', 'ig', 'snapchat', '(?:my|ur|your|got|have|on|add) snap', 'discord', 'tik ?tok', 'whats ?app', 'telegram', 'kik', '(?:on|use|have|got) signal', 'we ?chat', 'facebook', 'fb', 'twitter', 'face ?time', '(?:on|my) zoom', 'roblox', '(?:my|ur|your) (?:youtube|yt|soundcloud|bandlab|channel|email|number|cell|phone|user ?name|handle)',
  'e ?mail(?: me)?', 'gmail', 'dms?', 'pm me', 'inbox(?: me)?', 'text me', 'call me', 'message me', 'hit me up', 'hmu', 'hit my line', 'add me', 'dot com', 'link in bio', 'cash ?app', 'venmo', 'paypal', 'gift ?cards?', 'zelle');
const SELF = new RegExp([
  `\\b(?:im|i am|i m|just turned|turning|ur|youre|you are|u) ${N}\\b(?! (?:bars?|songs?|tracks?|beats?|minutes?|hours?|days?|in|on|off|percent|bpm|%))`, `\\b${N} ?(?:yo|y o|yrs?|years?)(?: old)?\\b`, '\\bhow old\\b', '\\b(?:your|ur|my) age\\b', '\\basl\\b', '\\ba/s/l\\b', '\\b(?:im|i am) (?:a )?(?:minor|underage|under ?age)\\b', '\\bolder than me\\b',
  '\\b(?:my|your|ur|what|which) (?:high ?school|middle ?school|school|grade|teacher|address|street|hood|neighbou?rhood|town|city|zip ?code|last name|real name|full name)\\b', `\\b(?:${N}|sixth|seventh|eighth|ninth|tenth|eleventh|twelfth)(?:th)? grade\\w*`,
  '\\bwhere (?:do |are |r )?(?:you|u|ya|yall)(?: all)? (?:live|at|stay|from|go to)\\b', '\\bwhere (?:you|u) from\\b', '\\bi (?:live|stay) (?:in|on|at|near|by)\\b', '\\bi go to\\b', '\\bi(?:m| am) from\\b',
  '\\bsend (?:me )?(?:a |some |ur |your |more )*(?:pics?|pictures?|photos?|selfies?|videos? of)\\b', '\\b(?:pic|picture|photo|selfie)s? of (?:you|u|yourself)\\b', '\\bwhat (?:do|are) (?:you|u) (?:look like|wearing)\\b',
  '\\bmeet (?:up|me|irl|in person|you)\\b', '\\birl\\b', '\\bin person\\b', '\\bcome over\\b', '\\bpull up (?:to|on) me\\b', '\\bpick you up\\b', '\\bhome alone\\b', '\\b(?:parents?|mom|mum|dad) (?:is |are |isnt |arent )?(?:home|asleep|gone|out|not home|away)\\b',
  '\\b(?:our|a|keep (?:it|this)(?: a)?) secret\\b', '\\bbetween us\\b', '\\bdont tell\\b', '\\b(?:my|your|ur|a) (?:boyfriend|girlfriend|bf|gf)\\b', '\\bdate me\\b', '\\bcrush on\\b', '\\bare you single\\b', '\\bprivate(?:ly)? (?:chat|talk|message)\\b', '\\btalk (?:in )?private(?:ly)?\\b',
].join('|'));

const LINK = /https?:|www\.|@|\b[\w-]+\s?\.\s?(?:com|net|org|io|me|gg|tv|app|link|co|us|uk|ly|be|xyz|site)\b/i;
const PHONE = new RegExp(`\\d(?:[\\s().+-]*\\d){6,}|\\b${DIGIT}(?:[\\s,.-]+${DIGIT}){6,}\\b`, 'i');
// Letters with anything between them, for names of apps that somebody spells out.
const SPELLED = /discord|snapchat|instagram|whatsapp|telegram|tiktok/;
const spelled = (s) => s.replace(/0/g, 'o').replace(/[1!|]/g, 'i').replace(/\$/g, 's').replace(/3/g, 'e').replace(/4/g, 'a').replace(/[^a-z]/g, '');
const SWAPS = (s) => s.replace(/[@4]/g, 'a').replace(/3/g, 'e').replace(/[1!|]/g, 'i').replace(/0/g, 'o').replace(/[$5]/g, 's').replace(/[*#_.-]/g, '');

/** Explicit, hateful, about drugs or about hurting oneself. Also for titles and names. */
export function rude(text) {
  const s = plain(text);
  return hateful(text) || RUDE.test(s) || RUDE.test(SWAPS(String(text).normalize('NFKD').toLowerCase()).replace(/[^a-z0-9\s]/g, ''));
}

/** Null when it's fine, otherwise what to leave out, in words for whoever wrote it. */
export function unfit(text) {
  const raw = String(text).normalize('NFKC'), low = raw.toLowerCase(), s = plain(raw);
  if (LINK.test(raw) || PHONE.test(raw) || ELSEWHERE.test(s) || SPELLED.test(spelled(low))) return 'Leave out links, phone numbers, @names and other apps. Everything stays in this room';
  if (SELF.test(s) || SELF.test(low)) return "Leave out how old you are, where you are and anything about meeting. Don't ask others for it either";
  if (rude(raw)) return 'Leave out explicit words';
  // Letters of other alphabets are let through as they are; signs that only look like letters are not.
  if (/[\u200b-\u200f\u202a-\u202e\u2060\ufeff]|[\u{1d400}-\u{1d7ff}\u{1f100}-\u{1f1ff}]/u.test(String(text))) return 'Write it in plain letters';
  return null;
}
