const test = require('node:test');
const assert = require('node:assert/strict');
const { WebSocketServer } = require('ws');
const { once } = require('node:events');
const { CoreSupervisor, readPort, normalizeEndpoint, probe } = require('../electron/core.cjs');

test('configuration and endpoint validation', () => {
  assert.equal(readPort('ws-port=9123\n'), 9123);
  assert.equal(readPort('# ws-port=10\n'), 9000);
  assert.throws(() => readPort('ws-port=99999'));
  assert.equal(normalizeEndpoint('ws://127.0.0.1:9000/ws'), 'ws://127.0.0.1:9000/ws');
  assert.throws(() => normalizeEndpoint('https://example.com'));
  assert.throws(() => normalizeEndpoint('ws://user:pass@example.com'));
});
test('remote mode never owns or starts a core', async () => {
  const supervisor = new CoreSupervisor({ resourcePath: 'missing', userData: 'missing' });
  assert.equal(await supervisor.start({ remote: true, endpoint: 'ws://localhost:9999/ws' }), 'ws://localhost:9999/ws');
  assert.equal(supervisor.child, null);
  await supervisor.stop();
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
