/** Adapt a database root to the DBValue shape expected by peek-item. */
export function applyPackedInspection(session, inspection) {
  if (!inspection || (session.packedInspection?.capturedAt === inspection.capturedAt &&
      session.packedInspection?.memAddress === inspection.memAddress)) return session;
  const attach = value => {
    let next = value;
    for (const field of ['values', 'children']) {
      if (!Array.isArray(value[field])) continue;
      const children = value[field].map(attach);
      if (children.some((child, index) => child !== value[field][index])) next = { ...next, [field]: children };
    }
    return value.memAddress === inspection.memAddress ? { ...next, packedInspection: inspection } : next;
  };
  return { ...session, packedInspection: inspection, dbList: session.dbList?.map(attach) };
}

export function createPeekPayload({ keyPath, value }) {
  const isDatabase = keyPath[keyPath.length - 2] === 'dbList';
  const DBValue = { ...value };
  delete DBValue.children;
  if (isDatabase) {
    DBValue.type = 'STRUCT';
    delete DBValue.values;
  }
  return {
    ip: keyPath[0],
    DBValue
  };
}
