import { s5Timer, packedTimer, canonicalPin } from './ladder.generated';

// Match by bound PLC identity, never by a timer's display name or preset value.
export function findTimerWriters(programs, symbol) {
  const packed = Boolean(symbol?.timerMemAddress && symbol?.timerMember);
  if ((!packed && String(symbol?.type).toUpperCase() !== 'TIMER') || !symbol?.memAddress) return [];
  const writers = [];
  for (const program of programs) for (const network of program.networks || []) {
    for (const element of Object.values(network.elements || {})) {
      if (packed) {
        if (packedTimer(element) && element.timerMemAddress === symbol.timerMemAddress)
          writers.push({ program, network, elementId: String(element.id) });
        continue;
      }
      if (!s5Timer(element)) continue;
      if (Object.entries(element.operandRefs || {}).some(([pin, ref]) => {
        const canonical = canonicalPin(element, pin).replace(/[<>]/g, '').toLowerCase();
        return (canonical === 'operand2' || canonical === 'timer') && program.symbols?.[ref]?.memAddress === symbol.memAddress;
      })) writers.push({ program, network, elementId: String(element.id) });
    }
  }
  return writers;
}
