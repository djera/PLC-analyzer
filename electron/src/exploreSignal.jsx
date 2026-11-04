import { renderToStaticMarkup } from 'react-dom/server';
import LadderSvg from './iba/LadderSvg';
import { captureCoilSnapshot } from './iba/programGraph';

let input = '';
process.stdin.setEncoding('utf8');
process.stdin.on('data', chunk => { input += chunk; });
process.stdin.on('end', () => {
  try {
    const payload = JSON.parse(input);
    const groups = new Map();
    for (const writer of payload.writers) {
      const key = JSON.stringify([writer.program.relationId, writer.network.refId]);
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(writer);
    }
    const images = [...groups.values()].map(writers => {
      const { program, network } = writers[0];
      const snapshots = writers.map(({ elementId }) => captureCoilSnapshot(program, network, elementId,
        address => payload.readings[address], payload.connected, payload.capturedAt));
      const snapshot = snapshots[0];
      snapshot.writerIds = [...new Set(writers.map(writer => writer.elementId))];
      for (const other of snapshots.slice(1)) {
        Object.assign(snapshot.nodes, other.nodes);
        Object.assign(snapshot.samples, other.samples);
        snapshot.blockingContactIds.push(...other.blockingContactIds);
        snapshot.issues.push(...other.issues);
        snapshot.connections.push(...other.connections);
      }
      snapshot.blockingContactIds = [...new Set(snapshot.blockingContactIds)];
      snapshot.issues = [...new Set([...(network.issues || []), ...snapshot.issues,
        'Latest observed readings may span PLC scans; cross-call and instance context are not traced.'])];
      // Include every operand needed by the upstream graph, including function inputs.
      for (const id of Object.keys(snapshot.nodes)) {
        const element = network.elements[id];
        for (const refId of Object.values(element.operandRefs || {})) {
          const symbol = program.symbols[refId];
          if (!symbol || snapshot.samples[refId]) continue;
          const reading = payload.readings[symbol.memAddress];
          snapshot.samples[refId] = { refId, name: symbol.name, address: symbol.address,
            value: reading?.actualValue ?? null, lastUpdateTime: reading?.lastUpdateTime ?? null,
            state: 'UNKNOWN', reason: 'Instruction evaluation is not supported' };
        }
      }
      for (const sample of Object.values(snapshot.samples)) {
        const symbol = program.symbols[sample.refId];
        sample.value = payload.readings[symbol?.memAddress]?.actualValue ?? null;
      }
      return { blockName: program.name, blockNumber: program.blockNumber,
        relationId: program.relationId, networkRefId: network.refId,
        networkPosition: network.position,
        writers: writers.map(({ elementId, pin }) => ({ elementId, pin })), snapshot,
        svg: renderToStaticMarkup(<LadderSvg program={program} network={network} snapshot={snapshot} />) };
    });
    process.stdout.write(JSON.stringify({ ip: payload.ip, memAddress: payload.memAddress,
      capturedAt: payload.capturedAt, images,
      issues: images.length ? [] : ['No bound writer found; local parameters and instance context are not traced.'] }));
  } catch (error) {
    process.stderr.write(error.message);
    process.exitCode = 1;
  }
});
