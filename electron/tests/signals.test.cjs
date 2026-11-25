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
let installedRenderer;
test.before(async () => {
  fs.mkdirSync(output, { recursive: true });
  fs.writeFileSync(path.join(output, 'classpath.txt'), classpath);
  run(process.execPath, ['electron/scripts/generate-ladder.mjs']);
  const moduleDirectory = path.join(output, 'djera/analyzer/program');
  fs.mkdirSync(moduleDirectory, { recursive: true });
  fs.copyFileSync(path.join(root, 'src/djera/analyzer/program/ladder.generated.js'), path.join(moduleDirectory, 'ladder.generated.js'));
  const generated = fs.readFileSync(path.join(root, 'electron/src/iba/ladder.generated.js'), 'utf8');
  renderer = await import(`data:text/javascript;base64,${Buffer.from(generated).toString('base64')}`);
  if (fs.existsSync(path.join(wiredIba, 'ladder.generated.js'))) installedRenderer = wiredModule('ladder.generated.js');
  run(java('javac'), ['-encoding', 'UTF-8', '-cp', classpath, '-d', output, '-sourcepath', output,
    'src/djera/analyzer/program/LadderRenderer.java', 'src/djera/session/manager/SignalExplorer.java',
    'src/djera/session/manager/Session.java', 'src/djera/session/manager/ProgramCallContext.java', 'src/djera/control/http/ApiServlet.java',
    'src/djera/session/manager/SessionManager.java', 'src/djera/analyzer/models/DBValue.java',
    'src/djera/analyzer/models/Device.java',
    'src/djera/analyzer/models/HardwareConfiguration.java', 'src/djera/control/dbstorage/SessionStore.java',
    'src/djera/analyzer/helpers/ProgramRawDump.java',
    'src/djera/analyzer/models/AnalyzerFrontendRequest.java',
    'src/djera/session/manager/SessionSchemaHash.java',
    'src/djera/analyzer/models/DataBlock.java', 'src/djera/analyzer/models/IecTimerInspection.java',
    'src/djera/analyzer/models/S7CommPlusPacket.java',
    'src/djera/analyzer/program/elements/ElementRegistry.java', 'src/djera/analyzer/helpers/ProgramNodeParser.java',
    'src/djera/analyzer/models/ProgramNode.java', 'src/djera/analyzer/program/elements/ProgramElementFactory.java',
    'src/djera/analyzer/program/elements/instructions/CalculateElement.java',
    'src/djera/analyzer/program/elements/instructions/OrElement.java',
    'src/djera/analyzer/program/elements/instructions/PositiveEdgeContactElement.java',
    'src/djera/analyzer/program/elements/instructions/NormallyOpenContactElement.java',
    'src/djera/analyzer/program/elements/instructions/NormallyClosedContactElement.java',
    'src/djera/analyzer/PLCS7PlusConn.java', 'src/djera/control/ws/WsServer.java', 'tools/SignalApiTest.java', 'tools/NetworkViewTest.java', 'tools/PackedValuesSmokeTest.java']);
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
  if (installedRenderer) assert.deepEqual(installedRenderer.captureSnapshot(input.program, input.network,
    input.writerIds, input.readings, input.connected, input.capturedAt), snapshot);
  assert.deepEqual(actual.layout, renderer.layoutNetwork(input.network));
  assert.deepEqual(actual.scene, renderer.scene(input.program, input.network));
  const svg = renderer.renderSvg(input.program, input.network, snapshot);
  const difference = [...actual.svg].findIndex((character, index) => character !== svg[index]);
  assert.ok(actual.svg === svg, `SVG differs at ${difference}: Java ${actual.svg.slice(difference, difference + 100)} / JS ${svg.slice(difference, difference + 100)}`);
  if (installedRenderer) assert.ok(installedRenderer.renderSvg(input.program, input.network, snapshot) === svg, 'Installed IBA renderer differs from Java core output');
  return actual;
}

test('session devices deduplicate hardware constants and expose decoded names', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'devices']), /Device collection tests passed/);
  if (process.env.IBA_HARDWARE_DUMP) assert.match(run(java('java'), [...javaOptions, '-cp', classpath,
    'SignalApiTest', 'hardware-dump', process.env.IBA_HARDWARE_DUMP]), /compressed restoration passed/);
});

test('network view maps explicit interfaces and memberships without guessing physical links', () => {
  const data = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'NetworkViewTest']));
  const React = require('react');
  const { renderToStaticMarkup } = require('react-dom/server');
  for (const folder of new Set([path.join(root, 'electron/src/iba'), wiredIba].filter(folder => fs.existsSync(path.join(folder, 'NetworkView.js'))))) {
    const code = require('esbuild').buildSync({ entryPoints: [path.join(folder, 'NetworkView.js')], bundle: true,
      platform: 'node', format: 'cjs', write: false, loader: { '.js': 'jsx' }, jsx: 'automatic',
      external: ['react', 'react/jsx-runtime', 'axios', '@mui/*'] }).outputFiles[0].text;
    const module = { exports: {} };
    new Function('module', 'exports', 'require', code)(module, module.exports, require);
    const markup = renderToStaticMarkup(React.createElement(module.exports.NetworkMap, { data }));
    assert.match(markup, /PN\/IE_1/);
    assert.match(markup, /PROFINET X1/);
    assert.match(markup, /PROFINET X2/);
    assert.match(markup, /Drive &lt;one&gt;/);
    assert.match(markup, /Unassigned drive/);
    assert.match(markup, /port neighbors and online device status are unknown/);
    const filtered = renderToStaticMarkup(React.createElement(module.exports.NetworkMap, { data, filter: 'not-present' }));
    assert.match(filtered, /No devices match the filter/);
    assert.doesNotMatch(filtered, /Drive &lt;one&gt;/);
  }
});

test('Java and generated JS agree on parallel paths, escaped SVG, and observed versus expected coil values', () => {
  const result = compare(fixture());
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
  assert.equal(result.snapshot.nodes['10'].operand.state, 'OFF');
  assert.ok(result.svg.includes('&lt;script&gt;'));
  assert.ok(!result.svg.includes('<script>'));
});

test('FB, FC and OB labels agree in Java and both frontend renderers, including older call symbols', () => {
  for (const type of ['FB', 'FC', 'OB']) {
    for (const legacy of [false, true]) {
      const input = fixture();
      const call = input.network.elements.merge;
      call.kind = 'CALL'; call.gate = 'Drive'; call.calleeBlockNumber = 200;
      call.calleeSymbolRefId = 'drive'; call.powerInputs = ['EN']; call.powerOutputs = ['ENO'];
      call.pinDirections = { EN: 'INPUT', ENO: 'OUTPUT' };
      if (!legacy) call.calleeBlockType = type;
      input.program.symbols.drive = { calleeBlockType: type };
      for (const edge of call.incoming) edge.toPin = 'EN';
      for (const edge of call.outgoing) edge.fromPin = 'ENO';
      const result = compare(input);
      assert.ok(result.svg.includes(`>%${type}200</text>`));
      for (const other of ['FB', 'FC', 'OB'].filter(value => value !== type)) {
        assert.ok(!result.svg.includes(`>%${other}200</text>`));
      }
    }
  }
  for (const [type, relationId] of [['FB', 0x8a120003], ['FC', 0x8a130003], ['OB', 0x8a320003]]) {
    assert.equal(renderer.programBlockType({ blockType: type }), type);
    assert.equal(renderer.programBlockType({ relationId }), type);
    if (installedRenderer) {
      assert.equal(installedRenderer.programBlockType({ blockType: type }), type);
      assert.equal(wiredModule('programCrossReference.js').programKind({ relationId }), type);
    }
  }
});

test('FB instance DB and quoted name appear above its header with reserved label space', () => {
  const input = fixture();
  const call = input.network.elements.merge;
  call.kind = 'CALL'; call.gate = 'FB2 - XCUT'; call.calleeBlockNumber = 3; call.calleeBlockType = 'FB';
  call.instanceDbNumber = 191; call.instanceName = 'XC'; call.instanceSymbolRefId = '218';
  call.powerInputs = ['EN']; call.powerOutputs = ['ENO']; call.pinDirections = { EN: 'INPUT', ENO: 'OUTPUT' };
  for (const edge of call.incoming) edge.toPin = 'EN';
  for (const edge of call.outgoing) edge.fromPin = 'ENO';
  const result = compare(input);
  assert.deepEqual(renderer.instanceLabelLines(call), ['%DB191', '"XC"']);
  assert.match(result.svg, />%DB191<\/text>/);
  assert.match(result.svg, />&quot;XC&quot;<\/text>/);
  assert.match(result.svg, />%FB3<\/text>/);
  assert.match(result.svg, />&quot;FB2 - XCUT&quot;<\/text>/);
  assert.ok(result.svg.indexOf('>%DB191</text>') < result.svg.indexOf('>%FB3</text>'));
  const geometry = renderer.instructionGeometry(input.program, input.network, 'merge');
  assert.ok(geometry.topExtent >= -geometry.top + 30, 'DB and name fit above the block');
  call.instanceName = 'A very long instance name that wraps across multiple lines';
  const long = compare(input);
  const longGeometry = renderer.instructionGeometry(input.program, input.network, 'merge');
  assert.ok(longGeometry.topExtent > geometry.topExtent);
  assert.ok(long.svg.includes('>%DB191</text>'));
  call.instanceName = '"XC"';
  assert.deepEqual(renderer.instanceLabelLines(call), ['%DB191', '"XC"']);
});

test('instance-bound symbols read their exact addresses and named constants retain their declared value', () => {
  const input = fixture();
  input.program.symbols.a = { name: 'ALWAYS_ENABLED', scope: 'Constant', constantValue: 'true', type: 'Bool' };
  delete input.readings.a;
  let result = compare(input);
  assert.equal(result.snapshot.nodes['20'].condition, 'ON');
  assert.equal(result.snapshot.samples.a.source, 'Constant');
  const call = input.network.elements.merge;
  call.kind = 'CALL'; call.calleeBlockType = 'FB'; call.calleeBlockNumber = 3;
  result = compare(input);
  assert.match(result.svg, /data-program-call="merge"/);
  assert.match(result.svg, /aria-label="Open FB3"/);
  input.program.symbols.a = { name: '#MissingStatic', scope: 'Local', bindingStatus: 'Unresolved' };
  result = compare(input);
  assert.equal(result.snapshot.nodes['20'].condition, 'UNKNOWN');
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

test('TON and TOF use provisional packed Q and expose PT/ET without simulating time', async () => {
  const input = fixture();
  const elements = {};
  const node = (id, kind, refs = {}) => elements[id] = { id, kind, gate: kind, operandRefs: refs, incoming: [], outgoing: [], negatedPins: [] };
  const wire = (from, to, fromPin = 'out', toPin = 'in') => {
    const edge = { wireId: from + '-' + to, fromElementId: from, toElementId: to, fromPin, toPin };
    elements[from].outgoing.push(edge); elements[to].incoming.push(edge);
  };
  node('$power', 'POWER_RAIL'); node('input', 'CONTACT', { operand: 'a' });
  const timer = node('timer', 'FUNCTION');
  Object.assign(timer, { instruction: 'TON', timerMemAddress: 'timer-db', instanceDbNumber: 126,
    pinDirections: { IN: 'INPUT', PT: 'INPUT', Q: 'OUTPUT', ET: 'OUTPUT' },
    pinTypes: { IN: 'BOOL', PT: 'TIME', Q: 'BOOL', ET: 'TIME' }, powerInputs: ['IN'], powerOutputs: ['Q'] });
  node('coil', 'COIL', { operand: 'out' });
  wire('$power', 'input'); wire('input', 'timer', 'out', 'IN'); wire('timer', 'coil', 'Q');
  input.network.elements = elements;
  input.network.executionOrder = ['$power', 'input', 'timer', 'coil'];
  input.network.rungs = [{ elementIds: ['input', 'timer', 'coil'] }];
  input.writerIds = ['coil'];
  input.readings['timer-db'] = { timerValues: { IN: 'true', PT: '1000', Q: 'false', ET: '250' }, lastUpdateTime: input.capturedAt, provisional: true };
  let result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'OFF');
  assert.equal(result.snapshot.nodes.timer.timer.status, 'PROVISIONAL');
  assert.equal(result.snapshot.nodes.timer.dataOutputs.ET, '250');
  assert.ok(!result.svg.includes('provisional') && !result.svg.includes('250/1000'), 'timer diagnostics are disabled while snapshot data remains available');
  input.readings['timer-db'].timerValues.Q = 'true'; input.readings['timer-db'].timerValues.ET = '1000';
  result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'ON');
  timer.instruction = 'TOF'; input.readings.a.actualValue = 'false';
  input.readings['timer-db'].timerValues = { IN: 'false', PT: '1000', Q: 'true', ET: '250' };
  result = compare(input);
  assert.equal(result.snapshot.nodes.timer.input, 'OFF');
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'ON', 'TOF retains Q while input is off during its delay');
  input.readings['timer-db'].timerValues.Q = 'false';
  result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'OFF');
  delete input.readings['timer-db'];
  result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'UNKNOWN');
  const code = require('esbuild').buildSync({ entryPoints: [path.join(root, 'electron/src/iba/captureProgramSnapshot.js')],
    bundle: true, platform: 'node', format: 'cjs', write: false }).outputFiles[0].text;
  const module = { exports: {} };
  new Function('module', 'exports', 'require', code)(module, module.exports, require);
  input.program.symbols.out.memAddress = null;
  const calls = [];
  const snapshot = await module.exports.captureProgramSnapshot({ program: input.program, network: input.network,
    coilId: 'coil', connected: true, readSymbol: () => null,
    post: async (endpoint, body) => {
      calls.push({ endpoint, body });
      return { data: { readings: { a: { actualValue: 'false' }, 'timer-db': {
        timerValues: { IN: 'false', PT: '1000', Q: 'true', ET: '250' }, provisional: true, lastUpdateTime: 1234
      } } } };
    }
  });
  assert.equal(calls[0].endpoint, 'multiSignalTrace');
  assert.deepEqual(new Set(calls[0].body.memAddresses), new Set(['a', 'timer-db']));
  assert.equal(snapshot.nodes.coil.expectedValue, 'ON', 'local-coil capture uses fresh packed timer state');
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
  assert.ok(!result.snapshot.blockingContactIds.includes('40'), 'A contact continuing an earlier coil must not be highlighted as a blocker');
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

function localProgram() {
  const input = fixture();
  Object.assign(input.program.symbols, {
    counter: {name:'#counter',scope:'Local',type:'DInt'},
    alias: {name:'#counter',scope:'Local',type:'DInt'},
    early: {name:'#early',scope:'Local',type:'Bool'}
  });
  input.program.networks = [];
  const constant = value => {
    const ref = `const:${value}`; input.program.symbols[ref] = {name:String(value),scope:'Constant'}; return ref;
  };
  const net = position => {
    const network = {refId:`local-${position}`,position,title:'Local history',elements:{},executionOrder:[],rungs:[]};
    const node = (id,kind,refs={}) => {
      const result = {id,kind,gate:kind,operandRefs:refs,incoming:[],outgoing:[],negatedPins:[]};
      network.elements[id] = result; network.executionOrder.push(id); return result;
    };
    const wire = (from,to,fromPin='out',toPin='EN') => {
      const edge = {wireId:`${from}-${to}-${toPin}`,fromElementId:from,toElementId:to,fromPin,toPin};
      network.elements[from].outgoing.push(edge); network.elements[to].incoming.push(edge);
    };
    node('$power','POWER_RAIL');
    const assign = (id,instruction,refs,condition) => {
      const element = node(id,'FUNCTION',refs);element.instruction = instruction;element.gate = instruction;
      element.templateValues = {SrcType:'DInt',DestType:'DInt'};
      element.powerInputs=['EN'];element.powerOutputs=['ENO'];element.pinDirections={EN:'INPUT',ENO:'OUTPUT'};
      for (const pin of Object.keys(refs)) element.pinDirections[pin] = pin.toLowerCase().startsWith('out')?'OUTPUT':'INPUT';
      if (instruction==='INC'||instruction==='DEC') {delete element.pinDirections.operand;element.pinDirections['IN/OUT']='IN_OUT';}
      if (condition) {node(`enable-${id}`,'CONTACT',{operand:condition});wire('$power',`enable-${id}`,'out','in');wire(`enable-${id}`,id);network.executionOrder.splice(network.executionOrder.indexOf(`enable-${id}`),1);network.executionOrder.splice(network.executionOrder.indexOf(id),0,`enable-${id}`);}
      else wire('$power',id);
      return element;
    };
    const check = (id,expected,destination='out') => {
      const compare = assign(`cmp-${id}`,'CMP ==',{'<Operand1>':'alias','<Operand2>':constant(expected)});
      compare.powerInputs=['in'];compare.powerOutputs=['out'];compare.pinDirections={'<Operand1>':'INPUT','<Operand2>':'INPUT',in:'INPUT',out:'OUTPUT'};
      compare.incoming[0].toPin='in';
      node(id,'COIL',{operand:destination});wire(`cmp-${id}`,id,'out','in');
      network.rungs.push({elementIds:network.executionOrder.filter(id=>id!=='$power')});
    };
    input.program.networks.push(network);
    return {network,assign,check};
  };
  return {input,net,constant};
}

test('local numeric writes and increments retain point-in-time values and exclude later writes', () => {
  const {input,net,constant} = localProgram();const n=net(1);
  n.assign('set2','MOVE',{IN:constant(2),OUT1:'counter'});n.check('early',2,'early');
  n.assign('set3','MOVE',{IN:constant(3),OUT1:'counter'});n.assign('inc','INC',{operand:'alias'});n.check('final',4);
  n.assign('later','MOVE',{IN:constant(99),OUT1:'counter'});
  input.network=n.network;input.writerIds=['early','final'];
  const result=compare(input).snapshot;
  assert.equal(result.nodes['cmp-early'].dataInputs.operand1,'2');
  assert.equal(result.nodes.inc.dataInputs.inout,'3');
  assert.equal(result.nodes['cmp-final'].dataInputs.operand1,'4');
  assert.equal(result.nodes.final.expectedValue,'ON');
  assert.equal(result.localValues['#counter'].value,'4');
  assert.deepEqual(result.localWrites.filter(w=>w.name==='#counter').map(w=>w.elementId),['set2','set3','inc']);
  assert.ok(!result.nodes.later);
});

test('local history replays prior networks in position order and preserves disabled assignments', () => {
  const {input,net,constant} = localProgram();
  net(1).assign('set','MOVE',{IN:constant(2),OUT1:'counter'});
  net(2).assign('set','MOVE',{IN:constant(3),OUT1:'counter'},'a');
  net(3).assign('inc','INC',{operand:'counter'});
  const last=net(4);last.check('final',3);
  net(5).assign('future','MOVE',{IN:constant(99),OUT1:'counter'});
  input.network=last.network;input.writerIds=['final'];
  input.program.networks.reverse();input.readings.a.actualValue='false';
  const dependencies=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','dependencies'],
    {input:JSON.stringify({...input,address:'out'})}));
  assert.ok(dependencies.includes('a'),'the batch must read the condition on an earlier local assignment');
  let result=compare(input).snapshot;
  assert.equal(result.nodes['cmp-final'].dataInputs.operand1,'3');
  assert.equal(result.nodes.final.expectedValue,'ON');
  assert.deepEqual(result.localWrites.filter(w=>w.name==='#counter').map(w=>w.networkPosition),[1,3]);
  assert.ok(result.samples.a,'earlier-network prerequisites are returned for one-shot capture');
  input.readings.a.actualValue='true';result=compare(input).snapshot;
  assert.equal(result.nodes['cmp-final'].dataInputs.operand1,'4');
  assert.equal(result.nodes.final.expectedValue,'OFF');
  delete input.readings.a;result=compare(input).snapshot;
  assert.equal(result.nodes['cmp-final'].dataInputs.operand1,'UNKNOWN');
  assert.equal(result.nodes.final.expectedValue,'UNKNOWN');
});

test('local initialization, self assignments and fresh captures use false/zero', () => {
  const {input,net,constant} = localProgram();const n=net(1);
  n.assign('inc','INC',{operand:'counter'});
  n.assign('self','ADD',{IN1:'counter',IN2:constant(2),OUT:'counter'});n.check('final',3);
  input.network=n.network;input.writerIds=['final'];
  for(let repeat=0;repeat<2;repeat++) {
    const result=compare(input).snapshot;
    assert.equal(result.nodes.inc.dataInputs.inout,'0');
    assert.equal(result.nodes.self.dataInputs.in1,'1');
    assert.equal(result.nodes.final.expectedValue,'ON');
    assert.equal(result.localValues['#early'].value,false);
    assert.match(result.localInitialization,/FALSE\/0/);
  }
});

test('indexed operands include earlier local index assignments without prefix collisions', () => {
  const {input,net,constant}=localProgram();
  input.program.symbols.counter.name='#i_L';
  input.program.symbols.other={name:'#i',scope:'Local',type:'DInt'};
  input.program.symbols.alias={name:'"Storage".Level[#i_L].Value',scope:'Global',type:'DInt'};
  net(1).assign('set-index','MOVE',{IN:constant(2),OUT1:'counter'});
  const last=net(2);last.check('final',7);
  input.network=last.network;input.writerIds=['final'];
  input.readings['"Storage".Level[2].Value']={actualValue:'7',lastUpdateTime:input.capturedAt};
  const result=compare(input).snapshot;
  assert.equal(result.samples.alias.resolvedName,'"Storage".Level[2].Value');
  assert.equal(result.nodes['cmp-final'].dataInputs.operand1,'7');
  assert.equal(result.localValues['#i_L'].value,'2');
  assert.deepEqual(Object.keys(result.samples.alias.indexValues),['#i_L']);
});

test('multiSignalTrace returns raw bytes for packed roots and UDT structures alongside scalars', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','packed-batch']),/Packed batch tests passed/);
});

test('machine data embeds ordered local traces in each block definition', () => {
  const {input,net,constant}=localProgram();
  net(1).assign('set','MOVE',{IN:constant(2),OUT1:'counter'});
  const last=net(2);last.assign('inc','INC',{operand:'counter'});last.check('final',3);
  input.program.networks.reverse();
  const result=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','machine-locals'],{input:JSON.stringify(input)}));
  assert.ok(!result.localTrace);
  const block=result.programNodes[0];assert.ok(block.networks);
  const trace=block.localTrace;
  assert.equal(trace.localValues['#counter'].value,'3');
  assert.deepEqual(trace.localWrites.filter(w=>w.name==='#counter').map(w=>w.elementId),['set','inc']);
  const use=trace.networks.find(n=>n.networkRefId===last.network.refId).uses['cmp-final'];
  assert.equal(use.localInputs['<Operand1>'].value,'3');
  assert.match(trace.readingSource,/Cached/);
});

test('integer assignments preserve 64-bit precision and report overflow or divide by zero', () => {
  for(const [instruction,values,type,expected] of [
    ['INC',{inout:'9007199254740993'},'LInt','9007199254740994'],
    ['DIV',{in1:'-7',in2:'2'},'Int','-3'],
    ['SUB',{in1:'21',in2:'1'},'Int','20'],
    ['INC',{inout:'32767'},'Int',null],
    ['DIV',{in1:'7',in2:'0'},'DInt',null]
  ]) {
    const actual=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','assignment'],{input:JSON.stringify({instruction,values,type})}));
    assert.deepEqual(actual,renderer.calculateAssignment(instruction,values,type));
    if(expected===null)assert.equal(actual.status,'ERROR');else {assert.equal(actual.status,'OK');assert.equal(actual.value,expected);}
  }
});

test('LIMIT clamps typed values and reports invalid bounds or unavailable inputs in Java and JavaScript', () => {
  for (const [values,type,expected,status='OK'] of [
    [{mn:'0',in:'-1',mx:'30'},'Int','0'],
    [{mn:'0',in:'20',mx:'30'},'Int','20'],
    [{mn:'0',in:'40',mx:'30'},'Int','30'],
    [{mn:'1.5',in:'2.25',mx:'3.5'},'Real','2.25'],
    [{mn:'1.5',in:'5.25',mx:'3.5'},'LReal','3.5'],
    [{mn:'9007199254740993',in:'9007199254740997',mx:'9007199254740995'},'LInt','9007199254740995'],
    [{mn:'30',in:'5',mx:'0'},'Int','UNKNOWN','ERROR'],
    [{mn:'0',in:'UNKNOWN',mx:'30'},'Int','UNKNOWN','UNKNOWN'],
    [{mn:'0',in:'40000',mx:'30'},'Int','UNKNOWN','ERROR']
  ]) {
    const actual=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','assignment'],
      {input:JSON.stringify({instruction:'LIMIT',values,type})}));
    assert.deepEqual(actual,renderer.calculateAssignment('LIMIT',values,type));
    assert.equal(actual.status,status);assert.equal(actual.value,expected);
  }
});

test('SUB then LIMIT records smi history and indexed MOVE uses the clamped value before later writes', () => {
  for(const [boardCount,expected] of [[0,0],[21,20],[41,30]]) {
    const {input,net,constant}=localProgram();
    input.program.symbols.counter.name='#smi';input.program.symbols.alias.name='#smi';
    input.program.symbols.quality={name:'"0_Data".infeed_boards_arr[#smi].quality',scope:'Global',type:'DInt'};
    input.program.symbols.copy={name:'#quality',scope:'Local',type:'DInt'};
    const n=net(1);
    n.assign('sub','SUB',{IN1:constant(boardCount),IN2:constant(1),OUT:'counter'});
    const limit=n.assign('limit','LIMIT',{MN:constant(0),IN:'alias',MX:constant(30),OUT:'counter'});
    limit.pinDirections.OUT='RETURN';
    n.assign('read-index','MOVE',{IN:'quality',OUT1:'copy'});n.check('final',expected);
    for(const [previous,id] of [['sub','limit'],['limit','read-index'],['read-index','cmp-final']]) {
      const edge=n.network.elements[id].incoming[0];
      n.network.elements.$power.outgoing=n.network.elements.$power.outgoing.filter(c=>c!==edge);
      edge.fromElementId=previous;edge.fromPin='ENO';n.network.elements[previous].outgoing.push(edge);
    }
    n.assign('later','MOVE',{IN:constant(99),OUT1:'counter'});
    input.network=n.network;input.writerIds=['final'];
    input.readings[`"0_Data".infeed_boards_arr[${expected}].quality`]={actualValue:'7',lastUpdateTime:input.capturedAt};
    const result=compare(input).snapshot;
    assert.equal(result.nodes.sub.calculation.value,String(boardCount-1));
    assert.equal(result.nodes.limit.dataInputs.in,String(boardCount-1));
    assert.equal(result.nodes.limit.dataOutputs.OUT,String(expected));
    assert.equal(result.samples.quality.resolvedName,`"0_Data".infeed_boards_arr[${expected}].quality`);
    assert.equal(result.nodes['read-index'].dataInputs.in,'7');
    assert.equal(result.nodes['read-index'].indexInputs.counter.sourceElementId,'limit');
    assert.equal(result.localValues['#smi'].value,String(expected));
    assert.equal(result.nodes.final.expectedValue,'ON');assert.ok(!result.nodes.later);
    assert.deepEqual(result.localWrites.filter(w=>w.name==='#smi').map(w=>[w.elementId,w.after]),
      [['sub',String(boardCount-1)],['limit',String(expected)]]);
  }
});
test('Gt, Lt, Ge and Le evaluate REAL comparisons including equality and incoming rung power', () => {
  const input = fixture();
  input.program.symbols.a = { name: 'ActualPosition', type: 'REAL', memAddress: 'a', address: '%DB1.DBD0' };
  input.program.symbols.b = { name: '2.5', type: 'REAL', scope: 'Constant' };
  const element = input.network.elements.merge;
  element.kind = 'FUNCTION'; element.gate = 'Gt'; element.instruction = 'CMP >';
  element.templateValues = { SrcType: 'Real' }; element.powerInputs = ['in']; element.powerOutputs = ['out'];
  element.operandRefs = { '<Operand1>': 'a', '<Operand2>': 'b' };
  element.pinDirections = { '<Operand1>': 'INPUT', '<Operand2>': 'INPUT', in: 'INPUT', out: 'OUTPUT' };
  input.network.elements['20'].operandRefs = { operand: 'enable' };
  input.program.symbols.enable = { name: 'Enable', type: 'BOOL', memAddress: 'enable' };
  input.readings.enable = { actualValue: 'true', lastUpdateTime: 10000 };
  input.network.elements['20'].outgoing = input.network.elements['20'].outgoing.slice(0, 1);
  input.network.elements.merge.incoming = input.network.elements.merge.incoming.slice(0, 1);
  input.network.elements.merge.incoming[0].toPin = 'in';
  input.readings.a.actualValue = '3.5';
  let result = compare(input);
  assert.equal(result.snapshot.nodes.merge.condition, 'ON');
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
  input.readings.a.actualValue = '2.5';
  assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'OFF');
  input.program.symbols.b.name = '2.5';
  for (const [gate, instruction, below, above] of [['Ge', 'CMP >=', 'OFF', 'ON'], ['Le', 'CMP <=', 'ON', 'OFF']]) {
    element.gate = gate; element.instruction = instruction;
    input.readings.a.actualValue = '2.5';
    assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'ON');
    input.readings.a.actualValue = '1.5';
    assert.equal(compare(input).snapshot.nodes['10'].expectedValue, below);
    input.readings.a.actualValue = '3.5';
    assert.equal(compare(input).snapshot.nodes['10'].expectedValue, above);
  }
  element.gate = 'Lt'; element.instruction = 'CMP <'; input.readings.a.actualValue = '-1.25';
  assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'ON');
  input.readings.enable.actualValue = 'false';
  assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'OFF');
  input.readings.enable.actualValue = 'true';
  for (const invalid of ['', 'NaN', 'Infinity', 'not-a-number']) {
    input.readings.a.actualValue = invalid;
    assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'UNKNOWN');
  }
  input.readings.a.actualValue = '1.00000001'; input.program.symbols.b.name = '1';
  // Both values round to the same IEEE-754 REAL before comparison.
  assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'OFF');
});
test('PContact draws a normal-weight P and temporarily passes incoming rung power', () => {
  const input = fixture(); const contact = input.network.elements['20'];
  contact.gate = 'PContact'; contact.instruction = '--|P|--';
  const enable = { id: 'enable', kind: 'CONTACT', gate: 'Contact', operandRefs: { operand: 'enable' }, incoming: [], outgoing: [], negatedPins: [] };
  input.network.elements.enable = enable; input.program.symbols.enable = { name: 'Enable', memAddress: 'enable' };
  input.network.elements.$power.outgoing = input.network.elements.$power.outgoing.filter(edge => edge.toElementId !== '20');
  contact.incoming = [];
  for (const [from, to] of [['$power', 'enable'], ['enable', '20']]) {
    const edge = { wireId: `${from}-${to}`, fromElementId: from, fromPin: 'out', toElementId: to, toPin: 'in' };
    input.network.elements[from].outgoing.push(edge); input.network.elements[to].incoming.push(edge);
  }
  input.network.executionOrder.splice(1, 0, 'enable'); input.network.rungs[0].elementIds.unshift('enable');
  input.readings.a.actualValue = 'false'; input.readings.b.actualValue = 'false';
  input.readings.enable = { actualValue: 'true', lastUpdateTime: 10000 };
  let result = compare(input);
  assert.equal(result.snapshot.nodes['20'].output, 'ON');
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
  assert.ok(/font-weight="normal" stroke="none"[^>]*>P<\/text>/.test(result.svg));
  assert.ok(result.svg.includes('M -12 -11 V 11 M 12 -11 V 11'));
  input.readings.enable.actualValue = 'false';
  assert.equal(compare(input).snapshot.nodes['20'].output, 'OFF');
  delete input.readings.enable;
  result = compare(input);
  assert.equal(result.snapshot.nodes['20'].output, 'OFF');
  assert.equal(renderer.stateColor('UNKNOWN'), renderer.stateColor('OFF'));
  assert.ok(result.svg.includes('stroke="#2455ff" stroke-linecap="round" stroke-dasharray="3 4"'));
});

test('unknown contact operands default to false before negation while retaining the unknown reading', () => {
  const input = fixture(); delete input.readings.a;
  let result = compare(input);
  assert.equal(result.snapshot.nodes['20'].operand.state, 'UNKNOWN');
  assert.equal(result.snapshot.nodes['20'].condition, 'OFF');
  assert.equal(result.snapshot.nodes['20'].defaultedToFalse, true);
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'OFF');
  input.network.elements['20'].negatedPins.push('operand');
  result = compare(input);
  assert.equal(result.snapshot.nodes['20'].operand.state, 'UNKNOWN');
  assert.equal(result.snapshot.nodes['20'].condition, 'ON');
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'ON');
});

test('SCoil and RCoil retain values while disabled and update subsequent contacts without PLC writes', () => {
  const input = fixture(); const coil = input.network.elements['10'];
  for (const mode of ['S', 'R']) {
    coil.gate = `${mode}Coil`; coil.instruction = `---( ${mode} )---`;
    input.readings.a = { actualValue: 'true', lastUpdateTime: 10000 }; input.readings.b.actualValue = 'false';
    input.readings.out.actualValue = mode === 'S' ? 'false' : 'true';
    let result = compare(input);
    assert.equal(result.snapshot.nodes['10'].expectedValue, mode === 'S' ? 'ON' : 'OFF');
    assert.equal(result.snapshot.nodes['10'].output, 'ON');
    assert.ok(result.svg.includes(`>${mode}</text>`));
    assert.equal(input.readings.out.actualValue, mode === 'S' ? 'false' : 'true');
    input.readings.a.actualValue = 'false';
    result = compare(input);
    assert.equal(result.snapshot.nodes['10'].expectedValue, mode === 'S' ? 'OFF' : 'ON');
    delete input.readings.a;
    assert.equal(compare(input).snapshot.nodes['10'].expectedValue, mode === 'S' ? 'OFF' : 'ON');
    input.readings.out.actualValue = mode === 'S' ? 'true' : 'false';
    assert.equal(compare(input).snapshot.nodes['10'].expectedValue, mode === 'S' ? 'ON' : 'OFF');
  }
  input.readings.a = { actualValue: 'true', lastUpdateTime: 10000 };
  input.readings.out.actualValue = 'true';
  input.program.symbols.local = { name: '#result', scope: 'Local' };
  const after = { id: 'after', kind: 'CONTACT', gate: 'Contact', operandRefs: { operand: 'out' }, incoming: [], outgoing: [], negatedPins: [] };
  const last = { id: 'last', kind: 'COIL', gate: 'Coil', operandRefs: { operand: 'local' }, incoming: [], outgoing: [], negatedPins: [] };
  input.network.elements.after = after; input.network.elements.last = last;
  for (const [from, to] of [['$power', 'after'], ['after', 'last']]) {
    const edge = { fromElementId: from, fromPin: 'out', toElementId: to, toPin: 'in', wireId: `${from}-${to}` };
    input.network.elements[from].outgoing.push(edge); input.network.elements[to].incoming.push(edge);
  }
  input.network.executionOrder.push('after', 'last'); input.network.rungs.push({ elementIds: ['after', 'last'] }); input.writerIds = ['last'];
  assert.equal(compare(input).snapshot.nodes.last.expectedValue, 'OFF');
  coil.gate = 'SCoil'; coil.instruction = '---( S )---';
  assert.equal(compare(input).snapshot.nodes.last.expectedValue, 'ON');
});

test('CALCULATE safely evaluates the supplied six-input equation and catches invalid calculations', () => {
  const equation = '(SQRT(ABS(IN1+IN6-IN2)/IN3)*IN4)+IN5';
  const inputs = { IN1: 20, IN2: 9, IN3: 4, IN4: 3, IN5: 1, IN6: 5 };
  const calculate = (text, values) => {
    const javaResult = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'formula'],
      { input: JSON.stringify({ equation: text, inputs: values, type: 'REAL' }) }));
    assert.deepEqual(javaResult, renderer.calculateEquation(text, values, 'REAL'));
    if (installedRenderer) assert.deepEqual(javaResult, installedRenderer.calculateEquation(text, values, 'REAL'));
    return javaResult;
  };
  assert.equal(calculate(equation, inputs).value, 7);
  for (const invalid of [
    { equation, inputs: { ...inputs, IN3: 0 } },
    { equation, inputs: { ...inputs, IN3: -4 } },
    { equation, inputs: { ...inputs, IN6: 'UNKNOWN' } },
    { equation: 'IN1 + )', inputs },
    { equation: 'process.exit()', inputs },
    { equation: 'IN1; 123', inputs },
    { equation: 'SQRT(' + '('.repeat(70) + 'IN1' + ')'.repeat(71), inputs }
  ]) {
    const result = calculate(invalid.equation, invalid.inputs);
    assert.equal(result.value, 'UNKNOWN'); assert.equal(result.status, 'UNKNOWN'); assert.ok(result.reason);
  }
  assert.equal(calculate('-IN1 + ABS(-2) * (3 + 1e1)', { IN1: 2 }).value, 24);
});

test('CALCULATE snapshots display OUT and feed their numeric result into a following comparison', () => {
  const input = fixture(); input.program.symbols = {};
  const calc = { id: 'calc', gate: 'Calc', kind: 'FUNCTION', instruction: 'CALCULATE',
    equation: '(SQRT(ABS(IN1+IN6-IN2)/IN3)*IN4)+IN5', equationValid: true, disableENO: true,
    templateValues: { Card: '6', SrcType: 'Real' }, pinDirections: { EN: 'INPUT', OUT: 'OUTPUT' },
    powerInputs: ['EN'], powerOutputs: [], operandRefs: {}, incoming: [], outgoing: [], negatedPins: [] };
  const values = [20, 9, 4, 3, 1, 5]; input.readings = {};
  values.forEach((value, index) => {
    const ref = `v${index + 1}`; calc.pinDirections[`IN${index + 1}`] = 'INPUT'; calc.operandRefs[`IN${index + 1}`] = ref;
    input.program.symbols[ref] = { name: ref, type: 'REAL', memAddress: ref };
    input.readings[ref] = { actualValue: String(value), lastUpdateTime: 10000 };
  });
  const power = { id: '$power', kind: 'POWER_RAIL', gate: 'Powerrail', incoming: [], outgoing: [] };
  const gt = { id: 'gt', gate: 'Gt', kind: 'FUNCTION', instruction: 'CMP >', templateValues: { SrcType: 'Real' },
    pinDirections: { in: 'INPUT', out: 'OUTPUT', '<Operand1>': 'INPUT', '<Operand2>': 'INPUT' },
    powerInputs: ['in'], powerOutputs: ['out'], operandRefs: { '<Operand2>': 'limit' }, incoming: [], outgoing: [], negatedPins: [] };
  input.program.symbols.limit = { name: '8', type: 'REAL', scope: 'Constant' };
  const coil = { id: 'out', gate: 'Coil', kind: 'COIL', operandRefs: { operand: 'target' }, incoming: [], outgoing: [], negatedPins: [] };
  input.program.symbols.target = { name: 'Target', memAddress: 'target' };
  input.readings.target = { actualValue: 'true', lastUpdateTime: 10000 };
  input.network.elements = { '$power': power, calc, gt, out: coil };
  for (const [from, fromPin, to, toPin] of [['$power', 'out', 'calc', 'EN'], ['$power', 'out', 'gt', 'in'],
    ['calc', 'OUT', 'gt', '<Operand1>'], ['gt', 'out', 'out', 'in']]) {
    const edge = { wireId: `${from}-${to}`, fromElementId: from, fromPin, toElementId: to, toPin };
    input.network.elements[from].outgoing.push(edge); input.network.elements[to].incoming.push(edge);
  }
  input.network.executionOrder = ['$power', 'calc', 'gt', 'out'];
  input.network.rungs = [{ elementIds: ['calc', 'gt', 'out'] }]; input.writerIds = ['out'];
  let result = compare(input);
  assert.equal(result.snapshot.nodes.calc.calculation.value, 7);
  assert.equal(result.snapshot.samples.v1.available, true);
  assert.equal(result.snapshot.samples.v1.reason, '');
  assert.equal(result.snapshot.nodes.gt.dataInputs.operand1, 7);
  assert.equal(result.snapshot.nodes.out.expectedValue, 'OFF');
  assert.ok(result.svg.includes('OUT: 7')); assert.ok(result.svg.includes('IN6'));
  input.readings.v3.actualValue = '0';
  result = compare(input);
  assert.equal(result.snapshot.nodes.calc.calculation.value, 'UNKNOWN');
  assert.equal(result.snapshot.nodes.gt.output, 'UNKNOWN');
  assert.ok(result.svg.includes('OUT: UNKNOWN'));
});

test('typed OR uses its selected width, exact bit strings, and configurable input count', () => {
  const calculate = (type, inputs, count = 2) => {
    const javaResult = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'typed-or'],
      { input: JSON.stringify({ type, inputs, count }) }));
    assert.deepEqual(javaResult, renderer.calculateOr(inputs, type, count));
    if (installedRenderer) assert.deepEqual(javaResult, installedRenderer.calculateOr(inputs, type, count));
    return javaResult;
  };
  for (const [type, first, second, result] of [
    ['BYTE', '16#80', '16#01', '129'], ['WORD', 'W#16#00F0', '16#000F', '255'],
    ['DWORD', '16#80000000', '1', '2147483649'],
    ['LWORD', '16#8000000000000000', '1', '9223372036854775809']
  ]) {
    const actual = calculate(type, { IN1: first, IN2: second });
    assert.equal(actual.value, result); assert.equal(actual.outputType, type);
  }
  assert.equal(calculate('BOOL', { IN1: false, IN2: true }).value, true);
  assert.equal(calculate('WORD', { IN1: 1, IN2: 2, IN3: 4 }, 3).value, '7');
  assert.equal(calculate('BYTE', { IN1: 256, IN2: 1 }).value, 'UNKNOWN');
  assert.equal(calculate('WORD', { IN1: 1 }).value, 'UNKNOWN');
  assert.equal(calculate('REAL', { IN1: 1, IN2: 2 }).value, 'UNKNOWN');
});

test('Or is a typed instruction block, while Not is an inline inversion of preceding rung power', () => {
  const input = fixture(); const element = input.network.elements.merge;
  element.kind = 'FUNCTION'; element.gate = 'Or'; element.instruction = 'OR';
  element.templateValues = { Card: '2', SrcType: 'Word' }; element.powerInputs = ['EN']; element.powerOutputs = ['ENO'];
  element.disableENO = true;
  element.operandRefs = { IN1: 'a', IN2: 'b' }; element.pinDirections = { EN: 'INPUT', IN1: 'INPUT', IN2: 'INPUT', OUT: 'OUTPUT', ENO: 'OUTPUT' };
  input.program.symbols.a.type = 'WORD'; input.program.symbols.b.type = 'WORD';
  input.readings.a.actualValue = '1'; input.readings.b.actualValue = '2';
  const edge = { wireId: 'enable', fromElementId: '$power', fromPin: 'out', toElementId: 'merge', toPin: 'EN' };
  input.network.elements.$power.outgoing.push(edge); element.incoming = [edge];
  input.writerIds = ['merge'];
  let result = compare(input);
  assert.equal(result.snapshot.nodes.merge.dataOutputs.OUT, '3');
  assert.equal(result.snapshot.nodes.merge.calculation.outputType, 'WORD');
  assert.ok(result.svg.includes('OUT: 3'));
  assert.ok(result.svg.includes('#8993a3'));
  element.kind = 'NOT'; element.gate = 'Not'; element.instruction = '--|NOT|--';
  element.operandRefs = {}; element.powerInputs = ['in']; element.powerOutputs = ['out'];
  element.incoming = input.network.elements['20'].outgoing.slice(0, 1); element.incoming[0].toPin = 'in';
  element.outgoing[0].fromPin = 'out';
  input.readings.a.actualValue = 'true'; input.writerIds = ['10'];
  result = compare(input);
  assert.equal(result.snapshot.nodes.merge.output, 'OFF');
  assert.equal(result.snapshot.nodes['10'].expectedValue, 'OFF');
  assert.ok(result.svg.includes('>NOT</text>')); assert.ok(!result.scene.blocks.merge);
  input.readings.a.actualValue = 'false';
  assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'ON');
  delete input.readings.a;
  assert.equal(compare(input).snapshot.nodes['10'].expectedValue, 'ON');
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
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'PackedValuesSmokeTest', 'optimized']), /Optimized DB2: all nine values/);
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

test('IEC_TIMER inspection shows members without enabling individual actions', () => {
  const inspectionDirectory = process.env.IBA_INSPECTION_DIR || path.join(root, 'electron/src/iba');
  const React = require('react');
  const { renderToStaticMarkup } = require('react-dom/server');
  const code = require('esbuild').buildSync({
    entryPoints: [path.join(inspectionDirectory, 'MonitoringTable.js')],
    bundle: true, platform: 'node', format: 'cjs', write: false,
    packages: 'external', loader: { '.js': 'jsx', '.css': 'empty' }, jsx: 'automatic'
  }).outputFiles[0].text;
  const module = { exports: {} };
  new Function('module', 'exports', 'require', code)(module, module.exports, require);
  const children = ['IN', 'PT', 'Q', 'ET'].map(name => ({
    name, type: name === 'IN' || name === 'Q' ? 'BOOL' : 'TIME', packedOnly: true,
    readable: false, actualValue: '', children: []
  }));
  const markup = renderToStaticMarkup(React.createElement(module.exports.default, {
    data: { name: 'Timer', type: 'STRUCT', structName: 'IEC_TIMER', children,
      packedInspection: { payloadHex: '00 01 02', byteLength: 3 } },
    keyPath: ['test-plc', 'dbList', 0, 'values', 0], showWriteInputs: true,
    onPeekItem() {}, onSelectObject() {}, onWriteValue() {}
  }));
  assert.ok(markup.includes('Peek Timer'));
  assert.ok(!markup.includes('00 01 02'), 'raw packed inspection printout is disabled');
  for (const name of ['IN', 'PT', 'Q', 'ET']) {
    assert.ok(markup.includes(`Select ${name}`));
    assert.ok(!markup.includes(`Peek ${name}`));
    assert.ok(!markup.includes(`Value to download for ${name}`));
    assert.ok(!markup.includes(`Drag ${name} to a group`));
  }
  assert.equal((markup.match(/disabled=""/g) || []).length, 4);
  const helperCode = require('esbuild').buildSync({
    entryPoints: [path.join(inspectionDirectory, 'peekItem.js')],
    bundle: true, platform: 'node', format: 'cjs', write: false
  }).outputFiles[0].text;
  const helper = { exports: {} };
  new Function('module', 'exports', 'require', helperCode)(helper, helper.exports, require);
  const session = { schemaHash: 'unchanged', dbList: [{ memAddress: 'DB1', values: [{ memAddress: 'timer', children }] }] };
  const inspection = { memAddress: 'timer', capturedAt: 100, payloadHex: '00 01 02' };
  const updated = helper.exports.applyPackedInspection(session, inspection);
  assert.equal(updated.dbList[0].values[0].packedInspection, inspection);
  assert.equal(updated.schemaHash, session.schemaHash);
  assert.equal(session.dbList[0].values[0].packedInspection, undefined);
  assert.equal(helper.exports.applyPackedInspection(updated, inspection), updated);
  // A current-state capture may precede the requested session schema.
  const pending = helper.exports.applyPackedInspection({ schemaHash: 'unchanged' }, inspection);
  const lateSchema = { ...pending, dbList: session.dbList };
  const attached = helper.exports.applyPackedInspection(lateSchema, inspection);
  assert.equal(attached.dbList[0].values[0].packedInspection, inspection);
  // A later schema response must not erase the live capture or let an older one replace it.
  const merged = helper.exports.mergePackedInspection(updated, session);
  assert.equal(merged.dbList[0].values[0].packedInspection, inspection);
  const stale = helper.exports.mergePackedInspection(updated, { ...session,
    packedInspection: { ...inspection, capturedAt: 99, payloadHex: 'old' } });
  assert.equal(stale.dbList[0].values[0].packedInspection.payloadHex, '00 01 02');
  const rootInspection = { ...inspection, memAddress: 'DB1', optimized: true };
  const rootSession = helper.exports.mergePackedInspection({ packedInspection: rootInspection }, session);
  const exportJson = JSON.parse(JSON.stringify(rootSession.dbList[0]));
  assert.deepEqual(exportJson.packedInspection, rootInspection, 'DB export includes the captured payload');
  assert.equal(exportJson.optimized, true, 'DB export includes detected optimized layout');
  const standard = helper.exports.applyPackedInspection(rootSession, { ...rootInspection, capturedAt: 101, optimized: false });
  assert.equal(standard.dbList[0].optimized, false);
  const formatted = helper.exports.formatOptimizedMembers([
    { name: 'Act_pos', type: 'REAL', reportedOffset: '448', offset: 'DB123.DBD60', memAddress: '8A0E007B-0037', children: [] },
    { name: 'Switch_on', type: 'BOOL', reportedOffset: '736', children: [] },
    { name: 'Nested', type: 'STRUCT', reportedOffset: '320', children: [
      { name: 'Value', type: 'REAL', reportedOffset: '32', children: [] }
    ] }
  ], 123);
  assert.equal(formatted[0].offset, 'ODB123.DBD448');
  assert.equal(formatted[0].memAddress, '8A0E007B-0037');
  assert.equal(formatted[1].offset, 'ODB123.DBX736');
  assert.equal(formatted[2].children[0].offset, 'ODB123.DBD352');
  const decoded = { ...rootInspection, capturedAt: 101, decoding: {
    status: 'PROVISIONAL', values: { IN: 'true', PT: '1000', Q: 'false', ET: '250' }
  } };
  const decodedSchema = { dbList: [{ memAddress: 'DB1', values: children }] };
  const hydrated = helper.exports.mergePackedInspection({ packedInspection: decoded }, decodedSchema);
  assert.deepEqual(hydrated.dbList[0].values.map(field => field.actualValue), ['true', '1000', 'false', '250']);
  assert.ok(hydrated.dbList[0].values.every(field => field.readable === false && field.lastUpdateTime === 101));
  const decodedMarkup = renderToStaticMarkup(React.createElement(module.exports.default, {
    data: { name: 'Timer', type: 'STRUCT', structName: 'IEC_TIMER', children: hydrated.dbList[0].values },
    keyPath: ['test-plc', 'dbList', 0, 'values', 0], showWriteInputs: true,
    onPeekItem() {}, onSelectObject() {}, onWriteValue() {}
  }));
  assert.equal((decodedMarkup.match(/>provisional</g) || []).length, 0);
  assert.ok(decodedMarkup.includes('1000') && decodedMarkup.includes('250'));
  const renderDatabases = showSystemStructs => renderToStaticMarkup(React.createElement(module.exports.default, {
    data: { dbList: [
      { name: 'NormalDB', dbNumber: 1, memAddress: 'normal', values: [] },
      { name: 'SystemTimer', dbNumber: 126, memAddress: 'DB1', systemDb: true, values: children }
    ] }, keyPath: ['test-plc'], showSystemStructs, onPeekItem() {}
  }));
  const hiddenSystems = renderDatabases(undefined);
  assert.ok(hiddenSystems.includes('NormalDB') && !hiddenSystems.includes('SystemTimer'), 'system DBs are hidden by default');
  const visibleSystems = renderDatabases(true);
  assert.ok(visibleSystems.includes('NormalDB') && visibleSystems.includes('SystemTimer'), 'switch reveals system DBs');
  const metadataMarkup = renderToStaticMarkup(React.createElement(module.exports.default, {
    data: { name: 'SystemTimer', dbNumber: 126, systemDb: true, values: [] },
    keyPath: ['test-plc', 'dbList', 0], showSystemStructs: true
  }));
  assert.ok(!metadataMarkup.includes('systemDb'), 'systemDb is metadata, not a monitoring row');
  const unsupported = helper.exports.applyPackedInspection(hydrated, {
    ...decoded, capturedAt: 102, decoding: { status: 'UNSUPPORTED' }
  });
  assert.ok(unsupported.dbList[0].values.every(field => field.actualValue === '' && field.lastUpdateTime === 0));
});

const ibaSource = JSON.parse(fs.readFileSync(path.join(root, 'electron/react-baseline.json'), 'utf8')).source;
const wiredIba = process.env.IBA_RENDERER_DIR || ibaSource;
function wiredModule(name) {
  const code = require('esbuild').buildSync({ entryPoints: [path.join(wiredIba, name)], bundle: true,
    platform: 'node', format: 'cjs', write: false, loader: { '.js': 'jsx' }, jsx: 'automatic',
    external: ['react', 'react/jsx-runtime', 'axios', '@mui/*'] }).outputFiles[0].text;
  const module = { exports: {} };
  new Function('module', 'exports', 'require', code)(module, module.exports, require);
  return module.exports;
}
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

test('wired IBA uses the generated core and retains network controls and SVG drawing',
  { skip: !fs.existsSync(path.join(wiredIba, 'ladder.generated.js')) }, () => {
    assert.ok(installedRenderer, 'Generated renderer is installed in IBA');
    const React = require('react');
    const { renderToStaticMarkup } = require('react-dom/server');
    const input = fixture();
    const snapshot = renderer.captureSnapshot(input.program, input.network, ['10'], input.readings, true, 10000);
    assert.equal(snapshot.samples.a.memAddress, 'a');
    assert.equal(snapshot.samples.a.available, true);
    const LadderDiagram = wiredModule('LadderDiagram.js').default;
    assert.equal(typeof wiredModule('ProgramBlocks.js').default, 'function');
    const markup = renderToStaticMarkup(React.createElement(LadderDiagram, { program: input.program, network: input.network, snapshot }));
    assert.ok(markup.includes('Save SVG')); assert.ok(markup.includes('Save JSON'));
    assert.ok(markup.includes('aria-expanded="true"')); assert.ok(markup.includes('data-element-id="10"'));
  });

test('wired global-coil capture waits for exploreSignal and selects the matching completed snapshot',
  { skip: !fs.existsSync(path.join(wiredIba, 'captureProgramSnapshot.js')) }, async () => {
    const { captureProgramSnapshot } = wiredModule('captureProgramSnapshot.js');
    const input = fixture(); const calls = []; let complete; let finished = false;
    const snapshot = { nodes: { '10': { expectedValue: 'OFF' } }, coilId: 'earlier-writer', capturedAt: 1234 };
    const pending = captureProgramSnapshot({ program: input.program, network: input.network, coilId: '10',
      readSymbol: address => input.readings[address], connected: true,
      post: (endpoint, body) => { calls.push({ endpoint, body }); return new Promise(resolve => { complete = resolve; }); }
    }).then(result => { finished = true; return result; });
    await Promise.resolve();
    assert.equal(finished, false);
    assert.deepEqual(calls, [{ endpoint: 'exploreSignal', body: { memAddress: 'out' } }]);
    complete({ data: { images: [{ relationId: 999, networkRefId: 'n1', writers: [{ elementId: '10' }] },
      { relationId: 101, networkRefId: 'n1', writers: [{ elementId: '10' }], snapshot }] } });
    assert.deepEqual(await pending, { ...snapshot, coilId: '10' });
    await assert.rejects(captureProgramSnapshot({ program: input.program, network: input.network, coilId: '10',
      connected: true, post: async () => ({ data: { images: [] } }) }), /No snapshot returned/);
  });

test('wired local-coil capture waits for deduplicated one-shot inputs and evaluates their fresh results',
  { skip: !fs.existsSync(path.join(wiredIba, 'captureProgramSnapshot.js')) }, async () => {
    const { captureProgramSnapshot } = wiredModule('captureProgramSnapshot.js');
    const input = fixture(); input.program.symbols.out = { name: '#out', scope: 'Local' };
    const calls = [];
    const result = await captureProgramSnapshot({ program: input.program, network: input.network, coilId: '10',
      readSymbol: address => input.readings[address], connected: true,
      post: async (endpoint, body) => {
        calls.push({ endpoint, body });
        return { data: { trace: { memAddress: body.memAddress, value: 'false', lastUpdateTime: Date.now() } } };
      }
    });
    assert.deepEqual(new Set(calls.map(call => call.body.memAddress)), new Set(['a', 'b']));
    assert.equal(calls.length, 2); assert.ok(calls.every(call => call.endpoint === 'traceSignal'));
    assert.equal(result.nodes['10'].expectedValue, 'OFF');
    const cached = await captureProgramSnapshot({ program: input.program, network: input.network, coilId: '10',
      readSymbol: address => input.readings[address], connected: false,
      post: async () => { throw new Error('Disconnected capture should use the cache'); } });
    assert.equal(cached.nodes['10'].expectedValue, 'ON');
  });
