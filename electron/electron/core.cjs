const fs = require('node:fs');
const path = require('node:path');
const { spawn } = require('node:child_process');
const WebSocket = require('ws');

function readPort(properties) {
  const match = properties.match(/^\s*ws-port\s*[=:]\s*(\d+)\s*$/m);
  const port = match ? Number(match[1]) : 9000;
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('Invalid ws-port in application.properties');
  return port;
}
function normalizeEndpoint(value) {
  const url = new URL(value);
  if (!['ws:', 'wss:'].includes(url.protocol) || url.username || url.password) throw new Error('Endpoint must be a ws:// or wss:// URL without embedded credentials');
  return url.toString();
}
function probe(endpoint, timeout = 1200) {
  return new Promise(resolve => {
    const ws = new WebSocket(endpoint, { handshakeTimeout: timeout });
    let finished = false;
    const done = value => { if (finished) return; finished = true; clearTimeout(timer); ws.on('error', () => {}); ws.terminate(); resolve(value); };
    const timer = setTimeout(() => done(false), timeout);
    ws.on('error', () => done(false));
    ws.on('open', () => ws.send(JSON.stringify({ identifier: 'iba-connect', clientUUID: 'iba-electron-probe', data: { currentSchema: 0 } })));
    ws.on('message', payload => { try { const message = JSON.parse(payload); if (['current-state', 'latestSnapshot'].includes(message.identifier)) done(true); } catch {} });
  });
}
class CoreSupervisor {
  constructor({ resourcePath, userData, onFailure = () => {} }) {
    this.resourcePath = resourcePath; this.userData = userData; this.onFailure = onFailure;
    this.child = null; this.stopping = false;
  }
  async start({ remote = false, endpoint } = {}) {
    if (remote || endpoint) return normalizeEndpoint(endpoint || 'ws://127.0.0.1:9000/ws');
    const bundledConfig = path.join(this.resourcePath, 'core', 'application.properties');
    const config = path.join(this.userData, 'application.properties');
    fs.mkdirSync(this.userData, { recursive: true });
    if (!fs.existsSync(config)) fs.copyFileSync(bundledConfig, config);
    const port = readPort(fs.readFileSync(config, 'utf8'));
    const target = 'ws://127.0.0.1:' + port + '/ws';
    if (await probe(target)) return target;
    const java = path.join(this.resourcePath, 'runtime', 'bin', process.platform === 'win32' ? 'java.exe' : 'java');
    const jar = path.join(this.resourcePath, 'core', 'iba-core.jar');
    if (!fs.existsSync(java) || !fs.existsSync(jar)) throw new Error('Bundled core/runtime missing. Run scripts/prepare-core.ps1 before launching.');
    const logs = path.join(this.userData, 'logs'); fs.mkdirSync(logs, { recursive: true });
    const fd = fs.openSync(path.join(logs, 'core.log'), 'a');
    try {
      // The unchanged Java 8 core snapshots UUID fields reflectively.
      // Java 21 needs this narrowly scoped compatibility opening.
      this.child = spawn(java, ['--add-opens=java.base/java.util=ALL-UNNAMED', '-jar', jar], {
        // PublicKeyLoader resolves resources/keys from the application folder.
        cwd: path.dirname(this.resourcePath), env: { ...process.env, PROPERTIES: config, EXPLORE_SIGNAL_NODE: process.execPath,
          EXPLORE_SIGNAL_RENDERER: fs.existsSync(path.join(this.resourcePath, 'core', 'exploreSignal.cjs'))
            ? path.join(this.resourcePath, 'core', 'exploreSignal.cjs')
            : path.join(__dirname, '..', 'renderer', 'exploreSignal.cjs') },
        windowsHide: true, stdio: ['ignore', fd, fd]
      });
    } finally { fs.closeSync(fd); }
    let failure;
    this.child.once('error', error => { failure = error; });
    this.child.once('exit', (code, signal) => {
      failure ||= new Error('IBA core exited (' + (code ?? signal) + '). See ' + path.join(logs, 'core.log'));
      if (this.ready && !this.stopping) this.onFailure(failure);
    });
    for (let attempt = 0; attempt < 40; attempt++) {
      if (failure) throw failure;
      if (await probe(target, 500)) {
        // A port conflict must not be mistaken for a healthy owned child.
        if (failure) throw failure;
        this.ready = true; return target;
      }
      await new Promise(resolve => setTimeout(resolve, 250));
    }
    throw new Error('Core did not become ready. See ' + path.join(logs, 'core.log'));
  }
  async stop() {
    this.stopping = true;
    const child = this.child;
    if (!child || child.exitCode !== null || child.signalCode !== null) return;
    await new Promise(resolve => {
      const timeout = setTimeout(() => { child.kill('SIGKILL'); resolve(); }, 3000);
      child.once('exit', () => { clearTimeout(timeout); resolve(); });
      child.kill();
    });
    this.child = null;
  }
}
module.exports = { CoreSupervisor, readPort, normalizeEndpoint, probe };
