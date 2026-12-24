const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const net = require('node:net');
const { once } = require('node:events');
const { CoreSupervisor, probe } = require('../electron/core.cjs');

test('bundled core serves IPv4 and available IPv6; reused core survives; owned core stops', { timeout: 45000 }, async (t) => {
  const listener = net.createServer().listen(0, '127.0.0.1');
  await once(listener, 'listening');
  const port = listener.address().port;
  await new Promise(resolve => listener.close(resolve));
  const output = path.resolve('test-output');
  fs.mkdirSync(output, { recursive: true });
  const profile = fs.mkdtempSync(path.join(output, 'core-'));
  fs.writeFileSync(path.join(profile, 'application.properties'), 'ws-port=' + port + '\n');
  const resourcePath = process.env.IBA_TEST_RESOURCES || path.resolve('resources');
  const failures = [];
  const owner = new CoreSupervisor({ resourcePath, userData: profile, onFailure: error => failures.push(error) });
  const reuse = new CoreSupervisor({ resourcePath, userData: profile });
  let endpoint;
  try {
    endpoint = await owner.start();
    assert.ok(owner.child?.pid);
    assert.equal(await probe(endpoint), true);
    assert.equal(await probe('ws://127.0.0.1:' + port + '/ws'), true, 'IPv4 clients remain supported');
    const ipv6Listener = net.createServer();
    const ipv6Available = await new Promise(resolve => {
      ipv6Listener.once('error', () => resolve(false));
      ipv6Listener.listen(0, '::1', () => resolve(true));
    });
    if (ipv6Available) {
      await new Promise(resolve => ipv6Listener.close(resolve));
      assert.equal(await probe('ws://[::1]:' + port + '/ws'), true, 'IPv6 localhost clients reach the same core');
      t.diagnostic('Verified both 127.0.0.1 and ::1 against the bundled Java core');
    } else t.diagnostic('IPv6 loopback is unavailable on this host; verified IPv4');
    assert.equal(await reuse.start(), endpoint);
    assert.equal(reuse.child, null);
    await reuse.stop();
    assert.equal(await probe(endpoint), true, 'closing an attached UI must leave the existing core running');
  } finally { await reuse.stop(); await owner.stop(); }
  assert.equal(await probe(endpoint), false, 'owned child must stop');
  assert.deepEqual(failures, []);
});

