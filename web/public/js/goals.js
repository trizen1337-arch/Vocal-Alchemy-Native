// What a new song is for, beyond being heard: calling someone out, answering a
// battle, or a contest. It travels in the address, so a reload keeps it.

export const callOut = (who) => ({ kind: 'callout', who: who || null });
export const answer = (battle, who) => ({ kind: 'answer', battle, who });
export const enter = (contest, title) => ({ kind: 'contest', contest, title });

export function goalQuery(g) {
  if (!g) return '';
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
export const says = (g) => (!g ? null : g.kind === 'callout' ? (g.who ? `Calls out @${g.who}` : 'Open to anyone who steps up') : g.kind === 'answer' ? `Answers @${g.who}` : `Entry for ${g.title}`);
export const isBattle = (g) => g?.kind === 'callout' || g?.kind === 'answer';
