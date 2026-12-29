const fs = require('node:fs/promises');
const path = require('node:path');
const { spawn } = require('node:child_process');

const limit = 128 * 1024 * 1024;
function isWav(bytes) {
  return bytes instanceof Uint8Array && bytes.byteLength >= 44 && bytes.byteLength <= limit &&
    Buffer.from(bytes.subarray(0, 4)).toString() === 'RIFF' &&
    Buffer.from(bytes.subarray(8, 12)).toString() === 'WAVE';
}

// Modern Windows VST3s are folders. The native picker selects the inner
// Contents/x86_64-win/Name.vst3 binary, but JUCE expects the package root.
function packagePath(file) {
  const bundle = path.dirname(path.dirname(path.dirname(file)));
  return /\.vst3$/i.test(bundle) && /[\\/]Contents[\\/]x86_64-win[\\/]/i.test(file) ? bundle : file;
}

function install({ app, dialog, ipcMain, Menu }, win, home) {
  const root = app.isPackaged ? process.resourcesPath : __dirname;
  const host = path.join(root, 'native', 'DeivoxFX.exe');
  let busy = false, child;
  win.once('closed', () => child?.kill());
  async function processAudio(bytes) {
    if (busy || win.isDestroyed()) return false;
    busy = true;
    let dir;
    try {
      let input;
      if (bytes) {
        const { response } = await dialog.showMessageBox(win, {
          message: 'Export WAV', detail: 'VST3 renders a separate copy. Your project stays unchanged.',
          buttons: ['Save WAV', 'Apply VST3 effect…', 'Cancel'], cancelId: 2
        });
        if (response !== 1) return response === 2;
      } else {
        const choice = await dialog.showOpenDialog(win, { title: 'Choose a WAV to process', filters: [{ name: 'Wave audio', extensions: ['wav'] }] });
        if (choice.canceled) return true;
        input = choice.filePaths[0];
      }
      const pick = await dialog.showOpenDialog(win, {
        title: 'Choose a trusted VST3 effect. For bundles open Contents → x86_64-win.',
        defaultPath: path.join(process.env.CommonProgramFiles || 'C:\\Program Files\\Common Files', 'VST3'),
        properties: ['openFile', 'dontAddToRecent'],
        filters: [{ name: 'Windows x64 VST3 effect', extensions: ['vst3'] }]
      });
      if (pick.canceled) return true;
      const plugin = packagePath(pick.filePaths[0]);
      if (!/\.vst3$/i.test(plugin) || !/^[a-z]:\\/i.test(plugin)) throw Error('Select a local .vst3 effect.');
      const confirm = await dialog.showMessageBox(win, {
        message: 'Run this VST3 on your computer?', detail: plugin + '\nOnly open installed plug-ins from developers you trust. Plug-ins run with your user permissions.',
        buttons: ['Cancel', 'Open effect'], cancelId: 0, defaultId: 0
      });
      if (confirm.response !== 1 || win.isDestroyed()) return true;
      dir = await fs.mkdtemp(path.join(app.getPath('temp'), 'deivox-fx-'));
      const output = path.join(dir, 'render.wav');
      if (bytes) {
        input = path.join(dir, 'source.wav');
        await fs.writeFile(input, bytes, { flag: 'wx' });
      }
      if (win.isDestroyed()) return true;
      const code = await new Promise((resolve, reject) => {
        child = spawn(host, [input, output, plugin], { stdio: 'ignore' });
        child.once('error', reject);
        child.once('close', resolve);
      });
      child = null;
      if (code === 1 || win.isDestroyed()) return true;
      if (code !== 0) throw Error(code === 2 ? 'Use a mono or stereo WAV up to 30 minutes and a Windows x64 stereo VST3 effect.' : 'The effect stopped or could not render. The original audio is safe.');
      const save = await dialog.showSaveDialog(win, {
        title: 'Save processed copy, then import it as audio in Studio',
        defaultPath: path.join(app.getPath('music'), path.parse(plugin).name + ' - processed.wav'),
        filters: [{ name: 'Wave audio', extensions: ['wav'] }]
      });
      if (!save.canceled) {
        // Never overwrite an existing recording, including hard links to it.
        await fs.copyFile(output, save.filePath, fs.constants.COPYFILE_EXCL);
      }
      return true;
    } catch (e) {
      if (!win.isDestroyed()) await dialog.showMessageBox(win, { type: 'error', message: 'VST3', detail: e.code === 'EEXIST' ? 'Choose a new filename on your next render. The existing file was preserved.' : e.message });
      return true;
    } finally {
      if (dir) await fs.rm(dir, { recursive: true, force: true, maxRetries: 3 }).catch(() => {});
      busy = false;
    }
  }
  ipcMain.handle('studio:export-wav', (event, bytes) => {
    if (win.isDestroyed() || event.sender !== win.webContents || event.senderFrame !== win.webContents.mainFrame ||
        new URL(event.senderFrame.url).origin !== home || !isWav(bytes)) return false;
    return processAudio(bytes);
  });
  win.once('closed', () => ipcMain.removeHandler('studio:export-wav'));
  const menu = Menu.getApplicationMenu() || Menu.buildFromTemplate([{ role: 'fileMenu' }, { role: 'editMenu' }, { role: 'viewMenu' }]);
  menu.append(new (require('electron').MenuItem)({ label: 'VST3', submenu: [
    { label: 'Process a WAV…', click: () => processAudio() },
    { label: 'Close active effect', click: () => child?.kill() }
  ] }));
  Menu.setApplicationMenu(menu);
}
module.exports = { install, isWav, packagePath };
