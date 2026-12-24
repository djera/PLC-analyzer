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
  'org/eclipse/jetty', 'org/slf4j/slf4j-api/1.7.36', 'org/slf4j/slf4j-simple/1.7.36',
  'org/pcap4j/pcap4j-core/1.8.2', 'net/java/dev/jna/jna/5.3.1'
].flatMap(group => jars(path.join(repository, group))).filter(file => !file.includes(`${path.sep}jetty${path.sep}`) || file.includes('9.4.15.v20190215'));
const classpath = [output, path.join(root, 'target/classes'), ...libraries].join(path.delimiter);
function run(executable, args, options = {}) {
  const { onStderr, ...spawnOptions } = options;
  const result = spawnSync(executable, args, { cwd: root, encoding: 'utf8', timeout: 60000, ...spawnOptions });
  if (onStderr) onStderr(result.stderr);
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
    'src/djera/analyzer/program/LadderRenderer.java', 'src/djera/analyzer/program/SclNormalizer.java', 'src/djera/analyzer/program/SclBuiltins.java', 'src/djera/analyzer/program/SclMemoryAccess.java', 'src/djera/analyzer/program/SclTimeOperations.java', 'src/djera/session/manager/SignalExplorer.java',
    'src/djera/session/manager/SignalNameResolver.java',
    'src/djera/session/manager/Session.java', 'src/djera/session/manager/ProgramCallContext.java', 'src/djera/session/manager/CallInputProjection.java', 'src/djera/control/http/ApiServlet.java',
    'src/djera/session/manager/SessionManager.java', 'src/djera/analyzer/models/DBValue.java',
    'src/djera/analyzer/drive/LenzeSnapshot.java', 'src/djera/analyzer/drive/FuSnapshotArchive.java',
    'src/djera/analyzer/models/Device.java',
    'src/djera/analyzer/models/HardwareConfiguration.java', 'src/djera/control/dbstorage/SessionStore.java',
    'src/djera/analyzer/helpers/ProgramRawDump.java',
    'src/djera/analyzer/helpers/StructuredIoMetadata.java',
    'src/djera/analyzer/models/AnalyzerFrontendRequest.java',
    'src/djera/session/manager/SessionSchemaHash.java',
    'src/djera/analyzer/models/DataBlock.java', 'src/djera/analyzer/models/S7AddressList.java', 'src/djera/analyzer/models/IecTimerInspection.java', 'src/djera/analyzer/models/DtlValue.java',
    'src/djera/analyzer/models/S7CommPlusPacket.java',
    'src/djera/analyzer/AuthorizationData.java', 'src/djera/analyzer/PublicKeyLoader.java',
    'src/djera/analyzer/PlcIdentitySnapshot.java',
    'src/djera/analyzer/ProfinetDiscovery.java', 'src/djera/analyzer/SnmpIdentity.java',
    'src/djera/analyzer/program/elements/ElementRegistry.java', 'src/djera/analyzer/helpers/ProgramNodeParser.java',
    'src/djera/analyzer/models/ProgramNode.java', 'src/djera/analyzer/program/elements/ProgramElementFactory.java',
    'src/djera/analyzer/program/elements/instructions/CalculateElement.java',
    'src/djera/analyzer/program/elements/instructions/OrElement.java',
    'src/djera/analyzer/program/elements/instructions/ScaleXElement.java',
    'src/djera/analyzer/program/elements/instructions/PositiveEdgeContactElement.java',
    'src/djera/analyzer/program/elements/instructions/NormallyOpenContactElement.java',
    'src/djera/analyzer/program/elements/instructions/NormallyClosedContactElement.java',
    'src/djera/analyzer/PLCS7PlusConn.java', 'src/djera/control/ws/WsServer.java', 'tools/PollingLoopTest.java', 'tools/SignalApiTest.java', 'tools/NetworkViewTest.java', 'tools/PackedValuesSmokeTest.java', 'tools/SafetySymbolsSmokeTest.java',
    'tools/CreateObjectParserSmokeTest.java', 'tools/AuthorizationDiagnosticsSmokeTest.java', 'tools/ScaleXSmokeTest.java', 'tools/UdtIdentitySmokeTest.java', 'tools/StructuredIoSmokeTest.java']);
});

test('structured physical I/O exports captured member types, layouts and definition identities without inventing read LIDs', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'StructuredIoSmokeTest']),
    /Structured I\/O captured layouts, hierarchy, source limitations, conflicts and restoration passed/);
});

test('captured FB17 and DB43 types export their explicit shared UDT definition identity', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'UdtIdentitySmokeTest']),
    /Captured FB17\/DB43 UDT definition identity, context export and unrelated-type regressions passed/);
});

test('CreateObject variable-length object IDs preserve captured CPU information and authentication', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'djera.analyzer.models.CreateObjectParserSmokeTest']),
    /CreateObject variable-length IDs, captured CPU identity and authentication passed/);
});

test('PLC authorization diagnostics preserve public-key lookup and missing-response payload errors', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'djera.analyzer.AuthorizationDiagnosticsSmokeTest']),
    /Public-key lookup, CPU diagnostics and authentication failures passed/);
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

test('safety symbol flags survive parsing and export while requested safety diagnostics are suppressed', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SafetySymbolsSmokeTest']),/Safety symbol flags, client export and scoped parser diagnostics passed/);
});

test('safety highlights apply to operand text and block names with EN above the other inputs', () => {
  const section=(svg,id)=>{
    const start=svg.indexOf(`<g data-element-id="${id}"`);assert.ok(start>=0);
    const end=svg.indexOf('<g data-element-id=',start+1);return svg.slice(start,end<0?svg.lastIndexOf('</svg>'):end);
  };
  const input=fixture();const original=compare(input);
  input.program.symbols.a.failSafe=true;input.program.symbols.out.failSafe=true;
  const highlighted=compare(input);
  assert.ok(section(highlighted.svg,'20').includes('class="fail-safe-label"'));
  assert.ok(section(highlighted.svg,'10').includes('class="fail-safe-label"'));
  assert.ok(!section(highlighted.svg,'3').includes('data-fail-safe'));
  assert.deepEqual(highlighted.svg.match(/<path class="ladder-wire-segment"[^>]*>/g),original.svg.match(/<path class="ladder-wire-segment"[^>]*>/g),'Safety metadata does not change wire power colors');
  const blockInput=enableInstructionFixture('FDBACK',{FEEDBACK:'true',QBAD_FIO:'false'},'Bool');
  const block=blockInput.network.elements.block;
  block.calleeSymbolRefId='instruction';block.instanceSymbolRefId='instance';block.instanceDbNumber=9;block.instanceName='Area-XC-FB';
  blockInput.program.symbols.instruction={name:'FDBACK',scope:'Instruction',failSafe:true};
  blockInput.program.symbols.instance={name:'Area-XC-FB',failSafe:true};
  blockInput.program.symbols['value:QBAD_FIO'].failSafe=true;
  block.pinDirections={ON:'INPUT',FEEDBACK:'INPUT',QBAD_FIO:'INPUT',EN:'INPUT',OUT:'OUTPUT',ENO:'OUTPUT'};
  const result=compare(blockInput),geometry=result.scene.blocks.block;
  assert.equal(geometry.left[0].name,'EN');
  assert.deepEqual(geometry.left.slice(1).map(p=>p.name),['ON','FEEDBACK','QBAD_FIO']);
  assert.ok(section(result.svg,'block').includes('class="fail-safe-block-name"'));
  assert.match(section(result.svg,'block'),/class="fail-safe-block-name"[^>]*height="16"[^>]*fill="#ffff40"/);
  assert.ok(section(result.svg,'block').includes('fill="#e1e1e9"'),'Block body retains its normal background');
  assert.ok(section(result.svg,'block').includes('class="fail-safe-label"'),'Instance names and safety operands are highlighted');
  assert.equal(geometry.left.find(p=>p.name==='QBAD_FIO').failSafe,true);
  assert.ok(!geometry.left.find(p=>p.name==='FEEDBACK').failSafe);
  for(const symbol of Object.values(blockInput.program.symbols))symbol.failSafe=false;
  assert.ok(!compare(blockInput).svg.includes('data-fail-safe'));
});

test('overlapping branch wire segments are merged once and OFF remains dotted blue', () => {
  const segments=[];
  renderer.addWireSegment(segments,'V',500,100,300,'OFF');
  renderer.addWireSegment(segments,'V',500,200,400,'OFF');
  renderer.addWireSegment(segments,'V',500,400,200,'OFF');
  assert.deepEqual(renderer.mergeWireSegments(segments),[{axis:'V',fixed:500,start:100,end:400,state:'OFF'}]);
  renderer.addWireSegment(segments,'V',500,300,450,'UNKNOWN');
  renderer.addWireSegment(segments,'V',500,250,350,'ON');
  assert.deepEqual(renderer.mergeWireSegments(segments),[
    {axis:'V',fixed:500,start:100,end:250,state:'OFF'},
    {axis:'V',fixed:500,start:250,end:350,state:'ON'},
    {axis:'V',fixed:500,start:350,end:450,state:'UNKNOWN'}
  ]);
  const input=fixture();input.readings.a.actualValue='false';input.readings.b.actualValue='false';
  input.program.symbols.c={name:'Branch3',type:'Bool',memAddress:'c'};input.readings.c={actualValue:'false',lastUpdateTime:input.capturedAt};
  input.network.elements['4']={id:'4',kind:'CONTACT',gate:'Contact',operandRefs:{operand:'c'},incoming:[],outgoing:[],negatedPins:[]};
  for(const [from,to,toPin]of [['$power','4','in'],['4','merge','in3']]){
    const edge={wireId:from+'-'+to,fromElementId:from,fromPin:'out',toElementId:to,toPin};
    input.network.elements[from].outgoing.push(edge);input.network.elements[to].incoming.push(edge);
  }
  input.network.elements.merge.templateValues.Card='3';
  input.network.executionOrder=['$power','20','3','4','merge','10'];input.network.rungs[0].elementIds=['20','3','4','merge','10'];
  const result=compare(input);
  const vertical=[...result.svg.matchAll(/<path class="ladder-wire-segment" d="M ([\d.-]+) ([\d.-]+) V ([\d.-]+)"[^>]*>/g)];
  assert.ok(vertical.length>0);
  for(const path of vertical)assert.match(path[0],/stroke="#2455ff"[^>]*stroke-dasharray="3 4"/);
  for(let i=0;i<vertical.length;i++)for(let j=i+1;j<vertical.length;j++)if(vertical[i][1]===vertical[j][1])
    assert.ok(Math.max(Number(vertical[i][2]),Number(vertical[j][2]))>=Math.min(Number(vertical[i][3]),Number(vertical[j][3])),'Shared vertical sections are emitted only once');
  assert.equal(result.snapshot.nodes['10'].expectedValue,'OFF');
});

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

function packedTimerFixture() {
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
  return input;
}

test('TON and TOF honor captured Q and stay unknown when Q is unavailable', async () => {
  const input = packedTimerFixture(),timer=input.network.elements.timer;
  input.readings['timer-db'] = { timerValues: { IN: 'true', PT: '1000', Q: 'false', ET: '250' }, lastUpdateTime: input.capturedAt };
  const originalReadings=JSON.parse(JSON.stringify(input.readings));
  let result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'OFF');
  assert.equal(result.snapshot.nodes.timer.timer.state, 'OFF');
  assert.equal(result.snapshot.nodes.timer.timer.output, 'OFF');
  assert.equal(result.snapshot.nodes.timer.timer.values.Q,'false');
  assert.notEqual(result.snapshot.nodes.timer.timer.assumed,true);
  assert.deepEqual(input.readings,originalReadings,'A snapshot must not overwrite the captured packed timer values');
  assert.deepEqual(compare(input).snapshot,result.snapshot,'Repeated captures of the same input must agree');
  assert.equal(result.snapshot.nodes.timer.timer.status, 'OK');
  assert.equal(Object.hasOwn(result.snapshot.nodes.timer.timer,'provisional'),false);
  assert.equal(result.snapshot.nodes.timer.dataOutputs.ET, '250');
  assert.ok(!result.svg.includes('provisional') && !result.svg.includes('250/1000'), 'timer diagnostics are disabled while snapshot data remains available');
  input.readings['timer-db'].timerValues.Q = 'true'; input.readings['timer-db'].timerValues.ET = '1000';
  result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'ON');
  timer.instruction = 'TOF'; input.readings.a.actualValue = 'false';
  input.readings['timer-db'].timerValues = { IN: 'false', PT: '1000', Q: 'true', ET: '250' };
  result = compare(input);
  assert.equal(result.snapshot.nodes.timer.input, 'OFF');
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'ON', 'Captured TOF Q stays true while IN is false');
  input.readings['timer-db'].timerValues.Q = 'false';
  result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'OFF', 'Captured TOF Q stays false while IN is false');
  input.readings.a.actualValue='true';
  assert.equal(compare(input).snapshot.nodes.coil.expectedValue,'OFF');
  for (const instruction of ['TON','TOF']) for (const incoming of ['true','false']) for (const q of [undefined,'UNKNOWN','invalid']) {
    timer.instruction=instruction;
    input.readings.a.actualValue=incoming;
    input.readings['timer-db'].timerValues={IN:incoming,PT:'1000',ET:'250',...(q===undefined?{}:{Q:q})};
    result=compare(input);
    assert.equal(result.snapshot.nodes.coil.expectedValue,'UNKNOWN',`${instruction}: missing Q cannot follow IN=${incoming}`);
    assert.equal(result.snapshot.nodes.timer.timer.status,'UNKNOWN');
    assert.notEqual(result.snapshot.nodes.timer.timer.assumed,true);
    assert.deepEqual(result.snapshot.nodes.timer.timer.values,input.readings['timer-db'].timerValues);
    assert.equal(result.snapshot.nodes.timer.dataOutputs.ET,'250','Known ET is retained when Q is unavailable');
  }
  delete input.readings['timer-db'];
  result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'UNKNOWN');
  assert.equal(result.snapshot.nodes.timer.dataOutputs.ET,'UNKNOWN');
  delete input.readings.a;
  result = compare(input);
  assert.equal(result.snapshot.nodes.coil.expectedValue, 'UNKNOWN');
  assert.equal(result.snapshot.nodes.timer.timer.state,'UNKNOWN');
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
        timerValues: { IN: 'false', PT: '1000', Q: 'true', ET: '250' }, lastUpdateTime: 1234
      } } } };
    }
  });
  assert.equal(calls[0].endpoint, 'multiSignalTrace');
  assert.deepEqual(new Set(calls[0].body.memAddresses), new Set(['a', 'timer-db']));
  assert.equal(snapshot.nodes.coil.expectedValue, 'ON', 'local-coil capture uses fresh packed timer state');
});

test('captured IEC TON packets decode PT ET IN Q and propagate real Q through Java and frontend snapshots', () => {
  const samples=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','iec-timer-captures']));
  assert.equal(samples.length,3);
  for(const [index,sample] of samples.entries()) {
    const input=packedTimerFixture();
    input.readings['timer-db']=sample;input.capturedAt=sample.lastUpdateTime;
    const result=compare(input).snapshot;
    assert.deepEqual(sample.timerValues,{IN:'true',PT:'5000',Q:index===1?'false':'true',ET:index===1?'1880':'5000'});
    assert.equal(result.nodes.coil.expectedValue,index===1?'OFF':'ON',sample.capture);
    assert.equal(result.nodes.timer.timer.values.Q,sample.timerValues.Q);
    assert.equal(result.nodes.timer.timer.status,'OK');
    assert.equal(Object.hasOwn(sample,'provisional'),false);
    assert.equal(sample.timerDecoding.status,'OK');
    assert.doesNotMatch(JSON.stringify(sample),/provisional/i);
    assert.equal(result.nodes.timer.dataOutputs.ET,sample.timerValues.ET);
  }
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

test('address book initializes optimized layout and member addresses before Peek', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','discovery-layout']),/Discovery-time optimized layout, member addresses and cached inspection precedence passed/);
});

test('Count2Present packed responses resolve captured nested arrays and preserve following response items', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','counted-packed']),/Count2Present parsing, packed flags and captured nested board arrays passed/);
});

test('native REAL and integer arrays decode captured Peek responses and map every child', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','native-arrays']),/Captured REAL array Peek, native numeric arrays, signed values, STRING compatibility and count validation passed/);
});

test('PLC Invalid meta type is surfaced without decoding diagnostics or batching the array', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','plc-read-error']),/Captured Invalid meta type surfaces on Peek and API reads without value decoding, batching or reconnecting passed/);
});

test('optimized instance DB prefix uses the envelope type and preserves eight-byte and direct formats', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','optimized-instance-prefix']),/Generic optimized instance headers, captured whole-DB Peek and unchanged raw payload passed/);
});

test('DB97 HW_IO and retained/volatile members decode from their own data sections', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','retained-db']),/DB97 HW_IO discovery, retained and volatile member routing, inheritance and standard\/direct regressions passed/);
});

test('multiSignalTrace returns raw bytes for packed roots and UDT structures alongside scalars', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','packed-batch']),/Packed batch tests passed/);
});

test('native DTL readings return date strings with nanoseconds and isolate invalid values', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','dtl']),/DTL RID discovery, packed layouts, nanosecond date strings and invalid readings passed/);
});

test('multiSignalTrace resolves and reads USINT members in display_DTL structure arrays', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','usint-array']),/USINT structure array discovery, named lookup and fresh acquisition passed/);
});

test('multiSignalTrace names mode resolves qualified paths, escaped quotes and global tags with fresh readings', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','named-batch']),/Named multi-trace lookup, readings, aliases, validation and cancellation passed/);
});

function normalizeStl(statements, identities, position=1, onStderr) {
  const documents=[{IdentContainer:{Ident:Object.entries(identities).map(([ref,value])=>({
    '@RefId':ref,'@Name':value.name,'@Scope':value.scope||'Local',Access:value.access||{InterfaceAccess:{'@Type':value.type,AccessObject:{'@Name':value.name.replace(/^#/,'')}}}
  }))}},{Network:{'@Lang':'STL','@RefID':'net','@NetPos':String(position),Statements:{Statement:statements.map((statement,index)=>({
    '@UId':String(index+1),Token:{'@DispName':statement[0]},...(statement[1]?{OpdAccess:{'@RefId':statement[1]}}:{}),
    ...(statement[2]?{Label:{OpdAccess:{'@RefId':statement[2]}}}:{}),
    ...(statement[3]!==undefined?{UserToken:{'@DispName':String(statement[3])}}:{}),...(statement[4]||{})
  }))}}}];
  return JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','stl-normalize'],
    {input:JSON.stringify({documents,name:'FC test',blockNumber:83,relationId:2316501075}),onStderr}));
}

test('STL observed OPN FP INC JCB and HW_ANY boundaries have explicit state effects', () => {
  const p=normalizeStl([['OPN','db'],['FP','edge'],['INC',null,null,1],['JCB','label'],['T','hw'],['NOP',null,'label']],{
    db:{name:'Zoller_rec_1',scope:'Global',access:{AufDBBlock:{'@BlockNumber':'705','@BlockType':'DB','@RId':'-1845493055'}}},
    edge:{name:'eu-gap-bridge-1',type:'Bool'},hw:{name:'#E_Adr_PZD_word',type:'HW_ANY'},label:{name:'m002',scope:'Label',type:'Label'}
  });const n=p.networks[0];
  assert.equal(n.elements['stl:1'].instruction,'OPEN_DB');assert.equal(n.elements['stl:1'].semantics.dbNumber,'705');
  assert.equal(n.elements['stl:1'].operandRefs.OUT,'$stl-state:DB_REGISTER');
  assert.equal(n.elements['stl:2'].instruction,'STL_EDGE');assert.equal(n.elements['stl:2'].operandRefs.MEMORY,'edge');
  assert.match(n.elements['stl:2'].semantics.history,/never assume zero/);
  assert.equal(n.elements['stl:3'].semantics.increment,'1');assert.match(n.elements['stl:3'].semantics.resultStorage,/low8 modulo256/);
  assert.equal(n.elements['stl:4'].operandRefs.BR,'$stl-state:BR');
  const edges=n.controlFlowEdges.filter(e=>e.fromElementId==='stl:4');
  assert.ok(edges.some(e=>e.toElementId==='stl:6'&&e.condition.requiredValue));
  assert.ok(edges.some(e=>e.toElementId==='stl:5'&&!e.condition.requiredValue));
  assert.notEqual(edges[0].condition.symbolRef,'$stl-state:RLO');
  assert.equal(n.elements['stl:5'].instruction,'MOVE');assert.equal(n.elements['stl:5'].semantics.transferWidthBits,'16');
  for(const opcode of ['OPN','FP','INC','JCB','T'])assert.equal(n.stlInstructionSupport[opcode],'normalized');
  const invalid=normalizeStl([['INC',null,null,256],['FP','hw'],['OPN','hw']],{hw:{name:'#HW',type:'HW_ANY'}}).networks[0];
  for (const id of ['stl:1','stl:2','stl:3'])assert.equal(invalid.elements[id].resolutionStatus,'unresolved');
});

test('FC95 indirect addresses resolve all bounded loop occurrences and bind real source/destination members', () => {
  const documents=JSON.parse(fs.readFileSync(path.join(__dirname,'fixtures/fc95-indirect-offsets.json'),'utf8'));
  const normalize=docs=>JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','stl-normalize'],{input:JSON.stringify({documents:docs,name:'Zoller_ext',blockNumber:95,relationId:95})}));
  const program=normalize(documents),n=program.networks[0];
  const elements=Object.values(n.elements).filter(e=>e.resolvedMemoryAccesses?.length);
  assert.equal(elements.length,22);assert.ok(elements.every(e=>e.resolutionStatus==='normalized'&&!e.effectsUnknown));
  const accesses=elements.flatMap(e=>e.resolvedMemoryAccesses),reads=accesses.filter(a=>a.direction==='READ'),writes=accesses.filter(a=>a.direction==='WRITE');
  assert.equal(reads.length,264);assert.equal(writes.length,264);
  const sources=[705,706,707,708,709,710,711,712,713,714,703];
  for(let group=0;group<sources.length;group++) {
    const r=reads.filter(a=>a.dbNumber===sources[group]);assert.deepEqual(r.map(a=>a.byteOffset),Array.from({length:24},(_,k)=>406+2*k));
    const start=group===10?4:28+24*group;
    const w=writes.filter(a=>a.sourceDbNumber===sources[group]);assert.deepEqual(w.map(a=>a.byteOffset),Array.from({length:24},(_,k)=>start+k));
    for(let k=0;k<24;k++){assert.equal(w[k].dbNumber,702);assert.equal(w[k].widthBits,8);assert.equal(w[k].sourceWidthBits,16);assert.equal(w[k].sourceByteOffset,406+2*k);assert.equal(w[k].sourceAccessId,r[k].id);}
  }
  const blocks=[{dbNumber:705,name:'Zoller_rec_1',optimized:false,values:[{name:'word406',type:'WORD',offset:'DB705.DBW406',memAddress:'existing-source-lid',readable:true}]},
    {dbNumber:702,name:'Zoller_intern_SPS',optimized:false,values:[{name:'byte28',type:'BYTE',offset:'DB702.DBB28',memAddress:'existing-target-lid',readable:true}]}];
  const bound=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','indirect-bind'],{input:JSON.stringify({program,blocks,target:'existing-target-lid'})}));
  assert.ok(bound.dependencies.includes('existing-source-lid'));assert.ok(bound.dependencies.includes('existing-target-lid'));
  const store=bound.program.networks[0].elements['stl:50'].resolvedMemoryAccesses[0];assert.equal(store.sourceMemberRefs.length,1);
  assert.equal(bound.program.symbols[store.sourceMemberRefs[0]].memAddress,'existing-source-lid');
  const byteBlocks=structuredClone(blocks);byteBlocks[0].values=[
    {name:'high',type:'BYTE',offset:'DB705.DBB406',memAddress:'high-byte',readable:true},
    {name:'low',type:'BYTE',offset:'DB705.DBB407',memAddress:'low-byte',readable:true}];
  const bytes=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','indirect-bind'],{input:JSON.stringify({program,blocks:byteBlocks,target:'existing-target-lid'})}));
  const copied=bytes.program.networks[0].elements['stl:50'].resolvedMemoryAccesses[0];
  assert.deepEqual(copied.sourceMemberRefs.map(ref=>bytes.program.symbols[ref].memAddress),['low-byte'],'WORD to BYTE transfer follows only low 8 bits');
  const optimized=structuredClone(blocks);optimized[0].optimized=true;
  const guarded=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','indirect-bind'],{input:JSON.stringify({program,blocks:optimized,target:'existing-target-lid'})}));
  assert.ok(!guarded.dependencies.includes('existing-source-lid'),'OPN byte offsets cannot bind optimized DB member layouts');
  assert.ok(!Object.values(program.symbols).some(s=>s.memAddress),'address resolution invents no PLC member IDs');
  const unknown=structuredClone(documents);const statements=unknown[1].Network.Statements.Statement;
  statements.find(s=>s['@UId']==='40').OpdAccess['@RefId']='604';
  assert.ok(Object.values(normalize(unknown).networks[0].elements).every(e=>!e.resolvedMemoryAccesses.length),'unknown initial addresses must not be guessed');
  const endless=structuredClone(documents);const ids=endless[0].IdentContainer.Ident;
  const limit=ids.find(s=>s.Access?.Constant?.['@ValueString']==='408');limit.Access.Constant['@ValueString']='2147483647';
  const stopped=normalize(endless).networks[0];assert.ok(stopped.issues.some(i=>i.includes('bound exceeded')));
  assert.ok(Object.values(stopped.elements).every(e=>!e.resolvedMemoryAccesses.length),'bounded failure publishes no incomplete range');
});

test('STL compound indirect DB accesses remain explicit unresolved operations rather than scalar moves', () => {
  const load={Token:[{'@DispName':'L'},{'@DispName':'DBW'},{'@Kw':'['},{'@Kw':']'}]};
  const store={Token:[{'@DispName':'T'},{'@DispName':'DBB'},{'@Kw':'['},{'@Kw':']'}]};
  const p=normalizeStl([['L','index',null,undefined,load],['T','index',null,undefined,store]],{index:{name:'#address',type:'Int'}});
  const n=p.networks[0];assert.deepEqual(n.executionOrder,['stl:1','stl:2']);
  for(const id of n.executionOrder){
    const e=n.elements[id];assert.equal(e.instruction,'UNRESOLVED');assert.equal(e.operandRefs.addressOperand,'index');
    assert.equal(e.operandRefs.DB_REGISTER,'$stl-state:DB_REGISTER');assert.ok(e.semantics.rawStatement);
    assert.equal(e.effectsUnknown,true);assert.equal(e.sourceStatements.length,1);
  }
});

test('STL calls export exact parameters and explicit instances while keeping effects unresolved', () => {
  const callee={name:'DPRD_DAT',scope:'Instruction',access:{Instruction:{Parameter:[
    {'@Name':'LADDR','@Section':'Input','@Type':'Undef','@TemplateReference':'laddr_type'},
    {'@Name':'RET_VAL','@Section':'Return','@Type':'Int'},
    {'@Name':'RECORD','@Section':'Output','@Type':'Variant'}],
    InstructionUsages:{InstructionUsage:{Location:{'@NetId':'net','@UId':'callinfo'},TemplateValue:{'@Name':'laddr_type','@Value':'HW_IO'}}}}}};
  const bindings=[['LADDR','hw'],['RET_VAL','ret'],['RECORD','record']].map(([formal,ref],i)=>({'@DispName':formal,'@FPNum':String(i+1),'@UId':`param${i}`,OpdAccess:{'@RefId':ref}}));
  const p=normalizeStl([['CALL','call',null,undefined,{CallInfo:{'@RefId':'call','@UId':'callinfo',ParaExpression:bindings},Instance:{'@RefId':'instance'}}]],{
    call:callee,hw:{name:'#E_Adr_PZD_word',type:'HW_ANY'},ret:{name:'#ret',type:'Int'},record:{name:'#record',type:'Struct'},
    instance:{name:'Instance_DB',scope:'Global',access:{AufDBBlock:{'@BlockNumber':'7','@BlockType':'DB','@RId':'-1845493753'}}}
  });const e=p.networks[0].elements['stl:1'];
  assert.equal(e.instruction,'CALL');assert.equal(e.resolutionStatus,'unresolved');assert.equal(e.effectsUnknown,true);
  assert.equal(e.operandRefs.LADDR,'hw');assert.equal(e.pinTypes.LADDR,'HW_IO');assert.equal(e.pinDirections.RET_VAL,'RETURN');
  assert.equal(e.operandRefs.RECORD,'record');assert.equal(e.callBindings[0].actualType,'HW_ANY');
  assert.equal(e.callBindings[0].sourceId,'param0');assert.equal(e.callBindings[0].resolutionStatus,'exact-symbol-reference');
  assert.equal(e.instanceSymbolRefId,'instance');assert.equal(e.instanceDbNumber,7);
  assert.equal(p.symbols.record.name,'#record');
  const unknown=normalizeStl([['CALL','call',null,undefined,{CallInfo:{'@RefId':'call',ParaExpression:{'@DispName':'LADDR',Token:{'@DispName':'+'},OpdAccess:{'@RefId':'hw'}}}}]],{call:callee,hw:{name:'#HW',type:'HW_ANY'}}).networks[0].elements['stl:1'];
  assert.equal(unknown.callBindings[0].resolutionStatus,'unresolved-expression');assert.equal(unknown.operandRefs.LADDR,undefined);
});

test('FC41 consistent IO calls export guarded effects, follow record members and require CPU-captured values', () => {
  const documents=JSON.parse(fs.readFileSync(path.join(__dirname,'fixtures/fc41-consistent-io.json'),'utf8'));
  const normalize=docs=>JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','stl-normalize'],{input:JSON.stringify({documents:docs,name:'Eccenter_9400',blockNumber:41,relationId:41})}));
  const p=normalize(documents),readNetwork=p.networks.find(n=>n.position===1),writeNetwork=p.networks.find(n=>n.position===25);
  const read=readNetwork.elements['stl:27'],write=writeNetwork.elements['stl:195'];
  assert.equal(read.instruction,'DPRD_DAT');assert.equal(write.instruction,'DPWR_DAT');
  for(const e of [read,write]){
    assert.equal(e.kind,'FUNCTION');assert.equal(e.resolutionStatus,'normalized');assert.equal(e.effectsUnknown,false);
    assert.equal(e.ioEffect.runtimeValuePolicy,'CPU_CAPTURE_ONLY');assert.equal(e.ioEffect.successCondition.value,'0');
    assert.equal(e.ioEffect.successCondition.symbolRef,e.operandRefs.RET_VAL);assert.equal(e.ioEffect.successCondition.operator,'==');
    assert.ok(e.ioEffect.recordMemberRefs.length>0);assert.ok(e.ioEffect.unknownRegisterRefs.includes('$stl-state:ACCU1'));
    assert.ok(!JSON.stringify(e).includes('actualValue'));assert.ok(!e.operandRefs.$unknownMemory);
  }
  assert.equal(read.ioEffect.operation,'READ_CONSISTENT_IO');assert.equal(write.ioEffect.operation,'WRITE_CONSISTENT_IO');
  const received=read.ioEffect.recordMemberRefs.find(ref=>p.symbols[ref].name.endsWith('.DRW1_Position'));
  const sent=write.ioEffect.recordMemberRefs.find(ref=>p.symbols[ref].name.endsWith('.Steuerwort.Auto'));
  assert.ok(received);assert.ok(sent);
  assert.equal(read.pinDirections[`$RECORD_MEMBER:${received}`],'OUTPUT');assert.equal(write.pinDirections[`$RECORD_MEMBER:${sent}`],'INPUT');
  assert.ok(!readNetwork.issues.some(i=>i.startsWith('Unresolved call')));
  const assignment={id:'send-value',kind:'FUNCTION',instruction:'MOVE',operandRefs:{OUT:sent},pinDirections:{OUT:'OUTPUT'},incoming:[],outgoing:[]};
  const assignNetwork={refId:'assemble-send',position:24,elements:{'send-value':assignment},executionOrder:['send-value']};
  const consumer={id:'use-received',kind:'FUNCTION',instruction:'MOVE',operandRefs:{IN:received},pinDirections:{IN:'INPUT'},incoming:[],outgoing:[]};
  const consumerNetwork={refId:'receive-use',position:26,elements:{'use-received':consumer},executionOrder:['use-received']};
  p.networks.push(assignNetwork,consumerNetwork);
  assert.ok(renderer.explorationPlan(p,writeNetwork,['stl:195']).some(step=>step.networkRefId==='assemble-send'&&step.writerIds.includes('send-value')));
  assert.ok(renderer.explorationPlan(p,consumerNetwork,['use-received']).some(step=>step.networkRefId===readNetwork.refId&&step.writerIds.includes('stl:27')));
  const memory=renderer.initialLocalMemory(p,10000);
  assert.equal(memory[renderer.localKey(p,received)].value,'UNKNOWN');assert.equal(memory[renderer.localKey(p,received)].assumed,false);
  const status=read.operandRefs.RET_VAL;
  assert.equal(renderer.memorySample(status,p,{},true,10000,{},memory).value,'UNKNOWN');
  p.symbols[status].memAddress='captured-return-status';p.symbols[received].memAddress='captured-received-field';
  const captured=renderer.memorySample(status,p,{'captured-return-status':{actualValue:'0',lastUpdateTime:9999}},true,10000,{},memory);
  assert.equal(captured.value,'0');assert.equal(captured.available,true);assert.equal(captured.assumed,false);
  assert.equal(renderer.memorySample(received,p,{'captured-return-status':{actualValue:'0'}},true,10000,{},memory).value,'UNKNOWN','success status does not invent record data');
  assert.equal(renderer.memorySample(received,p,{'captured-received-field':{actualValue:'123',lastUpdateTime:9999}},true,10000,{},memory).value,'123');
  const bad=structuredClone(documents);bad[0].IdentContainer.Ident.find(s=>s['@RefId']==='4').Access.Instruction['@LibraryObjId']='unverified';
  assert.equal(normalize(bad).networks.find(n=>n.position===1).elements['stl:27'].resolutionStatus,'unresolved','same-named unverified call is not given system effects');
});

test('STL conversions retain typed accumulator views, rounding and overflow contracts', () => {
  const opcodes=['BTI','ITB','BTD','ITD','DTB','DTR','INVI','INVD','NEGI','NEGD','NEGR','CAW','CAD','RND','TRUNC','RND+','RND-'];
  const p=normalizeStl(opcodes.map(op=>[op]),{}), n=p.networks[0];
  for (let i=0;i<opcodes.length;i++) {
    const e=n.elements[`stl:${i+1}`];assert.equal(e.resolutionStatus,'normalized',opcodes[i]);
    assert.equal(e.operandRefs.IN,'$stl-state:ACCU1');assert.equal(e.operandRefs.OUT,'$stl-state:ACCU1');
    assert.equal(e.semantics.ACCU2,'unchanged');assert.equal(e.semantics.opcode,opcodes[i]);
  }
  assert.equal(n.elements['stl:4'].templateValues.SrcType,'INT');assert.equal(n.elements['stl:4'].templateValues.DestType,'DINT');
  assert.equal(n.elements['stl:6'].templateValues.SrcType,'DINT');assert.equal(n.elements['stl:6'].templateValues.DestType,'REAL');
  assert.match(n.elements['stl:1'].semantics.resultStorage,/preserve ACCU1 high16/);
  assert.equal(n.elements['stl:1'].semantics.bcdSignBit,'15');assert.equal(n.elements['stl:3'].semantics.bcdDigits,'7');
  assert.match(n.elements['stl:14'].semantics.invalidInput,/retain ACCU1/);
  assert.deepEqual([14,15,16,17].map(i=>n.elements[`stl:${i}`].semantics.rounding),['nearest-ties-to-even','toward-zero','ceiling','floor']);
  const invalid=normalizeStl([['DTR','tag']],{tag:{name:'#Tag',type:'DInt'}}).networks[0];
  assert.equal(invalid.elements['stl:1'].resolutionStatus,'unresolved');
});

test('STL word logic distinguishes accumulator and constant operands and preserves high words', () => {
  const opcodes=['AW','OW','XOW','AD','OD','XOD'];
  const n=normalizeStl([...opcodes.map(op=>[op]),['AW',null,null,'W#16#0FFF']],{}).networks[0];
  assert.deepEqual(opcodes.map((op,i)=>n.elements[`stl:${i+1}`].instruction),['AND','OR','XOR','AND','OR','XOR']);
  assert.equal(n.elements['stl:1'].operandRefs.IN2,'$stl-state:ACCU2');
  assert.match(n.elements['stl:1'].semantics.resultStorage,/preserve/);assert.equal(n.elements['stl:4'].semantics.resultStorage,'full32');
  const literal=n.elements['stl:7'].operandRefs.IN2;
  assert.equal(literal,'$stl-literal:net:7');assert.equal(n.elements['stl:7'].pinTypes.IN2,'WORD');
  assert.equal(normalizeStl([['AW','tag']],{tag:{name:'#NotConstant',type:'Word'}}).networks[0].elements['stl:1'].resolutionStatus,'unresolved');
});

test('STL shifts retain signed mode, count source, carry and invalid count uncertainty', () => {
  const opcodes=['SSI','SSD','SLW','SRW','SLD','SRD','RLD','RRD','RLDA','RRDA'];
  const n=normalizeStl([...opcodes.map(op=>[op]),['SLW',null,null,5],['SLD',null,null,32],['SLW',null,null,16],['RLDA',null,null,1]],{}).networks[0];
  assert.equal(n.elements['stl:1'].semantics.mode,'arithmetic-right');assert.equal(n.elements['stl:1'].pinTypes.IN,'WORD');
  assert.equal(n.elements['stl:2'].pinTypes.IN,'DWORD');assert.equal(n.elements['stl:3'].instruction,'SHL');
  assert.equal(n.elements['stl:4'].instruction,'SHR');assert.equal(n.elements['stl:7'].instruction,'ROL');
  assert.equal(n.elements['stl:8'].instruction,'ROR');
  assert.equal(n.elements['stl:3'].operandRefs.N,'$stl-state:ACCU2');assert.equal(n.elements['stl:3'].semantics.countSource,'ACCU2-low8');
  assert.equal(n.elements['stl:9'].semantics.countSource,'one');assert.equal(n.elements['stl:9'].operandRefs.N,undefined);
  assert.match(n.elements['stl:9'].semantics.countSemantics,/old CC1/);
  assert.equal(n.elements['stl:11'].semantics.count,'5');assert.equal(n.elements['stl:12'].semantics.count,'32');
  assert.equal(n.elements['stl:13'].effectsUnknown,true);assert.equal(n.elements['stl:14'].effectsUnknown,true);
});

test('STL network exit is a state-preserving terminal and unknown diagnostics name block and network', () => {
  let diagnostics='';const n=normalizeStl([['MYSTERY'],['$exit'],['NOP']],{},7,text=>diagnostics=text).networks[0];
  assert.match(diagnostics,/UNRESOLVED STL instruction: program=FC test block=83 network=7/);
  assert.match(diagnostics,/element=stl:1 opcode=MYSTERY/);assert.ok(!diagnostics.includes('opcode=$exit'));
  assert.equal(n.elements.$exit.instruction,'NETWORK_EXIT');assert.deepEqual(n.elements.$exit.operandRefs,{});
  assert.equal(n.elements.$exit.outgoing.length,0);assert.ok(!n.executionOrder.includes('$exit'));
  assert.deepEqual(n.controlFlowEdges.filter(e=>e.fromElementId==='stl:2').map(e=>e.toElementId),['$exit']);
  const empty=normalizeStl([],{}).networks[0];
  assert.ok(empty.controlFlowEdges.some(e=>e.fromElementId==='$entry'&&e.toElementId==='$exit'));
  const ret=normalizeStl([['BE']],{}).networks[0];
  assert.equal(ret.controlFlowEdges.find(e=>e.fromElementId==='stl:1').toElementId,'$return');
});

test('STL normalization preserves instance identities, writer indexing and logic/value separation', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','stl-identities']),/STL identity, instance binding, indexing and value separation tests passed/);
});

test('STL loops retain back edges and labels prevent unsafe expression folding', () => {
  const identities={raw:{name:'#Raw',type:'Real'},last:{name:'#Last',type:'Real'},out:{name:'#Out',type:'Real'},label:{name:'loop',type:'Label',scope:'Label'}};
  const loop=normalizeStl([['NOP',null,'label'],['L','raw'],['T','out'],['JU','label']],identities).networks[0];
  assert.ok(loop.controlFlowEdges.some(e=>e.fromElementId==='stl:4'&&e.toElementId==='stl:1'));
  const targeted=normalizeStl([['JU','label'],['L','raw'],['L','last','label'],['-R'],['T','out']],identities).networks[0];
  assert.equal(targeted.elements['stl:3'].instruction,'STL_LOAD');assert.equal(targeted.elements['stl:5'].instruction,'MOVE');
  assert.ok(targeted.controlFlowEdges.some(e=>e.fromElementId==='stl:1'&&e.toElementId==='stl:3'));
});

test('STL loads, REAL subtraction and transfer normalize to an indexed SUB with original identities', () => {
  const identities={a:{name:'#RawValue',type:'Real'},b:{name:'#LastFV',type:'Real'},c:{name:'#Difference',type:'Real'}};
  const statements=[['L','a'],['L','b'],['-R'],['T','c']];
  const program=normalizeStl(statements,identities);const n=program.networks[0],e=n.elements['stl:4'];
  assert.equal(e.instruction,'SUB');assert.equal(e.operandRefs.IN1,'a');assert.equal(e.operandRefs.IN2,'b');assert.equal(e.operandRefs.OUT,'c');
  assert.equal(e.pinTypes.IN1,'REAL');assert.equal(e.pinTypes.OUT,'REAL');assert.deepEqual(n.executionOrder,['stl:4']);
  assert.deepEqual(e.sourceStatements.map(s=>s.position),[1,2,3,4]);assert.equal(e.sourceStatements[0].blockNumber,83);
  assert.equal(e.sourceStatements[0].networkRefId,'net');assert.equal(e.sourceStatements[0].blockRelationId,2316501075);
  assert.deepEqual(program,normalizeStl(statements,identities));
  assert.ok(!JSON.stringify(e).includes('actualValue'));assert.ok(!JSON.stringify(e).includes('assumed'));
  assert.equal(program.symbols.a.name,'#RawValue');
  const initial=renderer.initialLocalMemory(program,10000);
  assert.equal(initial['local:$STL.ACCU1'].value,'UNKNOWN');assert.equal(initial['local:$STL.ACCU1'].assumed,false);
});

test('STL conditional branches retain false skip edges and do not invent an else assignment', () => {
  const p=normalizeStl([['A','en'],['JCN','skip'],['L','raw'],['T','out'],['NOP',null,'skip']],{
    en:{name:'#Enabled',type:'Bool'},raw:{name:'#RawValue',type:'Real'},out:{name:'#FilteredValue',type:'Real'},skip:{name:'skip',type:'Label',scope:'Label'}
  });const n=p.networks[0];
  const edges=n.controlFlowEdges.filter(e=>e.fromElementId==='stl:2');assert.equal(edges.length,2);
  assert.equal(edges[0].condition.symbolRef,n.elements['stl:2'].operandRefs.OUT);
  assert.notEqual(n.elements['stl:2'].operandRefs.OUT,n.elements['stl:2'].operandRefs.IN);
  assert.ok(edges.some(e=>e.toElementId==='stl:5'&&e.condition.requiredValue===false));
  assert.ok(edges.some(e=>e.toElementId==='stl:4'&&e.condition.requiredValue===true));
  const writes=Object.values(n.elements).filter(e=>e.operandRefs?.OUT==='out');assert.equal(writes.length,1);
  assert.equal(writes[0].instruction,'MOVE');assert.equal(writes[0].operandRefs.IN,'raw');
  const snapshot=renderer.captureSnapshot(p,n,['stl:4'],{},true,10000);
  assert.equal(snapshot.evaluationStatus,'requires_control_flow_evaluation');assert.deepEqual(snapshot.localValues,{});
});

test('unrecognized STL exports explicit uncertain effects and continues to verified operations', () => {
  const p=normalizeStl([['MYSTERY','raw'],['L','raw'],['T','out']],{raw:{name:'#Raw',type:'Real'},out:{name:'#Out',type:'Real'}});
  const n=p.networks[0];assert.equal(n.elements['stl:1'].instruction,'UNRESOLVED');
  assert.equal(n.elements['stl:1'].operandRefs.operand,'raw');assert.equal(n.elements['stl:1'].effectsUnknown,true);
  assert.ok(n.controlFlowEdges.some(e=>e.fromElementId==='stl:1'&&e.toElementId==='stl:3'&&e.uncertain));
  assert.equal(n.elements['stl:3'].instruction,'MOVE');assert.equal(n.elements['stl:3'].operandRefs.OUT,'out');
  assert.equal(n.stlInstructionSupport.MYSTERY,'unresolved');
});

test('mixed STL integer and REAL accumulator views remain explicit', () => {
  const p=normalizeStl([['L','a'],['L','b'],['-I'],['T','out'],['L','win'],['>R']],{
    a:{name:'#Value_2',type:'Int'},b:{name:'#Value_1',type:'Int'},out:{name:'#smr',type:'Int'},win:{name:'#Window',type:'Int'}
  });const n=p.networks[0];assert.equal(n.elements['stl:4'].instruction,'SUB');
  assert.equal(n.elements['stl:6'].instruction,'CMP >');assert.equal(n.elements['stl:6'].templateValues.SrcType,'REAL');
  assert.match(n.elements['stl:6'].semantics.operandView,/bits/);assert.equal(n.elements['stl:6'].sourceStatements[0].opcode,'>R');
});

test('STL networks render exported text with operands, labels and escaped comments', () => {
  const documents=[{IdentContainer:{Ident:[
    {'@Name':'#in_pos','@RefId':'1','@Scope':'Local'},
    {'@Name':'M009','@RefId':'2','@Scope':'Label'}
  ]}},{Network:{'@Lang':'STL','@NetPos':'1','@RefID':'1',Statements:{Statement:[
    {Token:{'@DispName':'SET'}},
    {Token:{'@DispName':'R'},OpdAccess:{'@RefId':'1'}},
    {Token:{'@DispName':'JC'},OpdAccess:{'@RefId':'2'}},
    {Label:{OpdAccess:{'@RefId':'2'}},Token:{'@DispName':'NOP'},UserToken:{'@DispName':'0'}},
    {LC:{'@DispName':'<script>alert(1)</script>'}}
  ]}}}];
  const program=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','stl-text'],{input:JSON.stringify(documents)}));
  const network=program.networks[0];assert.match(network.stlText,/R #in_pos/);assert.match(network.stlText,/M009: NOP 0/);
  assert.ok(!network.issues.some(i=>i.includes('Unsupported diagram language')));
  const result=compare({program,network,writerIds:[],readings:{},connected:true,capturedAt:10000});
  assert.match(result.svg,/&lt;script&gt;/);assert.ok(!result.svg.includes('<script>'));assert.match(result.svg,/monospace/);
});

test('dump S Q and pre pins form a continuous timer and edge-contact branch', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','timer-pin-wiring']),/Timer S Q and NContact pre wiring tests passed/);
});

test('packed IEC timer member symbols select IN PT Q ET from one root reading without aliasing their identities', async () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','packed-timer-symbols']),/Packed timer member root export and writer binding passed/);
  const program={symbols:{}};const readings={root:{actualValue:'opaque packed bytes',timerValues:{IN:'true',PT:'10000',Q:'false',ET:'2500'},lastUpdateTime:10000}};
  const samples={};
  for (const [member,type] of Object.entries({IN:'Bool',PT:'Time',Q:'Bool',ET:'Time'})) {
    program.symbols[member]={name:`"IEC_Timer_0_DB_69".${member}`,type,memAddress:'root',timerMemAddress:'root',timerMember:member};
    const sample=renderer.sample(member,program,readings,true,10000,samples);
    assert.equal(sample.value,readings.root.timerValues[member]);assert.equal(sample.timerMember,member);
    assert.equal(Object.hasOwn(sample,'provisional'),false);
    assert.equal(sample.source,'Packed IEC_TIMER member');
  }
  assert.equal(samples.Q.state,'OFF');assert.equal(samples.IN.state,'ON');
  assert.notEqual(renderer.localKey(program,'IN'),renderer.localKey(program,'Q'));
  const missing=renderer.sample('Q',program,{root:{actualValue:'true'}},true,10000,{});
  assert.equal(missing.state,'UNKNOWN');assert.equal(missing.value,null,'root value cannot stand in for missing Q');
  const input=fixture();input.program.symbols.a=program.symbols.Q;
  input.network.elements['20'].negatedPins=['operand'];input.readings=readings;
  const result=compare(input);assert.equal(result.snapshot.nodes['20'].condition,'ON');
  input.program.symbols.out.memAddress=null;
  for (const directory of [path.join(root,'electron/src/iba'),wiredIba]) {
    const code=require('esbuild').buildSync({entryPoints:[path.join(directory,'captureProgramSnapshot.js')],bundle:true,platform:'node',format:'cjs',write:false}).outputFiles[0].text;
    const module={exports:{}};new Function('module','exports','require',code)(module,module.exports,require);
    const calls=[];
    const snapshot=await module.exports.captureProgramSnapshot({program:input.program,network:input.network,coilId:'10',connected:true,readSymbol:()=>null,
      post:async(endpoint,body)=>{calls.push({endpoint,body});return {data:{readings:{...readings,b:{actualValue:'false'}}}};}});
    assert.equal(calls.length,1);assert.equal(calls[0].endpoint,'multiSignalTrace');
    assert.equal(calls[0].body.memAddresses.filter(address=>address==='root').length,1);
    assert.equal(snapshot.nodes['20'].operand.state,'OFF');assert.equal(snapshot.nodes['20'].condition,'ON');
  }
});

test('IEC DB675 Q contact backtrace resolves unwired TOF output and follows its IN prerequisites', () => {
  const elements={};
  const node=(id,kind,operandRefs={})=>elements[id]={id,kind,operandRefs,incoming:[],outgoing:[],negatedPins:[]};
  const wire=(from,to,toPin='in',fromPin='out')=>{const edge={wireId:`${from}-${to}`,fromElementId:from,toElementId:to,fromPin,toPin};elements[from].outgoing.push(edge);elements[to].incoming.push(edge);};
  node('$power','POWER_RAIL');node('26','CONTACT',{operand:'pre'});node('50','CONTACT',{operand:'problem'});
  Object.assign(node('78','FUNCTION',{PT:'preset'}),{gate:'TOF',instruction:'TOF',timerMemAddress:'8A0E02A3',instanceDbNumber:675,
    pinDirections:{IN:'INPUT',PT:'INPUT',Q:'OUTPUT',ET:'OUTPUT'},powerInputs:['IN'],powerOutputs:['Q']});
  node('108','CONTACT',{operand:'enable'});node('109','CONTACT',{operand:'timerQ'}).negatedPins=['operand'];node('110','COIL',{operand:'out'});
  wire('$power','26');wire('26','50');wire('50','78','IN');wire('$power','108');wire('108','109');wire('109','110');
  const network={refId:'662',position:6,elements,executionOrder:['$power','26','50','78','108','109','110'],rungs:[{elementIds:['26','50','78']},{elementIds:['108','109','110']}]};
  const program={relationId:32,blockNumber:32,name:'Powerfeed',networks:[network],symbols:{
    pre:{name:'upstream prerequisite',type:'Bool',memAddress:'precondition'},problem:{name:'pf-problem',type:'Bool',memAddress:'M798.7'},
    preset:{name:'T#10s',scope:'Constant',type:'Time',constantValue:'T#10s'},enable:{name:'enable',type:'Bool',memAddress:'enable'},
    out:{name:'output',type:'Bool',memAddress:'output'},timerQ:{name:'"IEC_Timer_0_DB_69".Q',type:'Bool',memAddress:'8A0E02A3',timerMemAddress:'8A0E02A3',timerMember:'Q'}}};
  const result=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','s5-backtrace'],{input:JSON.stringify({programs:[program],address:'output'})}));
  for (const address of ['8A0E02A3','M798.7','precondition']) assert.ok(result.dependencies.includes(address),address);
  const image=result.trace.images[0];assert.ok(image.writers.some(writer=>writer.elementId==='78'));
  for (const id of ['26','50','78','109']) assert.ok(image.snapshot.nodes[id],id);
  assert.ok(image.svg.includes('>TOF</text>'));assert.ok(image.svg.includes('data-timer-contact="true"'));
  const source=fs.readFileSync(path.join(root,'electron/src/iba/timerNavigation.js'),'utf8').replace(/import .*?;\r?\n/,'').replace('export function','function');
  const find=new Function('s5Timer','packedTimer','canonicalPin',`${source}; return findTimerWriters;`)(renderer.s5Timer,renderer.packedTimer,renderer.canonicalPin);
  assert.equal(find([program],program.symbols.timerQ)[0].elementId,'78');
  assert.deepEqual(find([program],{...program.symbols.timerQ,timerMemAddress:'other-instance'}),[]);
  const snapshot=renderer.captureSnapshot(program,network,['110'],{'8A0E02A3':{timerValues:{IN:'false',Q:'false',PT:'10000',ET:'0'}},enable:{actualValue:'true'}},true,10000);
  for (const id of ['26','50','78']) assert.ok(snapshot.nodes[id],`portable renderer follows ${id}`);
  assert.equal(snapshot.nodes['109'].operand.state,'OFF');assert.equal(snapshot.nodes['109'].condition,'ON');
  const timerNetwork={...network,refId:'timer-network',position:5,elements:Object.fromEntries(['$power','26','50','78'].map(id=>[id,elements[id]])),executionOrder:['$power','26','50','78']};
  const readerNetwork={...network,elements:Object.fromEntries(['$power','108','109','110'].map(id=>[id,elements[id]])),executionOrder:['$power','108','109','110']};
  program.networks=[timerNetwork,readerNetwork];
  const plan=renderer.explorationPlan(program,readerNetwork,['110']);
  assert.ok(plan.some(step=>step.networkRefId==='timer-network'&&step.writerIds.includes('78')),'portable renderer follows an IEC timer in another network');
});

test('S5 timer contact backtrace includes cross-block SD and SF definitions and start conditions', () => {
  const producer=fixture(), consumer=fixture();
  producer.program.relationId=35;producer.program.blockNumber=35;producer.network.refId='timer-net';
  consumer.program.relationId=100;consumer.network.refId='consumer-net';
  producer.program.networks=[producer.network];consumer.program.networks=[consumer.network];
  producer.program.symbols.a.type='Bool';producer.program.symbols.a.memAddress='start-A';
  producer.program.symbols.b.type='Bool';producer.program.symbols.b.memAddress='start-B';
  producer.program.symbols.t={name:'ton-hydraulic-not-ready',type:'Timer',scope:'Global',memAddress:'timer-288'};
  producer.program.symbols.pt={name:'S5T#8s',type:'S5Time',scope:'Constant',constantValue:'S5T#8s'};
  const timer=producer.network.elements['10'];Object.assign(timer,{kind:'FUNCTION',gate:'Sd',instruction:'SD',
    operandRefs:{'<Operand2>':'t','<Operand1>':'pt'},pinDirections:{'<Operand2>':'IN_OUT','<Operand1>':'INPUT',in:'INPUT',Q:'OUTPUT'},
    powerInputs:['in'],powerOutputs:['Q']});
  consumer.program.symbols.a.type='Timer';consumer.program.symbols.a.memAddress='timer-288';
  consumer.program.symbols.out.memAddress='target-output';
  for (const instruction of ['SD','SF']) {
    timer.instruction=instruction;timer.gate=instruction==='SD'?'Sd':'Sf';
    const result=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','s5-backtrace'],{
      input:JSON.stringify({programs:[consumer.program,producer.program],address:'target-output'})}));
    assert.ok(result.dependencies.includes('start-A'));assert.ok(result.dependencies.includes('start-B'));
    assert.ok(result.dependencies.includes('timer-288'));
    const image=result.trace.images.find(i=>i.relationId===35);assert.ok(image);
    assert.ok(image.snapshot.nodes['20']);assert.ok(image.snapshot.nodes['3']);
    assert.ok(image.svg.includes(`>${instruction}</text>`));
    assert.ok(image.svg.includes('ton-hydraulic-not-ready'));
  }
  const svg=renderer.renderSvg(consumer.program,consumer.network,renderer.captureSnapshot(consumer.program,consumer.network,['10'],{},false,10000));
  assert.ok(svg.includes('data-timer-contact="true"'));
  const source=fs.readFileSync(path.join(root,'electron/src/iba/timerNavigation.js'),'utf8')
    .replace(/import .*?;\r?\n/,'').replace('export function','function');
  const find=new Function('s5Timer','packedTimer','canonicalPin',`${source}; return findTimerWriters;`)(renderer.s5Timer,renderer.packedTimer,renderer.canonicalPin);
  assert.equal(find([consumer.program,producer.program],consumer.program.symbols.a)[0].elementId,'10');
  assert.deepEqual(find([producer.program],{type:'Bool',memAddress:'timer-288'}),[]);
  assert.deepEqual(find([producer.program],{type:'Timer',memAddress:'another-timer'}),[]);
  // A timer status used in its own start branch must terminate expansion.
  producer.program.symbols.a.type='Timer';producer.program.symbols.a.memAddress='timer-288';
  const cycle=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','s5-backtrace'],{
    input:JSON.stringify({programs:[consumer.program,producer.program],address:'target-output'})}));
  assert.equal(cycle.trace.images.length,2);
});

test('S5 Q power is separate from start and reset overrides the timer status', () => {
  const input=fixture();input.program.networks=[input.network];
  const timer=input.network.elements['20'];timer.kind='FUNCTION';timer.gate='Sd';timer.instruction='SD';
  timer.pinAliases={s:'in',r:'R',q:'Q',timer:'<Operand2>'};
  timer.pinDirections={in:'INPUT',out:'OUTPUT',R:'INPUT',Q:'OUTPUT','<Operand2>':'IN_OUT'};
  timer.powerInputs=['in','R'];timer.powerOutputs=['out','Q'];timer.operandRefs={R:'b','<Operand2>':'a'};
  timer.outgoing[0].fromPin='Q';input.network.elements.merge.incoming.find(e=>e.fromElementId==='20').fromPin='Q';
  input.readings.a.actualValue='false';input.readings.b.actualValue='false';
  let result=compare(input);assert.equal(result.snapshot.nodes['20'].input,'ON');
  assert.equal(result.snapshot.nodes['20'].timer.Q,'OFF');
  assert.equal(result.snapshot.nodes.merge.output,'OFF');assert.match(result.svg,/>S<\/text>/);
  input.readings.a.actualValue='true';input.readings.b.actualValue='true';result=compare(input);
  assert.equal(result.snapshot.nodes['20'].timer.Q,'OFF');
});

test('Shr gate shifts bit strings and signed integers with exact Java JS parity', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','shift-right']),/Shr parser and runtime tests passed/);
  for(const [value,n,type,expected]of [
    ['WORD#16#8000','1','WORD','16384'],['128','0','BYTE','128'],['128','8','BYTE','0'],
    ['128','99','BYTE','0'],['-32768','1','INT','-16384'],['-32768','16','INT','-1'],
    ['18446744073709551615','1','LWORD','9223372036854775807'],['-1','18446744073709551615','LINT','-1'],
    ['1','-1','WORD',null],['256','1','BYTE',null]
  ]) {
    const input={instruction:'SHR',values:{in:value,n},type};
    const actual=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','assignment'],{input:JSON.stringify(input)}));
    assert.deepEqual(actual,renderer.calculateAssignment('SHR',input.values,type));
    if(expected===null)assert.notEqual(actual.status,'OK');else {assert.equal(actual.status,'OK');assert.equal(actual.value,expected);}
  }
});

test('SHR backtrace resolves ordered local assignments and disabled shifts', () => {
  const {input,net,constant}=localProgram();const n=net(1);
  const shift=n.assign('shift','SHR',{IN:constant(128),N:constant(2),OUT:'counter'},'a');
  shift.templateValues={SrcType:'WORD',DestType:'WORD'};n.check('final',32);
  input.network=n.network;input.writerIds=['final'];
  let result=compare(input).snapshot;assert.equal(result.localValues['#counter'].value,'32');assert.equal(result.nodes.final.expectedValue,'ON');
  input.readings.a.actualValue='false';result=compare(input).snapshot;assert.equal(result.localValues['#counter'].value,'0');
});

test('Sp exported gate has cancelable S5 pulse behavior', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','pulse-timer']),/Sp gate and pulse timer tests passed/);
});

test('S_Move alias copies strings and binds destination capacity', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','string-move']),/S_Move parser, binding and runtime tests passed/);
});

test('S_MOVE Java and browser snapshots copy strings and preserve disabled destinations', () => {
  const input=fixture();input.program.networks=[input.network];
  input.program.symbols.text={name:'#text',scope:'Local',type:'STRING',stringMaxLength:5};
  input.program.symbols.literal={name:'source',scope:'Constant',type:'STRING',constantValue:'Hello <world>'};
  const move=input.network.elements['20'];move.kind='FUNCTION';move.gate='S_Move';move.instruction='S_MOVE';
  move.operandRefs={IN:'literal',OUT:'text'};move.pinDirections={IN:'INPUT',OUT:'OUTPUT',EN:'INPUT',ENO:'OUTPUT'};
  move.powerInputs=['EN'];move.powerOutputs=['ENO'];move.incoming[0].toPin='EN';move.outgoing[0].fromPin='ENO';
  let result=compare(input).snapshot;assert.equal(result.localValues['#text'].value,'Hello');
  assert.equal(result.nodes['20'].dataOutputs.OUT,'Hello');
  input.program.symbols.literal.constantValue='';result=compare(input).snapshot;assert.equal(result.localValues['#text'].value,'');
  move.incoming=[];move.operandRefs.EN='b';input.program.symbols.literal.constantValue='new';result=compare(input).snapshot;
  assert.equal(result.localValues['#text'].value,'');assert.equal(result.nodes['20'].output,'OFF');
});

test('Scale and SCALE_X gates preserve scaling types, operands and enable wiring', () => {
  for (const gate of ['Scale', 'SCALE_X']) {
    const directions = { min: 'INPUT', value: 'INPUT', max: 'INPUT', out: 'OUTPUT' };
    const document = {
      IdentContainer: { Ident: Object.keys(directions).map(ref => ({
        '@RefId': ref, '@Name': '#' + ref, '@Scope': 'Local',
        Access: { InterfaceAccess: { '@Type': ref === 'value' ? 'Real' : 'Int' } }
      })) },
      Network: {
        '@Lang': 'LAD_CLASSIC', '@NetPos': '4', '@RefID': 'scale-network',
        FlgNet: {
          Parts: {
            // Same gate/templates as the CPU-exported Scale in FB26, network 4.
            Part: { '@DisableENO': 'true', '@Gate': gate, '@UId': '22', TemplateValue: [
              { '@Name': 'SrcType', '@Type': 'Type', '#text': 'Real' },
              { '@Name': 'DestType', '@Type': 'Type', '#text': 'Int' }
            ] },
            ORef: Object.keys(directions).map(ref => ({ '@UId': 'operand-' + ref, '@RefId': ref }))
          },
          Wires: { Wire: [
            { '@UId': 'enable', Powerrail: '', PCon: { '@UId': '22', '@PinName': 'en' } },
            ...Object.keys(directions).map(ref => ({
              '@UId': 'wire-' + ref, PCon: { '@UId': '22', '@PinName': ref }, OCon: { '@UId': 'operand-' + ref }
            }))
          ] }
        }
      }
    };
    const program = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'stl-normalize'], {
      input: JSON.stringify({ documents: [document], name: 'Scale gate test', blockNumber: 26, relationId: 26 })
    }));
    const network = program.networks[0], scale = network.elements['22'];
    assert.equal(scale.kind, 'FUNCTION'); assert.equal(scale.gate, gate); assert.equal(scale.instruction, 'SCALE_X');
    assert.match(scale.instructionClass, /ScaleXElement$/);
    assert.deepEqual(scale.templateValues, { SrcType: 'Real', DestType: 'Int' });
    for (const [ref, direction] of Object.entries(directions)) {
      assert.equal(scale.operandRefs[ref.toUpperCase()], ref);
      assert.equal(scale.pinDirections[ref.toUpperCase()], direction);
    }
    assert.deepEqual(network.executionOrder, ['$power', '22']);
    assert.equal(scale.incoming[0].toPin, 'EN');
    assert.ok(!network.issues.some(issue => /Unknown instruction|Unrecognized library|Wire |Execution order incomplete/.test(issue)));
    const rendered = compare({ program, network, writerIds: ['22'], readings: {}, connected: true, capturedAt: 10000 });
    assert.match(rendered.svg, /SCALE_X/);
    assert.equal(scale.logicImplemented, true);
  }
});

test('SCALE_X runtime and generated calculations agree on types, rounding, extrapolation and errors', () => {
  const cases = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'ScaleXSmokeTest']));
  assert.equal(cases.length, 28);
  for (const example of cases) {
    const actual = renderer.calculateScale(example.values, example.source, example.type);
    assert.deepEqual(actual, example.result, JSON.stringify(example));
    if (installedRenderer) assert.deepEqual(installedRenderer.calculateScale(example.values, example.source, example.type), actual);
    assert.equal(actual.status, example.status);
    assert.equal(actual.value, example.expected ?? 'UNKNOWN');
  }
});

test('SCALE_X snapshots propagate OUT and preserve unknown, disabled and failing enables', () => {
  const {input,net,constant}=localProgram(), n=net(1);
  n.assign('initial','MOVE',{IN:constant(7),OUT:'counter'});
  const scale=n.assign('scale','SCALE_X',{MIN:constant(10),VALUE:constant(0.5),MAX:constant(30),OUT:'counter'},'a');
  scale.gate='Scale';scale.templateValues={SrcType:'Real',DestType:'Int'};
  n.check('final',20);input.network=n.network;input.writerIds=['final'];
  let result=compare(input).snapshot;
  assert.equal(result.nodes.scale.calculation.status,'OK');
  assert.equal(result.nodes.scale.dataOutputs.OUT,'20');
  assert.equal(result.nodes.scale.powerOutputs.ENO,'ON');
  assert.equal(result.localValues['#counter'].value,'20');
  assert.equal(result.nodes.final.expectedValue,'ON');
  input.readings.a.actualValue='false';result=compare(input).snapshot;
  assert.equal(result.localValues['#counter'].value,'7');
  assert.equal(result.nodes.scale.powerOutputs.ENO,'OFF');
  assert.equal(result.nodes.scale.dataOutputs.OUT,'UNKNOWN');
  delete input.readings.a;result=compare(input).snapshot;
  assert.equal(result.localValues['#counter'].value,'UNKNOWN');
  assert.equal(result.nodes.scale.powerOutputs.ENO,'UNKNOWN');
  assert.equal(result.nodes.scale.dataOutputs.OUT,'UNKNOWN');
  input.readings.a={actualValue:'true'};scale.operandRefs.MIN=constant(30);result=compare(input).snapshot;
  assert.equal(result.nodes.scale.calculation.status,'ERROR');
  assert.equal(result.nodes.scale.powerOutputs.ENO,'OFF');
  assert.equal(result.nodes.scale.dataOutputs.OUT,'UNKNOWN');
  assert.equal(result.localValues['#counter'].value,'7');
  scale.operandRefs.MIN=constant(10);scale.templateValues={};
  input.program.symbols[scale.operandRefs.VALUE].type='Real';
  result=compare(input).snapshot;
  assert.equal(result.nodes.scale.dataOutputs.OUT,'20','Source and destination types can come from exact bound symbols');
});

test('SD SF and NContact exported aliases and native semantics', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','legacy-instructions']),/SD SF NContact parser and runtime tests passed/);
});

test('NContact renders N and needs previous-scan evidence for falling edges', () => {
  const input=fixture();const contact=input.network.elements['20'];
  contact.gate='NContact';contact.instruction='--|N|--';
  contact.pinAliases={operand:'<Operand1>',bit:'<Operand2>'};
  input.readings.a.actualValue='false';
  let result=compare(input);assert.equal(result.snapshot.nodes['20'].output,'UNKNOWN');assert.match(result.svg,/>N<\/text>/);
  input.readings.a.previousValue='true';result=compare(input);assert.equal(result.snapshot.nodes['20'].output,'ON');
  input.readings.a.actualValue='true';result=compare(input);assert.equal(result.snapshot.nodes['20'].output,'OFF');
});

test('S5 timer backtrace preserves rung power and does not invent elapsed history', () => {
  for(const [gate,instruction]of [['Sd','SD'],['Sf','SF'],['Sp','SP']]) {
    const input=fixture();const timer=input.network.elements['20'];
    timer.kind='FUNCTION';timer.gate=gate;timer.instruction=instruction;
    timer.operandRefs={'<Operand2>':'a'};timer.pinDirections={'<Operand2>':'IN_OUT',in:'INPUT',out:'OUTPUT'};
    timer.powerInputs=['in'];timer.powerOutputs=['out'];input.readings.a.actualValue='23';
    const result=compare(input).snapshot;
    assert.equal(result.nodes['20'].output,'ON');
    assert.equal(result.nodes['20'].calculation.Q,instruction==='SF'?'ON':'UNKNOWN');
    assert.equal(result.samples.a.value,'23');
  }
});

test('rejected observed variables are isolated and removed without dropping valid signals', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','rejected-observation']),/Rejected observation isolation and removal tests passed/);
});

test('multiSignalTrace batches requests at the configured limit and returns all known values plus per-signal errors', () => {
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','batched-multi-trace']),/Multi-trace configured batches, aggregate results, per-signal errors, cancellation and failures passed/);
});

test('machine data export releases the session monitor during local trace evaluation', () => {
  const {input,net,constant}=localProgram();
  const n=net(1);n.assign('set','MOVE',{IN:constant(2),OUT1:'counter'});n.check('final',2);
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','machine-export-concurrency'],
    {input:JSON.stringify(input)}),/Machine export concurrency tests passed/);
});

test('saved discovery rebuilds transient programs and writers before a restored session is ready', () => {
  const documents = [{IdentContainer:{Ident:[{'@Name':'DB1.flag','@RefId':'1','@Scope':'Global',
    Access:{GlobalAccess:{'@Type':'Bool','@DbNumber':'1','@AbsOffset':'0'}}}]}},
    {Network:{'@Lang':'STL','@NetPos':'1','@RefID':'1',Statements:{Statement:[
      {Token:{'@DispName':'SET'}}, {Token:{'@DispName':'='},OpdAccess:{'@RefId':'1'}}
    ]}}}];
  assert.match(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','restore-discovery'],
    {input:JSON.stringify(documents)}), /Saved discovery restores programs, bindings, writers and readiness before export/);
});

test('machine data restores a missing transient writer index instead of returning HTTP 500', () => {
  const input=fixture();input.program.networks=[input.network];
  const result=JSON.parse(run(java('java'),[...javaOptions,'-cp',classpath,'SignalApiTest','restored-writers'],{input:JSON.stringify(input)}));
  assert.equal(result.signalWriters.out[0].elementId,'10');assert.equal(result.programNodes.length,1);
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

function enableInstructionFixture(instruction, values, type='DInt') {
  const input=fixture();
  input.program.symbols.result={name:'#result',scope:'Local',type};
  const block={id:'block',gate:instruction,kind:instruction==='CALL'?'CALL':'FUNCTION',instruction,
    templateValues:{SrcType:type,Card:'2'},equation:'IN1 / IN2',powerInputs:['EN'],powerOutputs:['ENO'],
    pinDirections:{EN:'INPUT',ENO:'OUTPUT',OUT:'OUTPUT'},operandRefs:{OUT:'result'},incoming:[],outgoing:[],negatedPins:[]};
  for(const [pin,value] of Object.entries(values)) {
    const ref='value:'+pin;block.operandRefs[pin]=ref;block.pinDirections[pin]='INPUT';
    input.program.symbols[ref]=value===null?{name:ref,type,scope:'Global',memAddress:ref}
      :{name:String(value),type,scope:'Constant'};
  }
  const elements={
    $power:{id:'$power',kind:'POWER_RAIL',gate:'Powerrail',incoming:[],outgoing:[]},
    enable:{id:'enable',kind:'CONTACT',gate:'Contact',operandRefs:{operand:'a'},incoming:[],outgoing:[],negatedPins:[]},
    block,
    coil:{id:'coil',kind:'COIL',gate:'Coil',operandRefs:{operand:'out'},incoming:[],outgoing:[],negatedPins:[]}
  };
  for(const [from,fromPin,to,toPin] of [['$power','out','enable','in'],['enable','out','block','EN'],['block','ENO','coil','in']]) {
    const edge={wireId:from+'-'+to,fromElementId:from,fromPin,toElementId:to,toPin};
    elements[from].outgoing.push(edge);elements[to].incoming.push(edge);
  }
  input.network.elements=elements;input.network.executionOrder=['$power','enable','block','coil'];
  input.network.rungs=[{elementIds:['enable','block','coil']}];input.writerIds=['coil'];
  return input;
}

test('EN to ENO conduction is the default for arithmetic, MOVE, CALCULATE, typed OR and calls', () => {
  for(const [instruction,values,type,status] of [
    ['ADD',{IN1:0,IN2:0},'DInt','OK'],
    ['ADD',{IN1:null,IN2:1},'DInt','UNKNOWN'],
    ['MOVE',{IN:null},'DInt','UNKNOWN'],
    ['DIV',{IN1:5,IN2:0},'DInt','ERROR'],
    ['CALCULATE',{IN1:5,IN2:0},'Real','UNKNOWN'],
    ['OR',{IN1:'invalid',IN2:0},'Word','UNKNOWN'],
    ['CUSTOM_LIBRARY',{},'DInt',null],
    ['CALL',{},'DInt',null]
  ]) {
    const input=enableInstructionFixture(instruction,values,type);
    const result=compare(input).snapshot;
    assert.equal(result.nodes.block.output,'ON',instruction+' ENO conducts despite numeric status');
    assert.equal(result.nodes.block.powerOutputs.ENO,'ON');assert.equal(result.nodes.coil.expectedValue,'ON');
    if(status)assert.equal(result.nodes.block.calculation.status,status);
  }
  for(const [value,state] of [['false','OFF'],[null,'UNKNOWN']]) {
    const input=enableInstructionFixture('ADD',{IN1:0,IN2:0});
    if(value===null)delete input.readings.a;else input.readings.a.actualValue=value;
    const result=compare(input).snapshot;
    assert.equal(result.nodes.block.powerOutputs.ENO,state);assert.equal(result.nodes.coil.expectedValue,state);
  }
});

test('EN to ENO conduction does not replace a timer Q output', () => {
  const input=enableInstructionFixture('TON',{IN:'false'},'Bool');
  const block=input.network.elements.block;block.powerInputs=['EN','IN'];block.powerOutputs=['ENO','Q'];
  block.pinDirections.IN='INPUT';block.pinDirections.Q='OUTPUT';delete block.operandRefs.OUT;delete block.pinDirections.OUT;
  input.network.elements.qcoil={id:'qcoil',kind:'COIL',gate:'Coil',operandRefs:{operand:'out'},incoming:[],outgoing:[],negatedPins:[]};
  const edge={wireId:'q-output',fromElementId:'block',fromPin:'Q',toElementId:'qcoil',toPin:'in'};
  block.outgoing.push(edge);input.network.elements.qcoil.incoming.push(edge);input.network.executionOrder.push('qcoil');input.writerIds.push('qcoil');
  const result=compare(input).snapshot;
  assert.equal(result.nodes.block.powerOutputs.ENO,'ON');assert.equal(result.nodes.block.output,'OFF');
  assert.equal(result.nodes.block.dataOutputs.Q,'false');
  assert.equal(result.nodes.coil.expectedValue,'ON');assert.equal(result.nodes.qcoil.expectedValue,'OFF');
});

test('SUB and LIMIT conduct EN to ENO independently of numeric OUT or calculation status', () => {
  for(const [enabled,value,lower,upper,expected,subStatus,limitStatus] of [
    ['true','1',0,30,'ON','OK','OK'], // Numeric OUT=0 still conducts power.
    ['true',null,0,30,'ON','UNKNOWN','UNKNOWN'],
    ['true','2147483648',0,30,'ON','ERROR','OK'],
    ['true','21',30,0,'ON','OK','ERROR'],
    ['false','21',0,30,'OFF','UNKNOWN','UNKNOWN'],
    [null,'21',0,30,'UNKNOWN','OK','UNKNOWN']
  ]) {
    const {input,net,constant}=localProgram();
    input.program.symbols.data={name:'BoardCount',type:'DInt',scope:'Global',memAddress:'data'};
    const n=net(1);
    n.assign('sub','SUB',{IN1:'data',IN2:constant(1),OUT:'counter'},'a');
    n.assign('limit','LIMIT',{MN:constant(lower),IN:'alias',MX:constant(upper),OUT:'counter'});
    n.check('final',0);
    const limitEdge=n.network.elements.limit.incoming[0];
    n.network.elements.$power.outgoing=n.network.elements.$power.outgoing.filter(e=>e!==limitEdge&&e.toElementId!=='cmp-final');
    limitEdge.fromElementId='sub';limitEdge.fromPin='ENO';n.network.elements.sub.outgoing.push(limitEdge);
    const coilEdge=n.network.elements.final.incoming[0];coilEdge.fromElementId='limit';coilEdge.fromPin='ENO';
    n.network.elements.limit.outgoing.push(coilEdge);
    delete n.network.elements['cmp-final'];n.network.executionOrder=n.network.executionOrder.filter(id=>id!=='cmp-final');
    input.network=n.network;input.writerIds=['final'];
    if(enabled===null)delete input.readings.a;else input.readings.a.actualValue=enabled;
    if(value!==null)input.readings.data={actualValue:value,lastUpdateTime:input.capturedAt};
    const result=compare(input).snapshot;
    assert.equal(result.nodes.sub.output,expected);assert.equal(result.nodes.limit.input,expected);
    assert.equal(result.nodes.limit.output,expected);assert.equal(result.nodes.final.expectedValue,expected);
    assert.equal(result.nodes.sub.calculation.status,subStatus);assert.equal(result.nodes.limit.calculation.status,limitStatus);
    if(enabled==='true'&&value==='1')assert.equal(result.nodes.limit.dataOutputs.OUT,'0');
    if(subStatus==='UNKNOWN'||subStatus==='ERROR')assert.equal(result.nodes.sub.dataOutputs.OUT,'UNKNOWN');
    if(limitStatus==='ERROR')assert.equal(result.nodes.limit.dataOutputs.OUT,'UNKNOWN');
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
    status: 'OK', values: { IN: 'true', PT: '1000', Q: 'false', ET: '250' }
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
function referenceModule(name, folder=ibaSource) {
  const code = require('esbuild').buildSync({ entryPoints: [path.join(folder, name)], bundle: true,
    platform: 'node', format: 'cjs', write: false, loader: { '.js': 'jsx' }, external: ['react'] }).outputFiles[0].text;
  const module = { exports: {} };
  new Function('module', 'exports', 'require', code)(module, module.exports, require);
  return module.exports;
}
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
    const electronReference=referenceModule('programGraph.js',path.join(root,'electron/src/iba'));
    assert.deepEqual(renderer.layoutSized(input.network,sizes),electronReference.layoutNetwork(input.network,sizes));
    assert.deepEqual(renderer.layoutNetwork(input.network),reference.layoutNetwork(input.network));
    assert.deepEqual(renderer.layoutNetwork(input.network),electronReference.layoutNetwork(input.network));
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


test('FC complex inputs project caller rungs into separate networks and resolve compound contacts', () => {
  const input = fixture();
  const caller = { ...input.program, blockType: 'FC', blockNumber: 31, networks: [input.network] };
  caller.networks[0].position = 5;
  const call = input.network.elements['10'];
  call.kind = 'CALL'; call.calleeBlockType = 'FC'; call.calleeBlockNumber = 4; call.calleeRelationId = 104;
  call.operandRefs = { OUT: 'out' }; call.pinDirections = { IN: 'INPUT', Reset: 'INPUT', OUT: 'IN_OUT' };
  call.incoming[0].toPin = 'IN';
  const reset = { wireId: 'reset', fromElementId: '3', fromPin: 'out', toElementId: '10', toPin: 'Reset' };
  call.incoming.push(reset); input.network.elements['3'].outgoing.push(reset);
  const targetFixture = fixture();
  const target = { ...targetFixture.program, relationId: 104, blockType: 'FC', blockNumber: 4,
    parameterDirections: { IN: 'INPUT', Reset: 'INPUT', OUT: 'IN_OUT' }, networks: [targetFixture.network] };
  for (const [ref, name] of [['a','IN'], ['b','Reset'], ['out','OUT']]) target.symbols[ref] = {
    refId: ref, name: '#' + name, scope: 'Local', type: 'Bool', interfacePath: [name]
  };
  const result = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'fc-projection'], {
    input: JSON.stringify({ programs: [caller, target], callPath: [{ programRelationId: 101, networkRefId: 'n1', elementId: '10' }] })
  }));
  const program = result.program;
  const projections = program.networks.filter(n => n.inputProjection);
  assert.equal(projections.length, 2);
  assert.deepEqual(projections.map(n => n.inputProjection.parameter).sort(), ['IN','Reset']);
  assert.ok(projections.find(n => n.inputProjection.parameter === 'IN').elements.merge, 'preserves full parallel input rung');
  assert.equal(program.symbols.a.bindingStatus, 'Projected caller input');
  assert.equal(program.symbols.out.memAddress, 'out');
  const network = program.networks.find(n => !n.inputProjection);
  const snapshot = renderer.captureSnapshot(program, network, ['10'], input.readings, true, 10000);
  assert.equal(snapshot.nodes['20'].condition, 'ON');
  assert.equal(snapshot.nodes['3'].condition, 'OFF');
  assert.ok(snapshot.nodes['20'].operand.sourceNetworkRefId.startsWith('$call-input:'));
  assert.match(renderer.renderSvg(program, network, snapshot), /FC31 .* Network 5/);
  const unknown = renderer.captureSnapshot(program, network, ['10'], {}, true, 10000);
  assert.equal(unknown.nodes['20'].condition, 'UNKNOWN');
  compare({ ...input, program, network });
  call.negatedPins = ['IN'];
  const inverted = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'fc-projection'], {
    input: JSON.stringify({ programs: [caller, target], callPath: [{ programRelationId: 101, networkRefId: 'n1', elementId: '10' }] })
  })).program;
  const invertedNetwork = inverted.networks.find(n => !n.inputProjection);
  assert.equal(renderer.captureSnapshot(inverted, invertedNetwork, ['10'], input.readings, true, 10000).nodes['20'].condition, 'OFF', 'formal inversion applies to the whole projected rung');
  caller.symbols.a = { name: '#unassigned', scope: 'Local', type: 'Bool' };
  caller.symbols.b = { name: '#otherUnassigned', scope: 'Local', type: 'Bool' };
  const local = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'fc-projection'], {
    input: JSON.stringify({ programs: [caller, target], callPath: [{ programRelationId: 101, networkRefId: 'n1', elementId: '10' }] })
  })).program;
  assert.equal(renderer.captureSnapshot(local, local.networks.find(n => !n.inputProjection), ['10'], {}, true, 10000).nodes['20'].condition, 'UNKNOWN', 'unestablished caller locals are not assumed zero');
});


test('machine definition cache reuses exports, invalidates publications and shares concurrent builds', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'machine-cache']),
    /Machine definition cache reuse, invalidation and concurrent sharing passed/);
});


function sclFixture() {
  let uid = 0;
  const node = (kind, fields = {}) => ({ '@SI': kind, '@UId': String(++uid), ...fields });
  const variable = id => node('ExprPrimD', { '@Result': id === 'enabled' ? 'Bool' : 'Real', SymVa: { '@SyId': id, '@ODN': '#' + id } });
  const constant = value => node('ExprPrimC', { '@Result': 'Int', Const: { '@TE': String(value) } });
  const binary = (kind, a, b) => node(kind, { '@Result': 'Real', Expression: [a, b] });
  const assign = (name, value) => node('STAss', { Expression: [variable(name), value] });
  const program = { name: 'SCL test', blockNumber: 44, blockType: 'FC', relationId: 1044,
    symbols: Object.fromEntries(['raw','last','difference','enabled','counter'].map(name => [name,
      { refId: name, name: '#' + name, type: name === 'enabled' ? 'Bool' : 'Real', scope: 'Local' }])),
    networks: [{ refId: 'scl-network', position: 2, language: 'SCL', elements: {}, executionOrder: [] }] };
  const source = { Symbols: { LocalTag: Object.keys(program.symbols).map(id => ({ '@SymID': id, '@RefId': id })) }, RootStatements: { Statement: [] } };
  return { program, source, node, variable, constant, binary, assign };
}
function normalizeScl(input) {
  return JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'scl-normalize'], { input: JSON.stringify(input) }));
}

test('SCL arithmetic and assignments use typed existing identities and retain exact source AST', () => {
  const f = sclFixture();
  f.source.RootStatements.Statement.push(f.assign('difference', f.binary('ExprSub', f.variable('raw'), f.variable('last'))));
  const p = normalizeScl(f), n = p.networks[0], ops = Object.values(n.elements);
  const sub = ops.find(e => e.instruction === 'SUB'), move = ops.find(e => e.instruction === 'MOVE');
  assert.equal(sub.operandRefs.IN1, 'raw'); assert.equal(sub.operandRefs.IN2, 'last');
  assert.equal(move.operandRefs.OUT, 'difference'); assert.equal(move.operandRefs.IN, sub.operandRefs.OUT);
  assert.equal(sub.pinTypes.IN1, 'Real'); assert.equal(p.symbols.raw.name, '#raw');
  assert.deepEqual(JSON.parse(n.sclSourceJson), f.source);
  assert.equal(n.sclNormalizationVersion, 4); assert.equal(n.executionModel, 'CONTROL_FLOW');
  for (const op of ops) { assert.equal(op.sourceStatements[0].blockNumber, 44); assert.equal(op.sourceStatements[0].networkPosition, 2); }
  const snapshot = renderer.captureSnapshot(p, n, [move.id], {}, true, 10000);
  assert.equal(snapshot.evaluationStatus, 'requires_control_flow_evaluation');
  assert.equal(Object.keys(snapshot.nodes).length, 0, 'linear evaluator must not invent SCL runtime values');
});

test('SCL IF ELSE and ELSIF preserve guarded writes and false paths without zero assignments', () => {
  const f = sclFixture();
  f.source.RootStatements.Statement.push(f.node('IFE', { Fold: { Expression: f.variable('enabled'), Statements: [
    { Statement: f.assign('difference', f.variable('raw')) }, { Statement: f.assign('difference', f.variable('last')) }
  ] } }));
  const n = normalizeScl(f).networks[0], ops = Object.values(n.elements);
  const writes = ops.filter(e => e.instruction === 'MOVE');
  assert.equal(writes.length, 2);
  assert.ok(writes.every(e => e.executionCondition?.symbolRef));
  assert.notEqual(writes[0].executionCondition.symbolRef, writes[1].executionCondition.symbolRef);
  assert.ok(n.controlFlowEdges.some(e => e.condition?.requiredValue === true));
  assert.ok(n.controlFlowEdges.some(e => e.condition?.requiredValue === false));
  assert.ok(!ops.some(e => e.operandRefs?.IN1 === '0'));
  f.source.RootStatements.Statement[0]['@SI'] = 'IFEI';
  f.source.RootStatements.Statement[0].Fold.Expression = [f.variable('enabled'), f.variable('enabled')];
  const elsif = normalizeScl(f).networks[0];
  assert.equal(Object.values(elsif.elements).filter(e => e.instruction === 'BRANCH').length, 2);
});

test('SCL loops retain back edges and EXIT bypasses subsequent writes', () => {
  const f = sclFixture();
  f.source.RootStatements.Statement.push(f.node('STWHI', { Fold: { Expression: f.variable('enabled'), Statements: {
    Statement: [f.assign('counter', f.binary('ExprAdd', f.variable('counter'), f.constant(1))), f.node('STEXI')]
  } } }));
  let n = normalizeScl(f).networks[0];
  const exit = Object.values(n.elements).find(e => e.instruction === 'LOOP_EXIT');
  assert.ok(n.controlFlowEdges.some(e => e.fromElementId === exit.id && e.toElementId.endsWith(':LOOP_END')));
  f.source.RootStatements.Statement = [f.node('STFOR', { Fold: { Expression: [f.variable('counter'), f.constant(0), f.constant(3)], Statements: { Statement: f.assign('difference', f.variable('raw')) } } })];
  n = normalizeScl(f).networks[0];
  assert.ok(Object.values(n.elements).some(e => e.instruction === 'CMP <='));
  assert.ok(n.controlFlowEdges.some(e => e.toElementId.endsWith(':LOOP_HEADER') && e.fromElementId.endsWith(':ADD')));
});

test('SCL unresolved calls retain exact parameters and unsupported accesses never invent addresses', () => {
  const f = sclFixture();
  f.source.RootStatements.Statement.push(f.node('STSub', { FctCa: { '@UId': 'call', Sub: { '@ODN': 'Mystery' }, Fold: { Param: [
    { '@SI': 'ParaIn', SymPa: { '@FormalName': 'IN' }, Expression: f.variable('raw') },
    { '@SI': 'ParaOut', SymPa: { '@FormalName': 'OUT' }, Expression: f.variable('difference') }
  ] } } }));
  const p = normalizeScl(f), call = Object.values(p.networks[0].elements).find(e => e.instruction === 'UNRESOLVED');
  assert.equal(call.effectsUnknown, true); assert.equal(call.operandRefs.IN, 'raw'); assert.equal(call.operandRefs.OUT, 'difference');
  assert.equal(call.callBindings[1].direction, 'OUTPUT');
  const indexed = f.node('ExprInd', { '@Result': 'Real', Expression: [f.variable('raw'), f.variable('counter')], SymVa: { '@SyId': 'raw' } });
  f.source.RootStatements.Statement = [f.node('STAss', { Expression: [indexed, f.variable('last')] })];
  const n = normalizeScl(f).networks[0];
  const write = Object.values(n.elements).find(e => e.instruction === 'STRUCT_WRITE');
  assert.equal(write.structuredAccess.rootSymbolRefId, 'raw');
  assert.equal(write.structuredAccess.selectors[0].symbolRef, 'counter');
  assert.equal(write.operandRefs.IN, 'last');
  assert.ok(!Object.values(n.elements).some(e => e.operandRefs.OUT === 'raw'));
});


test('SCL CASE arms stay mutually exclusive and known conversions reuse instruction metadata', () => {
  const f = sclFixture();
  f.source.RootStatements.Statement.push(f.node('STCAS', { Fold: { Expression: f.variable('counter'), CaseElem: [
    { '@UId': 'arm1', CaseRange: { '@UId': 'range1', Expression: f.constant(1) }, Statements: { Statement: f.assign('difference', f.variable('raw')) } },
    { '@UId': 'arm2', CaseRange: { '@UId': 'range2', Expression: f.constant(2) }, Statements: { Statement: f.assign('difference', f.variable('last')) } }
  ] } }));
  const n = normalizeScl(f).networks[0];
  assert.equal(Object.values(n.elements).filter(e => e.instruction === 'CMP ==').length, 2);
  assert.equal(Object.values(n.elements).filter(e => e.instruction === 'BRANCH').length, 2);
  const writes = Object.values(n.elements).filter(e => e.instruction === 'MOVE' && e.operandRefs.OUT === 'difference');
  assert.equal(writes.length, 2); assert.ok(writes.every(e => e.executionCondition?.symbolRef));
  const expression = f.node('ExprPrimD', { '@Result': 'DWORD', FctCa: { '@UId': 'convert', Sub: { '@SI': 'Instruction', '@ODN': 'DINT_TO_DWORD' },
    Fold: { Param: { '@SI': 'ParaIn', SymPa: { '@FormalName': 'IN' }, Expression: f.variable('raw') } } } });
  f.source.RootStatements.Statement = [f.assign('difference', expression)];
  const conversion = Object.values(normalizeScl(f).networks[0].elements).find(e => e.instruction === 'CONVERT');
  assert.equal(conversion.templateValues.SrcType, 'DINT'); assert.equal(conversion.templateValues.DestType, 'DWORD');
  f.source.RootStatements.Statement = [f.node('STFOR', { Fold: { Expression: [f.variable('counter'), f.constant(0), f.variable('last')],
    Statements: { Statement: f.assign('difference', f.variable('raw')) } } })];
  const dynamic = normalizeScl(f).networks[0];
  assert.ok(!Object.values(dynamic.elements).some(e => e.effectsUnknown));
  const capture = Object.values(dynamic.elements).find(e => e.semantics.loopEntryCapture === 'for-limit');
  assert.equal(capture.operandRefs.IN, 'last');
  assert.ok(Object.values(dynamic.elements).some(e => e.instruction === 'MOVE' && e.operandRefs.OUT === 'difference'));
});


test('SCL captured FB27 CASE ranges retain selector bounds source identities and mutually exclusive branches', () => {
  const fixture = JSON.parse(fs.readFileSync(path.join(__dirname, 'fixtures/fb27-network12-case-ranges.json'), 'utf8'));
  const program = JSON.parse(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'stl-normalize'], {
    input: JSON.stringify(fixture)
  }));
  const network = program.networks[0], elements = network.elements;
  assert.equal(network.position, 12);
  assert.equal(network.executionModel, 'CONTROL_FLOW');
  assert.deepEqual(JSON.parse(network.sclSourceJson), fixture.documents[1].Network.SCLSource);
  assert.ok(!Object.values(elements).some(element => element.effectsUnknown), network.issues.join('\n'));
  const selector = elements['scl:115:MOVE'];
  assert.equal(program.symbols[selector.operandRefs.IN].name, '#Act_Step');
  for (const [uid, lower, upper, arm, write] of [['125', '10', '21', '124', '136'], ['148', '30', '50', '147', '158']]) {
    const ge = elements[`scl:${uid}:GE`], le = elements[`scl:${uid}:LE`], both = elements[`scl:${uid}:AND`];
    assert.equal(ge.instruction, 'CMP >='); assert.equal(le.instruction, 'CMP <=');
    assert.equal(ge.operandRefs['<Operand1>'], selector.operandRefs.OUT);
    assert.equal(le.operandRefs['<Operand1>'], selector.operandRefs.OUT);
    assert.equal(program.symbols[ge.operandRefs['<Operand2>']].constantValue, lower);
    assert.equal(program.symbols[le.operandRefs['<Operand2>']].constantValue, upper);
    assert.equal(ge.pinTypes['<Operand1>'], 'Int'); assert.equal(ge.pinTypes['<Operand2>'], 'Int');
    assert.equal(le.pinTypes['<Operand1>'], 'Int'); assert.equal(le.pinTypes['<Operand2>'], 'Int');
    assert.deepEqual(both.operandRefs, { IN1: ge.operandRefs.OUT, IN2: le.operandRefs.OUT, OUT: both.operandRefs.OUT });
    assert.equal(program.symbols[both.operandRefs.OUT].type, 'Bool');
    for (const operation of [ge, le, both]) {
      assert.equal(operation.sourceStatements[0].id, uid);
      assert.equal(operation.sourceStatements[0].blockNumber, 27);
      assert.equal(operation.sourceStatements[0].networkPosition, 12);
      assert.equal(operation.pinDirections.OUT, 'OUTPUT');
    }
    const branch = elements[`scl:${arm}:BRANCH`];
    assert.equal(branch.operandRefs.IN, both.operandRefs.OUT);
    const edges = network.controlFlowEdges.filter(edge => edge.fromElementId === branch.id);
    assert.equal(edges.length, 2);
    assert.deepEqual(new Set(edges.map(edge => edge.condition.requiredValue)), new Set([true, false]));
    assert.ok(edges.every(edge => edge.condition.symbolRef === both.operandRefs.OUT));
    assert.equal(elements[`scl:${write}:MOVE`].sourceStatements[0].id, write);
  }
  assert.equal(network.executionOrder.length, new Set(network.executionOrder).size);
  assert.deepEqual(new Set(network.executionOrder), new Set(Object.keys(elements).filter(id => id !== '$power')));
  for (const element of Object.values(elements)) for (const ref of Object.values(element.operandRefs)) assert.ok(program.symbols[ref]);
  for (const edge of network.controlFlowEdges) {
    assert.ok(elements[edge.fromElementId] && elements[edge.toElementId]);
    if (edge.condition) assert.ok(program.symbols[edge.condition.symbolRef]);
  }

  // Follow the exported CASE graph with known values; no PLC or runtime evaluator is involved.
  const traceCase = step => {
    const values = Object.fromEntries(Object.entries(program.symbols).filter(([, symbol]) => symbol.constantValue != null)
      .map(([ref, symbol]) => [ref, Number(symbol.constantValue)]));
    values[selector.operandRefs.IN] = step;
    values['488'] = 100; values['492'] = 200;
    const visited = []; let id = selector.id;
    while (id !== 'scl:115:MERGE') {
      assert.ok(visited.length < 50, 'CASE must reach its merge');
      visited.push(id);
      const op = elements[id], refs = op.operandRefs;
      const value = ref => { assert.ok(Object.hasOwn(values, ref), 'Missing graph dependency: ' + ref); return values[ref]; };
      if (op.instruction === 'MOVE') values[refs.OUT] = value(refs.IN);
      else if (op.instruction === 'CMP >=') values[refs.OUT] = value(refs['<Operand1>']) >= value(refs['<Operand2>']);
      else if (op.instruction === 'CMP <=') values[refs.OUT] = value(refs['<Operand1>']) <= value(refs['<Operand2>']);
      else if (op.instruction === 'AND') values[refs.OUT] = Boolean(value(refs.IN1) && value(refs.IN2));
      else if (op.instruction === 'NOT') values[refs.OUT] = !value(refs.IN1);
      else assert.equal(op.instruction, 'BRANCH');
      if (op.executionCondition) assert.equal(value(op.executionCondition.symbolRef), op.executionCondition.requiredValue);
      const next = network.controlFlowEdges.filter(edge => edge.fromElementId === id && (!edge.condition
        || value(edge.condition.symbolRef) === edge.condition.requiredValue));
      assert.equal(next.length, 1, 'Exactly one successor for ' + id);
      id = next[0].toElementId;
    }
    return { position: values['463'], writes: visited.filter(id => ['scl:136:MOVE', 'scl:158:MOVE', 'scl:172:MOVE'].includes(id)) };
  };
  for (const step of [9, 10, 11, 21, 22, 29, 30, 31, 50, 51]) {
    const receive = step >= 10 && step <= 21, deliver = step >= 30 && step <= 50;
    assert.deepEqual(traceCase(step), { position: receive ? 100 : deliver ? 200 : 175,
      writes: [receive ? 'scl:136:MOVE' : deliver ? 'scl:158:MOVE' : 'scl:172:MOVE'] }, 'Act_Step=' + step);
  }
});

test('SCL CASE combines wrapped ranges with scalar alternatives and retains malformed selector dependencies', () => {
  const f = sclFixture();
  const range = { '@UId': 'range', CaseSRange: { '@UId': 'inner', Expression: [f.constant(-3), f.constant(1)] } };
  const scalar = { '@UId': 'scalar', Expression: f.constant(5) };
  f.source.RootStatements.Statement = [f.node('STCAS', { Fold: { Expression: f.variable('counter'), CaseElem: {
    '@UId': 'arm', CaseRange: [range, scalar], Statements: { Statement: f.assign('difference', f.variable('raw')) }
  }, Statements: { Statement: f.assign('difference', f.variable('last')) } } })];
  let program = normalizeScl(f), network = program.networks[0], elements = network.elements;
  const either = elements['scl:scalar:OR'], both = elements['scl:range:AND'], equal = elements['scl:scalar:EQ'];
  assert.equal(either.operandRefs.IN1, both.operandRefs.OUT);
  assert.equal(either.operandRefs.IN2, equal.operandRefs.OUT);
  assert.equal(elements['scl:arm:BRANCH'].operandRefs.IN, either.operandRefs.OUT);
  assert.equal(elements['scl:range:GE'].sourceStatements[0].id, 'range', 'Outer source UID survives the wrapper');
  assert.equal(program.symbols[elements['scl:range:GE'].operandRefs['<Operand2>']].constantValue, '-3');
  assert.equal(equal.operandRefs['<Operand1>'], elements['scl:range:GE'].operandRefs['<Operand1>']);
  for (const malformed of [[], [f.constant(1)], [f.constant(1), f.constant(2), f.constant(3)]]) {
    range.CaseSRange.Expression = malformed;
    program = normalizeScl(f); network = program.networks[0];
    const unknown = network.elements['scl:range:CASE_RANGE'];
    assert.equal(unknown.instruction, 'UNRESOLVED');
    assert.equal(unknown.effectsUnknown, true);
    assert.ok(unknown.operandRefs.SELECTOR && unknown.operandRefs.OUT);
    assert.equal(program.symbols[unknown.operandRefs.OUT].type, 'Bool');
    assert.equal(network.elements['scl:scalar:OR'].operandRefs.IN1, unknown.operandRefs.OUT);
  }
});

function sclBuiltin(f, name, parameters, resultType = 'Int') {
  return f.node('ExprPrimD', { '@Result': resultType, FctCa: f.node('Call', {
    Sub: { '@SI': 'Instruction', '@ODN': name }, Fold: { Param: parameters.map(([formal, expression, direction = 'ParaIn']) =>
      f.node(direction, { SymPa: { '@FormalName': formal }, Expression: expression })) }
  }) });
}

test('SCL MOVE_BLK_VARIANT preserves aliasing, source range, status and conditional destination effect', () => {
  const f = sclFixture(); f.program.symbols.raw.type = 'Variant';
  const call = sclBuiltin(f, 'MOVE_BLK_VARIANT', [
    ['SRC', f.variable('raw')], ['COUNT', f.constant(2)], ['SRC_INDEX', f.constant(1)],
    ['DEST_INDEX', f.constant(0)], ['DEST', f.variable('raw'), 'ParaOut']
  ]);
  f.source.RootStatements.Statement = [f.assign('difference', call)];
  const p = normalizeScl(f), n = p.networks[0], copy = Object.values(n.elements).find(e => e.instruction === 'MOVE_BLK_VARIANT');
  assert.equal(copy.blockCopyEffect.sourceSymbolRefId, 'raw');
  assert.equal(copy.blockCopyEffect.destinationSymbolRefId, 'raw');
  assert.equal(copy.operandRefs.$DEST_BEFORE, 'raw', 'untouched/failed destination retains its prior dependency');
  assert.equal(copy.blockCopyEffect.zeroBasedIndices, true);
  assert.deepEqual(copy.blockCopyEffect.writeCondition, { symbolRef: copy.operandRefs.RET_VAL, operator: '==', value: '0' });
  assert.equal(copy.executionCondition, null, 'status is an effect guard, not a guard preventing invocation');
  assert.equal(copy.pinDirections.DEST, 'OUTPUT'); assert.equal(copy.callBindings.find(b => b.formalName === 'DEST').direction, 'OUTPUT');
  assert.equal(copy.pinTypes.COUNT, 'UDInt'); assert.equal(copy.pinTypes.SRC_INDEX, 'DInt');
  assert.equal(p.symbols[copy.operandRefs.RET_VAL].type, 'Int');
  assert.notEqual(p.symbols[copy.operandRefs.RET_VAL].scope, 'Constant', 'successful status is never assumed');
  assert.equal(p.symbols[copy.blockCopyEffect.countSymbolRefId].constantValue, '2');
  const assignment = Object.values(n.elements).find(e => e.instruction === 'MOVE' && e.operandRefs.OUT === 'difference');
  assert.equal(assignment.operandRefs.IN, copy.operandRefs.RET_VAL);
  assert.equal(copy.effectsUnknown, false);
});

test('SCL block-copy and CountOfElements keep indexed variant views as references, not loaded temporary values', () => {
  const f = sclFixture(); f.program.symbols.raw.type = 'Array'; f.program.symbols.last.type = 'Array';
  const indexed = (name, index) => f.node('ExprInd', { '@Result': 'Struct', Expression: [f.variable(name), index], SymVa: { '@SyId': name } });
  const call = sclBuiltin(f, 'MOVE_BLK_VARIANT', [
    ['SRC', indexed('raw', f.variable('counter'))], ['COUNT', f.constant(1)], ['SRC_INDEX', f.constant(0)],
    ['DEST_INDEX', f.constant(0)], ['DEST', indexed('last', f.binary('ExprAdd', f.variable('counter'), f.constant(1))), 'ParaOut']
  ]);
  f.source.RootStatements.Statement = [f.assign('difference', call),
    f.assign('difference', sclBuiltin(f, 'CountOfElements', [['IN', indexed('raw', f.variable('counter'))]], 'UDInt'))];
  const p = normalizeScl(f), ops = Object.values(p.networks[0].elements);
  const copy = ops.find(e => e.instruction === 'MOVE_BLK_VARIANT'), count = ops.find(e => e.instruction === 'COUNT_OF_ELEMENTS');
  assert.equal(copy.operandRefs.SRC, 'raw'); assert.equal(copy.operandRefs.DEST, 'last');
  assert.equal(copy.parameterAccesses.SRC.selectors[0].symbolRef, 'counter');
  const destIndex = copy.parameterAccesses.DEST.selectors[0].symbolRef;
  assert.ok(ops.some(e => e.instruction === 'ADD' && e.operandRefs.OUT === destIndex));
  assert.equal(copy.operandRefs['DEST$INDEX1'], destIndex);
  assert.ok(!ops.some(e => e.instruction === 'STRUCT_READ'), 'variant arguments are addresses/views, not eager member reads');
  assert.equal(count.operandRefs.IN, 'raw'); assert.equal(count.parameterAccesses.IN.selectors[0].symbolRef, 'counter');
  assert.equal(p.symbols[count.operandRefs.RET_VAL].type, 'UDInt');
  assert.match(count.semantics.boolArrayPadding, /byte/); assert.match(count.semantics.shapeEffect, /dimensions/);
  assert.equal(p.symbols[count.operandRefs.RET_VAL].constantValue, null, 'unknown shape is not replaced with zero');
});

test('SCL remaining scalar/string builtins retain exact typed inputs and no captured or assumed result', () => {
  const cases = [
    ['ABS_REAL', ['IN'], 'ABS', 'Real'], ['INT_TO_STRING', ['IN'], 'CONVERT', 'String'],
    ['STRING_TO_DINT', ['IN'], 'CONVERT', 'DInt'], ['LEFT', ['IN', 'L'], 'LEFT', 'String'],
    ['DELETE', ['IN', 'L', 'P'], 'DELETE', 'String'], ['LEN', ['IN'], 'LEN', 'Int'],
    ['CONCAT', ['IN1', 'IN2'], 'CONCAT', 'String']
  ];
  for (const [name, pins, instruction, resultType] of cases) {
    const f = sclFixture();
    f.source.RootStatements.Statement = [f.assign('difference', sclBuiltin(f, name, pins.map((pin, i) =>
      [pin, i ? f.constant(1) : f.variable('raw')]), resultType))];
    const p = normalizeScl(f), operation = Object.values(p.networks[0].elements).find(e => e.semantics.operation === name);
    assert.equal(operation.instruction, instruction, name); assert.equal(operation.effectsUnknown, false, name);
    assert.equal(p.symbols[operation.operandRefs.RET_VAL].type, resultType, name);
    assert.ok(!p.symbols[operation.operandRefs.RET_VAL].constantValue, name);
    assert.equal(operation.operandRefs[pins[0]], 'raw', name);
    for (const pin of pins) assert.equal(operation.pinDirections[pin], 'INPUT', name);
  }
});

test('SCL builtin validation leaves malformed and user-defined lookalikes unresolved', () => {
  const f = sclFixture();
  f.source.RootStatements.Statement = [f.assign('difference', sclBuiltin(f, 'MOVE_BLK_VARIANT', [['SRC', f.variable('raw')]])),
    f.assign('difference', sclBuiltin(f, 'CountOfElements', [['IN', f.variable('raw')], ['IN', f.variable('last')]]))];
  const user = sclBuiltin(f, 'LEFT', [['IN', f.variable('raw')], ['L', f.constant(1)]]);
  user.FctCa.Sub['@SI'] = 'FCBlock'; f.source.RootStatements.Statement.push(f.assign('difference', user));
  const operations = Object.values(normalizeScl(f).networks[0].elements).filter(e => e.effectsUnknown);
  assert.equal(operations.length, 3);
  assert.ok(operations.every(e => e.instruction === 'UNRESOLVED'));
});

// Small known-integer execution oracle for exported CFG tests, not a production SCL evaluator.
function runSclIntegerCFG(program, initial) {
  const network = program.networks[0], memory = { ...initial };
  const value = ref => {
    const symbol = program.symbols[ref];
    if (symbol.scope === 'Constant') return Number(symbol.constantValue);
    assert.ok(ref in memory, 'read before established value: ' + ref); return memory[ref];
  };
  const next = id => {
    const edges = network.controlFlowEdges.filter(e => e.fromElementId === id && (!e.condition || Boolean(value(e.condition.symbolRef)) === e.condition.requiredValue));
    assert.ok(edges.length <= 1, 'ambiguous CFG successor: ' + id); return edges[0]?.toElementId;
  };
  let id = next('$power'), steps = 0;
  while (id) {
    assert.ok(++steps < 500, 'loop did not terminate');
    const operation = network.elements[id], pins = operation.operandRefs;
    if (!operation.executionCondition || Boolean(value(operation.executionCondition.symbolRef)) === operation.executionCondition.requiredValue) {
      let result;
      switch (operation.instruction) {
        case 'MOVE': result = value(pins.IN); break;
        case 'ADD': result = value(pins.IN1) + value(pins.IN2); break;
        case 'CMP <=': result = value(pins['<Operand1>']) <= value(pins['<Operand2>']); break;
        case 'CMP >=': result = value(pins['<Operand1>']) >= value(pins['<Operand2>']); break;
        case 'FOR_CONDITION': {
          const step = value(pins.STEP); assert.notEqual(step, 0, 'invalid zero step');
          result = step > 0 ? value(pins.COUNTER) <= value(pins.LIMIT) : value(pins.COUNTER) >= value(pins.LIMIT); break;
        }
        case 'AND': result = value(pins.IN1) && value(pins.IN2); break;
        case 'NOT': result = !value(pins.IN1); break;
        case 'NETWORK_EXIT': return memory;
        case 'LOOP_HEADER': case 'LOOP_END': case 'LOOP_EXIT': case 'BRANCH': case 'MERGE': break;
        default: throw new Error('unexpected test operation ' + operation.instruction);
      }
      if (result !== undefined) memory[pins.OUT] = result;
    }
    id = next(id);
  }
  return memory;
}

test('SCL dynamic FOR captures limit and step once, honors positive/negative ranges and EXIT', () => {
  for (const step of [1, -1]) {
    const f = sclFixture(); f.program.symbols.counter.type = 'DInt';
    const body = [f.assign('difference', f.binary('ExprAdd', f.variable('difference'), f.constant(1))),
      f.assign('last', f.constant(step > 0 ? -20 : 20)), f.assign('raw', f.constant(-step))];
    f.source.RootStatements.Statement = [f.node('STFOR', { Fold: {
      Expression: [f.variable('counter'), f.constant(step > 0 ? 0 : 2), f.variable('last'), f.variable('raw')],
      Statements: { Statement: body }
    } })];
    const program = normalizeScl(f), n = program.networks[0], operations = Object.values(n.elements);
    const limit = operations.find(e => e.semantics.loopEntryCapture === 'for-limit');
    const increment = operations.find(e => e.semantics.loopEntryCapture === 'for-step');
    assert.equal(limit.operandRefs.IN, 'last'); assert.equal(increment.operandRefs.IN, 'raw');
    const condition = operations.find(e => e.instruction === 'FOR_CONDITION');
    assert.equal(condition.operandRefs.LIMIT, limit.operandRefs.OUT); assert.equal(condition.operandRefs.STEP, increment.operandRefs.OUT);
    const result = runSclIntegerCFG(program, { last: step > 0 ? 2 : 0, raw: step, difference: 0 });
    assert.equal(result.difference, 3, 'body mutations must not change captured loop bounds or step');
    assert.equal(result.counter, step > 0 ? 3 : -1);
    assert.equal(runSclIntegerCFG(program, { last: step > 0 ? -1 : 3, raw: step, difference: 0 }).difference, 0, 'empty range executes no assignments');
    body.push(f.node('STEXI'));
    const exited = runSclIntegerCFG(normalizeScl(f), { last: step > 0 ? 2 : 0, raw: step, difference: 0 });
    assert.equal(exited.difference, 1); assert.equal(exited.counter, step > 0 ? 0 : 2, 'EXIT bypasses increment');
  }
});


test('SCL PEEK reads retain peripheral areas, byte widths and address calculations without invented memory keys', () => {
  for (const [name, dataType, width] of [['PEEK', 'Byte', 8], ['PEEK_DWORD', 'DWord', 32]]) {
    const f = sclFixture();
    const address = f.binary('ExprAdd', f.variable('counter'), f.constant(4));
    f.source.RootStatements.Statement = [f.assign('difference', sclBuiltin(f, name, [
      ['area', f.constant('16#1')], ['dbNumber', f.constant(0)], ['byteOffset', address]
    ], dataType))];
    const p = normalizeScl(f), n = p.networks[0], read = Object.values(n.elements).find(e => e.instruction === name);
    assert.equal(read.indirectMemoryEffect.direction, 'READ'); assert.equal(read.indirectMemoryEffect.widthBits, width);
    assert.equal(read.indirectMemoryEffect.dataType.toUpperCase(), dataType.toUpperCase());
    assert.equal(p.symbols[read.indirectMemoryEffect.areaSymbolRefId].constantValue, '16#1');
    const offset = read.indirectMemoryEffect.byteOffsetSymbolRefId;
    assert.ok(Object.values(n.elements).some(e => e.instruction === 'ADD' && e.operandRefs.OUT === offset));
    assert.equal(read.indirectMemoryEffect.resultSymbolRefId, read.operandRefs.RET_VAL);
    assert.equal(read.indirectMemoryEffect.byteOffsetMask, 65535); assert.equal(read.indirectMemoryEffect.requiresStandardDb, true);
    assert.ok(!p.symbols[read.operandRefs.RET_VAL].memAddress); assert.ok(!p.symbols[read.operandRefs.RET_VAL].constantValue);
    assert.match(read.semantics.areas, /peripheral input/); assert.match(read.semantics.areas, /input process image/);
    assert.equal(read.effectsUnknown, false);
  }
});

test('SCL POKE_BOOL writes only a selected peripheral bit and has no fabricated return or success value', () => {
  const f = sclFixture();
  const expression = sclBuiltin(f, 'POKE_BOOL', [
    ['area', f.constant('16#2')], ['dbNumber', f.constant(0)], ['byteOffset', f.variable('counter')],
    ['bitOffset', f.constant(3)], ['value', f.variable('enabled')]
  ], 'UNKNOWN');
  f.source.RootStatements.Statement = [f.node('STSub', { FctCa: expression.FctCa })];
  const p = normalizeScl(f), operation = Object.values(p.networks[0].elements).find(e => e.instruction === 'POKE_BOOL');
  const effect = operation.indirectMemoryEffect;
  assert.equal(effect.direction, 'WRITE'); assert.equal(effect.widthBits, 1); assert.equal(effect.dataType, 'Bool');
  assert.equal(effect.valueSymbolRefId, 'enabled'); assert.equal(effect.byteOffsetSymbolRefId, 'counter');
  assert.equal(p.symbols[effect.bitOffsetSymbolRefId].constantValue, '3');
  assert.equal(p.symbols[effect.areaSymbolRefId].constantValue, '16#2');
  assert.equal(operation.operandRefs.RET_VAL, undefined); assert.equal(effect.resultSymbolRefId, null);
  assert.ok(operation.callBindings.every(b => b.direction === 'INPUT'));
  assert.match(operation.semantics.destinationEffect, /other bits/);
  assert.ok(!Object.values(p.symbols).some(s => s.refId.endsWith(':return')), 'void memory writes have no artificial result symbol');
  const statement = f.source.RootStatements.Statement[0];
  f.source.RootStatements.Statement = [f.node('IF', { Fold: { Expression: f.variable('enabled'), Statements: { Statement: statement } } })];
  const guarded = Object.values(normalizeScl(f).networks[0].elements).find(e => e.instruction === 'POKE_BOOL');
  assert.equal(guarded.executionCondition.symbolRef, 'enabled', 'POKE effect retains the enclosing source execution guard');
});

test('SCL generic POKE uses compiled bit-string width, and optional ENO guards effects rather than invocation', () => {
  const f = sclFixture();
  const call = sclBuiltin(f, 'POKE', [
    ['AREA', f.constant('16#84')], ['DBNUMBER', f.constant(7)], ['BYTEOFFSET', f.variable('counter')],
    ['VALUE', f.constant(255)], ['ENO', f.variable('enabled'), 'ParaOut']
  ]);
  call.FctCa.Sub['@Deco'] = "Instruction Template0='value_type _x0033_3554434_x002C_Byte_x002C_Byte'";
  f.source.RootStatements.Statement = [f.node('STSub', { FctCa: call.FctCa })];
  const p = normalizeScl(f), operation = Object.values(p.networks[0].elements).find(e => e.instruction === 'POKE');
  assert.equal(operation.indirectMemoryEffect.widthBits, 8, 'literal INT input must not accidentally cause a 16-bit write');
  assert.equal(operation.pinTypes.VALUE, 'BYTE');
  assert.deepEqual(operation.indirectMemoryEffect.effectCondition, { symbolRef: 'enabled', operator: '==', value: 'true' });
  assert.equal(operation.executionCondition, null, 'call produces ENO before its success can be tested');
  assert.equal(operation.pinDirections.ENO, 'OUTPUT'); assert.equal(operation.operandRefs.RET_VAL, undefined);
  assert.ok(!p.symbols.enabled.constantValue);
});

test('SCL memory operations reject malformed, ambiguous-width and user-defined calls instead of silently normalizing them', () => {
  const variants = ['missing', 'duplicate', 'unknownWidth', 'userCall', 'voidExpression'];
  for (const variant of variants) {
    const f = sclFixture();
    let call;
    if (variant === 'voidExpression' || variant === 'unknownWidth') {
      call = sclBuiltin(f, 'POKE', [['AREA', f.constant('16#2')], ['DBNUMBER', f.constant(0)],
        ['BYTEOFFSET', f.constant(1)], ['VALUE', f.variable('raw')]]);
      if (variant === 'voidExpression') call.FctCa.Sub['@Deco'] = "Template0='value_type id_x002C_Byte_x002C_Byte'";
    } else {
      const params = [['AREA', f.constant('16#81')], ['DBNUMBER', f.constant(0)]];
      if (variant !== 'missing') params.push(['BYTEOFFSET', f.constant(1)]);
      if (variant === 'duplicate') params.push(['byteoffset', f.constant(2)]);
      call = sclBuiltin(f, 'PEEK', params, 'Byte');
      if (variant === 'userCall') call.FctCa.Sub['@SI'] = 'FCBlock';
    }
    f.source.RootStatements.Statement = variant === 'unknownWidth' ? [f.node('STSub', { FctCa: call.FctCa })] : [f.assign('difference', call)];
    const operations = Object.values(normalizeScl(f).networks[0].elements);
    assert.ok(operations.some(e => e.instruction === 'UNRESOLVED'), variant);
    assert.ok(!operations.some(e => e.indirectMemoryEffect), variant);
  }
});


test('SCL RD_SYS_T and WR_SYS_T preserve CPU clock effects, exact date types and unknown statuses', () => {
  for (const name of ['RD_SYS_T', 'WR_SYS_T']) {
    const f = sclFixture(); f.program.symbols.raw.type = 'Date_And_Time';
    const formal = name === 'RD_SYS_T' ? 'OUT' : 'IN';
    const value = f.variable('raw'); value['@Result'] = 'Date_And_Time';
    f.source.RootStatements.Statement = [f.assign('difference', sclBuiltin(f, name,
      [[formal, value, formal === 'OUT' ? 'ParaOut' : 'ParaIn']], 'Int'))];
    const p = normalizeScl(f), operation = Object.values(p.networks[0].elements).find(e => e.instruction === name);
    assert.equal(operation.clockEffect.resource, 'CPU_SYSTEM_TIME_UTC');
    assert.equal(operation.clockEffect.direction, name === 'RD_SYS_T' ? 'READ' : 'WRITE');
    assert.equal(operation.clockEffect.dataSymbolRefId, 'raw');
    assert.deepEqual(operation.clockEffect.effectCondition, { symbolRef: operation.operandRefs.RET_VAL, operator: '==', value: '0' });
    assert.equal(operation.executionCondition, null, 'status guards the effect, not invocation');
    assert.equal(operation.pinDirections[formal], formal === 'OUT' ? 'OUTPUT' : 'INPUT');
    assert.equal(operation.templateValues.date_type, 'Date_And_Time');
    assert.equal(p.symbols[operation.operandRefs.RET_VAL].type, 'Int');
    assert.equal(p.symbols[operation.operandRefs.RET_VAL].runtimeValuePolicy, 'CPU_CAPTURE_ONLY');
    assert.equal(p.symbols.raw.runtimeValuePolicy, null, 'later writes to the same variable retain their own semantics');
  }
});

test('SCL T_DIFF preserves subtraction order, date format and signed TIME without treating encoded timestamps as integers', () => {
  const f = sclFixture(); f.program.symbols.raw.type = 'Date_And_Time'; f.program.symbols.last.type = 'Date_And_Time';
  f.source.RootStatements.Statement = [f.assign('difference', sclBuiltin(f, 'T_DIFF',
    [['IN1', f.variable('raw')], ['IN2', f.variable('last')]], 'Time'))];
  const p = normalizeScl(f), diff = Object.values(p.networks[0].elements).find(e => e.instruction === 'T_DIFF');
  assert.equal(diff.operandRefs.IN1, 'raw'); assert.equal(diff.operandRefs.IN2, 'last');
  assert.equal(diff.templateValues.date_type, 'Date_And_Time'); assert.equal(diff.templateValues.time_type, 'Time');
  assert.equal(p.symbols[diff.operandRefs.RET_VAL].type, 'Time'); assert.equal(diff.clockEffect, null);
  assert.match(diff.semantics.calculation, /IN1 minus IN2/); assert.match(diff.semantics.calculation, /milliseconds/);
  assert.equal(diff.effectsUnknown, false);
});

function sclTonFixture() {
  const f = sclFixture();
  const add = (id, name, type, path) => {
    f.program.symbols[id] = { refId: id, name, type, scope: 'Local', accessKind: 'InterfaceAccess', interfacePath: path };
    f.source.Symbols.LocalTag.push({ '@SymID': id, '@RefId': id });
  };
  add('timer', '#Delay', 'IEC_Timer', ['Delay']);
  add('timerQ', '#Delay.Q', 'Bool', ['Delay','Q']); add('timerET', '#Delay.ET', 'Time', ['Delay','ET']);
  add('otherQ', '#Other.Q', 'Bool', ['Other','Q']);
  add('preset', '#Preset', 'Time', ['Preset']);
  const call = sclBuiltin(f, 'TON', [['IN', f.variable('enabled')], ['PT', f.variable('preset')]]).FctCa;
  call.Sub['@SI'] = 'InstructionInstance'; call.SymVa = { '@SyId': 'timer', '@ODN': '#Delay' };
  f.source.RootStatements.Statement = [f.node('STSub', { InstCa: call })];
  return { ...f, call };
}

test('SCL TON links exact persistent instance Q and ET writes to IN/PT without a fake function return', () => {
  const f = sclTonFixture(), p = normalizeScl(f), timer = Object.values(p.networks[0].elements).find(e => e.instruction === 'TON');
  assert.equal(timer.instanceSymbolRefId, 'timer'); assert.equal(timer.instanceName, '#Delay');
  assert.equal(timer.timerEffect.inputSymbolRefId, 'enabled'); assert.equal(timer.timerEffect.presetSymbolRefId, 'preset');
  assert.deepEqual(timer.timerEffect.qMemberRefs, ['timerQ']); assert.deepEqual(timer.timerEffect.elapsedMemberRefs, ['timerET']);
  assert.equal(timer.operandRefs['$Q:timerQ'], 'timerQ'); assert.equal(timer.pinDirections['$Q:timerQ'], 'OUTPUT');
  assert.equal(timer.pinDirections.$INSTANCE, 'IN_OUT'); assert.equal(timer.operandRefs.$INSTANCE, 'timer');
  assert.ok(!Object.values(timer.operandRefs).includes('otherQ'));
  assert.equal(timer.operandRefs.RET_VAL, undefined); assert.ok(!Object.values(p.symbols).some(s => s.refId.endsWith(':return')));
  assert.match(timer.semantics.runtimeValuePolicy, /do not substitute Q=IN/);
  assert.equal(p.symbols.timerQ.constantValue, null);
});

test('SCL malformed time functions and missing timer instances remain explicitly unresolved', () => {
  const f = sclFixture();
  f.source.RootStatements.Statement = [f.assign('difference', sclBuiltin(f, 'RD_SYS_T', [['OUT', f.variable('raw')]])),
    f.assign('difference', sclBuiltin(f, 'WR_SYS_T', [['IN', f.variable('raw')]])),
    f.assign('difference', sclBuiltin(f, 'T_DIFF', [['IN1', f.variable('raw')], ['IN2', f.variable('last')]]))];
  assert.equal(Object.values(normalizeScl(f).networks[0].elements).filter(e => e.effectsUnknown).length, 3);
  const ton = sclTonFixture(); ton.call.SymVa['@SyId'] = 'missing';
  const operation = Object.values(normalizeScl(ton).networks[0].elements).find(e => e.effectsUnknown);
  assert.equal(operation.timerEffect, null); assert.equal(operation.instruction, 'UNRESOLVED');
});

test('SCL ExprTermO normalizes integer MOD with original dividend/divisor references and signed error semantics', () => {
  const f = sclFixture(); f.program.symbols.raw.type = 'Int';
  const mod = f.binary('ExprTermO', f.variable('raw'), f.constant(2)); mod['@Result'] = 'Int'; mod.OpMOD = { '@UId': 'mod-token' };
  f.source.RootStatements.Statement = [f.assign('difference', mod)];
  const p = normalizeScl(f), operation = Object.values(p.networks[0].elements).find(e => e.instruction === 'MOD');
  assert.equal(operation.operandRefs.IN1, 'raw'); assert.equal(p.symbols[operation.operandRefs.IN2].constantValue, '2');
  assert.equal(operation.pinTypes.IN1, 'Int'); assert.equal(operation.templateValues.DestType, 'Int');
  assert.match(operation.semantics.calculation, /dividend sign/); assert.match(operation.semantics.zeroDivisor, /error/);
  assert.equal(operation.effectsUnknown, false);
});


test('FU HTTP API preserves snapshot data and validates standalone drive requests', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'fu-api']),
    /FU API payload, snapshot parity, validation, catalog and capacity tests passed/);
});


test('monitoring rotates balanced observation batches capped at 65 signals', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'SignalApiTest', 'observation-batches']),
    /Balanced observation batches, cycling, response mapping and selection changes passed/);
});


test('polling loop waits for the configured 3 ms idle period without an extra socket read after completion', () => {
  assert.match(run(java('java'), [...javaOptions, '-cp', classpath, 'djera.analyzer.PollingLoopTest']),
    /Polling loop dispatch, in-flight isolation and read\/write completion tests passed/);
});
