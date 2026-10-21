package djera.control.ws;

import java.util.Map;

import djera.analyzer.models.ActualValue;
import djera.analyzer.models.DBValue.DBValueType;
import djera.control.ws.protocol.ActualValuesProtocol;

final class ActualValuesEncoder {
    static final String ENCODING = "protobuf-v2";
    static final String LEGACY_ENCODING = "protobuf-v1";

    private ActualValuesEncoder() { }

    static byte[] encode(String ip, Map<String, ActualValue> values, boolean compactTimestamps) {
        ActualValuesProtocol.ActualValues.Builder message = ActualValuesProtocol.ActualValues.newBuilder().setIp(ip);
        long baseTimestamp = System.currentTimeMillis();
        if (compactTimestamps) message.setBaseTimestampMs(baseTimestamp);
        for (Map.Entry<String, ActualValue> entry : values.entrySet()) {
            ActualValue sample = entry.getValue();
            String value = sample.value;
            if (value == null) continue;
            ActualValuesProtocol.ActualValue.Builder reading = ActualValuesProtocol.ActualValue.newBuilder();
            if (compactTimestamps) reading.setUpdateOffsetMs(sample.lastUpdateTime - baseTimestamp);
            else reading.setLastUpdateTime(sample.lastUpdateTime);
            setValue(reading, sample.type, value);
            message.putActualValues(entry.getKey(), reading.build());
        }
        return message.build().toByteArray();
    }

    private static void setValue(ActualValuesProtocol.ActualValue.Builder reading, DBValueType type, String value) {
        try {
            switch (type == null ? DBValueType.UNKNOWN : type) {
                case BOOL:
                    if ("true".equalsIgnoreCase(value) || "1".equals(value)) {
                        reading.setBoolValue(true);
                        return;
                    }
                    if ("false".equalsIgnoreCase(value) || "0".equals(value)) {
                        reading.setBoolValue(false);
                        return;
                    }
                    break;
                case INT: case DINT: case LINT: case TIME: case TIMESPAN:
                    reading.setSignedValue(Long.parseLong(value));
                    return;
                case BYTE: case WORD: case DWORD: case USINT: case UINT: case UDINT: case ULINT: case RID: case TIMESTAMP:
                    reading.setUnsignedValue(Long.parseUnsignedLong(value));
                    return;
                case REAL:
                    reading.setRealValue(Float.parseFloat(value));
                    return;
                case LREAL:
                    reading.setLrealValue(Double.parseDouble(value));
                    return;
                default:
                    break;
            }
        } catch (NumberFormatException ignored) {
            // Preserve nonnumeric/formatted readings instead of dropping the entire broadcast.
        }
        reading.setStringValue(value);
    }
}
