const { app, BrowserWindow, session, dialog, shell } = require('electron');
const path = require('node:path');
// The owner's acceptance copy is packed with a `deivoxHome` of its own (founder-build.yml); nobody else's has one.
const home = require('./package.json').deivoxHome || 'https://deivox.risingsunresell.workers.dev';
function trusted(url) {
  try { return new URL(url).origin === home; } catch { return false; }
}
const smoke = process.argv.includes('--smoke-test');
const projectSmoke = smoke && process.env.DEIVOX_PROJECT_SMOKE;
if (projectSmoke) app.setPath('userData', process.env.DEIVOX_PROJECT_SMOKE_PROFILE);
let win;
function openStudio() {
  const effects = process.platform === 'win32' && process.arch === 'x64' &&
    require('node:fs').existsSync(path.join(app.isPackaged ? process.resourcesPath : __dirname, 'native', 'DeivoxFX.exe'));
  win = new BrowserWindow({
    width: 1360, height: 900, minWidth: 720, minHeight: 480,
    title: 'Deivox', backgroundColor: '#090C15', icon: path.join(__dirname, 'icon.png'),
    show: !smoke, webPreferences: { ...(effects && { preload: path.join(__dirname, 'preload.cjs') }), sandbox: true, contextIsolation: true, nodeIntegration: false }
  });
  if (effects) require('./effects.cjs').install(require('electron'), win, home);
  const testInsert = effects && require("./inserts.cjs").install(require("electron"), win, home);
  const wc = win.webContents;
  for (const name of ['will-navigate', 'will-redirect']) wc.on(name, (e, url) => { if (!trusted(url)) e.preventDefault(); });
  wc.setWindowOpenHandler(({ url }) => {
    if (trusted(url) || googleAuthorization(url)) shell.openExternal(url).catch(() => {});
    return { action: 'deny' };
  });
  win.on('closed', () => { win = null; });
  if (smoke) {
    setTimeout(() => app.exit(3), 90000);
    wc.loadURL(home + '/studio').then(async () => {
      const ready = await wc.executeJavaScript(`(async () => {
        const { room } = await import('/js/studio/room.js');
        for (let i=0; i<300 && !room.ready && !room.failed; i++) await new Promise(r=>setTimeout(r,200));
        return (!${effects} || typeof window.deivoxVst3?.exportWav === 'function' && typeof room.host.m._vst_attach === 'function') && typeof require === 'undefined' && typeof process === 'undefined' && crossOriginIsolated &&
            !!document.querySelector('#studio.on canvas') && room.ready;
      })()`);
      if (ready && testInsert && !app.isPackaged) await require('./insert-smoke.cjs')(wc, testInsert);
      if (ready && projectSmoke) await wc.executeJavaScript(`(async () => {
        const { room } = await import('/js/studio/room.js');
        const store = room.host.store, root = '/Documents/VocalAlchemyAlpha', title = 'REL-001 private song';
        const projectFolder = () => {
          const matches = store.list(root).filter(name => name.startsWith(title + ' '));
          if (matches.length !== 1) throw new Error('Expected one private project, found ' + matches.length);
          return matches[0];
        };
        const wait = async () => {
          for (let i = 0; i < 200 && room.controls.state() !== 'song'; i++) await new Promise(r => setTimeout(r, 100));
          if (room.controls.state() !== 'song') throw new Error('Project did not open');
        };
        if (${JSON.stringify(projectSmoke)} === 'write') {
          if (store.list(root).some(name => name.startsWith(title + ' '))) throw new Error('Project smoke profile already contains the fixture');
          room.controls.newSong(title, null, null, false, null);
          await wait();
          await store.saveAll();
        } else {
          if (!room.controls.openSong(projectFolder())) throw new Error('Could not reopen the saved project');
          await wait();
        }
        const manifest = root + '/' + projectFolder() + '/project.json';
        await store.need(manifest);
        const project = JSON.parse(new TextDecoder().decode(await store.bytes(manifest)));
        if (!project.name.startsWith(title + ' ') || !project.tracks.length) throw new Error('Editable project manifest is unavailable');
      })()`);
      app.exit(ready && trusted(home) && !trusted(home + '.example.org') ? 0 : 2);
    }).catch(error => {
      console.error(error);
      if (projectSmoke) {
        try { require('node:fs').writeFileSync(path.join(app.getPath('userData'), 'project-smoke-error.txt'), String(error.stack || error)); }
        catch (writeError) { console.error(writeError); }
      }
      app.exit(1);
    });
    return;
  }
  async function load() {
    try { await wc.loadURL(home + '/studio'); }
    catch {
      if (!wc.isDestroyed() && !wc.isLoading()) {
        const { response } = await dialog.showMessageBox(win, { message: 'Deivox could not connect. Check your connection and try again.', buttons: ['Retry', 'Close'] });
        if (!wc.isDestroyed()) response === 0 ? load() : win.close();
      }
    }
  }
  load();
}
app.whenReady().then(() => {
  const ses = session.defaultSession;
  const root = app.isPackaged ? path.join(process.resourcesPath, 'site') : path.join(__dirname, '../web/public');
  ses.protocol.handle('https', require('./assets.cjs')(root, home, req =>
    smoke ? new Response('{}', {status: 401}) : ses.fetch(req, { bypassCustomProtocolHandlers: true })));
  session.defaultSession.setPermissionCheckHandler((wc, permission, origin, details) =>
    wc === win?.webContents && trusted(origin) && ((permission === 'media' && details.mediaType === 'audio') || permission === 'midi'));
  session.defaultSession.setPermissionRequestHandler(async (wc, permission, done, details) => {
    if (permission === 'midi' && win && wc === win.webContents && trusted(wc.getURL()) && trusted(details.requestingUrl)) {
      const result = await dialog.showMessageBox(win, { message: 'Allow Studio to receive MIDI keyboard notes?', buttons: ['Allow', 'Cancel'], cancelId: 1 });
      return done(result.response === 0 && !wc.isDestroyed() && trusted(wc.getURL()));
    }
    if (!win || wc !== win.webContents || !trusted(wc.getURL()) || !trusted(details.requestingUrl) ||
        permission !== 'media' || details.mediaTypes?.join() !== 'audio') return done(false);
    try {
      const { response } = await dialog.showMessageBox(win, { message: 'Allow Deivox to record from your microphone?', buttons: ['Allow', 'Cancel'], cancelId: 1, defaultId: 1 });
      done(response === 0 && !wc.isDestroyed() && trusted(wc.getURL()));
    } catch { done(false); }
  });
  openStudio();
  app.on('activate', () => { if (!win) openStudio(); });
});
app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });

function googleAuthorization(value) {
  try { const url = new URL(value); return url.origin === 'https://accounts.google.com' && url.pathname === '/o/oauth2/v2/auth'; }
  catch { return false; }
}
