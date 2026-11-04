import { readFile, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';

const source = await readFile(new URL('../../src/djera/analyzer/program/LadderRenderer.java', import.meta.url), 'utf8');
const portable = source.split('// @js-begin')[1]?.split('// @js-end')[0];
if (!portable) throw new Error('LadderRenderer.java is missing its portable-method markers');

// Only this small Java subset is used in the portable methods. String literals are
// preserved verbatim so SVG attributes and user-facing messages cannot be rewritten.
let methods = portable.replace(/public static (?:String|double|void|boolean|JsonObject|JsonArray) (\w+)\(([^)]*)\)/g,
  (_, name, args) => `export function ${name}(${args.replace(/\b(?:String|double|boolean|JsonObject|JsonArray)\s+/g, '')})`);
methods = methods.replace(/([A-Za-z_]\w*)\.get\(("(?:[^"\\]|\\.)*")\)/g, '$1[$2]');
methods = methods.split(/("(?:[^"\\]|\\.)*"|\/\/[^\n]*)/g).map((part, index) => index % 2 ? part : part
  .replace(/for\s*\(\s*(?:String|JsonElement)\s+(\w+)\s*:/g, 'for (const $1 of')
  .replace(/\b(?:JsonObject|JsonArray|String|double|boolean|int)\s+(\w+)\s*=/g, 'let $1 =')
  .replace(/\.contains\(/g, '.includes(')
).join('');

const bridge = String.raw`// Generated from src/djera/analyzer/program/LadderRenderer.java. Do not edit.
const object = value => value && typeof value === 'object' && !Array.isArray(value) ? value : {};
const copy = value => ({ ...value });
const array = () => [];
const child = (value, key) => object(value[key]);
const list = (value, key) => Array.isArray(value[key]) ? value[key] : [];
const text = (value, key) => value[key] == null ? '' : String(value[key]);
const number = (value, key) => value[key] == null ? 0 : Number(value[key]);
const flag = (value, key) => value[key] === true;
const has = (value, key) => Object.prototype.hasOwnProperty.call(value, key) && value[key] != null;
const keys = value => Object.keys(value);
const length = value => value.length;
const string = value => String(value);
const contains = (value, item) => value.includes(item);
const add = (value, item) => { value.push(item); };
const put = (value, key, item) => { Object.defineProperty(value, key, { value: item ?? null, enumerable: true, configurable: true, writable: true }); };
const eq = (a, b) => a === b;
const normalized = value => value.trim().toLowerCase();
const numeric = value => String(value);
const escape = value => value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;').replaceAll("'", '&#39;');
const stringLength = value => value.length;
const slice = (value, from, to) => value.substring(from, Math.min(to, value.length));
const lastDot = value => value.lastIndexOf('.', 30);
const pinName = value => normalized(value).replace(/[<>/]/g, '');
const parts = (value, delimiter) => value.split(delimiter);
const join = (values, delimiter) => values.join(delimiter);
const measure = (value, size) => Math.ceil(value.length * size * 0.6);
const comparison = value => /^CMP\s+(.+)$/i.exec(value)?.[1] || '';
const visible = value => value.replace(/ \[[^\]]+\](?= · |$)/g, '');
const head = value => value.split(' · ')[0];
const byX = (ids, positions) => ids.filter(id => has(positions, id)).sort((a, b) => positions[a].x - positions[b].x);
`;
const output = new URL('../src/iba/ladder.generated.js', import.meta.url);
await writeFile(output, bridge + methods);
console.log(`Generated ${fileURLToPath(output)}`);
