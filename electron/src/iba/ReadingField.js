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
  const dtl = String(value.type ?? '').trim().toUpperCase() === 'DTL';
  const rawText = reading?.actualValue ?? value.actualValue ?? '';
  const text = dtl ? String(rawText).replace(/(\d{2}:\d{2}:\d{2})\.\d{1,9}$/, '$1') : rawText;
  const title = [dtl && String(text), reading?.stale && 'Stale: sample timestamp has not advanced for 5 seconds'].filter(Boolean).join('\n') || undefined;
  return (
    <span
      className={`iba-db-reading${dtl ? ' is-dtl' : ''}${String(text).length ? ' has-actual-value' : ''}${reading?.stale ? ' is-stale' : ''}`}
      title={hidden ? undefined : title}
      aria-label={hidden ? undefined : `Reading for ${label}`}
      aria-hidden={hidden || undefined}
      style={hidden ? { visibility: 'hidden' } : undefined}>
      {text}
    </span>
  );
}

ReadingField.propTypes = { ip: PropTypes.string, value: PropTypes.object.isRequired, label: PropTypes.string, hidden: PropTypes.bool };
