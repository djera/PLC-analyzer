package djera.analyzer.helpers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Locale;

import djera.analyzer.models.DBValue;
import djera.analyzer.models.DBValue.DBValueType;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.Symbol;

/** Referenced I/O members are definitions, not fabricated symbolic read addresses. */
public final class StructuredIoMetadata {
    private StructuredIoMetadata() { }

    public static void export(List<ProgramNode> programs, Map<String, DBValue> flatList) {
        // Snapshot roots before adding definition-only rows to the same index.
        List<DBValue> roots = new ArrayList<>(flatList.values());
        for (ProgramNode program : programs) for (Symbol symbol : program.symbols.values()) {
            if (!"StructuredTagAccess".equals(symbol.accessKind)) continue;
            symbol.definitionId = null;
            if (symbol.interfacePath.size() < 2) {
                symbol.bindingStatus = "Structured I/O member path is unavailable";
                continue;
            }
            long area = "Input".equals(symbol.area) ? 80 : "Output".equals(symbol.area) ? 81
                : "Memory".equals(symbol.area) ? 82 : -1;
            DBValue root = null; int matches = 0;
            for (DBValue candidate : roots) {
                if (candidate.controllerArea && candidate.relationId == area
                        && candidate.lid != null && candidate.lid.length == 1
                        && Objects.equals(candidate.name, symbol.interfacePath.get(0))) {
                    root = candidate; matches++;
                }
            }
            if (matches != 1 || root.memAddress == null || root.memAddress.isEmpty()) {
                symbol.bindingStatus = "Structured I/O parent identity is missing or ambiguous";
                continue;
            }
            root.definitionId = root.memAddress;
            if (root.childDefinitionIds == null) root.childDefinitionIds = new ArrayList<>();
            root.definitionSource = "StructuredTagAccess";
            if (root.typeDefinitionRid != null && symbol.structuredIoTypeRid != null
                    && !root.typeDefinitionRid.equals(symbol.structuredIoTypeRid)) {
                root.definitionStatus = "CONFLICT";
                root.definitionIssue = "References disagree about the I/O UDT definition identity";
            } else if (!"CONFLICT".equals(root.definitionStatus)) {
                if (symbol.structuredIoTypeRid != null) root.typeDefinitionRid = symbol.structuredIoTypeRid;
                if (symbol.structuredIoTypeName != null && !symbol.structuredIoTypeName.isEmpty())
                    root.structName = symbol.structuredIoTypeName;
                if (root.typeDefinitionRid != null) root.type = DBValueType.STRUCT;
                root.definitionStatus = "PARTIAL";
                root.definitionIssue = "Only referenced members are exported; the full structured I/O datatype definition is unavailable";
            }
            DBValue parent = root;
            String id = "io:" + root.memAddress;
            for (int i = 1; i < symbol.interfacePath.size(); i++) {
                String name = symbol.interfacePath.get(i);
                id += "/" + name.replace("~", "~0").replace("/", "~1");
                DBValue child = flatList.get(id);
                if (child == null) {
                    child = new DBValue(); child.name = name; child.controllerArea = true;
                    child.relationId = area; child.memAddress = null;
                    child.definitionId = id; child.parentDefinitionId = parent.definitionId;
                    child.definitionSource = "StructuredTagAccess";
                    parent.children.add(child); parent.childDefinitionIds.add(id);
                    flatList.put(id, child);
                }
                if (i == symbol.interfacePath.size() - 1) merge(child, symbol);
                else if (child.definitionStatus == null) {
                    child.type = DBValueType.STRUCT; child.definitionStatus = "PARTIAL";
                    child.definitionIssue = "Intermediate member layout and LID are unavailable";
                }
                parent = child;
            }
            symbol.definitionId = id;
            // A parent LID plus a source member name is not a verified member LID.
            symbol.memAddress = null;
            symbol.bindingStatus = "Structured I/O definition; member LID unavailable";
        }
        // Conflicts discovered later must also invalidate earlier references.
        for (ProgramNode program : programs) for (Symbol symbol : program.symbols.values()) {
            DBValue value = symbol.definitionId == null ? null : flatList.get(symbol.definitionId);
            DBValue root = value;
            while (root != null && root.parentDefinitionId != null) root = flatList.get(root.parentDefinitionId);
            if (value != null && ("CONFLICT".equals(value.definitionStatus)
                    || root != null && "CONFLICT".equals(root.definitionStatus)))
                symbol.bindingStatus = "Conflicting structured I/O source metadata";
        }
    }

    private static void merge(DBValue value, Symbol symbol) {
        if ("CONFLICT".equals(value.definitionStatus)) return;
        String offset = symbol.bitOffset == null ? "" : Long.toString(symbol.bitOffset);
        String rid = symbol.typeRid == null ? "" : symbol.typeRid;
        DBValueType type = DBValueType.fromRid(rid);
        DBValueType declared;
        try { declared = DBValueType.valueOf(symbol.type.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException | NullPointerException e) { declared = DBValueType.UNKNOWN; }
        if (type != DBValueType.UNKNOWN && declared != DBValueType.UNKNOWN && type != declared) {
            value.definitionStatus = "CONFLICT"; value.type = DBValueType.UNKNOWN;
            value.offset = ""; value.stdO = "";
            value.definitionIssue = "Source type name and RID disagree";
            return;
        }
        if (type == DBValueType.UNKNOWN) type = declared;
        if (value.definitionStatus != null && (!value.stdO.isEmpty() && !offset.isEmpty() && !value.stdO.equals(offset)
                || value.type != null && value.type != DBValueType.UNKNOWN && type != DBValueType.UNKNOWN && value.type != type
                || !value.rid.isEmpty() && !rid.isEmpty() && !sameRid(value.rid, rid))) {
            value.definitionStatus = "CONFLICT"; value.type = DBValueType.UNKNOWN;
            value.offset = ""; value.stdO = "";
            value.definitionIssue = "References disagree about the member type or absolute I/O offset";
            return;
        }
        if (value.type == null || value.type == DBValueType.UNKNOWN) value.type = type;
        if (value.rid.isEmpty()) value.rid = rid;
        if (value.stdO.isEmpty()) value.stdO = offset;
        Long bits = value.stdO.isEmpty() ? null : Long.valueOf(value.stdO);
        value.offset = bits == null ? "" : bits / 8 + "." + bits % 8;
        value.definitionStatus = value.type == DBValueType.UNKNOWN || bits == null
                || value.type != DBValueType.BOOL && bits % 8 != 0 ? "INCOMPLETE" : "EXACT_LAYOUT";
        value.definitionIssue = "Member LID is unavailable; this definition is not an independently readable PLC identity";
    }

    private static boolean sameRid(String first, String second) {
        try { return (Long.decode(first) & 0xffffffffL) == (Long.decode(second) & 0xffffffffL); }
        catch (NumberFormatException e) { return first.equals(second); }
    }
}
