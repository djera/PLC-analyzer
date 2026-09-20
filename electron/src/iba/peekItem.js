/** Adapt a database root to the DBValue shape expected by peek-item. */
export function createPeekPayload({ keyPath, value }) {
  const isDatabase = keyPath[keyPath.length - 2] === 'dbList';
  return {
    ip: keyPath[0],
    DBValue: isDatabase ? { ...value, type: 'STRUCT', children: value.values ?? [] } : value
  };
}
