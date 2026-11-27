import { programBlockType } from './ladder.generated';

export function programCallTitle(program) {
  if (!program) return '';
  const label = `${programBlockType(program)}${program.blockNumber}`;
  const context = program.instanceContext;
  return context?.instanceDbNumber != null ? `${label} · DB${context.instanceDbNumber} ${context.instanceName || ''}` : label;
}

export async function openProgramCall({ program, network, elementId, post }) {
  const element = network.elements?.[elementId];
  if (element?.kind !== 'CALL') throw new Error('Select an FC or FB call.');
  const callPath = [
    ...(network.inputProjection ? (program.instanceContext?.callPath || []).slice(0, -1) : program.instanceContext?.callPath || []),
    {
      programRelationId: network.inputProjection?.callerProgramRelationId ?? program.relationId,
      networkRefId: network.inputProjection?.callerNetworkRefId ?? network.refId,
      elementId: String(elementId)
    }
  ];
  const { data } = await post('programCall', { callPath });
  const returnedPath = data?.program?.instanceContext?.callPath;
  if (
    !data?.program ||
    !Array.isArray(data.program.networks) ||
    !data.program.instanceContext ||
    !Array.isArray(returnedPath) ||
    returnedPath.length !== callPath.length ||
    !callPath.every((entry, index) => ['programRelationId', 'networkRefId', 'elementId'].every((key) => String(entry[key]) === String(returnedPath[index]?.[key])))
  ) {
    throw new Error('The core returned an invalid program call context.');
  }
  return data.program;
}

export function backToCaller(stack, depth) {
  if (!Number.isInteger(depth) || depth < 0 || depth >= stack.length) return null;
  return { stack: stack.slice(0, depth), state: stack[depth].parentState };
}
