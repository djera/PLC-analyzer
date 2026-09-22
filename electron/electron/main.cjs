const { app, BrowserWindow, dialog, session } = require('electron');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const { CoreSupervisor } = require('./core.cjs');

const arg = name => process.argv.find(value => value.startsWith(name + '='))?.slice(name.length + 1);
if (arg('--user-data')) app.setPath('userData', path.resolve(arg('--user-data')));
let supervisor, quitting = false, mainWindow;
if (!app.requestSingleInstanceLock()) { app.quit(); }
else {
  app.on('second-instance', () => { if (mainWindow) { if (mainWindow.isMinimized()) mainWindow.restore(); mainWindow.show(); mainWindow.focus(); } });
  app.whenReady().then(async () => {
    supervisor = new CoreSupervisor({
      resourcePath: app.isPackaged ? process.resourcesPath : path.join(__dirname, '..', 'resources'),
      userData: app.getPath('userData'),
      onFailure: error => dialog.showErrorBox('PLC analyzer core stopped', error.message)
    });
    const endpoint = await supervisor.start({ remote: process.argv.includes('--remote'), endpoint: arg('--endpoint') });
    const endpointOrigin = new URL(endpoint).origin;
    const apiUrl = new URL(endpoint);
    apiUrl.protocol = apiUrl.protocol === 'wss:' ? 'https:' : 'http:';
    const apiOrigin = apiUrl.origin;
    session.defaultSession.setPermissionRequestHandler((_contents, _permission, callback) => callback(false));
    session.defaultSession.setPermissionCheckHandler(() => false);
    session.defaultSession.webRequest.onHeadersReceived((details, callback) => callback({
      responseHeaders: { ...details.responseHeaders, 'Content-Security-Policy': [
        "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self' data:; connect-src " + endpointOrigin + " " + apiOrigin + "; object-src 'none'; base-uri 'none'; frame-src 'none'"
      ] }
    }));
    const entry = path.join(__dirname, '..', 'renderer', 'index.html');
    mainWindow = new BrowserWindow({
      width: 1600, height: 1000, minWidth: 1050, minHeight: 650, title: 'PLC analyzer',
      backgroundColor: '#11161e', show: false, autoHideMenuBar: true,
      webPreferences: { preload: path.join(__dirname, 'preload.cjs'), contextIsolation: true, nodeIntegration: false, sandbox: true,
        additionalArguments: ['--iba-endpoint=' + endpoint] }
    });
    mainWindow.removeMenu();
    mainWindow.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
    mainWindow.webContents.on('will-navigate', (event, url) => { if (url !== pathToFileURL(entry).href) event.preventDefault(); });
    mainWindow.once('ready-to-show', () => mainWindow.show());
    mainWindow.webContents.on('render-process-gone', (_event, details) => {
      if (!quitting) dialog.showErrorBox('PLC analyzer renderer stopped', details.reason + '. Restart the application.');
    });
    await mainWindow.loadFile(entry);
  }).catch(async error => {
    await supervisor?.stop();
    dialog.showErrorBox('Unable to start PLC analyzer', error.message);
    app.exit(1);
  });
  app.on('window-all-closed', () => app.quit());
  app.on('before-quit', event => {
    if (quitting) return;
    event.preventDefault(); quitting = true;
    Promise.resolve(supervisor?.stop()).finally(() => app.quit());
  });
}

