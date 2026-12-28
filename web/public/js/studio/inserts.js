// The audio worklet only touches the lock-free queues. Pump IPC here, including
// the separate asynchronous request from the export worker.
export function installInserts(page, host, bridge, say) {
  const m = host.m;
  if (!bridge?.control || !m._vst_attach) return;
  let generation = 0, rate = 0, loop, job, lastWarning = 0, present;
  const slots = new Map(), saved = new Set();
  function detach(track) {
    const s = slots.get(track);
    if (!s) return;
    m._vst_toggle(s.slot, -1);
    slots.delete(track);
    if (job?.id === s.id) { m._vst_done(job.ticket, 0); job = null; }
    if (!slots.size) clearInterval(loop);
  }
  const view = (ptr, size) => new Uint8Array(host.memory, ptr, size);
  const words = ptr => new Uint32Array(host.memory, ptr, 4);
  function pump() {
    for (const [track, s] of slots) {
      for (let n = 0; n < 16 && m._vst_pull(s.slot); ++n) {
        bridge.send({ id: s.id, track, op: 1, index: words(s.ptr)[0], data: view(s.ptr + 8, 1024).slice() });
      }
      s.drops += m._vst_misses(s.slot);
      const now = performance.now();
      if (now - s.since > 2000) {
        if (s.drops > 32 && now - lastWarning > 10000) {
          say('VST3 fell behind. Some blocks played dry. Try bypassing a plug-in.');
          lastWarning = now;
        }
        s.since = now;
        s.drops = 0;
      }
    }
    const ptr = m._vst_job();
    if (!ptr) return;
    const [ticket, slot, frames, first] = words(ptr);
    const found = [...slots.entries()].find(([, s]) => s.slot === slot);
    if (!found) { m._vst_done(ticket, 0); return; }
    const [track, { id }] = found;
    job = { id, ticket, ptr, size: 8 * frames };
    bridge.send({ id, track, op: 2, index: ticket, first, data: view(ptr + 16, job.size).slice() });
  }
  function attach(msg, epoch, retries = 20) {
    if (epoch !== generation || slots.has(msg.track) || (present && !present.has(msg.track))) return;
    const slot = [0, 1, 2, 3].find(i => ![...slots.values()].some(s => s.slot === i));
    if (slot === undefined) return;
    const ok = m._vst_attach(slot, msg.track, rate, msg.latency);
    if (!ok && retries) { setTimeout(() => attach(msg, epoch, retries - 1), 10); return; }
    if (ok !== 1) {
      bridge.control('drop', msg.track);
      say('Cannot attach VST3. Stop playback and check the plug-in latency.');
      return;
    }
    const ptr = m._vst_packet(slot);
    if (msg.bypass) m._vst_toggle(slot, 1);
    slots.set(msg.track, { ...msg, slot, ptr, since: performance.now(), drops: 0 });
    if (slots.size === 1) loop = setInterval(pump, 4);
    say(msg.name + (msg.bypass ? ' bypassed' : ' active'));
  }
  bridge.listen(msg => {
    if (msg.epoch != null && msg.epoch !== generation) return;
    const s = slots.get(msg.track);
    if (msg.error) {
      if (s?.id === msg.id) detach(msg.track);
      say(msg.error);
      return;
    }
    if (msg.latency != null) {
      saved.add(msg.track);
      attach(msg, generation);
      return;
    }
    if (s?.id !== msg.id) return;
    if (msg.op === 1 && msg.data.length === 1024) {
      words(s.ptr).set([msg.index, 0]);
      view(s.ptr + 8, 1024).set(msg.data);
      m._vst_push(s.slot);
    } else if (job && job.id === s.id && job.ticket === msg.index) {
      const ok = msg.op === 2 && msg.data.length === job.size;
      if (ok) view(job.ptr + 16, job.size).set(msg.data);
      m._vst_done(job.ticket, ok ? 1 : 0);
      job = null;
    }
  });
  page.hasVst = true;
  page.vstSong = async (key, hz) => {
    const epoch = ++generation;
    for (const track of slots.keys()) detach(track);
    saved.clear();
    present = null;
    rate = hz;
    try {
      const list = await bridge.control('song', key, hz, epoch);
      if (epoch !== generation || !list?.keys?.length) return;
      list.keys.forEach(id => saved.add(id));
      if (list.loading) return;
      say('Saved VST3 effects are offline. Open each saved slot in Effects to load it.');
    } catch { say('Could not read local VST3 settings'); }
  };
  page.vstTracks = ids => {
    present = new Set([-1, ...ids.split(',').filter(Boolean).map(Number)]);
    bridge.control('tracks', [...present]);
    for (const track of slots.keys()) if (!present.has(track)) {
      detach(track);
      bridge.control('drop', track);
    }
  };
  page.vstLabel = track => {
    const s = slots.get(track);
    return s ? (s.bypass ? 'Off · ' : '') + s.name.slice(0, 14) : saved.has(track) ? 'VST3 · Load' : '+ VST3';
  };
  page.vstOpen = async track => {
    const epoch = generation;
    try {
      const action = await bridge.control('menu', track);
      if (generation !== epoch) return;
      const s = slots.get(track);
      if (action === 'loading') saved.add(track);
      if (action === 'remove') { saved.delete(track); detach(track); }
      if (s && (action === 'enable' || action === 'bypass')) {
        s.bypass = action === 'bypass';
        m._vst_toggle(s.slot, s.bypass ? 1 : 0);
      }
    } catch (e) { say(e.message); }
  };
}
