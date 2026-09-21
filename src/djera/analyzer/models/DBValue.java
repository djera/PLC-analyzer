package djera.analyzer.models;

import java.util.ArrayList;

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
        TIMESTAMP, 
        TIMESPAN, 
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
                case LREAL: case ULINT: case TIMESTAMP: case TIMESPAN: return 8;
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
                case 0x08: return DINT;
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
	public String name = "";
	public String structName = "";
	/** Complete symbolic path from the DB to this member; empty when unavailable. */
	public long[] lid = new long[0];
    /** True when no complete symbolic path is available; the UI can disable reads. */
    public boolean missingLid = true;
    /** Eligible for instance DB reads; a complete LID alone does not imply eligibility. */
    public boolean readable = false;
	public String rid = "";
	public String actualValue = "";
	public String memAddress = "";
	/** Standard offset in bits, as supplied by @StdO. */
	public String stdO = "";
    /** Raw XML Offsets/o offset in bits, relative to its containing layout; empty when absent. */
    public String reportedOffset = "";
	public DBValueType type;
	public ArrayList<DBValue> children = new ArrayList<>();

    /**
     * Returns non-STRUCT/non-ARRAY descendants in depth-first order, excluding root.
     * Entries are copies with empty children and independent LID arrays; the source
     * tree remains intact. Readability is preserved. Nulls are ignored and each
     * object is visited once, so shared children and cycles cannot loop forever.
     */
    public static ArrayList<DBValue> flattenChildren(DBValue root) {
        ArrayList<DBValue> result = new ArrayList<>();
        if (root == null) return result;
        java.util.Set<DBValue> visited = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<DBValue, Boolean>());
        visited.add(root);
        java.util.Deque<java.util.Iterator<DBValue>> stack = new java.util.ArrayDeque<>();
        if (root.children != null) stack.push(root.children.iterator());
        while (!stack.isEmpty()) {
            java.util.Iterator<DBValue> iterator = stack.peek();
            if (!iterator.hasNext()) {
                stack.pop();
                continue;
            }
            DBValue child = iterator.next();
            if (child == null || !visited.add(child)) continue;
            if (child.type != DBValueType.STRUCT && child.type != DBValueType.ARRAY) {
                DBValue flat = new DBValue();
                flat.offset = child.offset;
                flat.name = child.name;
                flat.structName = child.structName;
                flat.lid = child.lid == null ? null : child.lid.clone();
                flat.missingLid = child.missingLid;
                flat.readable = child.readable;
                flat.rid = child.rid;
                flat.actualValue = child.actualValue;
                flat.memAddress = child.memAddress;
                flat.stdO = child.stdO;
                flat.reportedOffset = child.reportedOffset;
                flat.type = child.type;
                flat.relationId = child.relationId;
                flat.controllerArea = child.controllerArea;
                flat.lastUpdateTime = child.lastUpdateTime;
                result.add(flat);
            }
            if (child.children != null) stack.push(child.children.iterator());
        }
        return result;
    }
    
	public long relationId = 0;
	public boolean controllerArea = false;
	public long lastUpdateTime = 0;

    public static String addressKey(long relationId, long[] lid) {
        StringBuilder key = new StringBuilder(String.format(java.util.Locale.ROOT, "%08X", relationId & 0xffffffffL));
        if (lid != null) {
            for (long id : lid) {
                key.append('-').append(String.format(java.util.Locale.ROOT, "%04X", id & 0xffffL));
            }
        }
        return key.toString();
    }

    /**
     * Assigns byte.bit offsets in declaration order, starting at 0.0.
     * Each consecutive BOOL run reserves a multiple of two bytes.
     * Struct children use absolute DB offsets and advance the parent's pointer.
     * Returns the total reserved DB size in bytes, including trailing BOOL padding.
     * Variable-size and unknown types temporarily consume zero bytes.
     * @param dbNumber 
     */
    public static int assignOffsets(java.util.List<DBValue> values, int dbNumber) {
        validateMembers(values);
        return assignOffsets(values, dbNumber, 0);
    }

    private static void validateMembers(java.util.List<DBValue> values) {
        // Validate before changing any offsets.
        for (DBValue value : values) {
            if (value == null || value.type == null) {
                throw new IllegalArgumentException("Every DB member must have a type");
            }
            if (value.type == DBValueType.STRUCT || value.type == DBValueType.ARRAY) validateMembers(value.children);
        }
    }

    private static int assignOffsets(java.util.List<DBValue> values, int dbNumber, int byteOffset) {
        int boolCount = 0;
        for (DBValue value : values) {
        	int sizeInBytes = value.type.getSizeInBytes();
            if (value.type == DBValueType.BOOL) {
                value.offset = "DB" + String.valueOf(dbNumber) + ".DBX" + (byteOffset + boolCount / 8) + "." + (boolCount % 8);
                boolCount++;
            } else {
                byteOffset += ((boolCount + 15) / 16) * 2;
                boolCount = 0;
                value.offset = "DB" + String.valueOf(dbNumber) + ".DB" + getSizePrefix(sizeInBytes) + byteOffset;
                if (value.type == DBValueType.STRUCT || value.type == DBValueType.ARRAY) {
                    byteOffset = assignOffsets(value.children, dbNumber, byteOffset);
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
