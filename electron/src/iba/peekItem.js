/** Adapt a database root to the DBValue shape expected by peek-item. */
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
