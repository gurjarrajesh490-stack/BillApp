const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('khatabillDesktop', {
  loadStore: () => ipcRenderer.invoke('store:load'),
  saveStore: (data) => ipcRenderer.invoke('store:save', data),
  saveTextFile: (defaultFileName, content, filters) =>
    ipcRenderer.invoke('file:saveText', { defaultFileName, content, filters }),
  openBackupFile: () => ipcRenderer.invoke('file:openBackup'),
  printPage: () => ipcRenderer.invoke('print:current'),
  savePdf: (defaultFileName) => ipcRenderer.invoke('print:savePdf', { defaultFileName }),
  openExternal: (url) => ipcRenderer.invoke('external:open', url)
});
