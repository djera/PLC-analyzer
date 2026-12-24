import { readdir, readFile, writeFile, mkdir } from 'node:fs/promises';
import path from 'node:path';
import { createHash } from 'node:crypto';
const source = process.argv[2];
if (!source) throw new Error('Usage: npm run sync:iba -- <path to React IBA folder>');
const destination = path.resolve('src/iba');
const files = [];
async function visit(relative = '') {
  for (const entry of await readdir(path.join(source, relative), { withFileTypes: true })) {
    const name = path.join(relative, entry.name);
    if (entry.isDirectory()) { if (entry.name === 'assets') await visit(name); continue; }
    if (!/\.(js|mjs|css|svg|png)$/.test(name)) continue;
    const original = await readFile(path.join(source, name));
    let content = name.endsWith('.png') ? original : original.toString();
    if (name === 'index.js') {
      const adapter = content.indexOf('IBA.propTypes =');
      if (adapter < 0 || !content.includes('export default compose(withConnect, memo)(IBA);')) throw new Error('IBA export changed; review the desktop adapter');
      content = content.slice(0, adapter) + 'export default memo(IBA);\n';
      content = content.replaceAll('IBA monitoring data', 'PLC analyzer');
      content = content.split('\n').filter(line => !/^import .+ from ['"](?:axios|prop-types|react-redux|redux|reselect|\.\.\/Websocket\/selectors|\.\.\/CommLager\/utils)['"];/.test(line)).join('\n');
    }
    if (name === 'useIbaWebSocket.js') {
      const setting = 'process.env.REACT_APP_IBA_LOCALHOST?.trim()';
      if (!content.includes(setting)) throw new Error('WebSocket endpoint changed; review the desktop adapter');
      content = content.replaceAll(setting, '(window.ibaDesktop?.endpoint || process.env.REACT_APP_IBA_LOCALHOST?.trim())');
      if (!content.includes('readSessionCache(endpoint.host,') || !content.includes('writeSessionCache(endpoint.host,'))
        throw new Error('Session cache addressing changed; review the desktop adapter');
      content = content.replaceAll('readSessionCache(endpoint.host,', 'readSessionCache((window.ibaDesktop?.cacheHost || endpoint.host),');
      content = content.replaceAll('writeSessionCache(endpoint.host,', 'writeSessionCache((window.ibaDesktop?.cacheHost || endpoint.host),');
    }
    await mkdir(path.dirname(path.join(destination, name)), { recursive: true });
    await writeFile(path.join(destination, name), content);
    files.push({ path: name.replaceAll('\\', '/'), sha256: createHash('sha256').update(original).digest('hex') });
  }
}
await visit();
await writeFile('react-baseline.json', JSON.stringify({ source: path.resolve(source), captured: new Date().toISOString(), files }, null, 2));
console.log('Synchronized', files.length, 'IBA source files with desktop shell, endpoint and cache adapters.');

