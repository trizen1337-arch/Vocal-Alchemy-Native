const { app, BrowserWindow, session, dialog, shell } = require('electron');
const path = require('node:path');
const home = 'https://deivox.risingsunresell.workers.dev';
function trusted(url) {
  try { return new URL(url).origin === home; } catch { return false; }
}
const smoke = process.argv.includes('--smoke-test');
let win;
function openStudio() {
  win = new BrowserWindow({
    width: 1360, height: 900, minWidth: 720, minHeight: 480,
    title: 'Deivox', backgroundColor: '#090C15', icon: path.join(__dirname, 'icon.png'),
    show: !smoke, webPreferences: { sandbox: true, contextIsolation: true, nodeIntegration: false }
  });
  const wc = win.webContents;
  for (const name of ['will-navigate', 'will-redirect']) wc.on(name, (e, url) => { if (!trusted(url)) e.preventDefault(); });
  wc.setWindowOpenHandler(({ url }) => {
    if (trusted(url)) shell.openExternal(url).catch(() => {});
    return { action: 'deny' };
  });
  win.on('closed', () => { win = null; });
  if (smoke) {
    wc.loadURL('about:blank').then(async () => {
      const isolated = await wc.executeJavaScript('typeof require === "undefined" && typeof process === "undefined"');
      app.exit(isolated && trusted(home) && !trusted(home + '.example.org') ? 0 : 2);
    }).catch(() => app.exit(1));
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
  session.defaultSession.setPermissionCheckHandler((wc, permission, origin, details) =>
    wc === win?.webContents && trusted(origin) && permission === 'media' && details.mediaType === 'audio');
  session.defaultSession.setPermissionRequestHandler(async (wc, permission, done, details) => {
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
