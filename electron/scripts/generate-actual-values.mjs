import { execFileSync } from 'node:child_process';
import { copyFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const [protoc, frontendFolder] = process.argv.slice(2);
if (!protoc) throw new Error('Usage: node scripts/generate-actual-values.mjs <protoc-4.36.2> [canonical-IBA-folder]');
const version = execFileSync(protoc, ['--version'], { encoding: 'utf8' }).trim();
if (version !== 'libprotoc 36.2') throw new Error('Use protoc 36.2 with protobuf-java 4.36.2. Found: ' + version);
const electron = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const source = path.resolve(electron, '../src');
const protocolFolder = path.join(source, 'djera/control/ws/protocol');
const protocolFile = path.join(protocolFolder, 'actual-values.proto');
execFileSync(protoc, ['--proto_path=' + protocolFolder, '--java_out=' + source, protocolFile], { stdio: 'inherit' });
const output = path.join(electron, 'src/iba/actualValuesSchema.js');
const pbjs = path.join(electron, 'node_modules/protobufjs-cli/bin/pbjs');
execFileSync(process.execPath, [pbjs, '--target', 'static-module', '--wrap', 'esm',
  '--no-create', '--no-encode', '--no-verify', '--no-delimited', '--no-service', '--no-typeurl',
  '--no-comments', '--no-beautify', '--force-long', '--out', output, protocolFile], { stdio: 'inherit' });
if (frontendFolder) copyFileSync(output, path.join(path.resolve(frontendFolder), 'actualValuesSchema.js'));
console.log('Generated Java messages and static frontend decoder from actual-values.proto.');
