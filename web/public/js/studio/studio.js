// What the rest of the site asks of the studio.
import { room, start, toNote } from './room.js';
import { session } from '../core.js';

const say = (goal) => goal || null;
export default {
  /** Called from the tap itself, which is when a browser lets sound begin. */
  wake() { start().then(() => room.host.openContext(48000)).then(() => room.host.wake()).catch(() => {}); },
  /** A new song, on a beat when there is one, that remembers what it is for. */
  async record(name, beat, sound, goal, steps = '') {
    await start();
    let path = null;
    if (sound) {
      const s = room.host.store;
      path = `/cache/picked/beat/${sound.name}`;
      s.mkdir('/cache/picked'); s.mkdir('/cache/picked/beat');
      const b = new Uint8Array(sound.bytes);
      if (!s.empty(path) || s.write(path, 0, b, 0, b.length) !== b.length) throw new Error('Storage is full or failing');
    }
    if (steps) room.controls.later(steps);
    room.controls.newSong(sound ? name : null, path, toNote(beat, say(goal)), false);
  },
  /** Everybody's verse on the cypher's beat, as a song for its host to mix. [verses] are {who, bytes}. */
  async round(name, beat, sound, verses, goal) {
    await start();
    const s = room.host.store, dir = '/cache/picked/cypher';
    const put = (file, bytes) => { const path = `${dir}/${file}`, b = new Uint8Array(bytes); if (!s.empty(path) || s.write(path, 0, b, 0, b.length) !== b.length) throw new Error('Storage is full or failing'); return path; };
    s.mkdir('/cache/picked'); s.mkdir(dir);
    const under = put(sound.name, sound.bytes), all = verses.map((v, i) => [v.who, put(`verse-${i + 1}.opus`, v.bytes)]);
    room.controls.newSong(name, under, toNote(beat, goal), false, all.flat());
  },
  /** A new song on its lyrics. */
  async write(steps) { await start(); if (steps) room.controls.later(steps); room.controls.newSong(null, null, null, true); },
  /** A song made together. [from] is one of one's own to begin it with, [beat] a sound to begin it on. */
  async shared(id, title, { from = null, beat = null } = {}) {
    await start();
    let path = null;
    if (beat) { const s = room.host.store, b = new Uint8Array(beat.bytes); path = `/cache/picked/beat/${beat.name}`; s.mkdir('/cache/picked'); s.mkdir('/cache/picked/beat'); if (!s.empty(path) || s.write(path, 0, b, 0, b.length) !== b.length) throw new Error('Storage is full or failing'); }
    room.controls.openShared(id, title, from, path);
  },
  /** "Make a beat". */
  async makeBeat() { await start(); room.controls.makeBeat(); },
  async settings() { await start(); room.controls.settings(); },
  /** The guided first recording, over the Studio. */
  async openGuide(id) { await start(); session.select('studio'); return room.controls.openGuide(id); },
  /** Opens a song by name, or the newest; false when there is none like it. [then] is done in it once it is open. */
  async openSong(name, then) { await start(); if (then) room.controls.later(then); const there = room.controls.openSong(name); if (!there && then) room.controls.later(''); return there; },
  /** Does these steps in the song that opens next. */
  async later(steps) { await start(); room.controls.later(steps); },
};
