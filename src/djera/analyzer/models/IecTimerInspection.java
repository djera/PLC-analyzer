package djera.analyzer.models;

import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;

/** Display-only timer members; no member addresses or packed offsets are assumed. */
public final class IecTimerInspection {
    private IecTimerInspection() {}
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
