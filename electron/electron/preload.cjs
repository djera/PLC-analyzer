const { contextBridge } = require('electron');
const argument = process.argv.find(arg => arg.startsWith('--iba-endpoint='));
contextBridge.exposeInMainWorld('ibaDesktop', Object.freeze({
  endpoint: argument ? argument.slice('--iba-endpoint='.length) : 'ws://127.0.0.1:9000/ws'
}));

