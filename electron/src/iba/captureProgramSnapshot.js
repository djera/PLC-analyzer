import { captureCoilSnapshot } from './programGraph';

export async function captureProgramSnapshot({ program, network, coilId, readSymbol, connected, post }) {
  if (!connected) return captureCoilSnapshot(program, network, coilId, readSymbol, false);
  const target = program.symbols?.[network.elements?.[coilId]?.operandRefs?.operand];
  if (target?.memAddress && !program.instanceContext) {
    const { data } = await post('exploreSignal', { memAddress: target.memAddress });
    const image = data.images?.find(
      (entry) =>
        String(entry.relationId) === String(program.relationId) && String(entry.networkRefId) === String(network.refId) && entry.writers?.some((writer) => String(writer.elementId) === String(coilId))
    );
    if (!image?.snapshot) throw new Error('No snapshot returned for the selected coil.');
    return { ...image.snapshot, coilId: String(coilId) };
  }
  const initial = captureCoilSnapshot(program, network, coilId, readSymbol, true);
  const addresses = [
    ...new Set(
      Object.values(initial.samples)
        .filter((sample) => sample.memAddress && sample.source !== 'Constant')
        .map((sample) => sample.memAddress)
    )
  ];
  const readings = {};
  if (
    program.instanceContext ||
    Object.values(initial.nodes).some((node) => node.timer) ||
    Object.values(initial.samples).some((sample) => sample.timerMember || sample.source === 'Provisional packed IEC_TIMER')
  ) {
    if (!addresses.length) return initial;
    for (let start = 0; start < addresses.length; start += 100) {
      const batch = addresses.slice(start, start + 100);
      const { data } = await post('multiSignalTrace', { memAddresses: batch });
      for (const address of batch) {
        if (!data.readings?.[address]) throw new Error('Missing snapshot reading: ' + address);
        readings[address] = data.readings[address];
      }
    }
    return { ...captureCoilSnapshot(program, network, coilId, (address) => readings[address], true), instanceContext: program.instanceContext };
  }
  await Promise.all(
    addresses.map(async (memAddress) => {
      const { data } = await post('traceSignal', { memAddress });
      if (!data.trace || data.trace.memAddress !== memAddress) throw new Error('Invalid signal read response.');
      readings[memAddress] = { actualValue: data.trace.value, lastUpdateTime: data.trace.lastUpdateTime };
    })
  );
  return captureCoilSnapshot(program, network, coilId, (address) => readings[address], true);
}
