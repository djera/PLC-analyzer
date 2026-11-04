import { captureSnapshot } from './ladder.generated';
export { layoutNetwork } from './ladder.generated';

export function captureCoilSnapshot(program, network, coilId, readSymbol, connected, capturedAt = Date.now()) {
  const readings = {};
  if (connected) for (const symbol of Object.values(program.symbols || {})) {
    if (symbol.memAddress) {
      const reading = readSymbol(symbol.memAddress);
      if (reading) readings[symbol.memAddress] = { ...reading };
    }
  }
  return captureSnapshot(program, network, [coilId], readings, connected, capturedAt);
}
