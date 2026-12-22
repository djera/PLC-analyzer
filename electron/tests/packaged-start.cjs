const { _electron: electron, expect } = require('@playwright/test');
const fs = require('node:fs');
const path = require('node:path');
const net = require('node:net');
const { once } = require('node:events');
const { probe } = require('../electron/core.cjs');
const assert = require('node:assert/strict');

(async () => {
  const listener = net.createServer().listen(0, '127.0.0.1');
  await once(listener, 'listening');
  const port = listener.address().port;
  await new Promise(resolve => listener.close(resolve));
  fs.mkdirSync('test-output', { recursive: true });
  const profile = fs.mkdtempSync(path.resolve('test-output', 'packaged-core-'));
  fs.writeFileSync(path.join(profile, 'application.properties'), 'ws-port=' + port + '\n');
  const executablePath = process.env.IBA_TEST_EXE || path.resolve('release/win-unpacked/PLC analyzer.exe');
  const application = await electron.launch({ executablePath, args: ['--user-data=' + profile], timeout: 30000 });
  try {
    assert.equal(await application.evaluate(({ app }) => app.getVersion()), require('../package.json').version);
    const page = await application.firstWindow();
    await expect(page.getByText('Connected', { exact: true })).toBeVisible();
    await expect(page.getByText('No open sessions.', { exact: true }).first()).toBeVisible();
    assert.equal(await probe('ws://127.0.0.1:' + port + '/ws'), true);
    console.log('Packaged app user data:', await application.evaluate(({ app }) => app.getPath('userData')));
    await page.screenshot({ path: 'test-output/packaged-core.png' });
  } finally { await application.close(); }
  assert.equal(await probe('ws://127.0.0.1:' + port + '/ws'), false);
  console.log('IBA_PACKAGED_CORE_OK: executable started bundled Java core, connected, and stopped its child on exit');
})().catch(error => { console.error(error); process.exitCode = 1; });
