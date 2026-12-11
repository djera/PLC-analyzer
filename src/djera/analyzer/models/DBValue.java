package djera.analyzer.models;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import djera.analyzer.models.S7CommPlusPacket.AccessSubArea;
import djera.control.serialization.RealtimeSerializable;
import djera.session.manager.SessionManager;

public class DBValue extends RealtimeSerializable {
	/**
	 * 
	 */
	
	public static enum DBValueType {
        BOOL, 
        BYTE, 
        CHAR, 
        WORD, 
        INT, 
        DWORD, 
        DINT, 
        REAL,
        LREAL,
        TIME,
        USINT, 
        UINT, 
        UDINT, 
        ULINT,
        LINT, 
        TIMESTAMP, 
        TIMESPAN, 
        DTL,
        RID, 
        BLOB, 
        STRING, 
        STRUCT,
        ARRAY,
        UNKNOWN;

        /** Fixed DB storage size; BOOLs are packed separately by assignOffsets. */
        public int getSizeInBytes() {
            switch (this) {
                case BYTE: case CHAR: case USINT: return 1;
                case WORD: case INT: case UINT: return 2;
                case DWORD: case DINT: case REAL: case TIME: case UDINT: case RID: return 4;
                case LREAL: case ULINT: case LINT: case TIMESTAMP: case TIMESPAN: return 8;
                case DTL: return 12;
                default: return 0;
            }
        }

        /** Interface type RIDs are not S7CommPlus wire datatype IDs. */
        public static DBValueType fromRid(String rid) {
            if (rid == null || rid.trim().isEmpty()) return UNKNOWN;
            final long value;
            try {
                String text = rid.trim();
                value = text.startsWith("0x") || text.startsWith("0X") ? Long.parseLong(text.substring(2), 16) : Long.parseLong(text);
            } catch (NumberFormatException e) {
                return UNKNOWN;
            }
            
            if (value == 0x200001L) return BOOL; // Also accept the supplied BOOL RID.
            if (value == 0x02000031) return ULINT;
            if (value == 0x02000032L) return LINT;
            if (value == 0x02000034L) return USINT;
            if (value == 0x02000035L) return UINT;
            if (value == 0x02000043L) return DTL;
            if (value == 0x02000095L || value == 0x02000097L) return WORD; // HW_IO / HW_SUBMODULE hardware identifiers.
            if (value == 0x02000013L) return STRING;
            if (value == 0x0200001FL) return STRUCT; // IEC_TIMER: packed inspection only.
            if (value < 0x02000001L || value > 0x0200000BL) return UNKNOWN;
            switch ((int) value) {
                case 0x02000001: return BOOL;
                case 0x02000002: return BYTE;
                case 0x02000003: return CHAR;
                case 0x02000004: return WORD;
                case 0x02000005: return INT;
                case 0x02000006: return DWORD;
                case 0x02000007: return DINT;
                case 0x02000008: return REAL;
                case 0x0200000B: return TIME;
                default: return UNKNOWN;
            }
        }

        /** Matches the datatype cases supported by S7CommPlusPacket.parseValue. */
        public static DBValueType fromS7DataType(int dataType) {
            switch (dataType) {
                case 0x01: return BOOL;
                case 0x02: return USINT;
                case 0x03: return UINT;
                case 0x04: return UDINT;
                case 0x05: return ULINT;
                case 0x07: return INT;
                case 0x08: return DINT;
                case 0x09: return LINT;
                case 0x0a: return BYTE;
                case 0x0b: return WORD;
                case 0x0c: return DWORD;
                case 0x0e: return REAL;
                case 0x0f: return LREAL;
                case 0x10: return TIMESTAMP;
                case 0x11: return TIMESPAN;
                case 0x12: return RID;
                case 0x14: return BLOB;
                case 0x15: return STRING;
                case 0x17: return STRUCT;
                default: return UNKNOWN;
            }
        }
    }
	
	private static String getSizePrefix(int sizeInBytes) {
		switch (sizeInBytes) {
			case 1:
				return "B";
			case 2:
				return "W";
			case 4:
				return "D";
			default:
				return "U";
		}
	}
	
	private static final long serialVersionUID = 6422456553458298693L;
	public String offset = "";
    public Boolean optimized;
    /** Effective @Remanence for DB storage; null for older definitions without this metadata. */
    public Boolean retained;
    private transient String standardAddress;

    public void applyOptimizedLayout(Boolean layout, int dbNumber) {
        applyOptimizedLayout(layout, dbNumber, 0);
    }

    private void applyOptimizedLayout(Boolean layout, int dbNumber, long parentBits) {
        optimized = layout;
        long bits = isInterfaceSection() ? parentBits : parentBits >= 0 && reportedOffset != null && !reportedOffset.isEmpty()
            ? Math.addExact(parentBits, Long.parseLong(reportedOffset)) : -1;
        if (Boolean.TRUE.equals(layout)) {
            if (offset != null && !offset.isEmpty() && !offset.startsWith("ODB")) standardAddress = offset;
            offset = bits < 0 || packedOnly ? "" : "ODB" + dbNumber + ".DB" + (type == DBValueType.BOOL ? "X" : getSizePrefix(storageSizeInBytes())) + bits;
        } else if (standardAddress != null && (offset == null || offset.isEmpty() || offset.startsWith("ODB"))) offset = standardAddress;
        if (children != null) for (DBValue child : children) child.applyOptimizedLayout(layout, dbNumber, bits);
    }
	public String name = "";
	public String structName = "";
    public boolean packedOnly;
    public volatile Map<String, Object> packedInspection;
    public Map<String, String> comments = new LinkedHashMap<>();
	/** Complete symbolic path from the DB to this member; empty when unavailable. */
	public long[] lid = new long[0];
    /** True when no complete symbolic path is available; the UI can disable reads. */
    public boolean missingLid = true;
    /** Eligible for instance DB reads; a complete LID alone does not imply eligibility. */
    public boolean readable = false;
	public String rid = "";
    /** UDT definition identity from the referenced DataTypeSource/@BlockRID.
     * The member's original RID above is preserved separately. */
    public Long typeDefinitionRid;
    /** Definition IDs can describe source-only I/O members without inventing a read LID. */
    public String definitionId;
    public String parentDefinitionId;
    public ArrayList<String> childDefinitionIds = new ArrayList<>();
    public String definitionStatus;
    public String definitionIssue;
    public String definitionSource;

    /** Normalize only explicit UDT definition IDs; never infer identity from a name or layout. */
    public static Long udtDefinitionRid(String rid) {
        if (rid == null || rid.trim().isEmpty()) return null;
        try {
            long value = Long.decode(rid.trim());
            if (value < Integer.MIN_VALUE || value > 0xffffffffL) return null;
            value &= 0xffffffffL;
            return (value & 0xff000000L) == 0x91000000L ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
	public String actualValue = "";
	public String memAddress = "";
	/** Standard offset in bits, as supplied by @StdO. */
	public String stdO = "";
    /** Raw XML Offsets/o offset in bits, relative to its containing layout; empty when absent. */
    public String reportedOffset = "";
    /** Declared STRING character capacity, excluding its two-byte header; null if unavailable. */
    public Integer stringMaxLength;
	public DBValueType type;
	public ArrayList<DBValue> children = new ArrayList<>();

    /**
     * Returns non-STRUCT/non-ARRAY descendants in depth-first order, excluding root.
     * Entries are copies with empty children and independent LID arrays; the source
     * tree remains intact. Temp/Return/Constant sections are excluded, and offsets
     * are resolved relative to the requested root. Nulls are ignored and each
     * object is visited once, so shared children and cycles cannot loop forever.
     */
    public static ArrayList<DBValue> flattenChildren(DBValue root) {
        ArrayList<DBValue> result = new ArrayList<>();
        if (root == null) return result;
        Set<DBValue> visited = Collections.newSetFromMap(
                new IdentityHashMap<DBValue, Boolean>());
        visited.add(root);
        Deque<PackedLayout> stack = new ArrayDeque<>();
        if (root.children != null) stack.push(new PackedLayout(root.children, 0, 0));
        while (!stack.isEmpty()) {
            PackedLayout layout = stack.peek();
            if (!layout.members.hasNext()) {
                stack.pop();
                continue;
            }
            DBValue child = layout.members.next();
            if (child == null || !visited.add(child) || child.isNonInstanceSection()) continue;
            long standard = resolvedOffset(child.stdO, layout.standardBase);
            long reported = resolvedOffset(child.reportedOffset, layout.reportedBase);
            if (child.type != DBValueType.STRUCT && child.type != DBValueType.ARRAY) {
                DBValue flat = new DBValue();
                flat.offset = child.offset;
                flat.optimized = child.optimized;
                flat.name = child.name;
                flat.structName = child.structName;
                flat.packedOnly = child.packedOnly;
                flat.retained = child.retained;
                if (child.comments != null) flat.comments.putAll(child.comments);
                flat.lid = child.lid == null ? null : child.lid.clone();
                flat.missingLid = child.missingLid;
                flat.readable = child.readable;
                flat.rid = child.rid;
                flat.typeDefinitionRid = child.typeDefinitionRid;
                flat.definitionId = child.definitionId;
                flat.parentDefinitionId = child.parentDefinitionId;
                flat.definitionStatus = child.definitionStatus;
                flat.definitionIssue = child.definitionIssue;
                flat.definitionSource = child.definitionSource;
                flat.actualValue = child.actualValue;
                flat.memAddress = child.memAddress;
                flat.stdO = standard < 0 ? "" : Long.toString(standard);
                flat.reportedOffset = reported < 0 ? "" : Long.toString(reported);
                flat.stringMaxLength = child.stringMaxLength;
                flat.type = child.type;
                flat.relationId = child.relationId;
                flat.controllerArea = child.controllerArea;
                flat.lastUpdateTime = child.lastUpdateTime;
                result.add(flat);
            }
            if (child.children != null && !child.children.isEmpty()) {
                // Interface sections share their enclosing block's layout.
                stack.push(new PackedLayout(child.children,
                        child.isInterfaceSection() ? layout.standardBase : standard,
                        child.isInterfaceSection() ? layout.reportedBase : reported));
            }
        }
        return result;
    }
    
	public long relationId = 0;
	public boolean controllerArea = false;
	public long lastUpdateTime = 0;

    private static final class PackedLayout {
        final Iterator<DBValue> members;
        final long standardBase;
        final long reportedBase;

        PackedLayout(List<DBValue> members, long standardBase, long reportedBase) {
            this.members = members.iterator();
            this.standardBase = standardBase;
            this.reportedBase = reportedBase;
        }
    }

    public boolean isInterfaceSection() {
        return type == DBValueType.STRUCT && (rid == null || rid.isEmpty())
                && (lid == null || lid.length == 0)
                && ("Input".equals(name) || "Output".equals(name) || "InOut".equals(name)
                    || "Static".equals(name) || "Temp".equals(name) || "Return".equals(name)
                    || "Constant".equals(name));
    }

    private boolean isNonInstanceSection() {
        return isInterfaceSection()
                && ("Temp".equals(name) || "Return".equals(name) || "Constant".equals(name));
    }

    private static long resolvedOffset(String offset, long base) {
        if (base < 0 || offset == null || offset.trim().isEmpty()) return -1;
        long bits = Long.parseLong(offset.trim());
        if (bits < 0) throw new IllegalArgumentException("Negative member offset: " + offset);
        return Math.addExact(base, bits);
    }

    public int storageSizeInBytes() {
        if (IecTimerInspection.isTimer(this)) return 16;
        if (type != DBValueType.STRING) return type.getSizeInBytes();
        if (stringMaxLength == null) return 0;
        if (stringMaxLength < 0 || stringMaxLength > 254)
            throw new IllegalArgumentException("Invalid STRING capacity for " + name);
        return stringMaxLength + 2;
    }

    public static String addressKey(long relationId, long[] lid) {
        StringBuilder key = new StringBuilder(String.format(Locale.ROOT, "%08X", relationId & 0xffffffffL));
        if (lid != null) {
            for (long id : lid) {
                key.append('-').append(String.format(Locale.ROOT, "%04X", id & 0xffffL));
            }
        }
        return key.toString();
    }

    /**
     * Uses declared StdO offsets when available, otherwise declaration order.
     * Each consecutive BOOL run reserves a multiple of two bytes.
     * Temp/Return/Constant declarations do not occupy instance DB storage.
     * Struct children use absolute DB offsets and advance the parent's pointer.
     * Returns the total reserved DB size in bytes, including trailing BOOL padding.
     * STRING reserves its declared capacity plus two header bytes.
     * Other variable-size and unknown types temporarily consume zero bytes.
     * @param dbNumber 
     */
    public static int assignOffsets(List<DBValue> values, int dbNumber) {
        validateMembers(values);
        return assignOffsets(values, dbNumber, 0, 0);
    }

    private static void validateMembers(List<DBValue> values) {
        // Validate before changing any offsets.
        for (DBValue value : values) {
            if (value == null || value.type == null) {
                throw new IllegalArgumentException("Every DB member must have a type");
            }
            if (value.type == DBValueType.STRUCT || value.type == DBValueType.ARRAY) validateMembers(value.children);
        }
    }

    private static int assignOffsets(List<DBValue> values, int dbNumber, int byteOffset, int layoutBase) {
        int boolCount = 0;
        for (DBValue value : values) {
            if (value.isNonInstanceSection()) continue;
            int sizeInBytes = value.storageSizeInBytes();
            long declared = value.isInterfaceSection() ? -1 : resolvedOffset(value.stdO, (long) layoutBase * 8);
            if (declared >= 0) {
                byteOffset += ((boolCount + 15) / 16) * 2;
                boolCount = 0;
                int start = Math.toIntExact(declared / 8);
                if (value.type == DBValueType.BOOL) {
                    value.offset = "DB" + dbNumber + ".DBX" + start + "." + (declared % 8);
                    byteOffset = Math.max(byteOffset, (start / 2 + 1) * 2);
                } else {
                    value.offset = "DB" + dbNumber + ".DB" + getSizePrefix(sizeInBytes) + start;
                    int end = !IecTimerInspection.isTimer(value) && (value.type == DBValueType.STRUCT || value.type == DBValueType.ARRAY)
                            ? assignOffsets(value.children, dbNumber, start, start) : start + sizeInBytes;
                    byteOffset = Math.max(byteOffset, end);
                }
                continue;
            }
            if (value.type == DBValueType.BOOL) {
                value.offset = "DB" + String.valueOf(dbNumber) + ".DBX" + (byteOffset + boolCount / 8) + "." + (boolCount % 8);
                boolCount++;
            } else {
                byteOffset += ((boolCount + 15) / 16) * 2;
                boolCount = 0;
                value.offset = "DB" + String.valueOf(dbNumber) + ".DB" + getSizePrefix(sizeInBytes) + byteOffset;
                if (!IecTimerInspection.isTimer(value) && (value.type == DBValueType.STRUCT || value.type == DBValueType.ARRAY)) {
                    byteOffset = assignOffsets(value.children, dbNumber, byteOffset,
                            value.isInterfaceSection() ? layoutBase : byteOffset);
                } else {
                    byteOffset += sizeInBytes;
                }
            }
        }
        return byteOffset + ((boolCount + 15) / 16) * 2;
    }

	public AccessSubArea getAccessSubArea() {
		if (controllerArea) return S7CommPlusPacket.AccessSubArea.CONTROLLER_AREA_VALUE_ACTUAL;
		else if (this.relationId < SessionManager.IQMAREA) return S7CommPlusPacket.AccessSubArea.CONTROLLER_AREA_VALUE_ACTUAL;
		else return S7CommPlusPacket.AccessSubArea.DB_VALUE_ACTUAL;
	}
}
