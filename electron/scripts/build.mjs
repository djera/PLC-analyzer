import { build } from 'esbuild';
import { mkdir, writeFile } from 'node:fs/promises';
await import('./generate-ladder.mjs');
await mkdir('renderer', { recursive: true });
await build({
  entryPoints: ['src/main.jsx'], bundle: true, minify: true,
  outfile: 'renderer/app.js', platform: 'browser', target: 'chrome140',
  loader: { '.js': 'jsx', '.svg': 'dataurl', '.png': 'dataurl' },
  define: { 'process.env.NODE_ENV': '"production"', 'process.env.REACT_APP_IBA_LOCALHOST': JSON.stringify('http://localhost:9000/ws') },
  jsx: 'automatic', legalComments: 'linked'
});
await writeFile('renderer/index.html', `<!doctype html>
<html><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>PLC analyzer</title><link rel="stylesheet" href="./app.css"></head>
<body><div id="root"></div><script src="./app.js"></script></body></html>`);
