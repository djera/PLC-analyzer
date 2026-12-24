const test = require('node:test');
const assert = require('node:assert/strict');
const { WebSocketServer } = require('ws');
const { once } = require('node:events');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { CoreSupervisor, readPort, readServer, normalizeEndpoint, probe } = require('../electron/core.cjs');

function configuration(properties, defaults = 'ws-server=localhost\nws-port=9000\n') {
  const output = path.resolve(__dirname, '../test-output');
  fs.mkdirSync(output, { recursive: true });
  const root = fs.mkdtempSync(path.join(output, 'configuration-'));
  const userData = path.join(root, 'profile');
  const resourcePath = path.join(root, 'resources');
  fs.mkdirSync(userData);
  fs.mkdirSync(path.join(resourcePath, 'core'), { recursive: true });
  fs.writeFileSync(path.join(resourcePath, 'core', 'application.properties'), defaults);
  if (properties !== undefined) fs.writeFileSync(path.join(userData, 'application.properties'), properties);
  return { userData, supervisor: new CoreSupervisor({ userData, resourcePath }) };
}

test('configuration and endpoint validation', () => {
  assert.equal(readPort('ws-port=9123\n'), 9123);
  assert.equal(readPort('# ws-port=10\n'), 9000);
  assert.throws(() => readPort('ws-port=99999'));
  assert.equal(normalizeEndpoint('ws://127.0.0.1:9000/ws'), 'ws://127.0.0.1:9000/ws');
  assert.throws(() => normalizeEndpoint('https://example.com'));
  assert.throws(() => normalizeEndpoint('ws://user:pass@example.com'));
  assert.equal(readServer('ws-port=9123\n'), 'localhost');
  assert.equal(readServer('# ws-server=ignored\nws-server=\n'), 'localhost');
  assert.equal(readServer('ws-server : BACKEND.example\r\n'), 'backend.example');
  assert.equal(readServer('ws-server=10.12.21.10\n'), '10.12.21.10');
  assert.equal(readServer('ws-server=2001:db8::1\n'), '[2001:db8::1]');
  assert.equal(readServer('ws-server=[2001:db8::1]\n'), '[2001:db8::1]');
  for (const host of ['ws://backend', 'backend:9000', 'user@backend', 'backend/ws', 'bad host', '[backend]'])
    assert.throws(() => readServer('ws-server=' + host), /Invalid ws-server/);
});

test('configured remote backend uses its host and port without requiring or starting Java', async () => {
  const { supervisor } = configuration('ws-server=203.0.113.17\nws-port=9123\n');
  assert.equal(await supervisor.start(), 'ws://203.0.113.17:9123/ws');
  assert.equal(supervisor.child, null);
  await supervisor.stop();
});

test('first launch copies backend settings and later launches preserve user settings', async () => {
  const defaults = 'ws-server=backend.example\nws-port=9234\n';
  const { supervisor, userData } = configuration(undefined, defaults);
  assert.equal(await supervisor.start(), 'ws://backend.example:9234/ws');
  const file = path.join(userData, 'application.properties');
  assert.equal(fs.readFileSync(file, 'utf8'), defaults);
  fs.writeFileSync(file, 'ws-server=other.example\nws-port=9345\n');
  assert.equal(await supervisor.start(), 'ws://other.example:9345/ws');
  assert.equal(supervisor.child, null);
});

test('explicit endpoint overrides configuration and remote mode respects the configured destination', async () => {
  const { supervisor } = configuration('ws-server=invalid/path\n');
  assert.equal(await supervisor.start({ endpoint: 'wss://override.example:9443/ws' }), 'wss://override.example:9443/ws');
  const { supervisor: remote } = configuration('ws-server=localhost\nws-port=9123\n');
  assert.equal(await remote.start({ remote: true }), 'ws://localhost:9123/ws');
  assert.equal(remote.child, null);
});

test('localhost and legacy configuration retain hostname resolution and reuse an existing core without owning it', async () => {
  const server = new WebSocketServer({ port: 0, host: '127.0.0.1' });
  await once(server, 'listening');
  server.on('connection', socket => socket.on('message', () => socket.send(JSON.stringify({ identifier: 'current-state' }))));
  try {
    for (const prefix of ['', 'ws-server=localhost\n']) {
      const { supervisor } = configuration(prefix + 'ws-port=' + server.address().port + '\n');
      const endpoint = await supervisor.start();
      assert.equal(endpoint, 'ws://localhost:' + server.address().port + '/ws');
      assert.equal(supervisor.child, null);
      await supervisor.stop();
      assert.equal(await probe(endpoint), true);
    }
  } finally { for (const client of server.clients) client.terminate(); await new Promise(resolve => server.close(resolve)); }
});
test('remote mode never owns or starts a core', async () => {
  const supervisor = new CoreSupervisor({ resourcePath: 'missing', userData: 'missing' });
  assert.equal(await supervisor.start({ remote: true, endpoint: 'ws://localhost:9999/ws' }), 'ws://localhost:9999/ws');
  assert.equal(supervisor.child, null);
  await supervisor.stop();
});

test('preload preserves the real hostname and IPv6 endpoint while sharing only the legacy localhost cache key', () => {
  const source = fs.readFileSync(path.resolve(__dirname, '../electron/preload.cjs'), 'utf8');
  for (const [endpoint, cacheHost] of [
    ['ws://localhost:9000/ws', '127.0.0.1:9000'],
    ['ws://[::1]:9123/ws', '[::1]:9123'],
    ['ws://backend.example:9234/ws', 'backend.example:9234']
  ]) {
    let exposed;
    vm.runInNewContext(source, {
      URL, process: { argv: ['--iba-endpoint=' + endpoint] },
      require: name => {
        assert.equal(name, 'electron');
        return { contextBridge: { exposeInMainWorld: (key, value) => { assert.equal(key, 'ibaDesktop'); exposed = value; } } };
      }
    });
    assert.equal(exposed.endpoint, endpoint);
    assert.equal(exposed.cacheHost, cacheHost);
    assert.equal(Object.isFrozen(exposed), true);
  }
});
test('probe accepts IBA protocol and does not close an existing server', async () => {
  const server = new WebSocketServer({ port: 0, host: '127.0.0.1' });
  await once(server, 'listening');
  server.on('connection', socket => socket.on('message', message => {
    const request = JSON.parse(message);
    assert.equal(request.identifier, 'iba-connect');
    socket.send(JSON.stringify({ identifier: 'current-state', data: { sessions: {} } }));
  }));
  try {
    const endpoint = 'ws://127.0.0.1:' + server.address().port + '/ws';
    assert.equal(await probe(endpoint), true);
    assert.equal(await probe(endpoint), true);
  } finally { for (const client of server.clients) client.terminate(); await new Promise(resolve => server.close(resolve)); }
});
test('probe rejects non-IBA WebSocket servers', async () => {
  const server = new WebSocketServer({ port: 0, host: '127.0.0.1' });
  await once(server, 'listening');
  server.on('connection', socket => socket.send('unrelated service'));
  try { assert.equal(await probe('ws://127.0.0.1:' + server.address().port, 100), false); }
  finally { for (const client of server.clients) client.terminate(); await new Promise(resolve => server.close(resolve)); }
});
