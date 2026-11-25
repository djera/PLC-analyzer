import { captureSnapshot, layoutSized } from './ladder.generated';

export function layoutNetwork(network, sizes = {}) {
  return layoutSized(network, sizes);
}

export function captureCoilSnapshot(program, network, coilId, readSymbol, connected, capturedAt = Date.now()) {
  const readings = {};
  for (const symbol of Object.values(program.symbols || {})) {
    if (symbol.memAddress) {
      const reading = readSymbol(symbol.memAddress);
      if (reading) readings[symbol.memAddress] = { ...reading };
    }
  }
  for (const element of [network, ...(program.networks || [])].flatMap(block => Object.values(block.elements || {}))) {
    if (!element.timerMemAddress) continue;
    const reading = readSymbol(element.timerMemAddress);
    if (reading) readings[element.timerMemAddress] = { ...reading };
  }
  return captureSnapshot(program, network, [coilId], readings, connected, capturedAt);
}
