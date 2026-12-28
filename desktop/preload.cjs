const { contextBridge, ipcRenderer } = require('electron');
// Only accept audio. File paths, plug-ins and destinations are chosen in native dialogs.
if (process.platform === 'win32' && process.arch === 'x64' && process.isMainFrame) {
  contextBridge.exposeInMainWorld('deivoxVst3', {
    exportWav: (bytes) => ipcRenderer.invoke('studio:export-wav', bytes)
  });
}
