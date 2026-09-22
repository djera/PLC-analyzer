import { createContext, useCallback, useContext, useSyncExternalStore } from 'react';
import PropTypes from 'prop-types';

export const ReadingStoreContext = createContext(null);
export const FastReadingContext = createContext(false);

export function useReading(ip, address, hidden = false) {
  const store = useContext(ReadingStoreContext);
  const fast = useContext(FastReadingContext);
  const subscribe = useCallback(
    (listener) => (store && !hidden ? (fast ? store.subscribeFast(ip, address, listener) : store.subscribe(ip, address, listener)) : () => {}),
    [store, ip, address, hidden, fast]
  );
  const getSnapshot = useCallback(() => (fast ? store?.getFastDisplay(ip, address) : store?.getDisplay(ip, address)), [store, ip, address, fast]);
  return useSyncExternalStore(subscribe, getSnapshot, getSnapshot);
}

export default function ReadingField({ ip, value, label, hidden }) {
  const reading = useReading(ip, value.memAddress, hidden);
  const text = reading?.actualValue ?? value.actualValue ?? '';
  return (
    <span
      className={`iba-db-reading${String(text).length ? ' has-actual-value' : ''}${reading?.stale ? ' is-stale' : ''}`}
      title={hidden ? undefined : reading?.stale ? 'Stale: sample timestamp has not advanced for 5 seconds' : undefined}
      aria-label={hidden ? undefined : `Reading for ${label}`}
      aria-hidden={hidden || undefined}
      style={hidden ? { visibility: 'hidden' } : undefined}>
      {text}
    </span>
  );
}

ReadingField.propTypes = { ip: PropTypes.string, value: PropTypes.object.isRequired, label: PropTypes.string, hidden: PropTypes.bool };
