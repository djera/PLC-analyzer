import PropTypes from 'prop-types';
import { useContext } from 'react';
import { ReadingStoreContext, useReading } from './ReadingField';

export function oppositeBool(reading) {
  if (!reading || reading.stale) return null;
  const value = String(reading.actualValue).trim().toLowerCase();
  if (value === 'true' || value === '1') return 'false';
  if (value === 'false' || value === '0') return 'true';
  return null;
}

export default function MonitoringWriteButton({ item, writeValue, validWriteValue, onWriteValue }) {
  const store = useContext(ReadingStoreContext);
  const isBool = String(item.value.type).trim().toUpperCase() === 'BOOL';
  const reading = useReading(item.keyPath[0], item.value.memAddress, !isBool);
  const flipped = isBool ? oppositeBool(reading) : null;
  const label = flipped !== null ? `Flip ${item.label} to ${flipped}` : `Download value to ${item.label}`;
  return (
    <button
      className="iba-db-download"
      type="button"
      disabled={flipped === null && !validWriteValue}
      aria-label={label}
      title={flipped !== null || validWriteValue ? label : 'Enter an empty value, true, false, an integer, or a float'}
      onClick={() => {
        if (flipped !== null) {
          const latest = store?.get(item.keyPath[0], item.value.memAddress);
          if (!latest || performance.now() - latest.receivedAt >= 5000) return;
          const next = oppositeBool(latest);
          if (next !== null) onWriteValue?.(item, next);
        } else onWriteValue?.(item, writeValue);
      }}>
      <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true">
        {flipped !== null ? (
          <path d="M3 5h9l-3-3M13 11H4l3 3M12 5l-3 3M4 11l3-3" fill="none" stroke="#63df87" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
        ) : (
          <>
            <path d="M2 11.5v3h12v-3" fill="none" stroke="#a4b2c5" strokeWidth="1.5" />
            <path d="M6 1h4v6h3l-5 5-5-5h3Z" fill="#438dcc" stroke="#244f75" strokeWidth="0.7" />
          </>
        )}
      </svg>
    </button>
  );
}

MonitoringWriteButton.propTypes = {
  item: PropTypes.object.isRequired,
  writeValue: PropTypes.string.isRequired,
  validWriteValue: PropTypes.bool.isRequired,
  onWriteValue: PropTypes.func
};
