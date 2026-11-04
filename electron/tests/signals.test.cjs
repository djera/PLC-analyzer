const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '../..');
const output = path.join(root, 'target/signal-tests');
const repository = process.env.MAVEN_REPOSITORY || path.join(os.homedir(), '.m2/repository');
function jars(directory) {
  if (!fs.existsSync(directory)) return [];
  return fs.readdirSync(directory, { withFileTypes: true }).flatMap(entry => {
    const file = path.join(directory, entry.name);
    return entry.isDirectory() ? jars(file) : /\.jar$/.test(entry.name) && !/-(sources|javadoc|tests)\.jar$/.test(entry.name) ? [file] : [];
  });
}
const libraries = [
  'com/google/code/gson/gson/2.14.0', 'com/google/protobuf/protobuf-java/4.36.2',
  'com/fasterxml/jackson/core/jackson-core/2.12.3', 'com/fasterxml/jackson/core/jackson-annotations/2.12.3',
  'com/fasterxml/jackson/core/jackson-databind/2.12.3', 'org/postgresql/postgresql/42.7.13',
  'javax/servlet/javax.servlet-api/3.1.0', 'javax/websocket/javax.websocket-api/1.0',
  'org/eclipse/jetty', 'org/slf4j/slf4j-api/1.7.36', 'org/slf4j/slf4j-simple/1.7.36'
].flatMap(group => jars(path.join(repository, group))).filter(file => !file.includes(`${path.sep}jetty${path.sep}`) || file.includes('9.4.15.v20190215'));
const classpath = [output, path.join(root, 'target/classes'), ...libraries].join(path.delimiter);
function run(executable, args, options = {}) {
  const result = spawnSync(executable, args, { cwd: root, encoding: 'utf8', timeout: 60000, ...options });
  if (result.error) throw result.error;
  assert.equal(result.status, 0, result.stderr || result.stdout);
  return result.stdout;
}
const javaDirectory = process.platform === 'win32' ? path.join(process.env.ProgramFiles || 'C:/Program Files', 'Java') : '';
const installedJdk = javaDirectory && fs.existsSync(javaDirectory) ? fs.readdirSync(javaDirectory)
  .filter(name => fs.existsSync(path.join(javaDirectory, name, 'bin/javac.exe'))).sort().reverse()[0] : null;
const javaHome = process.env.JAVA_HOME || (installedJdk ? path.join(javaDirectory, installedJdk) : null);
const java = name => javaHome ? path.join(javaHome, 'bin', process.platform === 'win32' ? `${name}.exe` : name) : name;
const javaOptions = ['-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8'];
let renderer;
test.before(async () => {
  fs.mkdirSync(output, { recursive: true });
  fs.writeFileSync(path.join(output, 'classpath.txt'), classpath);
  run(process.execPath, ['electron/scripts/generate-ladder.mjs']);
  const generated = fs.readFileSync(path.join(root, 'electron/src/iba/ladder.generated.js'), 'utf8');
  renderer = await import(`data:text/javascript;base64,${Buffer.from(generated).toString('base64')}`);
  run(java('javac'), ['-encoding', 'UTF-8', '-cp', classpath, '-d', output, '-sourcepath', output,
    'src/djera/analyzer/program/LadderRenderer.java', 'src/djera/session/manager/SignalExplorer.java',
    'src/djera/session/manager/Session.java', 'src/djera/control/http/ApiServlet.java',
    'src/djera/analyzer/PLCS7PlusConn.java', 'src/djera/control/ws/WsServer.java', 'tools/SignalApiTest.java']);
});

function fixture() {
  const elements = {};
  const node = (id, kind, operandRefs = {}) => elements[id] = { id, kind, gate: kind, operandRefs, incoming: [], outgoing: [], negatedPins: [] };
  const edge = (from, to, pin = 'in') => {
    const link = { wireId: `${from}-${to}`, fromElementId: from, toElementId: to, fromPin: 'out', toPin: pin };
    elements[from].outgoing.push(link); elements[to].incoming.push(link);
  };
  node('$power', 'POWER_RAIL'); node('20', 'CONTACT', { operand: 'a' }); node('3', 'CONTACT', { operand: 'b' });
  node('merge', 'OR').templateValues = { Card: '2' }; node('10', 'COIL', { operand: 'out' });
  edge('$power', '20'); edge('$power', '3'); edge('20', 'merge', 'in1'); edge('3', 'merge', 'in2'); edge('merge', '10');
  return {
    program: { name: 'FC <17> & "trace"', relationId: 101, symbols: {
      a: { name: 'Input.a', address: '%I0.0', memAddress: 'a' },
      b: { name: 'Input.b', address: '%I0.1', memAddress: 'b' },
      out: { name: '<script>alert("x")</script>', address: 'DB17.DBX5.0', memAddress: 'out' }
    } },
    network: { refId: 'n1', position: 1, title: 'A < B & C', elements, executionOrder: ['$power', '20', '3', 'merge', '10'], rungs: [{ elementIds: ['20', '3', 'merge', '10'] }] },
    writerIds: ['10'], readings: {
      a: { actualValue: 'true', lastUpdateTime: 10000 }, b: { actualValue: 'false', lastUpdateTime: 10000 },
      out: { actualValue: 'false', lastUpdateTime: 10000 }
    }, connected: true, capturedAt: 10000
  };
}
function compare(input) {
  const actual = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'render'], { input: JSON.stringify(input) }));
  const snapshot = renderer.captureSnapshot(input.program, input.network, input.writerIds, input.readings, input.connected, input.capturedAt);
  assert.deepEqual(actual.snapshot, snapshot);
  assert.deepEqual(actual.layout, renderer.layoutNetwork(input.network));
  assert.deepEqual(actual.scene, renderer.scene(input.program, input.network));
  const svg = renderer.renderSvg(input.program, input.network, snapshot);
  const difference = [...actual.svg].findIndex((character, index) => character !== svg[index]);
  assert.ok(actual.svg === svg, `SVG differs at ${difference}: Java ${actual.svg.slice(difference, difference + 100)} / JS ${svg.slice(difference, difference + 100)}`);
  return actual;
}

test('Java and generated JS agree on parallel paths, escaped SVG, and observed versus expected coil values', () => {
  const result = compare(fixture());
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
  assert.equal(result.snapshot.nodes['10'].operand.state, 'OFF');
  assert.ok(result.svg.includes('&lt;script&gt;'));
  assert.ok(!result.svg.includes('<script>'));
});
test('blocking contacts and negated operands', () => {
  const input = fixture(); input.readings.a.actualValue = 'false';
  let result = compare(input);
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'OFF');
  assert.deepEqual(new Set(result.snapshot.blockingContactIds), new Set(['20', '3']));
  input.network.elements['20'].negatedPins.push('operand');
  result = compare(input);
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
});
test('addressless operands 1 and 0 resolve as constants without PLC readings', () => {
  const input = fixture();
  input.program.symbols.a = { name: '1', address: '' };
  delete input.readings.a;
  let result = compare(input);
  assert.equal(result.snapshot.samples.a.state, 'ON');
  assert.equal(result.snapshot.samples.a.value, true);
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
  input.program.symbols.a.name = '0';
  result = compare(input);
  assert.equal(result.snapshot.samples.a.state, 'OFF');
  assert.equal(result.snapshot.samples.a.value, false);
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'OFF');
});
test('execution order resolves successive local coils before lower-row contacts', () => {
  const input = fixture();
  input.program.symbols.local = { name: '#smb', address: '' };
  input.program.symbols.alias = { name: '#smb', address: '' };
  const elements = {};
  const node = (id, kind, ref) => elements[id] = { id, kind, gate: kind, incoming: [], outgoing: [],
    operandRefs: ref ? { operand: ref } : {}, negatedPins: [] };
  const wire = (from, to) => {
    const edge = { wireId: `${from}-${to}`, fromElementId: from, fromPin: 'out', toElementId: to, toPin: 'in' };
    elements[from].outgoing.push(edge); elements[to].incoming.push(edge);
  };
  node('$power', 'POWER_RAIL');
  node('90', 'CONTACT', 'a'); node('80', 'COIL', 'local');
  node('70', 'CONTACT', 'alias'); node('60', 'CONTACT', 'b'); node('50', 'COIL', 'local');
  node('40', 'CONTACT', 'local'); node('10', 'COIL', 'out');
  node('later', 'COIL', 'local');
  wire('$power', '90'); wire('90', '80');
  wire('$power', '70'); wire('70', '60'); wire('60', '50');
  wire('$power', '40'); wire('40', '10'); wire('$power', 'later');
  input.network.elements = elements;
  input.network.executionOrder = ['$power', '90', '80', '70', '60', '50', '40', '10', 'later'];
  input.network.rungs = [['90', '80'], ['70', '60', '50'], ['40', '10'], ['later']].map(elementIds => ({ elementIds }));
  let result = compare(input);
  assert.equal(result.snapshot.nodes['70'].operand.state, 'ON');
  assert.equal(result.snapshot.nodes['70'].operand.sourceElementId, '80');
  assert.equal(result.snapshot.nodes['40'].operand.state, 'OFF');
  assert.equal(result.snapshot.nodes['40'].operand.sourceElementId, '50');
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'OFF');
  assert.ok(result.snapshot.blockingContactIds.includes('60'));
  assert.ok(!result.snapshot.nodes.later);
  assert.deepEqual(result.snapshot.executionOrder, ['$power', '90', '80', '70', '60', '50', '40', '10']);
  input.readings.b.actualValue = 'true';
  result = compare(input);
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
  assert.equal(result.snapshot.nodes['70'].operand.state, 'ON');
  // A later reassignment may not retroactively change a contact's earlier value.
  input.writerIds.push('later');
  input.network.elements.later.negatedPins.push('operand');
  result = compare(input);
  assert.equal(result.snapshot.nodes.later.expectedValue, 'OFF');
  assert.equal(result.snapshot.nodes['40'].operand.state, 'ON');
});
test('latest known readings are accepted regardless of age or connection, and missing readings remain explicit', () => {
  const input = fixture(); input.readings.a.lastUpdateTime = 1;
  assert.equal(compare(input).snapshot.samples.a.state, 'ON');
  input.connected = false;
  assert.equal(compare(input).snapshot.samples.a.state, 'ON');
  input.connected = true; delete input.readings.a;
  assert.equal(compare(input).snapshot.samples.a.reason, 'Not observed');
  input.readings.a = { actualValue: '42', lastUpdateTime: 10000 };
  assert.equal(compare(input).snapshot.samples.a.value, '42');
  delete input.program.symbols.a.memAddress;
  assert.equal(compare(input).snapshot.samples.a.reason, 'No matching readable address');
});
test('cycles and unsupported instructions produce diagnostics without losing operand dependencies', () => {
  const input = fixture();
  input.network.elements.merge.kind = 'FUNCTION'; input.network.elements.merge.operandRefs = { IN: 'a' };
  input.network.elements.merge.powerInputs = []; input.network.elements.merge.powerOutputs = [];
  const result = compare(input);
  assert.equal(result.snapshot.nodes.merge.output, 'UNKNOWN');
  assert.ok(result.snapshot.issues.some(issue => issue.includes('Unsupported element')));
  input.network.elements.merge.kind = 'OR';
  const link = { fromElementId: '10', toElementId: '20', fromPin: 'out', toPin: 'in', wireId: 'cycle' };
  input.network.elements['10'].outgoing.push(link); input.network.elements['20'].incoming.push(link);
  assert.ok(compare(input).layout.issues.some(issue => issue.includes('cycle')));
});
test('several writers and rungs preserve one frozen capture and highlight every writer', () => {
  const input = fixture();
  input.network.elements.other = { id: 'other', kind: 'COIL', gate: 'Coil', operandRefs: { operand: 'out' }, incoming: [], outgoing: [], negatedPins: [] };
  input.network.rungs.push({ elementIds: ['other'] }); input.writerIds.push('other');
  input.network.executionOrder.push('other');
  const result = compare(input);
  assert.deepEqual(result.snapshot.writerIds, ['10', 'other']);
  assert.equal(result.snapshot.capturedAt, 10000);
});
test('API routes, offset lookup, writer grouping, one-shot reads, disconnects, and timeout cancellation', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest']), /Signal API and queue tests passed/);
});

test('frontend renders the generated SVG and captures readings through its existing interface', () => {
  const { buildSync } = require('esbuild');
  const React = require('react');
  const { renderToStaticMarkup } = require('react-dom/server');
  const load = entry => {
    const bundle = buildSync({ entryPoints: [path.join(root, 'electron/src/iba', entry)], bundle: true,
      platform: 'node', format: 'cjs', write: false, loader: { '.js': 'jsx' }, jsx: 'automatic',
      external: ['react', 'react/jsx-runtime'] }).outputFiles[0].text;
    const module = { exports: {} };
    new Function('module', 'exports', 'require', bundle)(module, module.exports, require);
    return module.exports;
  };
  const input = fixture();
  const graph = load('programGraph.js');
  const snapshot = graph.captureCoilSnapshot(input.program, input.network, '10', address => input.readings[address], true, 10000);
  assert.equal(snapshot.nodes['10'].expectedValue, 'ON');
  assert.equal(graph.captureCoilSnapshot(input.program, input.network, '10', address => input.readings[address], false, 10000).nodes['10'].expectedValue, 'ON');
  const LadderSvg = load('LadderSvg.js').default;
  const markup = renderToStaticMarkup(React.createElement(LadderSvg, { program: input.program, network: input.network, snapshot }));
  assert.ok(markup.startsWith('<div><svg'));
  assert.ok(markup.includes('data-element-id="10"'));
  assert.ok(!markup.includes('<script>'));
});

const ibaSource = JSON.parse(fs.readFileSync(path.join(root, 'electron/react-baseline.json'), 'utf8')).source;
function referenceModule(name) {
  const code = require('esbuild').buildSync({ entryPoints: [path.join(ibaSource, name)], bundle: true,
    platform: 'node', format: 'cjs', write: false, loader: { '.js': 'jsx' }, external: ['react'] }).outputFiles[0].text;
  const module = { exports: {} };
  new Function('module', 'exports', 'require', code)(module, module.exports, require);
  return module.exports;
}
test('matches current IBA layout, reading age, Constant scope, and address-backed preceding coil writes',
  { skip: !fs.existsSync(path.join(ibaSource, 'programGraph.js')) }, () => {
    const reference = referenceModule('programGraph.js');
    const input = fixture();
    assert.deepEqual(renderer.layoutNetwork(input.network), reference.layoutNetwork(input.network));
    input.readings.a.lastUpdateTime = 1;
    let result = compare(input);
    let expected = reference.captureCoilSnapshot(input.program, input.network, '10', address => input.readings[address], true);
    assert.equal(result.snapshot.nodes['10'].expectedValue, expected.nodes['10'].expectedValue);
    input.program.symbols.a = { name: 'TRUE', scope: 'Constant' };
    result = compare(input);
    assert.equal(result.snapshot.samples.a.source, 'Constant');
    assert.equal(result.snapshot.samples.a.state, 'ON');
    input.program.symbols.alias = { name: 'Alias', memAddress: 'b', address: '%I0.1' };
    const elements = input.network.elements;
    elements['3'].kind = 'COIL'; elements['3'].operandRefs = { operand: 'b' };
    elements.merge.kind = 'CONTACT'; elements.merge.operandRefs = { operand: 'alias' };
    for (const node of Object.values(elements)) { node.incoming = []; node.outgoing = []; }
    for (const [from, to] of [['$power', '20'], ['20', '3'], ['$power', 'merge'], ['merge', '10']]) {
      const edge = { fromElementId: from, fromPin: 'out', toElementId: to, toPin: 'in', wireId: `${from}-${to}` };
      elements[from].outgoing.push(edge); elements[to].incoming.push(edge);
    }
    input.network.rungs = [{ elementIds: ['20', '3'] }, { elementIds: ['merge', '10'] }];
    result = compare(input);
    expected = reference.captureCoilSnapshot(input.program, input.network, '10', address => input.readings[address], true);
    assert.equal(result.snapshot.nodes.merge.operand.state, expected.nodes.merge.operand.state);
    assert.equal(result.snapshot.nodes['10'].expectedValue, expected.nodes['10'].expectedValue);
    assert.equal(result.snapshot.nodes['3'].expectedValue, 'ON');
    assert.equal(result.snapshot.nodes['3'].operand.state, 'OFF');
    assert.match(result.svg, /#32e600/);
    assert.match(result.svg, /#2455ff/);
    assert.match(result.svg, /stroke-dasharray="3 4"/);
  });
test('instruction geometry and layout match current IBA sizes and draw typed pins, operand cards, and comparisons',
  { skip: !fs.existsSync(path.join(ibaSource, 'InstructionBlock.js')) }, () => {
    const reference = referenceModule('programGraph.js');
    const { networkPinDetails } = referenceModule('networkPinDetails.js');
    const { instructionGeometry } = referenceModule('InstructionBlock.js');
    const input = fixture();
    const block = input.network.elements.merge;
    block.kind = 'FUNCTION'; block.gate = 'ADD'; block.instruction = 'ADD';
    block.powerInputs = ['EN']; block.powerOutputs = ['ENO'];
    block.pinDirections = { EN: 'INPUT', IN1: 'INPUT', IN2: 'INPUT', ENO: 'OUTPUT', OUT: 'OUTPUT' };
    block.operandRefs = { IN1: 'a', IN2: 'b', OUT: 'out' }; block.templateValues = { Type: 'REAL' };
    for (const edge of block.incoming) edge.toPin = 'EN';
    for (const edge of block.outgoing) edge.fromPin = 'ENO';
    let groups = networkPinDetails(input.program, input.network);
    let expected = instructionGeometry(block, groups.merge);
    let actual = renderer.instructionGeometry(input.program, input.network, 'merge');
    for (const field of ['halfWidth', 'top', 'bottom', 'leftExtent', 'rightExtent', 'width']) assert.equal(actual[field], expected[field], field);
    const sizes = { merge: { width: expected.width, leftExtent: expected.leftExtent, rightExtent: expected.rightExtent, height: expected.bottom } };
    assert.deepEqual(renderer.layoutSized(input.network, sizes), reference.layoutNetwork(input.network, sizes));
    let result = compare(input);
    assert.match(result.svg, /#e1e1e9/); assert.match(result.svg, /#f8fafc/);
    assert.match(result.svg, />IN1<\/text>/); assert.match(result.svg, />REAL<\/text>/);
    block.instruction = 'CMP >'; block.operandRefs = { operand1: 'a', operand2: 'b' };
    block.pinDirections = { operand1: 'INPUT', operand2: 'INPUT', EN: 'INPUT', ENO: 'OUTPUT' };
    groups = networkPinDetails(input.program, input.network);
    expected = instructionGeometry(block, groups.merge);
    actual = renderer.instructionGeometry(input.program, input.network, 'merge');
    for (const field of ['comparison', 'halfWidth', 'top', 'bottom', 'topExtent', 'leftExtent', 'rightExtent', 'width']) assert.equal(actual[field], expected[field], field);
    result = compare(input);
    assert.match(result.svg, /&gt;<\/text>/);
  });
