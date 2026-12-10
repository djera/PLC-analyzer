package djera.analyzer.models;

import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Packed-only timer members with verified 24-byte and provisional compact 13-byte layouts. */
public final class IecTimerInspection {
    private IecTimerInspection() {}
    public static final int HEADER_BYTES = 4, PT_OFFSET = 8, ET_OFFSET = 12, FLAGS_OFFSET = 16;
    public static final int IN_BIT = 1, Q_BIT = 2;

    public static Map<String, Object> decode(S7CommPlusPacket.S7Value response) {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> layout = new LinkedHashMap<>();
        layout.put("name", "IEC_TIMER verified 24-byte layout"); layout.put("headerBytes", HEADER_BYTES);
        layout.put("offsetOrigin", "after header"); layout.put("byteOrder", "LITTLE_ENDIAN");
        layout.put("PT", PT_OFFSET); layout.put("ET", ET_OFFSET); layout.put("flagsByte", FLAGS_OFFSET);
        layout.put("IN_bit", IN_BIT); layout.put("Q_bit", Q_BIT); layout.put("Q_source", "flags");
        layout.put("timeUnit", "milliseconds");
        result.put("layout", layout);
        S7CommPlusPacket.BlobValue blob = null;
        if (response instanceof S7CommPlusPacket.BlobValue) blob = (S7CommPlusPacket.BlobValue)response;
        else if (response instanceof S7CommPlusPacket.MultiVarStructValue) {
            for (S7CommPlusPacket.S7Value child : ((S7CommPlusPacket.MultiVarStructValue)response).getChildren())
                if (child.idNumber == 5 && child instanceof S7CommPlusPacket.BlobValue) blob = (S7CommPlusPacket.BlobValue)child;
        }
        byte[] bytes = blob == null ? new byte[0] : blob.getValue();
        boolean compact = bytes.length == 13;
        int origin = HEADER_BYTES, pt = PT_OFFSET, et = ET_OFFSET, flagOffset = FLAGS_OFFSET;
        ByteOrder order = ByteOrder.LITTLE_ENDIAN;
        if (compact) {
            origin = 0; pt = 4; et = 8; flagOffset = 12; order = ByteOrder.BIG_ENDIAN;
            layout.put("name", "IEC_TIMER provisional 13-byte layout");
            layout.put("headerBytes", 0); layout.put("offsetOrigin", "payload start");
            layout.put("byteOrder", "BIG_ENDIAN"); layout.put("internalState", 0);
            layout.put("PT", pt); layout.put("ET", et); layout.put("flagsByte", flagOffset);
            result.put("provisional", true);
            result.put("note", "PT/ET offsets and IN/Q flag bits are provisional; verify against raw CPU bytes and observed states");
        } else if (bytes.length != 24 || ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt() != 0x0200001f) {
            result.put("status", "UNSUPPORTED");
            result.put("reason", "Expected the observed 24-byte blob with IEC_TIMER type prefix or provisional 13-byte payload; raw response retained");
            return result;
        }
        ByteBuffer data = ByteBuffer.wrap(bytes).order(order);
        int flags = bytes[origin + flagOffset] & 255;
        Map<String, String> values = new LinkedHashMap<>();
        values.put("IN", Boolean.toString((flags & (1 << IN_BIT)) != 0));
        values.put("PT", Integer.toString(data.getInt(origin + pt)));
        values.put("Q", Boolean.toString((flags & (1 << Q_BIT)) != 0));
        values.put("ET", Integer.toString(data.getInt(origin + et)));
        result.put("status", "OK"); result.put("values", values);
        return result;
    }

    @SuppressWarnings("unchecked")
    public static void applyValues(List<DBValue> fields, Map<String, Object> inspection) {
        if (inspection == null) return;
        Map<String, Object> decoding = (Map<String, Object>)inspection.get("decoding");
        Map<String, String> values = decoding == null ? null : (Map<String, String>)decoding.get("values");
        for (DBValue field : fields) if (field.packedOnly) {
            field.actualValue = values == null ? "" : values.getOrDefault(field.name, "");
            field.lastUpdateTime = field.actualValue.isEmpty() ? 0 : ((Number)inspection.get("capturedAt")).longValue();
        }
    }
    public static boolean isTimer(DBValue value) { return "IEC_TIMER".equalsIgnoreCase(value.structName); }
    public static boolean isTimerReference(JsonNode node) {
        if (node == null) return false;
        if ("IEC_TIMER".equalsIgnoreCase(node.path("@Block").asText())) return true;
        if (node.path("@Source").asText().contains("_BIVE:IEC_TIMER/")) return true;
        for (JsonNode child : node) if (isTimerReference(child)) return true;
        return false;
    }
    public static ArrayList<DBValue> members() {
        ArrayList<DBValue> values = new ArrayList<>();
        for (String name : Arrays.asList("IN", "PT", "Q", "ET")) {
            DBValue value = new DBValue(); value.name = name;
            value.type = name.equals("IN") || name.equals("Q") ? DBValue.DBValueType.BOOL : DBValue.DBValueType.TIME;
            value.packedOnly = true;
            values.add(value);
        }
        return values;
    }
    public static void addDisplayMembers(List<DBValue> values) {
        for (DBValue value : values) {
            if (isTimer(value) && value.children.isEmpty()) value.children = members();
            else addDisplayMembers(value.children);
        }
    }
}
