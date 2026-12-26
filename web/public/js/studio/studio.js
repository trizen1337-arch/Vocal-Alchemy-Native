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
      path = `/picked/beat/${sound.name}`;
      s.mkdir('/picked'); s.mkdir('/picked/beat');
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
};
