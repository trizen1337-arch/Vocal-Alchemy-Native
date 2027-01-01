// Browser MIDI is opt-in and lives only while the Keys panel is open.
export function setupMidi(page, say, request) {
  let active, epoch = 0;
  page.hasMidi = !!request;
  page.midiKey = page.midiQuiet = page.midiRelease = page.midiSequence = () => {};
  page.midiStop = () => {
    ++epoch;
    active?.();
    active = null;
  };
  page.midiInput = async play => {
    if (active) { page.midiStop(); say('MIDI disconnected'); return; }
    const token = ++epoch;
    try {
      const access = await request({ sysex: false });
      if (token !== epoch) return;
      const inputs = [...access.inputs.values()].filter(p => p.state === 'connected');
      if (!inputs.length) { say('Connect a MIDI keyboard and tap MIDI again'); return; }
      const held = new Set(), deferred = new Set();
      let pedal = false;
      function release(key) { if (held.delete(key)) play(key, 0); deferred.delete(key); }
      function clear() { pedal = false; held.forEach(release); }
      function message({ data }) {
        const [status, key, velocity] = data, kind = status & 240;
        if (data.length !== 3) return;
        if (kind === 144 && velocity) {
          release(key); held.add(key); play(key, velocity);
        } else if (kind === 128 || kind === 144) {
          if (pedal) deferred.add(key); else release(key);
        } else if (kind === 176 && key === 64) {
          pedal = velocity >= 64;
          if (!pedal) deferred.forEach(release);
        } else if (kind === 176 && (key === 120 || key === 123)) clear();
      }
      const disconnect = () => { if (inputs.some(p => p.state === 'disconnected')) page.midiStop(); };
      active = () => {
        inputs.forEach(p => p.removeEventListener('midimessage', message));
        access.removeEventListener('statechange', disconnect);
        window.removeEventListener('blur', clear);
        clear();
      };
      inputs.forEach(p => p.addEventListener('midimessage', message));
      access.addEventListener('statechange', disconnect);
      window.addEventListener('blur', clear);
      say('MIDI on · ' + inputs.map(p => p.name).join(', ') + ' · Tap MIDI to disconnect');
    } catch { say('MIDI unavailable. Check your browser and device permissions.'); }
  };
}

// Packed events use a little-endian frame offset, key and velocity (0 = up).
export function notesFor(state, seq, at, n, start = 0, end = 0, keys = []) {
  const bytes = [];
  const send = (offset, key, velocity) => {
    if (velocity) state.held.add(key); else state.held.delete(key);
    bytes.push(offset & 255, offset >> 8, key, velocity);
  };
  state.held ??= new Set();
  function span(pos, offset, length) {
    const { frames, pitches, velocities } = seq;
    if (state.next !== pos || state.sequence !== seq) {
      state.held.forEach(key => send(offset, key, 0));
      state.sequence = seq;
      state.i = 0;
      const sounding = new Map();
      while (state.i < frames.length && frames[state.i] < pos) {
        const i = state.i++;
        if (velocities[i]) sounding.set(pitches[i], velocities[i]); else sounding.delete(pitches[i]);
      }
      sounding.forEach((v, p) => send(offset, p, v));
    }
    while (state.i < frames.length && frames[state.i] < pos + length) {
      const i = state.i++;
      send(offset + frames[i] - pos, pitches[i], velocities[i]);
    }
    state.next = pos + length;
  }
  if (at === -2147483648) {
    if (state.next != null) state.held.forEach(key => send(0, key, 0));
    state.next = null;
  } else {
    for (let offset = 0; offset < n;) {
      if (end > start && at >= end) at = start + (at - end) % (end - start);
      const len = end > start ? Math.min(n - offset, end - at) : n - offset;
      span(at, offset, len);
      offset += len; at += len;
    }
  }
  for (const [key, velocity] of keys) send(0, key, velocity);
  return bytes.length ? Uint8Array.from(bytes) : undefined;
}
