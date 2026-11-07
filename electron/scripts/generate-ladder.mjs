import { readFile, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const source = await readFile(new URL('../../src/djera/analyzer/program/LadderRenderer.java', import.meta.url), 'utf8');
const portable = source.split('// @js-begin')[1]?.split('// @js-end')[0];
if (!portable) throw new Error('LadderRenderer.java is missing its portable-method markers');

// Only this small Java subset is used in the portable methods. String literals are
// preserved verbatim so SVG attributes and user-facing messages cannot be rewritten.
let methods = portable.replace(/public static (?:String|double|void|boolean|JsonObject|JsonArray) (\w+)\(([^)]*)\)/g,
  (_, name, args) => `export function ${name}(${args.replace(/\b(?:String|double|boolean|JsonObject|JsonArray)\s+/g, '')})`);
methods = methods.replace(/([A-Za-z_]\w*)\.get\(("(?:[^"\\]|\\.)*")\)/g, '$1[$2]');
methods = methods.replace(/([A-Za-z_]\w*)\.get\(([A-Za-z_]\w*)\)/g, '$1[$2]');
methods = methods.split(/("(?:[^"\\]|\\.)*"|\/\/[^\n]*)/g).map((part, index) => index % 2 ? part : part
  .replace(/for\s*\(\s*(?:String|JsonElement)\s+(\w+)\s*:/g, 'for (const $1 of')
  .replace(/\b(?:JsonObject|JsonArray|String|double|boolean|int)\s+(\w+)\s*=/g, 'let $1 =')
  .replace(/\.contains\(/g, '.includes(')
  .replace(/catch\s*\(RuntimeException\s+(\w+)\)/g, 'catch ($1)')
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
const floating = (value, real) => {
  const raw = value.trim().replace(/^(REAL|LREAL)#/i, '');
  if (!/^[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?$/.test(raw)) return NaN;
  const result = real ? Math.fround(Number(raw)) : Number(raw);
  return Number.isFinite(result) ? result : NaN;
};
const finite = value => Number.isFinite(value);
const position = state => Number(state.position || 0);
const character = (text, offset) => offset >= text.length ? '' : text.substring(offset, offset + 1);
const digit = value => /^[0-9]$/.test(value);
const letter = value => /^[A-Za-z_]$/.test(value);
const fail = message => { throw new Error(message); };
const errorMessage = error => error.message || 'Invalid calculation';
const roundValue = (value, real) => real ? Math.fround(value) : value;
const orBits = (first, second, width) => {
  const parse = value => {
    let raw = value.trim().replaceAll('_', '').toUpperCase().replace(/^(BOOL|BYTE|WORD|DWORD|LWORD|B|W|DW|LW)#/, '');
    if (raw === 'TRUE') raw = '1'; else if (raw === 'FALSE') raw = '0';
    let prefix = ''; let digits = /^[0-9]+$/;
    if (raw.startsWith('16#')) { raw = raw.substring(3); prefix = '0x'; digits = /^[0-9A-F]+$/; }
    else if (raw.startsWith('8#')) { raw = raw.substring(2); prefix = '0o'; digits = /^[0-7]+$/; }
    else if (raw.startsWith('2#')) { raw = raw.substring(2); prefix = '0b'; digits = /^[01]+$/; }
    else if (raw.startsWith('0X')) { raw = raw.substring(2); prefix = '0x'; digits = /^[0-9A-F]+$/; }
    if (!digits.test(raw)) throw new Error('Invalid bit-string operand');
    const result = BigInt(prefix + raw);
    if (result >= (1n << BigInt(width))) throw new Error('Operand outside selected type range');
    return result;
  };
  return (parse(first) | parse(second)).toString();
};
`;
const output = process.argv[2] ? path.resolve(process.argv[2]) : new URL('../src/iba/ladder.generated.js', import.meta.url);
await writeFile(output, bridge + methods);
if (!process.argv[2]) {
  await writeFile(new URL('../../src/djera/analyzer/program/ladder.generated.js', import.meta.url), bridge + methods);
}
console.log(`Generated ${typeof output === 'string' ? output : fileURLToPath(output)}`);
