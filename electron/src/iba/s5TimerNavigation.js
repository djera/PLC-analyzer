import { s5Timer, canonicalPin } from './ladder.generated';

// Match by bound PLC identity, never by a timer's display name or preset value.
export function findS5TimerWriters(programs, symbol) {
  if (String(symbol?.type).toUpperCase() !== 'TIMER' || !symbol?.memAddress) return [];
  const writers = [];
  for (const program of programs) for (const network of program.networks || []) {
    for (const element of Object.values(network.elements || {})) {
      if (!s5Timer(element)) continue;
      if (Object.entries(element.operandRefs || {}).some(([pin, ref]) => {
        const canonical = canonicalPin(element, pin).replace(/[<>]/g, '').toLowerCase();
        return (canonical === 'operand2' || canonical === 'timer') && program.symbols?.[ref]?.memAddress === symbol.memAddress;
      })) writers.push({ program, network, elementId: String(element.id) });
    }
  }
  return writers;
}
