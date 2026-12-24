const { contextBridge } = require('electron');
const argument = process.argv.find(arg => arg.startsWith('--iba-endpoint='));
const endpoint = argument ? argument.slice('--iba-endpoint='.length) : 'ws://localhost:9000/ws';
const url = new URL(endpoint);
// Reuse the pre-1.0.9 local cache without altering the network hostname or DNS resolution.
const cacheHost = ['localhost', 'localhost.'].includes(url.hostname)
  ? '127.0.0.1' + (url.port ? ':' + url.port : '') : url.host;
contextBridge.exposeInMainWorld('ibaDesktop', Object.freeze({
  endpoint, cacheHost
}));

