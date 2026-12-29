// What kind of song it is when nobody said so. A small decision model listens
// to the sound and reads the words, and answers each question with how likely
// it is. It is a guess, it is called one, and a tag always comes before it.
import { run, ReviewDeferred, reviewStage } from '../ai.js';
export const EAR_MODEL = '@cf/cloudflare/clef-omni';

/** Families it can tell apart. The finer ones (trap or drill, which coast) it mixes up on finished songs, so those stay with the artist. */
const SOUND = ['hip hop', 'r&b', 'gospel', 'soul', 'funk', 'pop', 'rock', 'punk', 'metal', 'country', 'folk', 'blues', 'jazz', 'classical', 'opera', 'reggae', 'dancehall', 'afrobeats', 'latin', 'house', 'techno', 'drum and bass', 'ambient'];
const WRITING = {
  lyrical: 'dense wordplay, punchlines, multisyllable rhymes', conscious: 'about society, justice, thinking for yourself', storytelling: 'one story told from start to end, with people and places',
  battle: 'attacks an opponent, disses, boasts of skill against somebody', christian: 'about Jesus, church, Christian faith', spiritual: 'about spirit, ancestors, the soul, nature or the universe', love: 'about loving or missing a partner',
  party: 'made for dancing, drinking and the club', street: 'about the block, hustling, guns, survival', protest: 'calls out a government or an injustice', funny: 'meant to make people laugh', personal: 'the writer’s own life, family or struggles',
};
const SURE = 0.75, LIKELY = 0.55;

async function decide(env, state, audio, questions) {
  try {
    const r = await run(env, EAR_MODEL, { model: 'clef-omni', state, ...(audio && { audio: [`data:audio/ogg;base64,${audio}`] }), questions });
    return (r?.answers ?? r?.result?.answers) || null;
  } catch (e) {
    if (e instanceof ReviewDeferred) throw e;
    return null;
  }
}
const top = (answers, names, least, most) => names.map((n, i) => [n, answers?.[`q${i}`]?.noul ?? 0]).filter(([, p]) => p >= least).sort((a, b) => b[1] - a[1]).slice(0, most).map(([n]) => n);
const ask = (names, say) => Object.fromEntries(names.map((n, i) => [`q${i}`, { type: 'noul', instructions: say(n) }]));

/** [audio] is the clip as base64 Ogg. Gives at most one sound, or none when it isn't sure. */
export async function hearSound(env, identity, loadAudio) {
  const answers = await reviewStage(env, [EAR_MODEL, 'sound', identity],
    async () => {
      const audio = await loadAudio();
      return audio ? decide(env, 'A finished song by an independent artist.', audio,
        ask(SOUND, (n) => `Would somebody who loves ${n} call this song ${n}?`)) : null;
    });
  return top(answers, SOUND, SURE, 1);
}

/** Up to two kinds of writing, by the words alone. */
export async function readWriting(env, text) {
  if (text.split(/\s+/).length < 20) return [];
  const names = Object.keys(WRITING), state = `Song lyrics:\n${text.slice(0, 6000)}`;
  const answers = await reviewStage(env, [EAR_MODEL, 'writing', state],
    () => decide(env, state, null, ask(names, (n) => `Are these lyrics mainly ${n}: ${WRITING[n]}?`)));
  return top(answers, names, LIKELY, 2);
}
