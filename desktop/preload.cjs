const { contextBridge, ipcRenderer } = require('electron');
// Only accept audio. File paths, plug-ins and destinations are chosen in native dialogs.
if (process.platform === 'win32' && process.arch === 'x64' && process.isMainFrame) {
  contextBridge.exposeInMainWorld('deivoxVst3', {
    control: (action, key, rate, epoch) => ipcRenderer.invoke('insert:control', action, key, rate, epoch),
    send: msg => ipcRenderer.send("insert:audio", msg),
    listen: callback => { ipcRenderer.on("insert:reply", (_, data) => callback(data)); },
    exportWav: (bytes) => ipcRenderer.invoke('studio:export-wav', bytes)
  });
}
