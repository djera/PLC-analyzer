/** Adapt a database root to the DBValue shape expected by peek-item. */
export function formatOptimizedMembers(members, dbNumber, parentBits = 0) {
  return members.map(member => {
    const section = member.type === 'STRUCT' && !member.rid && !member.lid?.length &&
      ['Input', 'Output', 'InOut', 'Static', 'Temp', 'Return', 'Constant'].includes(member.name);
    const relative = member.reportedOffset == null || member.reportedOffset === '' ? NaN : Number(member.reportedOffset);
    const bits = section ? parentBits : parentBits >= 0 && Number.isSafeInteger(relative) && relative >= 0 ? parentBits + relative : -1;
    const prefix = member.type === 'BOOL' ? 'X' : ['BYTE', 'CHAR', 'USINT'].includes(member.type) ? 'B'
      : ['WORD', 'INT', 'UINT'].includes(member.type) ? 'W' : ['DWORD', 'DINT', 'REAL', 'TIME', 'UDINT', 'RID'].includes(member.type) ? 'D' : 'U';
    const offset = bits < 0 || member.packedOnly ? '' : `ODB${dbNumber}.DB${prefix}${bits}`;
    const children = Array.isArray(member.children) ? formatOptimizedMembers(member.children, dbNumber, bits) : member.children;
    const childrenChanged = children?.some((child, index) => child !== member.children[index]);
    return member.optimized === true && member.offset === offset && !childrenChanged ? member
      : { ...member, optimized: true, offset, ...(childrenChanged ? { children } : {}) };
  });
}

export function applyPackedInspection(session, inspection) {
  if (!inspection) return session;
  const sameCapture = value => value?.capturedAt === inspection.capturedAt && value?.memAddress === inspection.memAddress;
  const attach = value => {
    if (!value || typeof value !== 'object') return value;
    let next = value;
    for (const field of ['values', 'children']) {
      if (!Array.isArray(value[field])) continue;
      const children = value[field].map(attach);
      if (children.some((child, index) => child !== value[field][index])) next = { ...next, [field]: children };
    }
    if (value.memAddress === inspection.memAddress) {
      if (Array.isArray(value.values) && Object.prototype.hasOwnProperty.call(inspection, 'optimized') && value.optimized !== inspection.optimized)
        next = { ...next, optimized: inspection.optimized };
      if (Array.isArray(next.values) && next.optimized === true && Number.isInteger(next.dbNumber)) {
        const values = formatOptimizedMembers(next.values, next.dbNumber);
        if (values.some((member, index) => member !== next.values[index])) next = { ...next, values };
      }
      for (const field of ['values', 'children']) {
        if (!Array.isArray(next[field])) continue;
        const fields = next[field].map(member => {
          if (!member?.packedOnly) return member;
          const actualValue = inspection.decoding?.values?.[member.name] ?? '';
          const lastUpdateTime = actualValue === '' ? 0 : inspection.capturedAt;
          return member.actualValue === actualValue && member.lastUpdateTime === lastUpdateTime
            ? member : { ...member, actualValue, lastUpdateTime };
        });
        if (fields.some((member, index) => member !== next[field][index])) next = { ...next, [field]: fields };
      }
      if (!sameCapture(value.packedInspection)) next = { ...next, packedInspection: inspection };
    }
    return next;
  };
  const dbList = session.dbList?.map(attach);
  const changed = dbList?.some((block, index) => block !== session.dbList[index]);
  if (!changed && sameCapture(session.packedInspection)) return session;
  return { ...session, packedInspection: inspection, ...(changed ? { dbList } : {}) };
}

/** Schema/cache responses can arrive after a capture; hydrate them before publication. */
export function mergePackedInspection(previous, incoming) {
  const before = previous?.packedInspection;
  const after = incoming.packedInspection;
  const latest = !after || (before && before.capturedAt > after.capturedAt) ? before : after;
  return applyPackedInspection(incoming, latest);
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
