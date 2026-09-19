import { calculateObservingHash } from './observing-hash.mjs';

export async function checkIbaStateHashes(state, monitoringObjects, groups) {
  const results = [];
  for (const [ip, session] of Object.entries(state.sessions ?? {})) {
    const serverHash = session?.sessionHash ?? null;
    const clientHash = monitoringObjects[ip]?.schemaHash ?? null;
    results.push({ check: 'session', ip, matches: clientHash !== null && clientHash === serverHash, clientHash, serverHash });
  }
  const observing = await Promise.all(
    [...new Set(groups.map((group) => group.ip))].map(async (ip) => {
      const values = monitoringObjects[ip]?.observingList;
      const serverHash = state.observing?.[ip] ?? null;
      let clientHash = null;
      let error;
      try {
        if (Array.isArray(values)) clientHash = await calculateObservingHash(values);
      } catch (cause) {
        error = cause.message;
      }
      return { check: 'observing', ip, matches: clientHash !== null && clientHash === serverHash, clientHash, serverHash, ...(error ? { error } : {}) };
    })
  );
  return [...results, ...observing];
}
