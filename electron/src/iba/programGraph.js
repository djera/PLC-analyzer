const ON = 'ON';
const OFF = 'OFF';
const UNKNOWN = 'UNKNOWN';
const invert = (state) => (state === ON ? OFF : state === OFF ? ON : UNKNOWN);
const any = (states) => (states.includes(ON) ? ON : states.includes(UNKNOWN) || !states.length ? UNKNOWN : OFF);
const all = (states) => (states.includes(OFF) ? OFF : states.includes(UNKNOWN) || !states.length ? UNKNOWN : ON);

export function layoutNetwork(network) {
  const elements = network.elements || {};
  const positions = {};
  let baseRow = 0;
  const layoutIssues = [];
  (network.rungs || []).forEach((rung) => {
    const ids = rung.elementIds || [];
    const members = new Set(ids);
    const ranks = {};
    const visiting = new Set();
    const rank = (id) => {
      if (ranks[id] != null) return ranks[id];
      if (visiting.has(id)) {
        layoutIssues.push('A connection cycle needs a dedicated layout.');
        return 0;
      }
      visiting.add(id);
      const incoming = (elements[id]?.incoming || []).filter((edge) => members.has(edge.fromElementId));
      const value = 1 + Math.max(0, ...incoming.map((edge) => rank(edge.fromElementId)));
      visiting.delete(id);
      ranks[id] = value;
      return value;
    };
    ids.forEach(rank);
    const lastColumn = Math.max(3, ...Object.values(ranks));
    const rows = {};
    let maxRow = 0;
    const place = (id, row) => {
      if (rows[id] != null) return;
      rows[id] = row;
      maxRow = Math.max(maxRow, row);
      const parents = [...new Set((elements[id]?.incoming || []).map((edge) => edge.fromElementId).filter((parent) => members.has(parent)))];
      parents.forEach((parent, index) => place(parent, index === 0 ? row : maxRow + 1));
    };
    const terminals = ids.filter((id) => !(elements[id]?.outgoing || []).some((edge) => members.has(edge.toElementId)));
    terminals.forEach((id, index) => place(id, index === 0 ? 0 : maxRow + 1));
    ids.forEach((id) => {
      if (rows[id] == null) place(id, maxRow + 1);
    });
    ids.forEach((id) => {
      const column = terminals.includes(id) ? lastColumn : ranks[id];
      positions[id] = { x: 140 + (column - 1) * 210, y: 100 + (baseRow + rows[id]) * 105, terminal: terminals.includes(id) };
    });
    baseRow += maxRow + 1.45;
  });
  const width = Math.max(820, ...Object.values(positions).map((point) => point.x + 95));
  Object.values(positions).forEach((point) => {
    if (point.terminal) point.x = width - 90;
  });
  return {
    positions,
    width,
    height: Math.max(185, ...Object.values(positions).map((point) => point.y + 65)),
    issues: [...new Set(layoutIssues)]
  };
}

export function captureCoilSnapshot(program, network, coilId, readSymbol, connected) {
  const capturedAt = Date.now();
  const nodes = {};
  const samples = {};
  const visiting = new Set();
  const issues = [];
  const read = (refId) => {
    if (samples[refId]) return samples[refId];
    const symbol = program.symbols?.[refId];
    const sample = symbol?.memAddress && connected ? readSymbol(symbol.memAddress) : null;
    const age = capturedAt - sample?.lastUpdateTime;
    const fresh = sample && !sample.stale && Number.isFinite(age) && age >= -1000 && age <= 2000;
    const raw = fresh ? String(sample.actualValue).trim().toLowerCase() : '';
    const state = raw === 'true' || raw === '1' ? ON : raw === 'false' || raw === '0' ? OFF : UNKNOWN;
    const reason = !connected
      ? 'Disconnected'
      : !symbol?.memAddress
      ? 'No matching readable address'
      : !sample
      ? 'Not observed'
      : !fresh
      ? 'Reading outside the 2-second snapshot window'
      : state === UNKNOWN
      ? 'Not a Boolean reading'
      : '';
    samples[refId] = { refId, name: symbol?.name || refId, address: symbol?.address || '', state, reason, lastUpdateTime: sample?.lastUpdateTime ?? null };
    return samples[refId];
  };
  const evaluate = (id) => {
    if (nodes[id]) return nodes[id].output;
    if (visiting.has(id)) {
      issues.push('Connection cycle at element ' + id + '; its state is unknown.');
      return UNKNOWN;
    }
    const element = network.elements?.[id];
    if (!element) {
      issues.push('Missing element ' + id);
      return UNKNOWN;
    }
    visiting.add(id);
    const incoming = element.incoming || [];
    const pinStates = {};
    incoming.forEach((edge) => {
      if (!pinStates[edge.toPin]) pinStates[edge.toPin] = [];
      pinStates[edge.toPin].push(evaluate(edge.fromElementId));
    });
    const inputs = Object.entries(pinStates).map(([pin, states]) => {
      const state = any(states);
      return element.negatedPins?.includes(pin) ? invert(state) : state;
    });
    if (element.kind === 'OR') {
      const cardinality = Number(element.templateValues?.Card);
      if (Number.isFinite(cardinality) && inputs.length < cardinality) inputs.push(UNKNOWN);
    }
    const input = any(inputs);
    const refId = element.operandRefs?.operand;
    const operand = refId != null ? read(refId) : null;
    const negated = element.negatedPins?.includes('operand') === true;
    let condition = UNKNOWN;
    let output = UNKNOWN;
    let expectedValue = UNKNOWN;
    if (element.kind === 'POWER_RAIL') output = ON;
    else if (element.kind === 'CONTACT') {
      condition = negated ? invert(operand?.state || UNKNOWN) : operand?.state || UNKNOWN;
      output = all([input, condition]);
    } else if (element.kind === 'COIL') {
      // An inline coil passes rung power onward, independently of its observed stored value.
      output = input;
      expectedValue = negated ? invert(input) : input;
    } else if (element.kind === 'OR') output = any(inputs);
    else issues.push('Unsupported element ' + id + ': ' + element.gate);
    if (element.negatedPins?.includes('out')) output = invert(output);
    nodes[id] = { id, kind: element.kind, gate: element.gate, input, condition, output, expectedValue, operand: operand ? { ...operand } : null, negated };
    visiting.delete(id);
    return output;
  };
  evaluate(coilId);
  const blockingContactIds = [];
  const explained = new Set();
  const traceOff = (id) => {
    if (explained.has(id) || !nodes[id] || nodes[id].output !== OFF) return;
    explained.add(id);
    const state = nodes[id];
    if (state.kind === 'CONTACT' && state.condition === OFF) blockingContactIds.push(id);
    (network.elements[id].incoming || []).forEach((edge) => traceOff(edge.fromElementId));
  };
  if (nodes[coilId]?.expectedValue === OFF) traceOff(coilId);
  return {
    capturedAt,
    programName: program.name,
    relationId: program.relationId,
    networkRefId: network.refId,
    coilId,
    nodes,
    samples,
    blockingContactIds,
    issues: [...new Set(issues)],
    connections: Object.keys(nodes).flatMap((id) => (network.elements[id].incoming || []).filter((edge) => nodes[edge.fromElementId]).map((edge) => ({ ...edge })))
  };
}
