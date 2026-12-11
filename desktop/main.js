const { app, BrowserWindow, ipcMain, dialog, shell, Menu } = require('electron');
const path = require('path');
const fs = require('fs');

const MAX_IMPORT_BYTES = 15 * 1024 * 1024; // 15 MB safety cap

function getStorePath() {
  return path.join(app.getPath('userData'), 'khatabill_desktop_store.json');
}

function createWindow() {
  const iconPath = path.join(__dirname, 'icon.png');
  const win = new BrowserWindow({
    width: 1280,
    height: 820,
    minWidth: 960,
    minHeight: 640,
    title: 'KhataBill Desktop — GST Billing & Accounting',
    icon: fs.existsSync(iconPath) ? iconPath : undefined,
    backgroundColor: '#0F172A',
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      devTools: !app.isPackaged
    }
  });

  Menu.setApplicationMenu(null);
  win.loadFile(path.join(__dirname, 'index.html'));

  // Prevent navigation to untrusted external URLs inside the Electron window
  win.webContents.on('will-navigate', (event, url) => {
    if (!url.startsWith('file://')) {
      event.preventDefault();
    }
  });

  win.webContents.setWindowOpenHandler(({ url }) => {
    if (isAllowedExternalUrl(url)) {
      shell.openExternal(url);
    }
    return { action: 'deny' };
  });
}

function isAllowedExternalUrl(rawUrl) {
  if (typeof rawUrl !== 'string') return false;
  try {
    const parsed = new URL(rawUrl);
    return parsed.protocol === 'https:' || parsed.protocol === 'mailto:';
  } catch {
    return false;
  }
}

ipcMain.handle('store:load', async () => {
  try {
    const filePath = getStorePath();
    if (!fs.existsSync(filePath)) return null;
    const raw = fs.readFileSync(filePath, 'utf8');
    return JSON.parse(raw);
  } catch {
    return null;
  }
});

ipcMain.handle('store:save', async (_event, payload) => {
  if (!payload || typeof payload !== 'object') return false;
  const filePath = getStorePath();
  const tmpPath = `${filePath}.tmp`;
  fs.writeFileSync(tmpPath, JSON.stringify(payload, null, 2), 'utf8');
  fs.renameSync(tmpPath, filePath);
  return true;
});

ipcMain.handle('file:saveText', async (event, { defaultFileName, content, filters }) => {
  if (typeof content !== 'string') return { saved: false };
  const safeName = String(defaultFileName || 'KhataBill_Export.txt')
    .replace(/[^A-Za-z0-9._-]/g, '_')
    .slice(0, 120);
  const win = BrowserWindow.fromWebContents(event.sender);
  const { canceled, filePath } = await dialog.showSaveDialog(win, {
    title: 'Save KhataBill Export',
    defaultPath: path.join(app.getPath('documents'), safeName),
    filters: Array.isArray(filters) && filters.length > 0
      ? filters
      : [{ name: 'All Files', extensions: ['*'] }]
  });
  if (canceled || !filePath) return { saved: false };
  fs.writeFileSync(filePath, content, 'utf8');
  return { saved: true, filePath };
});

ipcMain.handle('file:openBackup', async (event) => {
  const win = BrowserWindow.fromWebContents(event.sender);
  const { canceled, filePaths } = await dialog.showOpenDialog(win, {
    title: 'Import KhataBill JSON Backup (from Android or Desktop)',
    properties: ['openFile'],
    filters: [
      { name: 'KhataBill Backup (JSON)', extensions: ['json'] },
      { name: 'All Files', extensions: ['*'] }
    ]
  });
  if (canceled || !filePaths || filePaths.length === 0) return { canceled: true };
  const stat = fs.statSync(filePaths[0]);
  if (stat.size > MAX_IMPORT_BYTES) {
    throw new Error('Selected backup file is too large (max 15 MB).');
  }
  const content = fs.readFileSync(filePaths[0], 'utf8');
  return { canceled: false, content, fileName: path.basename(filePaths[0]) };
});

ipcMain.handle('print:current', async (event) => {
  const win = BrowserWindow.fromWebContents(event.sender);
  if (!win) return false;
  win.webContents.print({ silent: false, printBackground: true });
  return true;
});

ipcMain.handle('print:savePdf', async (event, { defaultFileName }) => {
  const win = BrowserWindow.fromWebContents(event.sender);
  if (!win) return { saved: false };
  const safeName = String(defaultFileName || 'KhataBill_Invoice.pdf')
    .replace(/[^A-Za-z0-9._-]/g, '_')
    .slice(0, 120);
  const { canceled, filePath } = await dialog.showSaveDialog(win, {
    title: 'Save Invoice as PDF',
    defaultPath: path.join(app.getPath('documents'), safeName),
    filters: [{ name: 'PDF Document', extensions: ['pdf'] }]
  });
  if (canceled || !filePath) return { saved: false };
  const pdfData = await win.webContents.printToPDF({
    pageSize: 'A4',
    printBackground: true,
    margins: { top: 0.4, bottom: 0.4, left: 0.4, right: 0.4 }
  });
  fs.writeFileSync(filePath, pdfData);
  return { saved: true, filePath };
});

ipcMain.handle('external:open', async (_event, rawUrl) => {
  if (!isAllowedExternalUrl(rawUrl)) return false;
  await shell.openExternal(rawUrl);
  return true;
});

app.whenReady().then(() => {
  createWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
