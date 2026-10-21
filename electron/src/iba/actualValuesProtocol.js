import { iba } from './actualValuesSchema';

export const ACTUAL_VALUES_ENCODING = 'protobuf-v2';
const ActualValues = iba.protocol.ActualValues;

function realToString(value) {
  if (Object.is(value, -0)) return '-0.0';
  if (!Number.isFinite(value)) return String(value);
  // Avoid exposing the float32-to-JavaScript-double expansion (e.g. 0.10000000149).
  for (let precision = 1; precision <= 9; precision += 1) {
    const rounded = Number(value.toPrecision(precision));
    if (Math.fround(rounded) === value) return String(rounded);
  }
  return String(value);
}

export function decodeActualValues(buffer) {
  const decoded = ActualValues.toObject(ActualValues.decode(new Uint8Array(buffer)), {
    longs: String,
    defaults: true,
    objects: true,
    oneofs: true
  });
  const actualValues = Object.create(null);
  Object.entries(decoded.actualValues).forEach(([address, sample]) => {
    if (!sample.reading) return;
    const lastUpdateTime = decoded.baseTimestampMs != null
      ? Number(decoded.baseTimestampMs) + Number(sample.updateOffsetMs)
      : Number(sample.lastUpdateTime);
    if (!Number.isSafeInteger(lastUpdateTime)) throw new Error('Invalid actual-value timestamp');
    const raw = sample[sample.reading];
    const value = sample.reading === 'realValue' ? realToString(raw) : Object.is(raw, -0) ? '-0.0' : String(raw);
    actualValues[address] = { value, lastUpdateTime };
  });
  return { identifier: 'actual-values', data: { ip: decoded.ip, actualValues } };
}
