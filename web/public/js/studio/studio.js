// What the rest of the site asks of the studio.
import { room, start, toNote } from './room.js';

const say = (goal) => goal || null;
export default {
  /** Called from the tap itself, which is when a browser lets sound begin. */
  wake() { start().then(() => room.host.openContext(48000)).then(() => room.host.wake()).catch(() => {}); },
  /** A new song, on a beat when there is one, that remembers what it is for. */
  async record(name, beat, sound, goal) {
    await start();
    let path = null;
    if (sound) {
      const s = room.host.store;
      path = `/cache/picked/beat/${sound.name}`;
      s.mkdir('/cache/picked'); s.mkdir('/cache/picked/beat');
      const b = new Uint8Array(sound.bytes);
      if (!s.empty(path) || s.write(path, 0, b, 0, b.length) !== b.length) throw new Error('Storage is full or failing');
    }
    room.controls.newSong(sound ? name : null, path, toNote(beat, say(goal)), false);
  },
  /** A new song on its lyrics. */
  async write() { await start(); room.controls.newSong(null, null, null, true); },
  /** "Make a beat". */
  async makeBeat() { await start(); room.controls.makeBeat(); },
  async settings() { await start(); room.controls.settings(); },
  /** Opens a song by name, or the newest; false when there is none like it. [then] is done in it once it is open. */
  async openSong(name, then) { await start(); if (then) room.controls.later(then); const there = room.controls.openSong(name); if (!there && then) room.controls.later(''); return there; },
  /** Does these steps in the song that opens next. */
  async later(steps) { await start(); room.controls.later(steps); },
};
