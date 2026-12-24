const { _electron: electron, expect } = require('@playwright/test');
const { WebSocketServer } = require('ws');
const { once } = require('node:events');
const fs = require('node:fs');
const path = require('node:path');
const zlib = require('node:zlib');
const assert = require('node:assert/strict');

// Supply HTML drag events explicitly; native dragTo is unreliable in Electron.
async function dragItem(page, source, destination) {
  const dataTransfer = await page.evaluateHandle(() => new DataTransfer());
  try {
    await source.dispatchEvent('dragstart', { dataTransfer });
    await destination.dispatchEvent('dragover', { dataTransfer });
    await destination.dispatchEvent('drop', { dataTransfer });
    await source.dispatchEvent('dragend', { dataTransfer });
  } finally { await dataTransfer.dispose(); }
}

(async () => {
  const root = path.resolve(__dirname, '..');
  const output = path.join(root, 'test-output');
  fs.mkdirSync(output, { recursive: true });
  const profile = fs.mkdtempSync(path.join(output, 'profile-'));
  const server = new WebSocketServer({ port: 0, host: '127.0.0.1' });
  await once(server, 'listening');
  const useConfig = process.env.IBA_TEST_USE_CONFIG === '1';
  const endpoint = 'ws://' + (useConfig ? 'localhost' : '127.0.0.1') + ':' + server.address().port + '/ws';
  if (useConfig) fs.writeFileSync(path.join(profile, 'application.properties'), 'ws-server=localhost\nws-port=' + server.address().port + '\n');
  const ip = '192.168.0.10';
  const values = [
    { name: 'Speed', type: 'REAL', offset: 0, memAddress: 'speed', readable: true, actualValue: '24', lastUpdateTime: Date.now() },
    { name: 'Enabled', type: 'BOOL', offset: 4, memAddress: 'enabled', readable: true, actualValue: 'true', lastUpdateTime: Date.now() },
    { name: 'Unreadable', type: 'REAL', offset: 8, memAddress: 'missing', readable: false }
  ];
  const session = { ip, name: 'Test PLC', connectionState: 'CONNECTED', connected: true, running: true,
    schemaHash: 'fixture-schema', observingHash: 'fixture-observing', observingList: [],
    dbList: [{ name: 'Conveyor', dbNumber: 1, values }] };
  const commands = [];
  const currentState = () => ({ identifier: 'current-state', data: {
    sessionManagerhash: 1, sessions: { [ip]: { sessionHash: session.schemaHash, connected: true, connectionState: 'CONNECTED' } },
    observing: { [ip]: session.observingHash }
  } });
  const send = (socket, message) => { if (socket.readyState === 1) socket.send(JSON.stringify(message)); };
  server.on('connection', socket => {
    socket.on('message', raw => {
      const command = JSON.parse(raw); commands.push(command);
      if (command.identifier === 'iba-connect') {
        send(socket, { identifier: 'latestSnapshot', clientUUID: command.clientUUID, data: { map: { sessions: { [ip]: session } } } });
        send(socket, currentState());
      }
      if (command.identifier === 'request-data') send(socket, {
        identifier: 'request-data', clientUUID: command.clientUUID, ip, dataType: command.type,
        encoding: command.type === 'session' ? 'gzip-base64' : undefined,
        data: command.type === 'session' ? zlib.gzipSync(JSON.stringify(session)).toString('base64') : session.observingList
      });
    });
  });
  const timer = setInterval(() => {
    const now = Date.now();
    for (const socket of server.clients) {
      send(socket, currentState());
      send(socket, { identifier: 'actual-values', data: { ip, actualValues: {
        speed: { value: 24 + 8 * Math.sin(now / 800), lastUpdateTime: now },
        enabled: { value: Math.floor(now / 1200) % 2 === 0, lastUpdateTime: now }
      } } });
    }
  }, 100);
  let application;
  try {
    const executablePath = process.env.IBA_TEST_EXE || require('electron');
    application = await electron.launch({ executablePath, args: [
      ...(process.env.IBA_TEST_EXE ? [] : [root]), ...(useConfig ? [] : ['--remote', '--endpoint=' + endpoint]), '--user-data=' + profile
    ], timeout: 30000 });
    const page = await application.firstWindow();
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await expect(page.getByText('PLC analyzer', { exact: true })).toBeVisible();
    await expect(page.getByText(ip, { exact: true }).first()).toBeVisible();
    await page.getByText(ip, { exact: true }).first().click();
    const expandDatabase = async () => {
      const toggle = page.getByRole('button', { name: /^(Expand|Collapse) Conveyor \(DB1\)$/ });
      await expect(toggle).toBeVisible();
      if (await toggle.getAttribute('aria-expanded') !== 'true') await toggle.click();
      await expect(page.getByRole('checkbox', { name: 'Select Speed', exact: true })).toBeVisible();
    };
    await expandDatabase();
    await expect(page.getByRole('checkbox', { name: 'Select Speed', exact: true })).toBeVisible();
    await expect(page.getByRole('checkbox', { name: 'Select Unreadable', exact: true })).toHaveCount(0);
    await page.getByRole('checkbox', { name: 'Select Speed', exact: true }).check();
    await page.getByRole('checkbox', { name: 'Select Enabled', exact: true }).check();
    // Selecting a value now creates its session group automatically.
    await expect(page.getByLabel('Move Speed', { exact: true })).toBeVisible();
    await dragItem(page, page.getByLabel('Drag Enabled to a group', { exact: true }), page.getByText(/^Group 192\.168\.0\.10/).first());
    await expect(page.getByLabel('Move Speed', { exact: true })).toBeVisible();
    await dragItem(page, page.getByLabel('Move Speed', { exact: true }), page.getByLabel('Drop here to create a subgroup', { exact: true }));
    await page.getByRole('button', { name: 'GRAPH', exact: true }).click();
    await expect(page.locator('.recharts-line-curve').first()).toBeVisible();
    await page.getByRole('button', { name: 'Add. book', exact: true }).click();
    await expandDatabase();
    const input = page.getByRole('textbox', { name: 'Value to download for Speed', exact: true });
    if (await input.count()) {
      await input.fill('invalid');
      await expect(page.getByRole('button', { name: 'Download value to Speed', exact: true })).toBeDisabled();
      await input.fill('12.5');
      await page.getByRole('button', { name: 'Download value to Speed', exact: true }).click();
      await expect.poll(() => commands.some(command => command.identifier === 'iba-update-value' && command.data.value === '12.5' && command.data.ip === ip)).toBe(true);
    }

    await page.getByRole('button', { name: 'Refresh session ' + ip, exact: true }).click();
    await expect.poll(() => commands.some(command => command.identifier === 'iba-refresh-session' && command.data.ip === ip)).toBe(true);
    await page.getByRole('button', { name: 'Upload session ' + ip + ' from device', exact: true }).click();
    await expect.poll(() => commands.some(command => command.identifier === 'request-data' && command.type === 'session')).toBe(true);
    await expandDatabase();
    await expect(page.getByRole('checkbox', { name: 'Select Speed', exact: true })).toBeVisible();
    await page.getByRole('button', { name: 'GRAPH', exact: true }).click();
    // Opening the graph tab mounts a fresh measurement window.
    await page.waitForTimeout(10500);
    await page.getByRole('button', { name: 'Pause graphs', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Play graphs', exact: true })).toBeVisible();
    await page.getByRole('checkbox', { name: 'Enable marker 1', exact: true }).check();
    await page.getByRole('checkbox', { name: 'Enable marker 2', exact: true }).check();
    await expect(page.getByText(/Δt:/).first()).toBeVisible();
    await expect(page.getByText(/M1: -?\d/).first()).toBeVisible();
    await page.screenshot({ path: path.join(output, 'iba-electron.png'), fullPage: true });
    assert.deepEqual(await page.evaluate(() => ({ require: typeof window.require, process: typeof window.process })), { require: 'undefined', process: 'undefined' });
    assert.equal(await page.evaluate(() => window.ibaDesktop.endpoint), endpoint);
    assert.deepEqual(errors, []);
    await page.getByRole('button', { name: 'Play graphs', exact: true }).click();
    await dragItem(page, page.getByLabel('Move Speed', { exact: true }), page.getByLabel('Drop here to create a subgroup', { exact: true }));
    await expect(page.getByText('Subgroup 1', { exact: true }).first()).toBeVisible();
    const cacheHost = await page.evaluate(() => window.ibaDesktop.cacheHost);
    await expect.poll(() => page.evaluate(host => new Promise((resolve, reject) => {
      const open = indexedDB.open('iba-session-cache', 1);
      open.onerror = () => reject(open.error);
      open.onsuccess = () => {
        const db = open.result;
        const request = db.transaction('hosts').objectStore('hosts').get([host, 'monitoring']);
        request.onsuccess = () => { const saved = typeof request.result === 'string' ? JSON.parse(request.result) : request.result; db.close(); resolve(saved?.groups?.some(group => group.objects.some(item => item.subgroupId === 'subgroup-3')) || false); };
        request.onerror = () => { db.close(); reject(request.error); };
      };
    }), cacheHost)).toBe(true);
    await page.reload();
    await expect(page.getByLabel('Move Speed', { exact: true })).toBeVisible();
    await expect(page.getByText('Subgroup 1', { exact: true }).first()).toBeVisible();
    console.log('IBA_ELECTRON_UI_OK: connection, data, selection, graph, marker values, pause, drag/drop, cache persistence, isolation, gzip session refresh');
  } catch (error) {
    if (application) {
      const page = await application.firstWindow().catch(() => null);
      if (page) { await page.screenshot({ path: path.join(output, 'failure.png') }).catch(() => {}); fs.writeFileSync(path.join(output, 'failure.txt'), await page.locator('body').innerText().catch(() => '')); }
    }
    throw error;
  } finally {
    if (application) await application.close();
    clearInterval(timer);
    for (const socket of server.clients) socket.terminate();
    await new Promise(resolve => server.close(resolve));
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
