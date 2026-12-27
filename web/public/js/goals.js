// What a new song is for, beyond being heard: calling someone out, answering a
// battle, or a contest. It travels in the address, so a reload keeps it.

export const callOut = (who) => ({ kind: 'callout', who: who || null });
export const answer = (battle, who) => ({ kind: 'answer', battle, who });
export const enter = (contest, title) => ({ kind: 'contest', contest, title });
/** What the studio has to know of a cypher: its beat's tempo, and the stretch everyone raps on. */
export const planOf = (c) => ({ id: c.id, title: c.title, bpm: c.bpm, introBars: c.introBars, bars: c.bars });
/** A verse for a cypher, and the song its host makes of everybody's. */
export const verseFor = (c) => ({ kind: 'verse', cypher: planOf(c) });
export const wholeOf = (c) => ({ kind: 'cypher', cypher: planOf(c) });
export const isCypher = (g) => g?.kind === 'verse' || g?.kind === 'cypher';

export function goalQuery(g) {
  if (!g || isCypher(g)) return ''; // those two never travel in an address
  const p = new URLSearchParams(g.kind === 'callout' ? { call: g.who || '' } : g.kind === 'answer' ? { answer: g.battle, vs: g.who || '' } : { contest: g.contest, name: g.title || '' });
  return p.toString();
}
export function goalOf(p) {
  if (p.has('call')) return callOut(p.get('call'));
  if (p.has('answer')) return answer(p.get('answer'), p.get('vs'));
  if (p.has('contest')) return enter(p.get('contest'), p.get('name'));
  return null;
}
export const with_ = (path, ...parts) => { const s = parts.filter(Boolean).join('&'); return s ? `${path}?${s}` : path; };
export const says = (g) => (!g ? null : g.kind === 'callout' ? (g.who ? `Calls out @${g.who}` : 'Open to anyone who steps up') : g.kind === 'answer' ? `Answers @${g.who}` : g.kind === 'verse' ? `Your verse for ${g.cypher.title}` : g.kind === 'cypher' ? `The cypher ${g.cypher.title}` : `Entry for ${g.title}`);
export const isBattle = (g) => g?.kind === 'callout' || g?.kind === 'answer';
