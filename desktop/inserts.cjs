const fs = require('node:fs/promises');
const path = require('node:path');
const { spawn } = require('node:child_process');
const { createHash, randomUUID } = require('node:crypto');
const { packagePath } = require('./effects.cjs');

function frame(op, id = 0, frames = 0, flags = 0, audio, midi) {
  const b = Buffer.alloc(16 + frames * 8 + (midi?.length || 0));
  [op, id, frames, flags | ((midi?.length || 0) >>> 1)].forEach((v, i) => b.writeUInt32LE(v, 4 * i));
  if (audio) b.set(audio, 16);
  if (midi) b.set(midi, 16 + frames * 8);
  return b;
}
function install({ app, dialog, ipcMain }, win, home) {
  const root = path.join(app.getPath('userData'), 'VST3');
  const exe = path.join(app.isPackaged ? process.resourcesPath : __dirname, 'native', 'DeivoxFX.exe');
  const streams = new Map();
  let project, busy = false;
  const trusted = e => !win.isDestroyed() && e.sender === win.webContents && e.senderFrame &&
    e.senderFrame === win.webContents.mainFrame && new URL(e.senderFrame.url).origin === home;
  const notify = msg => { if (!win.isDestroyed()) win.webContents.send('insert:reply', msg); };
  function close(id) {
    const s = streams.get(id);
    if (!s) return;
    streams.delete(id);
    if (!streams.size && !win.isDestroyed()) win.webContents.setBackgroundThrottling(true);
    s.child.stdin.end(frame(4));
    setTimeout(() => { if (s.child.exitCode == null) s.child.kill(); }, 2500).unref();
  }
  function reset() {
    project = null;
    for (const id of streams.keys()) close(id);
  }
  function launch(song, track, config, show) {
    if (project !== song || streams.has(track) || (song.tracks && !song.tracks.has(track))) return;
    if (streams.size >= 4) throw Error('Four VST3 inserts are active. Remove one before loading another.');
    const id = randomUUID();
    const child = spawn(exe, [config.instrument ? '--instrument' : '--insert', config.plugin, path.join(root, config.state), String(song.rate)],
      { windowsHide: true, stdio: ['pipe', 'pipe', 'ignore'] });
    const s = { id, child, ready: false, pending: 0 };
    streams.set(track, s);
    win.webContents.setBackgroundThrottling(false);
    let buffer = Buffer.alloc(0);
    function failed() {
      if (streams.get(track) !== s) return;
      close(track);
      notify({ epoch: song.epoch, id, track, error: 'VST3 stopped. Check the plug-in and its latency, then reopen the slot.' });
    }
    child.once('error', failed);
    child.once('close', failed);
    child.stdin.on('error', failed);
    const timeout = setTimeout(failed, 45000);
    child.once('close', () => clearTimeout(timeout));
    child.stdout.on('data', chunk => {
      if (streams.get(track) !== s) return;
      buffer = buffer.length ? Buffer.concat([buffer, chunk]) : chunk;
      while (buffer.length >= 16) {
        const op = buffer.readUInt32LE(), index = buffer.readUInt32LE(4), n = buffer.readUInt32LE(8);
        if (n > 4096 || ![0, 1, 2, 5].includes(op)) return failed();
        if (buffer.length < 16 + 8 * n) return;
        const data = buffer.subarray(16, 16 + 8 * n);
        buffer = buffer.subarray(16 + 8 * n);
        if (op === 0) {
          if (s.ready || index > 2047) return failed();
          clearTimeout(timeout);
          s.ready = true;
          notify({ epoch: song.epoch, id, track, latency: index, name: path.parse(config.plugin).name, instrument: !!config.instrument, bypass: config.bypass });
          if (show) child.stdin.write(frame(3));
        } else {
          s.pending--;
          notify({ id, track, op, index, data });
        }
      }
    });
  }
  function audio(e, msg) {
    if (!trusted(e)) return;
    const s = streams.get(msg?.track);
    if (!s?.ready || s.id !== msg.id) return;
    const { op, index, data, first, midi } = msg;
    if (midi && (!(midi instanceof Uint8Array) || midi.length % 4 || midi.length > 32768)) return;
    if (!(data instanceof Uint8Array) || !Number.isInteger(index) || index < 0 || index > 0xffffffff ||
        !data.length || data.length % 8 || (op === 1 ? data.length !== 1024 : op !== 2 || data.length > 32768)) return;
    if (s.pending >= 32 && op === 1) return;
    s.pending++;
    s.child.stdin.write(frame(op, index, data.length / 8, first ? 1 : 0, data, midi));
  }
  async function persist(song) {
    await fs.mkdir(root, { recursive: true });
    const tmp = song.file + '.' + randomUUID();
    await fs.writeFile(tmp, JSON.stringify(song.slots));
    await fs.rename(tmp, song.file);
  }
  async function control(e, action, key, rate, epoch) {
    if (!trusted(e)) return;
    if (action === 'song') {
      reset();
      if (!key || typeof key !== 'string' || !Number.isInteger(rate) || rate < 8000 || rate > 192000) return;
      const file = path.join(root, createHash('sha256').update(key).digest('hex') + '.json');
      const song = project = { file, rate, epoch, slots: {} };
      try { song.slots = JSON.parse(await fs.readFile(file, 'utf8')); }
      catch (err) { if (err.code !== 'ENOENT') throw err; }
      if (song === project) {
        const keys = Object.keys(song.slots).map(Number).filter(k => !song.tracks || song.tracks.has(k));
        if (keys.length) {
          const answer = await dialog.showMessageBox(win, {
            message: 'Load saved VST3 effects?',
            detail: 'These plug-ins will run with your user permissions. Only load trusted effects.\n' +
              keys.map(k => song.slots[k].plugin).join('\n'),
            buttons: ['Keep offline', 'Load effects'], defaultId: 0, cancelId: 0
          });
          if (project !== song) return;
          if (answer.response === 1) for (const key of keys) launch(song, key, song.slots[key], false);
          return { keys, loading: answer.response === 1 };
        }
      }
      return;
    }
    if (action === 'tracks' && project && Array.isArray(key)) {
      project.tracks = new Set([-1, ...key.filter(Number.isInteger)]);
      for (const track of streams.keys()) if (!project.tracks.has(track)) close(track);
      return;
    }
    if (!project || !Number.isInteger(key) || key < -1) return;
    const track = key, song = project, cfg = song.slots[track], s = streams.get(track);
    if (action === 'drop') { close(track); return; }
    if (busy || action !== 'menu') return;
    busy = true;
    try {
      if (cfg) {
        const buttons = s?.ready ? ['Open editor', cfg.bypass ? 'Enable' : 'Bypass', 'Remove', 'Cancel'] : ['Load saved effect', 'Remove', 'Cancel'];
        const choice = await dialog.showMessageBox(win, { message: path.parse(cfg.plugin).name,
          detail: s?.ready ? 'Live VST3 insert' : 'Run this saved effect with your user permissions?\n' + cfg.plugin,
          buttons, cancelId: buttons.length - 1, defaultId: buttons.length - 1 });
        if (song !== project) return;
        switch (buttons[choice.response]) {
          case 'Load saved effect': launch(song, track, cfg, true); return;
          case 'Open editor': s.child.stdin.write(frame(3)); return;
          case 'Remove':
            close(track);
            delete song.slots[track];
            await persist(song);
            return 'remove';
          case 'Bypass': case 'Enable':
            cfg.bypass = !cfg.bypass;
            await persist(song);
            return cfg.bypass ? 'bypass' : 'enable';
        }
        return;
      }
      if (Object.keys(song.slots).filter(k => !song.tracks || song.tracks.has(Number(k))).length >= 4) throw Error('Four VST3 slots are already assigned. Remove one to continue.');
      let instrument = false;
      if (rate === true) {
        const type = await dialog.showMessageBox(win, {
          message: 'Choose a VST3 for this strip', buttons: ['Instrument', 'Effect', 'Cancel'], cancelId: 2,
          detail: 'An instrument plays the MIDI notes in place of the built-in sound. An effect processes that sound.'
        });
        if (type.response === 2 || song !== project) return;
        instrument = type.response === 0;
      }
      const pick = await dialog.showOpenDialog(win, {
        title: 'Choose a VST3 plug-in. For bundles open Contents → x86_64-win.',
        defaultPath: path.join(process.env.CommonProgramFiles || 'C:\\Program Files\\Common Files', 'VST3'),
        properties: ['openFile'], filters: [{ name: 'Windows x64 VST3', extensions: ['vst3'] }]
      });
      if (pick.canceled || song !== project) return;
      const plugin = packagePath(pick.filePaths[0]);
      if (!/^[a-z]:\\.*\.vst3$/i.test(plugin)) throw Error('Select a local .vst3 effect.');
      const confirm = await dialog.showMessageBox(win, {
        message: 'Run this plug-in on the selected mixer strip?',
        detail: plugin + '\nOnly load trusted plug-ins. They run with your Windows user permissions.',
        buttons: ['Cancel', 'Load VST3'], cancelId: 0, defaultId: 0
      });
      if (confirm.response !== 1 || song !== project) return;
      const config = song.slots[track] = { plugin, instrument, state: randomUUID() + '.bin', bypass: false };
      await persist(song);
      launch(song, track, config, true);
      return 'loading';
    } finally { busy = false; }
  }
  ipcMain.handle('insert:control', control);
  ipcMain.on('insert:audio', audio);
  win.webContents.on('did-navigate', reset);
  win.once('closed', () => {
    reset();
    ipcMain.removeHandler('insert:control');
    ipcMain.removeListener('insert:audio', audio);
  });
  return (plugin, instrument = false) => launch(project, 1, { plugin, instrument, state: randomUUID() + '.bin', bypass: false }, false);
}
module.exports = { install, frame };
