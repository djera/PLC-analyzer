const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const React = require('react');
const esbuild = require('esbuild');
const folder = process.env.IBA_RENDERER_DIR || path.resolve(__dirname, '../../../universal/frontend/src/app/containers/IBA');

function load(name, overrides = {}) {
  const code = esbuild.buildSync({ entryPoints: [path.join(folder, name)], bundle: true,
    platform: 'node', format: 'cjs', write: false, jsx: 'automatic', loader: { '.js': 'jsx' },
    external: ['react', 'react/jsx-runtime', 'axios', '@mui/*', ...Object.keys(overrides)] }).outputFiles[0].text;
  const module = { exports: {} };
  new Function('module', 'exports', 'require', code)(module, module.exports,
    name => overrides[name] || require(name));
  return module.exports;
}
const navigation = load('programCallNavigation.js');

test('call paths retain the caller instance and back navigation restores its saved view', async () => {
  const caller = { name: 'Main', blockNumber: 1, relationId: 0x8a320001, networks: [] };
  const network = { refId: 'n', elements: { 23: { kind: 'CALL' } } };
  const calls = [];
  const post = async (endpoint, data) => {
    calls.push({ endpoint, ...data });
    return { data: { program: { name: 'XCUT', blockType: 'FB', blockNumber: 3,
      relationId: 0x8a120003, networks: [], instanceContext: {
        callPath: data.callPath, instanceDbNumber: 191, instanceName: 'XC',
      } } } };
  };
  const child = await navigation.openProgramCall({ program: caller, network, elementId: '23', post });
  await navigation.openProgramCall({ program: child, network, elementId: '23', post });
  assert.equal(calls[0].endpoint, 'programCall');
  assert.equal(calls[0].callPath.length, 1);
  assert.equal(calls[1].callPath.length, 2);
  assert.deepEqual(calls[1].callPath[0], calls[0].callPath[0]);
  assert.equal(calls[1].callPath[1].programRelationId, child.relationId);
  assert.match(navigation.programCallTitle(child), /FB3 · DB191 XC/);
  const state = { snapshot: { coilId: 'x' }, signalFilter: 'motor', scrollTop: 200 };
  const stack = [{ program: child, parentState: state }, { program: child, parentState: { scrollTop: 300 } }];
  assert.deepEqual(navigation.backToCaller(stack, 0), { stack: [], state });
  assert.equal(navigation.backToCaller(stack, 1).stack.length, 1);
  assert.equal(stack.length, 2);
  assert.equal(navigation.backToCaller(stack, -1), null);
});

test('invalid call-context responses are rejected instead of showing another instance', async () => {
  await assert.rejects(navigation.openProgramCall({ program: { relationId: 1 },
    network: { refId: 'n', elements: { call: { kind: 'CALL' } } }, elementId: 'call',
    post: async () => ({ data: { program: { networks: [], instanceContext: { callPath: [] } } } }),
  }), /invalid program call context/);
});

test('instance-bound captures use one fresh batch rather than template-level exploration', async () => {
  const { captureProgramSnapshot } = load('captureProgramSnapshot.js');
  const edge = { wireId: 'w', fromElementId: '$power', fromPin: 'out', toElementId: 'coil', toPin: 'in' };
  const program = { relationId: 0x8a120003, instanceContext: { callPath: [1], instanceDbNumber: 191 },
    symbols: { out: { name: '"XC".flag', scope: 'Global', memAddress: '8A0E00BF-000A' } }, networks: [] };
  const network = { refId: 'n', position: 1, elements: {
    $power: { id: '$power', kind: 'POWER_RAIL', operandRefs: {}, incoming: [], outgoing: [edge] },
    coil: { id: 'coil', kind: 'COIL', gate: 'Coil', operandRefs: { operand: 'out' }, incoming: [edge], outgoing: [] },
  }, executionOrder: ['$power', 'coil'], rungs: [{ elementIds: ['coil'] }] };
  program.networks = [network];
  const calls = [];
  const result = await captureProgramSnapshot({ program, network, coilId: 'coil', connected: true,
    readSymbol: () => undefined, post: async (endpoint, payload) => {
      calls.push({ endpoint, payload });
      return { data: { readings: Object.fromEntries(payload.memAddresses.map(mem =>
        [mem, { actualValue: 'true', lastUpdateTime: Date.now() }])) } };
    } });
  assert.equal(calls.length, 1);
  assert.equal(calls[0].endpoint, 'multiSignalTrace');
  assert.deepEqual(calls[0].payload.memAddresses, ['8A0E00BF-000A']);
  assert.equal(result.instanceContext.instanceDbNumber, 191);
});

test('the existing modal drills into FC/FB calls and returns through its header without stacking dialogs', async () => {
  const { JSDOM } = require(require.resolve('jsdom', { paths: [folder] }));
  const dom = new JSDOM('<div id="root"></div>', { url: 'http://localhost/' });
  const prior = {};
  for (const key of ['window', 'document', 'navigator', 'HTMLElement', 'Node']) {
    prior[key] = global[key]; global[key] = dom.window[key];
  }
  global.IS_REACT_ACT_ENVIRONMENT = true;
  const { createRoot } = require('react-dom/client');
  const { act } = require('react-dom/test-utils');
  const tags = { Button: 'button', IconButton: 'button', Table: 'table', TableHead: 'thead',
    TableBody: 'tbody', TableRow: 'tr', TableCell: 'td', Typography: 'span' };
  const mui = name => React.forwardRef((props, ref) => {
    if (name === 'Dialog' && !props.open) return null;
    const allowed = Object.fromEntries(Object.entries(props).filter(([key]) =>
      ['id', 'onClick', 'onChange', 'disabled', 'value', 'type', 'role', 'colSpan'].includes(key)
      || key.startsWith('aria-') || key.startsWith('data-')));
    if (name === 'Dialog') allowed.role = 'dialog';
    if (name === 'TextField') return React.createElement('input', { ...allowed, ref, 'aria-label': props.label });
    return React.createElement(props.component || tags[name] || 'div', { ...allowed, ref }, props.children);
  });
  const rootProgram = { name: 'Main', blockType: 'OB', blockNumber: 1, relationId: 0x8a320001,
    networks: [{ refId: 'ob', position: 1, signalNames: [], elements: { call: { kind: 'CALL' } } }] };
  const fb = { name: 'XCUT', blockType: 'FB', blockNumber: 3, relationId: 0x8a120003,
    networks: [{ refId: 'fb', position: 1, signalNames: [], elements: { nested: { kind: 'CALL' } } }] };
  const fc = { name: 'Helper', blockType: 'FC', blockNumber: 7, relationId: 0x8a130007, networks: [] };
  const fakeAxios = { post: async (url, body) => ({ data: { program: {
    ...(body.callPath.length === 1 ? fb : fc), instanceContext: {
      callPath: body.callPath, ...(body.callPath.length === 1 ? { instanceDbNumber: 191, instanceName: 'XC' } : {}),
    },
  } } }) };
  const overrides = { axios: fakeAxios, './LadderDiagram': ({ network, onSelectCall }) =>
    React.createElement('button', { 'data-open-call': '', onClick: () => onSelectCall(network, Object.keys(network.elements)[0]) }, 'Open call') };
  for (const name of ['Box', 'Button', 'CircularProgress', 'Dialog', 'DialogContent', 'DialogTitle',
    'IconButton', 'Table', 'TableBody', 'TableCell', 'TableHead', 'TableRow', 'Typography', 'TextField'])
    overrides['@mui/material/' + name] = mui(name);
  for (const name of ['Close', 'Search', 'Refresh', 'PlayArrow', 'Pause']) overrides['@mui/icons-material/' + name] = () => null;
  const ProgramBlocks = load('ProgramBlocks.js', overrides).default;
  const root = createRoot(dom.window.document.getElementById('root'));
  const click = async selector => {
    const element = typeof selector === 'string' ? dom.window.document.querySelector(selector) : selector;
    assert.ok(element, 'Navigation control exists');
    await act(async () => { element.dispatchEvent(new dom.window.MouseEvent('click', { bubbles: true })); await new Promise(r => setTimeout(r, 0)); });
  };
  try {
    await act(async () => root.render(React.createElement(ProgramBlocks, {
      ip: 'test-plc', schemaHash: 'schema', responses: { 'test-plc': { items: [rootProgram, fb, fc] } },
      connected: true, plcConnected: true, sendPacket: () => false, readingStore: { get() {} },
      wsEndpoint: 'ws://localhost/ws',
    })));
    await click('[aria-label="Open ladder diagram for Main"]');
    assert.equal(dom.window.document.querySelectorAll('[role="dialog"]').length, 1);
    await click('[data-open-call]');
    assert.match(dom.window.document.getElementById('program-diagram-title').textContent, /FB3 · DB191 XC/);
    assert.equal(dom.window.document.querySelectorAll('[role="dialog"]').length, 1);
    assert.match(dom.window.document.getElementById('program-diagram-title').textContent, /Back to OB1/);
    await click('[data-open-call]');
    assert.match(dom.window.document.getElementById('program-diagram-title').textContent, /Back to FB3/);
    const buttons = () => [...dom.window.document.querySelectorAll('#program-diagram-title button')];
    await click(buttons().find(button => button.textContent.startsWith('Back to FB3')));
    assert.match(dom.window.document.getElementById('program-diagram-title').textContent, /XCUT/);
    await click(buttons().find(button => button.textContent.startsWith('Back to OB1')));
    assert.match(dom.window.document.getElementById('program-diagram-title').textContent, /Main/);
    assert.equal(dom.window.document.querySelectorAll('[role="dialog"]').length, 1);
    await click('[aria-label="Close ladder diagram"]');
    assert.equal(dom.window.document.querySelectorAll('[role="dialog"]').length, 0);
  } finally {
    await act(async () => root.unmount()); dom.window.close();
    for (const key of Object.keys(prior)) global[key] = prior[key];
    delete global.IS_REACT_ACT_ENVIRONMENT;
  }
});
