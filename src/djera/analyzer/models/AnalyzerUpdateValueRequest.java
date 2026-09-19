package djera.analyzer.models;

import java.math.BigInteger;

import djera.analyzer.models.S7CommPlusPacket.S7Value;
import djera.control.serialization.RealtimeSerializable;

/** Payload of an iba-update-value WebSocket message. */
public class AnalyzerUpdateValueRequest extends RealtimeSerializable {
    private static final long serialVersionUID = 1L;

    public String ip;
    // Capitalization matches the incoming JSON property "DBValue".
    public DBValue DBValue;
    public String value;
    public transient S7Value parsedValue;

    public AnalyzerUpdateValueRequest() { }

    public AnalyzerUpdateValueRequest(String ip, DBValue dbValue, String value) {
        this.ip = ip;
        this.DBValue = dbValue;
        this.value = value;
        validate();
        this.parsedValue = parseValue();
    }

    /** The DB declaration determines the datatype and payload encoding; scalar flags remain zero. */
    public S7CommPlusPacket.S7Value parseValue() {
        if (DBValue == null || DBValue.type == null)
            throw new IllegalArgumentException("A DBValue type is required");
        if (DBValue.type == djera.analyzer.models.DBValue.DBValueType.BOOL) {
            if ("true".equals(value) || "false".equals(value))
                return new S7CommPlusPacket.BoolValue(Boolean.parseBoolean(value));
            throw new IllegalArgumentException("BOOL requires true or false");
        }
        if (DBValue.type == djera.analyzer.models.DBValue.DBValueType.REAL) {
            if (value == null || !value.matches("[+-]?[0-9]+(\\.[0-9]+)?"))
                throw new IllegalArgumentException("REAL requires a decimal number");
            float real = Float.parseFloat(value);
            if (!Float.isFinite(real)) throw new IllegalArgumentException("REAL value is out of range");
            return new S7CommPlusPacket.RealValue(real);
        }
        if (value == null || !value.matches("[+-]?[0-9]+"))
            throw new IllegalArgumentException(DBValue.type + " requires a decimal integer");
        switch (DBValue.type) {
            case BYTE: case CHAR: case INT: case WORD: case DWORD:
                return new S7CommPlusPacket.DBIntegerValue(DBValue.type, Long.parseLong(value));
            case DINT:
                return new S7CommPlusPacket.DIntValue(Integer.parseInt(value));
            case USINT:
                return new S7CommPlusPacket.USIntValue((int) unsignedValue(255));
            case UINT:
                return new S7CommPlusPacket.UIntValue(unsignedValue(65535));
            case UDINT:
                return new S7CommPlusPacket.UDIntValue(unsignedValue(0xffffffffL));
            case ULINT:
                BigInteger number = new BigInteger(value);
                if (number.signum() < 0 || number.bitLength() > 64)
                    throw new IllegalArgumentException("ULINT value out of range");
                return new S7CommPlusPacket.ULIntValue(number);
            case RID:
                return new S7CommPlusPacket.RidValue(unsignedValue(0xffffffffL));
            default:
                throw new IllegalArgumentException("Unsupported write type: " + DBValue.type);
        }
    }

    private long unsignedValue(long maximum) {
        long number = Long.parseLong(value);
        if (number < 0 || number > maximum) throw new IllegalArgumentException(DBValue.type + " value out of range");
        return number;
    }

    /** Builds a single symbolic write using the DB access area and full LID path. */
    public SetMultiVariablesData getRequestObject() {
        validate();
        if (DBValue.lid == null || DBValue.lid.length == 0)
            throw new IllegalArgumentException("iba-update-value requires a LID path");
        if (DBValue.relationId <= 0 || DBValue.relationId > 0xffffffffL)
            throw new IllegalArgumentException("Invalid DB access area");
        for (long lid : DBValue.lid) {
            if (lid < 0 || lid > 0xffffffffL)
                throw new IllegalArgumentException("Invalid LID path element");
        }
        parsedValue = parseValue();
        return new SetMultiVariablesData(
                new S7CommPlusPacket.ItemAddress[] {new S7CommPlusPacket.ItemAddress(DBValue.relationId, DBValue.getAccessSubArea(), DBValue.lid)},
                new S7CommPlusPacket.S7Value[] {parsedValue});
    }

    public void validate() {
        if (ip == null || ip.trim().isEmpty())
            throw new IllegalArgumentException("iba-update-value requires ip");
        if (DBValue == null)
            throw new IllegalArgumentException("iba-update-value requires DBValue");
        if (value == null)
            throw new IllegalArgumentException("iba-update-value requires a string value");
    }
}
