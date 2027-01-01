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
/** A song made together, which only the one who started it publishes. */
export const sharedGoal = (l) => ({ kind: 'shared', shared: { id: l.id, title: l.title } });
export const isCypher = (g) => g?.kind === 'verse' || g?.kind === 'cypher';

export function goalQuery(g) {
  if (!g || isCypher(g) || g.kind === 'shared') return ''; // those never travel in an address
  const p = new URLSearchParams(g.kind === 'callout' ? { call: g.who || '' } : g.kind === 'answer' ? { answer: g.battle, vs: g.who || '' } : { contest: g.contest, name: g.title || '' });
  if (g.visible) p.set('visible', '1');
  if (g.matchup) { p.set('matchup', g.matchup); p.set('round', g.round); }
  return p.toString();
}
export function goalOf(p) {
  if (p.has('call') && p.has('matchup')) return { ...callOut(p.get('call')), matchup: p.get('matchup'), round: Number(p.get('round')) };
  if (p.has('call')) return p.has('visible') ? { ...callOut(p.get('call')), visible: true } : callOut(p.get('call'));
  if (p.has('answer')) return answer(p.get('answer'), p.get('vs'));
  if (p.has('contest')) return enter(p.get('contest'), p.get('name'));
  return null;
}
export const with_ = (path, ...parts) => { const s = parts.filter(Boolean).join('&'); return s ? `${path}?${s}` : path; };
export const says = (g) => (!g ? null : g.matchup ? `League round ${g.round} · @${g.who}` : g.kind === 'callout' ? (g.who ? `Calls out @${g.who}` : 'Open to anyone who steps up') : g.kind === 'answer' ? `Answers @${g.who}` : g.kind === 'verse' ? `Your verse for ${g.cypher.title}` : g.kind === 'cypher' ? `The cypher ${g.cypher.title}` : g.kind === 'shared' ? 'It goes on the page of everybody who worked on it' : `Entry for ${g.title}`);
export const isBattle = (g) => g?.kind === 'callout' || g?.kind === 'answer';
