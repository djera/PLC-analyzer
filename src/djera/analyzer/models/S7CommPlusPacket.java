package djera.analyzer.models;

import java.util.Locale;

import java.io.Serializable;
import java.util.Collections;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import djera.analyzer.AuthorizationData;
import djera.analyzer.integrity.HarpoPacketDigest;
import djera.analyzer.models.S7AddressList.ReadState;
import djera.analyzer.models.S7CommPlusRequests.CreateObjectRequest;
import djera.analyzer.models.S7CommPlusRequests.ObjectQualifier;
import djera.analyzer.models.S7CommPlusRequests.RequestBody;
import djera.analyzer.zlib.Zlib;
import djera.control.serialization.RealtimeSerializable;

public final class S7CommPlusPacket extends RealtimeSerializable {
	/**
	 * 
	 */
	static final long serialVersionUID = -3837223488757906322L;
	static final int HEADER_TRAILER_LENGTH = 4;
    static final int PROTOCOL_ID = 0x72;
    static final int LIST_TERMINATION = 0x00;
    static final int VERSION_1 = 0x01;
    static final int VERSION_2 = 0x02;
    static final int VERSION_3 = 0x03;
    private static final int OBJECT_START = 0xA1;
    private static final int OBJECT_END = 0xA2;
    private static final int ATTRIBUTE = 0xA3;
    private static final int RELATION = 0xA4;
    
    private static final String ASROOT = "ASRoot";
    private static final int DB_NAME = 0xE9;
    
    final int version;
    public final Opcode opcode;
    public final Function function;
    final long sequenceNumber;
    final long sessionId;
    final int transportFlags;

	public ArrayList<S7AddressList> addressBookList;

    private S7CommPlusRequests.RequestBody requestBody;
    private final byte[] trailingData;
    byte[] integritySessionKey;
    public S7Object rootObject;
	public HashMap<String, Object> requestData;
	public boolean addressBookFinished = false;
	public volatile boolean addressBookCompiled = false;
    private S7CommPlusPacket deviceData;
    private byte[] rawDeviceData;
    private boolean deviceDataRead;
    private String deviceDataRevision;

    public S7CommPlusPacket getDeviceData() { return deviceData; }
    public byte[] getRawDeviceData() { return rawDeviceData; }
    public boolean isDeviceDataRead() { return deviceDataRead; }
    public String getDeviceDataRevision() { return deviceDataRevision == null ? "" : deviceDataRevision; }
    public void saveDeviceData(S7CommPlusPacket packet, byte[] raw, boolean read) {
        deviceData = packet;
        rawDeviceData = raw;
        deviceDataRead = read;
        deviceDataRevision = UUID.randomUUID().toString();
    }
	 
	public enum Opcode {
		REQUEST(0x31),
		RESPONSE(0x32),
		UNKNOWN(-1);
		
	    private final int code;

	    Opcode(int code) {
	        this.code = code;
	    }

	    public int code() {
	        return code;
	    }
	    
	    public static Opcode fromCode(int code) {
	        for (Opcode type : values()) {
	            if (type.code == code) {
	                return type;
	            }
	        }
	        return UNKNOWN;
	    }
	}
	
	public static enum Function {
        INIT_SSL(0x05b3),
        CREATE_OBJECT(0x4ca),
        EXPLORE(0x04bb),
        SET_MULTIVARIABLES(0x0542),
        GET_VAR_SUBSTREAMED(0x0586),
        GET_MULTIVARIABLES(0x054c),
        UNKNOWN(-1);
        
        private final int req;

        Function(int code) {
	        this.req = code;
	    }

	    public int code() {
	        return req;
	    }
	    
	    public static Function fromCode(int code) {
	        for (Function type : values()) {
	            if (type.req == code) {
	                return type;
	            }
	        }
	        return UNKNOWN;
	    }
    }
	
   /** Keeps the original CreateObject constructor/API from the previous version. */
   public S7CommPlusPacket(Opcode opcode, Function function, long sequenceNumber, long sessionId, int transportFlags,
                             long requestSetId, S7Value requestSetValue, long createObjectUnknown1, S7Object rootObject, byte[] trailingData) {
       this(VERSION_1, opcode, function, sequenceNumber, sessionId, transportFlags, new CreateObjectRequest(requestSetId, requestSetValue,
                       createObjectUnknown1, rootObject), trailingData, null, null);
   }

   S7CommPlusPacket(int version, Opcode opcode, Function function, long sequenceNumber, long sessionId,
		   int transportFlags, RequestBody requestBody, byte[] trailingData, S7Object rootObject, 
		   HashMap<String, Object> requestData) {
       this.version = version;
       this.opcode = opcode;
       this.function = function;
       this.sequenceNumber = sequenceNumber;
       this.sessionId = sessionId;
       this.transportFlags = transportFlags;
       this.requestBody = requestBody;
       this.rootObject = rootObject;
       this.requestData = requestData;
       this.trailingData = trailingData.clone();
   }


    /** S7CommPlus only: header + data + trailer. */
    public byte[] encodeS7CommPlus() {
        ByteArrayOutputStream data = new ByteArrayOutputStream();

        writeU8(data, opcode.code());
        writeU16(data, 0);                  // reserved1
        writeU16(data, function.code());
        writeU16(data, 0);                  // reserved2
        writeU16(data, sequenceNumber);
        writeU32(data, sessionId);
        writeU8(data, transportFlags);
        if (requestBody != null) requestBody.encode(data);
        writeBytes(data, trailingData);

        byte[] body = data.toByteArray();
        byte[] encodedData = body;
        if (version == VERSION_3) {
            if (integritySessionKey == null) {
                throw new IllegalStateException("A session key is required to encode an S7CommPlus V3 packet");
            }
            byte[] digest = HarpoPacketDigest.calculateDigest(body, integritySessionKey);
            ByteArrayOutputStream integrityData = new ByteArrayOutputStream();
            writeU8(integrityData, digest.length);
            writeBytes(integrityData, digest);
            writeBytes(integrityData, body);
            encodedData = integrityData.toByteArray();
        }

        ByteArrayOutputStream s7 = new ByteArrayOutputStream();
        writeU8(s7, PROTOCOL_ID);
        writeU8(s7, version);
        writeU16(s7, encodedData.length);
        writeBytes(s7, encodedData);
        writeU8(s7, PROTOCOL_ID);
        writeU8(s7, version);
        writeU16(s7, 0);
        return s7.toByteArray();
    }

    /** Full TCP payload: TPKT + COTP Data TPDU + S7CommPlus. */
    public byte[] encodeTcpPayload() {
        byte[] s7 = encodeS7CommPlus();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeU8(out, 0x03); // TPKT version
        writeU8(out, 0x00); // reserved
        writeU16(out, 4 + 3 + s7.length);
        writeU8(out, 0x02); // COTP LI
        writeU8(out, 0xF0); // Data TPDU
        writeU8(out, 0x80); // EOT
        writeBytes(out, s7);
        return out.toByteArray();
    }

    public static final class S7Object extends RealtimeSerializable {
        /**
		 * 
		 */
		private static final long serialVersionUID = 157864321557477575L;
		private static final int SYSTEM_BLOCKS = 30000;
		private final long relationId;   // fixed U32 in this packet
        private final long classId;      // VLQ
        private final long classFlags;   // VLQ
        private final long attributeId;  // VLQ
        private long attributeIdFlags;
        public final List<Attribute> attributes = new ArrayList<Attribute>();
        public final List<S7Object> children = new ArrayList<S7Object>();
        public final Map<Long, List<Long>> relations = new LinkedHashMap<>();

        public S7Object(long relationId, long classId, long classFlags, long attributeId) {
            this.relationId = relationId;
            this.classId = classId;
            this.classFlags = classFlags;
            this.attributeId = attributeId;
        }

        public S7Object add(Attribute attribute) {
            attributes.add(attribute);
            return this;
        }

        public S7Object addChild(S7Object child) {
            children.add(child);
            return this;
        }
        
        public long getRelationId() {
            return relationId;
        }

        public long getClassId() {
            return classId;
        }

        public long getClassFlags() {
            return classFlags;
        }

        public long getAttributeId() {
            return attributeId;
        }

        public List<Attribute> getAttributes() {
            return attributes;
        }

        public List<S7Object> getChildren() {
            return children;
        }

        void encode(ByteArrayOutputStream out) {
            writeU8(out, OBJECT_START);
            writeU32(out, relationId);
            writeVlq(out, classId);
            writeVlq(out, classFlags);
            writeVlq(out, attributeId);
            if (attributeId != 0) writeVlq(out, attributeIdFlags);

            for (Attribute a : attributes) {
                a.encode(out);
            }
            for (S7Object child : children) {
                child.encode(out);
            }
            if (relations != null) for (Map.Entry<Long, List<Long>> relation : relations.entrySet())
                for (long target : relation.getValue()) {
                    writeU8(out, RELATION); writeVlq(out, relation.getKey()); writeU32(out, target);
                }
            writeU8(out, OBJECT_END);
        }
        

        public static String toJson(S7Object object) {
            try {
                ObjectMapper mapper = new ObjectMapper();
                mapper.setVisibility(
                    PropertyAccessor.FIELD,
                    JsonAutoDetect.Visibility.ANY
                );
                return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(object);
            } catch (Exception e) {
                throw new IllegalStateException(
                    "Could not serialize S7Object", e);
            }
        }

		public String getName() {
			for (Attribute a : this.attributes) {
				try {
					if (a.value instanceof StringValue && a.id == DB_NAME) {
						StringValue name = (StringValue) a.value;
						return name.value;
					}
				} catch (Exception e) {
					e.printStackTrace();
				}
			}
			return "";
		}

		public boolean isDataBlock(boolean test, long l) {
			if (test) {
				return l == (this.relationId & 0xFFFFFFFF);
			} else {
				if (!programBlockType(this.relationId).isEmpty()) return false;
			    int pair = (int) ((this.relationId >>> 16) & 0xFFFFL);
			    int tail = (int) (this.relationId & 0xFF);
			    int last2Bytes = (int) (this.relationId & 0xFFFF);
			    
			    switch (pair) {
			        case 0x8A24:
			        case 0x8A20:
			        case 0x8A0E:
			        case 0x2000:
			            return last2Bytes < SYSTEM_BLOCKS;
			    }
			    
			    switch (tail) {
			    	case 0x50:
			    	case 0x51:
			    	case 0x52:
			    	case 0x53:
			    	case 0x54:
			    		return true;
			    }
			}

		    return false;
		}
		
		public boolean isProgramBlock(boolean test, long l) {
			if (test) {
				return l == (this.relationId & 0xFFFFFFFF);
			} else {
			    int last2Bytes = (int) (this.relationId & 0xFFFF);
			    return !programBlockType(this.relationId).isEmpty() && last2Bytes < SYSTEM_BLOCKS;
			}
		}

        public static String programBlockType(long relationId) {
            switch ((int) ((relationId >>> 16) & 0xffffL)) {
                case 0x8a12: return "FB";
                case 0x8a13: return "FC";
                case 0x8a32: return "OB";
                default: return "";
            }
        }

		public long getHexId() {
			for (Attribute a : this.attributes) {
				try {
					if (a.value instanceof UIntValue) {
						UIntValue name = (UIntValue) a.value;
						return name.value;
					}
				} catch (Exception e) {
					e.printStackTrace();
				}
			}
			return 0;
		}
    }

    public static final class Attribute extends RealtimeSerializable {
        /**
		 * 
		 */
		private static final long serialVersionUID = 5908742506832818147L;
		final long id; // VLQ
        public final S7Value value;

        public Attribute(long id, S7Value value) {
            this.id = id;
            this.value = value;
        }

        public long getId() { return id; }

        private void encode(ByteArrayOutputStream out) {
            writeU8(out, ATTRIBUTE);
            writeVlq(out, id);
            value.encode(out);
        }

		public String getString() {
			return this.value.getString();
		}
    }

    public abstract static class S7Value extends RealtimeSerializable {
        /**
		 * 
		 */
		private static final long serialVersionUID = 3067353441676679246L;
		protected final int flags;
        public long idNumber;
        private final int dataType;

        protected S7Value(int flags, int dataType, int idNumber) {
            this.flags = flags;
            this.dataType = dataType;
            this.idNumber = idNumber;
        }

        protected abstract String getString();
        public final int getFlags() { return flags; }
        public final int getDataType() { return dataType; }

        /** Preserve all returned struct/blob segments for offline inspection. */
        public final Map<String, Object> inspection() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("kind", getClass().getSimpleName());
            result.put("datatype", dataType); result.put("flags", flags); result.put("id", idNumber);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); encodePayload(bytes);
            byte[] payload = bytes.toByteArray();
            result.put("encodedPayloadLength", payload.length);
            result.put("encodedPayloadHex", hex(payload));
            if (this instanceof BlobValue) {
                BlobValue blob = (BlobValue) this;
                result.put("rootId", blob.rootId);
                result.put("byteLength", blob.value.length);
                result.put("payloadHex", hex(blob.value));
                if (blob.typedStructure) {
                    result.put("typedStructure", true);
                    result.put("elementByteLength", blob.packedElementByteLength);
                    result.put("count2Present", (blob.getFlags() & BlobValue.PACKED_COUNT2_PRESENT) != 0);
                }
                if (blob.sparseEntries != null) {
                    Map<Long, Object> entries = new LinkedHashMap<>();
                    for (Map.Entry<Long, BlobValue> entry : blob.sparseEntries.entrySet())
                        entries.put(entry.getKey(), entry.getValue().inspection());
                    result.put("sparseEntries", entries);
                }
            } else if (this instanceof MultiVarStructValue) {
                MultiVarStructValue struct = (MultiVarStructValue) this;
                result.put("interfaceId", struct.interfaceId);
                List<Map<String, Object>> children = new ArrayList<>();
                for (S7Value child : struct.children) children.add(child.inspection());
                result.put("children", children);
            } else if (this instanceof NativeArrayValue) {
                NativeArrayValue array = (NativeArrayValue) this;
                result.put("elementCount", array.values.size());
                result.put("values", array.getValues());
            } else result.put("value", getString());
            return Collections.unmodifiableMap(result);
        }

        private static String hex(byte[] bytes) {
            StringBuilder text = new StringBuilder(bytes.length * 3);
            for (byte value : bytes) {
                if (text.length() > 0) text.append(' ');
                text.append(String.format(Locale.ROOT, "%02X", value & 255));
            }
            return text.toString();
        }

		final void encode(ByteArrayOutputStream out) {
            writeU8(out, flags);
            writeU8(out, dataType);
            encodePayload(out);
        }
        
        public final void encodeStruct(ByteArrayOutputStream out) {
        	if (this instanceof Struct) {
        		Struct struct = (Struct) this;
        		if (struct.structId > 0) writeU16(out, struct.structId);
                writeU8(out, flags);
                writeU8(out, dataType);
                if (struct.itemValue > 0) writeU32(out, struct.itemValue);
                
                for (S7Value item: struct.value) {
                	if (item instanceof Struct) {
                		item.encodeStruct(out);
                	} else {
                		writeU16(out, item.idNumber);
                        writeU8(out, item.flags);
                        writeU8(out, item.dataType);
                        item.encodePayload(out);
                	}
                }
                writeU8(out, 0x00); // end list
        	} else {
        		if (idNumber > 0) writeU16(out, idNumber);
                writeU8(out, flags);
                writeU8(out, dataType);
                encodePayload(out);
        	}
        }

        protected abstract void encodePayload(ByteArrayOutputStream out);
    }
    
    public static final class StructField implements Serializable {
        private static final long serialVersionUID = 1L;
        private final long id;
        private final S7Value value;

        StructField(long id, S7Value value) {
            this.id = id;
            this.value = value;
        }

        void encode(ByteArrayOutputStream out) {
            writeVlq(out, id);
            value.encode(out);
        }
    }
    
    public static final class BoolValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = 4556996425487343572L;
		public final boolean value;
        public BoolValue(boolean value) { this(0x00, value); }
        public BoolValue(int flags, boolean value) {
            super(flags, 0x01, 0x00);
            this.value = value;
        }
        public boolean getValue() { return value; }
        protected void encodePayload(ByteArrayOutputStream out) {
            writeU8(out, value ? 1 : 0);
        }
		@Override
		protected String getString() {
			return String.valueOf(this.value);
		}
    }
    
    public static final class USIntValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = 4042936911992213259L;
		private final int value;
        public USIntValue(int value) { this(0x00, value); }
        public USIntValue(int flags, int value) {
            super(flags, 0x02, 0x00);
            this.value = value;
        }
        public int getValue() { return value; }
        protected void encodePayload(ByteArrayOutputStream out) {
            writeU8(out, value);
        }
		@Override
		protected String getString() {
			return Integer.toString(this.value);
		}
    }
    
    /** Wireshark datatype 0x02 - 0x10 (USintArr); capture byte array of USintArr. */
    public static final class USintArr extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = 5627175748888976514L;
		public final byte[] value;
        public USintArr(byte[] value) {
            super(0x00, 0x02, 0x00);
            this.value = value;
        }
        
        public USintArr(int flags, byte[] value, int idNumber) {
            super(flags, 0x02, idNumber);
            this.value = value;
        }
        
        protected void encodePayload(ByteArrayOutputStream out) {
            if ((flags & 0x10) != 0) writeVlq(out, value.length);
        	writeBytes(out, value);
        }

		@Override
		protected String getString() {
			return "[]";
		}
    }

    /** Wireshark datatype 0x03 (UInt); capture uses VLQ encoding. */
    public static final class UIntValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = -1253984543887377413L;
		final long value;
        public UIntValue(long value) {
            super(0x00, 0x03, 0x00);
            this.value = value;
        }
        
        public UIntValue(int flags, long value, int idNumber) {
            super(flags, 0x03, idNumber);
            this.value = value;
        }
        
        protected void encodePayload(ByteArrayOutputStream out) {
            writeU16(out, value);
        }
        
    	@Override
		protected String getString() {
			return Long.toString(this.value);
		}
    }
    
    /** Datatype 0x03 with ADDRESS_ARRAY flag 0x20. */
    public static final class UIntArr extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = -6113532186740524773L;
		private final int[] values;
        public UIntArr(int... values) { this(0x20, values); }
        public UIntArr(int flags, int[] values) {
            super(flags, 0x03, 0x00);
            this.values = values.clone();
        }
        public int[] getValues() { return values.clone(); }
        protected void encodePayload(ByteArrayOutputStream out) {
            writeVlq(out, values.length);
            for (int value : values)
                writeU16(out, value);
        }
		@Override
		protected String getString() {
			return "[]";
		}
    }
    
    /** Wireshark datatype 0x04 (UDInt); capture uses VLQ encoding. */
    public static final class UDIntValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = -8068488544878613281L;
		private final long value;
        public UDIntValue(long value) {
            super(0x00, 0x04, 0x00);
            this.value = value;
        }
        
        public UDIntValue(int flags, long value, int idNumber) {
            super(flags, 0x04, idNumber);
            this.value = value;
        }
        
        protected void encodePayload(ByteArrayOutputStream out) {
            writeVlq(out, value);
        }

		@Override
		protected String getString() {
			return Long.toString(this.value);
		}
    }
    
    /** Fixed-width integer value whose wire datatype follows the DB declaration. */
    public static final class DBIntegerValue extends S7Value {
        private static final long serialVersionUID = 1L;
        private final long value;
        private final int width;

        public DBIntegerValue(DBValue.DBValueType type, long value) {
            super(0, integerDatatype(type), 0);
            long min = type == DBValue.DBValueType.INT ? -32768 : 0;
            long max;
            switch (type) {
                case BYTE: case CHAR: width = 1; max = 255; break;
                case INT: width = 2; max = 32767; break;
                case WORD: width = 2; max = 65535; break;
                case DWORD: width = 4; max = 0xffffffffL; break;
                default: throw new IllegalArgumentException("Unsupported fixed integer type: " + type);
            }
            if (value < min || value > max) throw new IllegalArgumentException(type + " value out of range");
            this.value = value;
        }

        private static int integerDatatype(DBValue.DBValueType type) {
            if (type == null) throw new IllegalArgumentException("Missing DB type");
            switch (type) {
                case CHAR: return 0x02;
                case INT: return 0x07;
                case BYTE: return 0x0a;
                case WORD: return 0x0b;
                case DWORD: return 0x0c;
                default: throw new IllegalArgumentException("Unsupported fixed integer type: " + type);
            }
        }
        public long getValue() { return value; }
        protected String getString() { return Long.toString(value); }
        protected void encodePayload(ByteArrayOutputStream out) {
            for (int byteIndex = width - 1; byteIndex >= 0; byteIndex--)
                writeU8(out, (int) (value >>> (8 * byteIndex)) & 0xff);
        }
    }

    /** S7 DINT (0x08), encoded as a signed big-endian VLQ. */
    public static final class DIntValue extends S7Value {
        private static final long serialVersionUID = 1L;
        private final int value;

        public DIntValue(int value) { this(0, value, 0); }
        public DIntValue(int flags, int value, int idNumber) {
            super(flags, 0x08, idNumber);
            this.value = value;
        }
        public int getValue() { return value; }
        protected String getString() { return Integer.toString(value); }
        protected void encodePayload(ByteArrayOutputStream out) {
            int groups = 1;
            long remaining = value >> 6;
            while (remaining != 0 && remaining != -1) {
                groups++;
                remaining >>= 7;
            }
            for (int group = groups - 1; group >= 0; group--) {
                int octet = (value >> (group * 7)) & 0x7f;
                writeU8(out, octet | (group > 0 ? 0x80 : 0));
            }
        }
    }

    /** S7CommPlus varuint64, including the special 9-byte form for values >= 2^56. */
    public static final class ULIntValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = -1707100998372223770L;
		private final BigInteger value;
        public ULIntValue(BigInteger value) { this(0x00, value, 0x00); }
        
        public ULIntValue(int flags, byte[] bytes, int idNumber) {
            super(flags, 0x05, idNumber);
            this.value = new BigInteger(1, bytes);
        }
        
        public ULIntValue(int flags, BigInteger value, int idNumber) {
            super(flags, 0x05, idNumber);
            this.value = value;
        }
        
        public BigInteger getValue() { return value; }
        protected void encodePayload(ByteArrayOutputStream out) {
            writeVarUInt64(out, value);
        }

		@Override
		protected String getString() {
			return this.value.toString();
		}
    }
    
    /** S7 REAL (0x0e): four big-endian IEEE 754 bytes. */
    public static final class RealValue extends S7Value {
        private static final long serialVersionUID = 1L;
        public final float value;

        public RealValue(float value) { this(0, value, 0); }

        public RealValue(byte[] bytes) { this(0, bytes, 0); }

        public RealValue(int flags, byte[] bytes, int idNumber) {
            this(flags, decodeReal(bytes), idNumber);
        }

        public RealValue(int flags, float value, int idNumber) {
            super(flags, 0x0e, idNumber);
            this.value = value;
        }

        private static float decodeReal(byte[] bytes) {
            if (bytes == null || bytes.length != 4) {
                throw new IllegalArgumentException("REAL requires exactly four bytes");
            }
            return ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).getFloat();
        }

        public float getValue() { return value; }

        protected void encodePayload(ByteArrayOutputStream out) {
            writeU32(out, Float.floatToRawIntBits(value) & 0xffffffffL);
        }

		@Override
		protected String getString() {
			return Float.toString(this.value);
		}
    }
    
    /** A native homogeneous array, distinct from a typed-structure packed blob. */
    public static final class NativeArrayValue extends S7Value {
        private static final long serialVersionUID = 1L;
        private final List<S7Value> values;
        private final byte[] payload;
        private final int countBytes;

        private NativeArrayValue(int dataType, int idNumber, List<S7Value> values, byte[] payload, int countBytes) {
            super(0x10, dataType, idNumber);
            this.values = new ArrayList<>(values);
            this.payload = payload.clone();
            this.countBytes = countBytes;
        }

        public List<String> getValues() {
            List<String> result = new ArrayList<>(values.size());
            for (S7Value value : values) result.add(value.getString());
            return result;
        }

        public byte[] getElementPayload() { return Arrays.copyOfRange(payload, countBytes, payload.length); }

        /** PLC STRING is transported as a USINT array containing its two-byte header. */
        public String getPlcString() {
            byte[] bytes = getElementPayload();
            if (getDataType() != 0x02 || bytes.length < 2) throw new IllegalArgumentException("Invalid STRING array response");
            int maximum = bytes[0] & 255, length = bytes[1] & 255;
            if (maximum > 254 || length > maximum || bytes.length != maximum + 2)
                throw new IllegalArgumentException("Invalid STRING header for multivar item " + idNumber);
            StringBuilder text = new StringBuilder(length);
            for (int i = 0; i < length; i++) if (bytes[i + 2] != 0) text.append((char)(bytes[i + 2] & 255));
            return text.toString();
        }

        protected String getString() { return getValues().toString(); }
        protected void encodePayload(ByteArrayOutputStream out) { writeBytes(out, payload); }
    }

    /** S7 LREAL (0x0f): eight big-endian IEEE 754 bytes. */
    public static final class DoubleValue extends S7Value {
        private static final long serialVersionUID = 1L;
        final double value;

        public DoubleValue(double value) { this(0, value, 0); }

        public DoubleValue(byte[] bytes) { this(0, bytes, 0); }

        public DoubleValue(int flags, byte[] bytes, int idNumber) {
            this(flags, decodeDouble(bytes), idNumber);
        }

        public DoubleValue(int flags, double value, int idNumber) {
            super(flags, 0x0f, idNumber);
            this.value = value;
        }

        private static double decodeDouble(byte[] bytes) {
            if (bytes == null || bytes.length != 8) {
                throw new IllegalArgumentException("LREAL requires exactly eight bytes");
            }
            return ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).getDouble();
        }

        public double getValue() { return value; }

        protected void encodePayload(ByteArrayOutputStream out) {
            long bits = Double.doubleToRawLongBits(value);
            writeU32(out, bits >>> 32);
            writeU32(out, bits & 0xffffffffL);
        }

		@Override
		protected String getString() {
			return Double.toString(this.value);
		}
    }
    
    /** Wireshark datatype 0x12 (RID); fixed-width big-endian U32 here. */
    public static final class RidValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = -8130810366427821753L;
		private final long value;
        
        public RidValue(long value) {
            super(0x00, 0x12, 0);
            this.value = value;
        }
        
        public RidValue(int flags, long value, int idNumber) {
            super(flags, 0x12, idNumber);
            this.value = value;
        }
        public long getValue() { return value; }
        protected void encodePayload(ByteArrayOutputStream out) {
            writeU32(out, value);
        }
        
		@Override
		protected String getString() {
			return Long.toString(this.value);
		}
    }
    
    /** Wireshark datatype 0x13 (AID) */
    public static final class AidValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = 4011854514580821739L;
		private final long value;
        public AidValue(long value) { this(0x00, value, 0); }
        public AidValue(int flags, long value, int idNumber) {
            super(flags, 0x13, idNumber);
            this.value = value;
        }
        public long getValue() { return value; }
        protected void encodePayload(ByteArrayOutputStream out) {
            writeVlq(out, value);
        }
        
 		@Override
 		protected String getString() {
 			return Long.toString(this.value);
 		}
    }

    /** Datatype 0x15 as encoded by this packet: VLQ byte length + UTF-8 bytes. */
    public static final class StringValue extends S7Value {
        /**
		 * 
		 */
		private static final long serialVersionUID = 9158756668376519659L;
		public final String value;
        public StringValue(String value) {
            super(0x00, 0x15, 0x00);
            this.value = value;
        }
        
        public StringValue(int flags, String value, int idNumber) {
            super(flags, 0x15, idNumber);
            this.value = value;
        }
        
        protected void encodePayload(ByteArrayOutputStream out) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            writeVlq(out, bytes.length);
            writeBytes(out, bytes);
        }

		@Override
		protected String getString() {
			return this.value;
		}
    }
    
    /** Wireshark datatype 0x14 (Struct) */
    public static final class BlobValue extends S7Value {
        public static final int PACKED_CLASSIC_OFFSETS = 0x0001;
        public static final int PACKED_ALWAYS_SET = 0x0002;
        public static final int PACKED_COUNT2_PRESENT = 0x0400;
        private int packedElementByteLength = -1;
        public int getPackedElementByteLength() { return packedElementByteLength; }
        public boolean hasSupportedPackedFlags() {
            return typedStructure && (getFlags() & PACKED_ALWAYS_SET) != 0
                && (getFlags() & ~(PACKED_CLASSIC_OFFSETS | PACKED_ALWAYS_SET | PACKED_COUNT2_PRESENT)) == 0;
        }
        public boolean isNativeOptimizedStructure() {
            // Counted optimized UDT images retain CPU byte order; direct format 2
            // transfers continue to use the observed big-endian field encoding.
            return hasSupportedPackedFlags() && (getFlags() & PACKED_CLASSIC_OFFSETS) == 0
                && (getFlags() & PACKED_COUNT2_PRESENT) != 0;
        }
        private Map<Long, BlobValue> sparseEntries;
        public BlobValue getSparseEntry(long index) {
            return sparseEntries == null ? null : sparseEntries.get(index);
        }
        private boolean typedStructure;
        private byte[] transferHeader;
        public boolean isTypedStructure() { return typedStructure; }
        /**
		 * 
		 */
		private static final long serialVersionUID = -9184359027237466803L;
		private final long rootId;
        private final byte[] value;
        private final ArrayList<JsonNode> jsonValue;
        private final boolean containsJson;
        
        public BlobValue(long rootId, byte[] value) { this(0x00, rootId, value, 0); }
        public BlobValue(int flags, long rootId, byte[] value, int idNumber) {
            this(flags, rootId, value, idNumber, null);
        }
        private BlobValue(int flags, long rootId, byte[] value, int idNumber, ArrayList<JsonNode> values) {
            super(flags, 0x14, idNumber);
            this.rootId = rootId;
            this.value = value.clone();
            this.jsonValue = values;
            this.containsJson = values != null;
        }
        
        public long getRootId() { return rootId; }
        public byte[] getValue() { return value.clone(); }
        public ArrayList<JsonNode> getJsonValue() { return jsonValue; }
        public boolean containsJson() { return containsJson; }
        
        protected void encodePayload(ByteArrayOutputStream out) {
            if (sparseEntries != null) {
                for (Map.Entry<Long, BlobValue> entry : sparseEntries.entrySet()) {
                    writeVlq(out, entry.getKey());
                    entry.getValue().encodePayload(out);
                }
                writeU8(out, 0);
                return;
            }
            writeVlq(out, rootId);
            if (transferHeader != null) writeBytes(out, transferHeader);
            writeVlq(out, value.length);
            writeBytes(out, value);
        }
		@Override
		protected String getString() {
			return "blob"; // TODO
		}
    }

    /** Wireshark datatype 0x17 (Struct) */
    public static final class StructuredBlobValue extends S7Value {
        private static final long serialVersionUID = 1L;
        private final long rootId;
        private final byte[] header;
        private final List<S7Value> children;
        private StructuredBlobValue(int flags, long rootId, byte[] header, List<S7Value> children, int id) {
            super(flags, 0x14, id);
            this.rootId = rootId; this.header = header; this.children = children;
        }
        protected String getString() { return "structured blob"; }
        protected void encodePayload(ByteArrayOutputStream out) {
            writeVlq(out, rootId); writeBytes(out, header); writeU8(out, 0);
            for (S7Value child : children) {
                writeVlq(out, child.idNumber); writeU8(out, child.flags); writeU8(out, child.dataType);
                child.encodePayload(out);
            }
            writeU8(out, 0);
        }
    }

    public static final class Struct extends S7Value {
        private final long structId;
        private final int itemValue;
    	private final List<S7Value> value;
    	
        public Struct(int flags, long structVal, List<S7Value> value, long structId, int idNumber) {
            super(0x00, 0x17, idNumber);
            this.value = value;
            this.structId = structVal;
            this.itemValue = 0;
        }
        
        public Struct(int idNumber, int structValue) { this(0x00, idNumber, structValue); }
                
        public Struct(int flags, long structId, int structValue) {
            super(flags, 0x17, (int) structId);
            this.value = new ArrayList<S7Value>();
            this.structId = structId;
            this.itemValue = structValue;
        }
       
        public Struct add(long id, S7Value value) {
        	value.idNumber = id;
            this.value.add(value);
            return this;
        }
        
        public Struct(int flags, List<S7Value> value, long structId, int idNumber) {
            super(flags, 0x17, idNumber);
            this.structId = structId;
            this.value = value;
            this.itemValue = 0;
        }
        
        public long getStructId() { return structId; }

        public List<S7Value> getValues() { return Collections.unmodifiableList(value); }

		@Override
		protected void encodePayload(ByteArrayOutputStream out) {
			super.encodeStruct(out);
		}

		@Override
		protected String getString() {
			return "struct";
		}
    }

    public enum AccessSubArea {
    	/*
    	 * Access subareas defined by S7CommPlusDriver:
    	 *
    	 * 2548 (0x09F4) DB_VALUE_INITIAL
    	 *      Initial/start values of DB members.
    	 *
    	 * 2550 (0x09F6) DB_VALUE_ACTUAL
    	 *      Current DB values, e.g. reading DB3.DBX0.0 or DB3.DBD46.
    	 *
    	 * 2551 (0x09F7) DB_INITIAL_CHANGED
    	 *      Initial-value change metadata; returned layout not documented.
    	 *
    	 * 3735 (0x0E97) CONTROLLER_AREA_VALUE_INITIAL
    	 *      Initial values of controller areas.
    	 *
    	 * 3736 (0x0E98) CONTROLLER_AREA_VALUE_ACTUAL
    	 *      Current values of inputs (I), outputs (Q), markers (M),
    	 *      S7 timers and counters.
    	 *
    	 * 3737 (0x0E99) CONTROLLER_AREA_RUNTIME_MODIFIED
    	 *      Runtime-modification metadata; returned layout not documented.
    	 *
    	 * AccessArea selects the DB or controller area.
    	 * AccessSubArea selects which values/metadata to access.
    	 * The LID path selects the member within that area.
    	 */
    	
        DB_VALUE_INITIAL(2548),
        DB_VALUE_ACTUAL(2550),
        DB_INITIAL_CHANGED(2551),
        CONTROLLER_AREA_VALUE_INITIAL(3735),
        CONTROLLER_AREA_VALUE_ACTUAL(3736),
        CONTROLLER_AREA_RUNTIME_MODIFIED(3737);

        private final long code;

        AccessSubArea(long code) { this.code = code; }

        public long code() { return code; }
    }

    /** Symbolic address: DB access area, value subarea, and the member LID path. */
    public static final class ItemAddress implements Serializable {
        private static final long serialVersionUID = 1L;
    	public final long symbolCrc;
        public final long accessArea;
        public final long accessSubArea;
        public final long[] lids;

        public ItemAddress(long accessArea, AccessSubArea accessSubArea, long... lids) {
            this(accessArea, accessSubArea.code(), lids);
        }

        public ItemAddress(long accessArea, long accessSubArea, long... lids) {
            this(0, accessArea, accessSubArea, lids);
        }

        public ItemAddress(long symbolCrc, long accessArea, long accessSubArea, long[] lids) {
            this.symbolCrc = symbolCrc;
            this.accessArea = accessArea;
            this.accessSubArea = accessSubArea;
            this.lids = lids.clone();
        }

        void encode(ByteArrayOutputStream out) {
            writeVlq(out, symbolCrc);
            writeVlq(out, accessArea);
            writeVlq(out, lids.length + 1L);
            writeVlq(out, accessSubArea);
            for (long lid : lids) writeVlq(out, lid);
        }
    }

    public static final class GetVariableSubstreamedRequest implements RequestBody {
        private final long objectId;
        private final long[] address;
        private final ObjectQualifier qualifier;
        private int integrityId;
        
        public GetVariableSubstreamedRequest(long objectId, long[] address, ObjectQualifier qualifier, int integrityId) {
            this.objectId = objectId;
            this.address = address;
            this.qualifier = qualifier;
            this.integrityId = integrityId;
        }

        public void encode(ByteArrayOutputStream out) {
            writeU32(out, objectId);
            writeU8(out, 0x20);              // address-array flag
            writeU8(out, 0x04);              // UDInt
            writeVlq(out, address.length);	 // array size
            for (int i=0; i<address.length; i++) writeVlq(out, address[i]);
            qualifier.encode(out);
            writeU16(out, 1);                // request unknown1
            writeU8(out, integrityId);       // integrity id
            writeBytes(out, new byte[5]);    // request data
        }

        public void encodeTls(ByteArrayOutputStream out) {
            writeU32(out, objectId);
            writeU8(out, 0x20);
            writeU8(out, 0x04);
            writeVlq(out, address.length);
            for (long lid : address) writeVlq(out, lid);
            qualifier.encode(out);
            writeU16(out, 1);
            writeVlq(out, integrityId);
            writeU32(out, 0);
        }
    }

    // S7CommPlus variable-length unsigned integer: big-endian groups of 7 bits;
    // bit 7 means another byte follows.
    static void writeVlq(ByteArrayOutputStream out, long value) {
        if (value < 0) throw new IllegalArgumentException("VLQ must be unsigned");
        int groups = 1;
        long tmp = value >>> 7;
        while (tmp != 0) {
            groups++;
            tmp >>>= 7;
        }
        for (int i = groups - 1; i >= 0; i--) {
            int b = (int) ((value >>> (i * 7)) & 0x7F);
            if (i != 0) b |= 0x80;
            writeU8(out, b);
        }
    }
    
    static void writeU8(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
    }
    
    private static void writeU16(ByteArrayOutputStream out, long value) {
        writeU8(out, (int) (value >>> 8));
        writeU8(out, (int) value);
    }
    
    static void writeU32(ByteArrayOutputStream out, long value) {
        writeU8(out, (int) (value >>> 24));
        writeU8(out, (int) (value >>> 16));
        writeU8(out, (int) (value >>> 8));
        writeU8(out, (int) value);
    }
    
    static void writeBytes(ByteArrayOutputStream out, byte[] bytes) {
        out.write(bytes, 0, bytes.length);
    }
    
    /**
     * S7CommPlus varuint64. For <= 56 bits it is normal 7-bit VLQ.
     * For the 9-byte form, the first 8 bytes carry 7 bits each and the
     * final byte carries all 8 low bits.
     */
    private static void writeVarUInt64(ByteArrayOutputStream out, BigInteger value) {
        if (value.signum() < 0 || value.bitLength() > 64)
            throw new IllegalArgumentException("varuint64 out of range: " + value);

        if (value.bitLength() <= 56) {
            writeVlq(out, value.longValue());
            return;
        }

        int[] shifts = {57, 50, 43, 36, 29, 22, 15, 8};
        BigInteger mask7 = BigInteger.valueOf(0x7F);
        for (int shift : shifts) {
            int b = value.shiftRight(shift).and(mask7).intValue() | 0x80;
            writeU8(out, b);
        }
        writeU8(out, value.and(BigInteger.valueOf(0xFF)).intValue());
    }
    
    private static BigInteger readVarUInt64(Cursor in) {
        BigInteger value = BigInteger.ZERO;

        for (int i = 0; i < 8; i++) {
            int current = in.readU8();

            value = value.shiftLeft(7).or(BigInteger.valueOf(current & 0x7F));

            // Normal VLQ ended within the first eight bytes.
            if ((current & 0x80) == 0) {
                return value;
            }
        }

        // All first eight bytes had the continuation bit.
        // Siemens uses the complete ninth byte as the final 8 data bits.
        int ninthByte = in.readU8();

        return value.shiftLeft(8).or(BigInteger.valueOf(ninthByte));
    }
    
    public static int[] bytesToUnsignedShorts(byte[] bytes) {
        if ((bytes.length & 1) != 0) {
            throw new IllegalArgumentException("Byte array length must be even");
        }

        int[] result = new int[bytes.length / 2];

        for (int i = 0; i < result.length; i++) {
            int offset = i * 2;
            result[i] = ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
        }

        return result;
    }
    
    public static Instant decodeUnixNanoseconds(byte[] bytes) {
        if (bytes.length != 8) {
            throw new IllegalArgumentException("Exactly 8 bytes required");
        }

        long nanoseconds = ByteBuffer.wrap(bytes)
            .order(ByteOrder.BIG_ENDIAN)
            .getLong();

        long seconds = Math.floorDiv(nanoseconds, 1_000_000_000L);
        long nanoAdjustment = Math.floorMod(nanoseconds, 1_000_000_000L);

        return Instant.ofEpochSecond(seconds, nanoAdjustment);
    }
    
    private static int checkedInt(long value, String what) {
        if (value < 0 || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException(what + " too large: " + value);
        return (int) value;
    }
    
    public static boolean doesItMatch(byte[] expected, byte[] actual) {
        if (!Arrays.equals(expected, actual)) {
            int n = Math.min(expected.length, actual.length);
            for (int i = 0; i < n; i++) {
                if (expected[i] != actual[i]) {
                    return false;
                }
            }
            return false;
        }
        return true;
    }
    
    public static final class Cursor {

        private final byte[] data;
        private final Consumer<IllegalArgumentException> onInvalidArgument;
        private int pos;

        public Cursor(byte[] data) {
            this(data, null);
        }

        private Cursor(byte[] data, Consumer<IllegalArgumentException> onInvalidArgument) {
            this.data = data;
            this.onInvalidArgument = onInvalidArgument;
        }

        private void reportException(Exception error) {
            if (error instanceof IllegalArgumentException && onInvalidArgument != null) {
                onInvalidArgument.accept((IllegalArgumentException) error);
            }
        }

        public int position() {
            return pos;
        }

        public int length() {
            return data.length;
        }

        public int remaining() {
            return data.length - pos;
        }
        
        public int peekU8N(int n) {
            require(n+1);
            return data[pos+n] & 0xFF;
        }

        public int peekU8() {
            require(1);
            return data[pos] & 0xFF;
        }

        public int readU8() {
            require(1);
            return data[pos++] & 0xFF;
        }

        public int readU16() {
            return (readU8() << 8) | readU8();
        }

        public long readU32() {
            return ((long) readU8() << 24) | ((long) readU8() << 16) | ((long) readU8() << 8) | readU8();
        }

        public long readVlq() {
            long value = 0;

            while (true) {
                int b = readU8();
                value = (value << 7) | (b & 0x7F);
                if ((b & 0x80) == 0) {
                    return value;
                }
            }
        }

        public byte[] readBytes(int length) {
            require(length);
            byte[] result = Arrays.copyOfRange(data, pos, pos + length);
            pos += length;
            return result;
        }

        private void require(int count) {
            if (pos + count > data.length) {
                throw new IllegalArgumentException("Unexpected end of buffer at offset " + pos);
            }
        }
    }
    
    public static S7CommPlusPacket parseTcpPayload(byte[] payload) {
        return parseTcpPayload(payload, null);
    }

    public static S7CommPlusPacket parseTcpPayload(byte[] payload, Consumer<IllegalArgumentException> onInvalidArgument) {
        return parseTcpPayload(payload, onInvalidArgument, false);
    }

    public static S7CommPlusPacket parseTcpPayload(byte[] payload, Consumer<IllegalArgumentException> onInvalidArgument, boolean tls) {
        Cursor in = new Cursor(payload, onInvalidArgument);

        // ---------------- TPKT ----------------

        int tpktVersion = in.readU8();
        int tpktReserved = in.readU8();
        int tpktLength = in.readU16();

        if (tpktVersion != 0x03 || tpktReserved != 0x00) {
            throw new IllegalArgumentException("Not a TPKT packet");
        }
        
        // ---------------- COTP ----------------

        int cotpLi = in.readU8();
        int cotpType = in.readU8();
        int cotpEot = in.readU8();

        if (cotpLi != 0x02 || cotpType != 0xF0 || cotpEot != 0x80) {
            throw new IllegalArgumentException("Unexpected COTP Data TPDU");
        }
        
        return parseS7CommPlus(in, tls);
    }
    
    public static S7CommPlusPacket parseS7CommPlus(byte[] payload) {
        return parseS7CommPlus(new Cursor(payload));
    }

    private static S7CommPlusPacket parseS7CommPlus(Cursor in) {
        return parseS7CommPlus(in, false);
    }

    private static S7CommPlusPacket parseS7CommPlus(Cursor in, boolean tls) {

        int protocolId = in.readU8();
        int version = in.readU8();
        int bodyLength = in.readU16();

        if (protocolId != PROTOCOL_ID) {
            throw new IllegalArgumentException("Not S7CommPlus");
        }

      
        if (version == VERSION_3) {
        	int digestLength = in.readU8();
        	if (digestLength > 0) in.readBytes(digestLength);
        }

        // ---------------- S7CommPlus data header ----------------

        Opcode opcode = Opcode.fromCode(in.readU8());
        in.readU16();
        Function function =  Function.fromCode(in.readU16());
        in.readU16();
        long sequenceNumber = in.readU16();
        long sessionId = 0;
        int transportFlags = in.readU8();

        // ---------------- request set ----------------
        
        HashMap<String, Object> varRequestData = tls ? getTlsResponseData(function, in) : getRequestData(opcode, function, in);
        
        // ---------------- recursive object ----------------
        S7Object rootObject = null;
        try {
        	if (function == Function.GET_MULTIVARIABLES) {
                // A rejected request contains diagnostics, not variable values.
                if (multiVariableError(function, varRequestData) == null)
                    rootObject = parseGetMultiVariables(in, version);
        	} else if (function == Function.SET_MULTIVARIABLES || function == Function.INIT_SSL || (tls && function == Function.GET_VAR_SUBSTREAMED)) {
        		// DO NOTHING - MAYBE ERROR CHECK LATER
        	} else {
        		AtomicInteger enumerator = new AtomicInteger();
            	AtomicInteger tabs = new AtomicInteger();
                rootObject = parseObject(in, tls ? VERSION_3 : version, tabs, enumerator);
        	}
        	
        } catch (Exception e) {
            in.reportException(e);
        	// pass, sometimes no object inside, just response
        	if (version == VERSION_3 && function != Function.GET_VAR_SUBSTREAMED) {
        		e.printStackTrace();
        	}
        }
        
        // everything remaining inside body after A2
        
        byte[] trailingData = {};
        try {
        	int bodyEnd = in.remaining() - HEADER_TRAILER_LENGTH;
			if (bodyEnd > in.length()) {
				throw new IllegalArgumentException("S7 body extends beyond received payload");
			}              
          	trailingData = in.readBytes(bodyEnd);        	
        } catch (Exception e) {
            in.reportException(e);
        	e.printStackTrace();
        }

        // ---------------- trailer ----------------

        int trailerProtocolId = in.readU8();
        int trailerVersion = in.readU8();
        int trailerLength = in.readU16();
        
        RequestBody requestBody = null;
        
        if (trailerProtocolId != PROTOCOL_ID || !(trailerVersion == VERSION_1 || trailerVersion == VERSION_2 || trailerVersion == VERSION_3) || trailerLength != 0) {
            throw new IllegalArgumentException("Unexpected S7CommPlus trailer");
        }

        return new S7CommPlusPacket(version, opcode, function, sequenceNumber, sessionId, transportFlags, requestBody, trailingData, rootObject, varRequestData);
    }
    
    public static long responseReturnCode(byte[] packet) {
        return readVarUInt64(new Cursor(responseReturnCodeBytes(packet))).longValue();
    }

    public static byte[] responseReturnCodeBytes(byte[] packet) {
        Cursor in = new Cursor(packet);
        in.readBytes(7);
        if (in.readU8() != PROTOCOL_ID) throw new IllegalArgumentException("Not S7CommPlus");
        int version = in.readU8();
        in.readU16();
        if (version == VERSION_3) in.readBytes(in.readU8());
        if (in.readU8() != Opcode.RESPONSE.code()) throw new IllegalArgumentException("Expected S7 response");
        in.readBytes(9);
        int start = in.position();
        readVarUInt64(in);
        return Arrays.copyOfRange(in.data, start, in.position());
    }

    public String getMultiVariableError() { return multiVariableError(function, requestData); }

    private static String multiVariableError(Function function, Map<String, Object> requestData) {
        if (function != Function.GET_MULTIVARIABLES || requestData == null
                || !(requestData.get("retCode") instanceof byte[])) return null;
        byte[] bytes = (byte[]) requestData.get("retCode");
        if (bytes.length == 0) return null;
        BigInteger code = readVarUInt64(new Cursor(bytes));
        if (code.signum() == 0) return null;
        String reason = (code.longValue() & 0xffffffffL) == 0x009a0013L
            ? "Invalid meta type" : "PLC rejected variable read";
        return String.format(Locale.ROOT, "%s (0x%016X)", reason, code);
    }

    private static HashMap<String, Object> getTlsResponseData(Function function, Cursor in) {
        HashMap<String, Object> result = new HashMap<String, Object>();
        int start = in.position();
        BigInteger returnCode = readVarUInt64(in);
        result.put("retCode", Arrays.copyOfRange(in.data, start, in.position()));
        if (function != Function.GET_MULTIVARIABLES && (returnCode.longValue() & 0xffff0000L) == 0xfff50000L) {
            throw new IllegalArgumentException(String.format("PLC error 0x%08X", returnCode.longValue() & 0xffffffffL));
        }
        if (function == Function.CREATE_OBJECT) {
            int count = in.readU8();
            for (int i = 0; i < count; i++) {
                start = in.position();
                in.readVlq();
                result.put("object_id_" + (i + 1), Arrays.copyOfRange(in.data, start, in.position()));
            }
        } else if (function == Function.EXPLORE) {
            result.put("ID_Number", in.readBytes(4));
            result.put("IntegrityId", in.readVlq());
        }
        return result;
    }

	private static HashMap<String, Object> getRequestData(Opcode opcode, Function function, Cursor in) {
		HashMap<String, Object> ret = new HashMap<String, Object>();
		
		switch (function) {
			case CREATE_OBJECT:
				int readBytes = in.peekU8() == 0 ? 1 : 9;
				ret.put("retCode", in.readBytes(readBytes));
				int numberOfIds = in.readU8();
				for (int i = 0; i < numberOfIds; i++) {
                    int idStart = in.position();
                    in.readVlq();
                    ret.put("object_id_" + (i + 1), Arrays.copyOfRange(in.data, idStart, in.position()));
                }
				break;
			case GET_MULTIVARIABLES:
                int start = in.position();
                readVarUInt64(in);
                ret.put("retCode", Arrays.copyOfRange(in.data, start, in.position()));
				break;
			case SET_MULTIVARIABLES:
				// check response code if ok
				ret.put("retCode", in.readBytes(5));
				break;
			case EXPLORE:
				ret.put("retCode", in.readBytes(1));
				ret.put("ID_Number", in.readBytes(4));
				ret.put("IntegrityId", in.readBytes(1));
			default:
				break;
		}
		
		return ret;
	}

	public static String tabs(int count) {
	    char[] tabs = new char[Math.max(0, count)];
	    Arrays.fill(tabs, '\t');
	    return new String(tabs);
	}
	
	private static S7Value parseValue(Cursor in, boolean fromStruct, int version, AtomicInteger tabs, AtomicInteger enumerator) {
		
		int idNumber = fromStruct ? readFromVersion(version, in) : 0;
        int flags = in.readU8();
        int dataType = in.readU8();
        
        if (flags != 0 && flags != 0x10 && flags != 0x20 && flags != 0x40) {
            throw new UnsupportedOperationException(
                    String.format("Datatype flags 0x%02X not implemented at position 0x%02d", flags, in.pos)
            );
        }
        
        boolean isArray = flags == 0x10 || flags == 0x20;

        switch (dataType) {
            case 0x00:
                return new ScalarValue(flags, dataType, idNumber, null, new byte[0]);
            case 0x07: {
                byte[] bytes = in.readBytes(2);
                return new ScalarValue(flags, dataType, idNumber, ByteBuffer.wrap(bytes).getShort(), bytes);
            }
        	// Bool
        	case 0x01:
        		int boolValue = in.readU8();
        		return new BoolValue(flags, boolValue == 1 ? true : false);
        		
        	// USint - bytes
        	case 0x02:
        		if (isArray) {
        			int numberOfElements = in.readU8();
        			return new USintArr(flags, in.readBytes(numberOfElements), idNumber);
        		} else {
                    return new USIntValue(flags, in.readU8());
        		}
    		// UInt
            case 0x03:
            	if (isArray) {
            		int numberOfElements = in.readU8();
            		return new UIntArr(flags, bytesToUnsignedShorts(in.readBytes(numberOfElements*2)));
            	} else return new UIntValue(flags, in.readU16(), idNumber);
                
            // UDInt
            case 0x04:
                return new UDIntValue(flags, in.readVlq(), idNumber);
                
            // ULint:
            case 0x05:
                return new ULIntValue(flags, readVarUInt64(in), idNumber);
            
            // USint:
            case 0x06:
             	if (isArray) {
            		int numberOfElements = in.readU8();
            		return new UIntArr(flags, bytesToUnsignedShorts(in.readBytes(numberOfElements)));
            	} else return new UIntValue(flags, in.readU8(), idNumber);
             	
            // DInt:
            case 0x08:
            	return new UIntValue(flags, in.readVlq(), idNumber);
            
		    // Byte:
		    case 0x0a:
		     	if (isArray) {
		    		int numberOfElements = in.readU8();
		    		return new UIntArr(flags, bytesToUnsignedShorts(in.readBytes(numberOfElements)));
		    	} else return new UIntValue(flags, in.readU8(), idNumber);
                 	
            // Word:
            case 0x0b:
            	return new UIntValue(flags, in.readU16(), idNumber);
            	
            // DWord
            case 0x0c:
            	return new UIntValue(flags, in.readU32(), idNumber);
            
            // Timestamp:
            case 0x10:
            	byte[] tValue = in.readBytes(8);
            	Instant date = decodeUnixNanoseconds(tValue);
            	return new ULIntValue(flags, tValue, idNumber);
            
            // Timespan
            case 0x11:
            	return new UIntValue(flags, in.readVlq(), idNumber);
            	
            // RID
            case 0x12:
                return new RidValue(flags, in.readU32(), idNumber);
            
            // BLOB
            case 0x14: {
            	boolean skipReading = false;
            	boolean sparseArray = flags == 0x40;
                Map<Long, BlobValue> sparseEntries = sparseArray ? new LinkedHashMap<>() : null;
            	if (sparseArray) {
            		skipReading = in.peekU8() == 0;
            	}
            	
            	byte[] blob = new byte[0];
            	long rootId = 0;
                byte[] transferHeader = null;
            	ArrayList<JsonNode> values = new ArrayList<>();
            	
            	if (!skipReading) {
            		if (sparseArray) { // parse sparse array
                		boolean exitLoop = false;
                		while (!exitLoop) {
                			long sparseId = in.readVlq();
                    		rootId = in.readVlq();
                    		int size = checkedInt(in.readVlq(), "blob size");
                    		blob = in.readBytes(size);  
                            sparseEntries.put(sparseId, new BlobValue(rootId, blob));
                    		exitLoop = in.peekU8() == 0; // SPARSE ARR TERMINATION
                    		
                    		JsonNode jsonValue = Zlib.tryDecodeCompressedXml(blob, in.onInvalidArgument);
                            if (jsonValue != null) {
                            	values.add(jsonValue);
                            	String prettyJson = jsonValue.toPrettyString();
//                            	if (prettyJson.length() > 0) {
//                            		System.out.println("-------- SPARSE ---------");
//                                	System.out.println(prettyJson);
//                                	System.out.println("-------------------------");
//                            	}
                            }
                		}
                	}
            		
            		if (!sparseArray) {
                	 	rootId = in.readVlq();
                        if (rootId > 1) {
                            byte[] prefix = in.readBytes(8);
                            int blobType = in.readU8();
                            if (blobType == 0) {
                                tabs.incrementAndGet();
                                return new StructuredBlobValue(flags, rootId, prefix,
                                    parseStruct(in, version, tabs, enumerator), idNumber);
                            }
                            if (blobType != 2 && blobType != 3)
                                throw new IllegalArgumentException("Unsupported transfer blob type " + blobType);
                            transferHeader = Arrays.copyOf(prefix, 9);
                            transferHeader[8] = (byte)blobType;
                        }
                        int size = checkedInt(in.readVlq(), "blob size");
                        blob = in.readBytes(size);
                        
                        JsonNode jsonValue = Zlib.tryDecodeCompressedXml(blob, in.onInvalidArgument);
                        if (jsonValue != null) {
                        	values.add(jsonValue);
//                        	String prettyJson = jsonValue.toPrettyString();
//                        	if (prettyJson.length() > 0) {
//                        		System.out.println("--------");
//                            	System.out.println(prettyJson);
//                            	System.out.println("--------");
//                        	}
                        }
                	}
            	}
            
                if (sparseArray) {
            		in.readU8(); // terminating sparse arr
            	}
                
                BlobValue result = new BlobValue(flags, rootId, blob, idNumber, values);
                result.sparseEntries = sparseEntries;
                result.transferHeader = transferHeader;
                return result;
            }
            
            case 0x15: {
            	
            	boolean sparseArray = flags == 0x40;
            	boolean skipReading = false;
                
            	if (sparseArray) {
            		skipReading = in.peekU8() == 0;
            	}
            	
            	String value = "";
            	long length = 0;
            	if (!skipReading) {
            		if (sparseArray) {
                 		boolean exitLoop = false;
                		while (!exitLoop) {
                			long sparseId = in.readVlq();
                    		int size = checkedInt(in.readVlq(), "string size");
                    		byte[] strBytes = in.readBytes(size);  
                    		exitLoop = in.peekU8() == 0; // SPARSE ARR TERMINATION
                    		String sparseString =  new String(strBytes, StandardCharsets.UTF_8);
                		}
                    }
            		
            		if (!sparseArray) {
            			 length = in.readVlq();
                         if (length > Integer.MAX_VALUE) throw new IllegalArgumentException("String too large: " + length);
                         byte[] bytes = in.readBytes((int) length);
                         value = new String(bytes, StandardCharsets.UTF_8);
            		} 
            	}
            	
                if (sparseArray) in.readU8();
                return new StringValue(flags, value, idNumber);
            }
            
            // Struct
            case 0x17: {
            	long value = in.readU32();
            	tabs.incrementAndGet();
            	List<S7Value> structData = parseStruct(in, version, tabs, enumerator);
            	return new Struct(flags, value, structData, 0, idNumber);
            }

            default:
                throw new UnsupportedOperationException(String.format("Datatype 0x%02X not implemented", dataType));
        }
    }
	
	/** Decoded scalar with its original datatype and payload retained for encoding. */
    public static final class ScalarValue extends S7Value {
        private static final long serialVersionUID = 1L;
        private final Object value;
        private final byte[] payload;

        private ScalarValue(int flags, int dataType, int idNumber, Object value, byte[] payload) {
            super(flags, dataType, idNumber);
            this.value = value;
            this.payload = payload.clone();
        }

        public Object getValue() { return value; }
        protected String getString() { return String.valueOf(value); }
        protected void encodePayload(ByteArrayOutputStream out) { writeBytes(out, payload); }
    }

    // S7 uses big-endian base-128 groups; 64-bit values use all eight bits
    // of the ninth byte. Signed values have their sign in the first group.
    private static BigInteger readMultiVarInteger(Cursor in, boolean signed, int bits) {
        int octet = in.readU8();
        BigInteger value = BigInteger.valueOf(signed && (octet & 0x40) != 0 ? (octet & 0x7f) - 128 : octet & 0x7f);
        int count = 1;
        while ((octet & 0x80) != 0) {
            if (bits == 64 && count == 8) {
                value = value.shiftLeft(8).add(BigInteger.valueOf(in.readU8()));
                break;
            }
            if (bits == 32 && count == 5) {
                throw new IllegalArgumentException("Overlong 32-bit multivar integer");
            }
            octet = in.readU8();
            value = value.shiftLeft(7).add(BigInteger.valueOf(octet & 0x7f));
            count++;
        }
        if (value.bitLength() > (signed ? bits - 1 : bits)) {
            throw new IllegalArgumentException("Multivar integer exceeds " + bits + " bits");
        }
        return value;
    }

    private static S7Value parseValueGetMultiVar(Cursor in, int version) {
		int idNumber = checkedInt(readMultiVarInteger(in, false, 32).longValue(), "item number");
        return parseMultiVarValue(in, version, idNumber);
    }

    private static S7Value parseMultiVarValue(Cursor in, int version, int idNumber) {
		
		
    	int flags = in.readU8();
    	int dataType = in.readU8();
    	
        if (flags != 0 && flags != 0x10) {
            throw new UnsupportedOperationException(
                    String.format("Datatype flags 0x%02X not implemented at position 0x%02d for get multivar", flags, in.pos)
            );
        }
        
        return parseMultiVarPayload(in, version, idNumber, flags, dataType);
    }

    private static S7Value parseMultiVarPayload(Cursor in, int version, int idNumber, int flags, int dataType) {
        boolean isArray = flags == 0x10;
        int payloadStart = in.pos;
        if (isArray && dataType >= 0x01 && dataType <= 0x13) {
            int count = checkedInt(readMultiVarInteger(in, false, 32).longValue(), "array element count");
            int countBytes = in.pos - payloadStart;
            // Every supported scalar occupies at least one byte. Bound allocation
            // before decoding, and let scalar bounds checks reject truncated values.
            if (count > in.remaining()) throw new IllegalArgumentException("Truncated native array response");
            List<S7Value> values = new ArrayList<>(count);
            for (int i = 0; i < count; i++) values.add(parseMultiVarPayload(in, version, idNumber, 0, dataType));
            return new NativeArrayValue(dataType, idNumber, values, Arrays.copyOfRange(in.data, payloadStart, in.pos), countBytes);
        }
        Object value;
        
        switch (dataType) {
            // Null: no payload
            case 0x00:
                value = null;
                break;
        	// Bool
        	case 0x01:
        		int boolValue = in.readU8();
                BoolValue bool = new BoolValue(flags, boolValue == 1);
                bool.idNumber = idNumber;
                return bool;
            // USInt / Char: unsigned byte.
            case 0x02:
                USIntValue usint = new USIntValue(flags, in.readU8());
                usint.idNumber = idNumber;
                return usint;
            // UInt / Date: unsigned 16-bit
            case 0x03:
                return new UIntValue(flags, in.readU16(), idNumber);
            // UDInt / Time_Of_Day: variable unsigned 32-bit
            case 0x04:
                return new UDIntValue(flags, readMultiVarInteger(in, false, 32).longValue(), idNumber);
            // ULInt / LTime_Of_Day: variable unsigned 64-bit
            case 0x05:
                return new ULIntValue(flags, readMultiVarInteger(in, false, 64), idNumber);
            // SInt: signed byte
            case 0x06:
                value = (byte)in.readU8();
                break;
    	    // Int:
            case 0x07:
                value = (short)in.readU16();
                break;
            // DInt / Time: variable signed 32-bit
            case 0x08:
            	return new UDIntValue(flags, readMultiVarInteger(in, true, 32).longValue(), idNumber);
            // LInt: variable signed 64-bit
            case 0x09:
            	return new UDIntValue(flags, readMultiVarInteger(in, true, 64).longValue(), idNumber);
            // Byte
            case 0x0a:
            	USIntValue sByte = new USIntValue(flags, in.readU8());
                return sByte;
            // Word / S5Time
            case 0x0b:
            	return new UIntValue(flags, in.readU16(), idNumber);
            // DWord
            case 0x0c:
            	return new UIntValue(flags, in.readU32(), idNumber);
            // LWord: fixed unsigned 64-bit
            case 0x0d:
                BigInteger bigInt = new BigInteger(1, in.readBytes(8));
        		return new StringValue(flags, bigInt.toString(), idNumber);
            // Real:
            case 0x0e:
            	return new RealValue(flags, in.readBytes(4), idNumber);
            // LReal: big-endian IEEE 754 double
            case 0x0f:
                return new DoubleValue(flags, in.readBytes(8), idNumber);
            // Timestamp / LDT: unsigned nanoseconds since the Unix epoch
            case 0x10:
                value = new BigInteger(1, in.readBytes(8));
                break;
            // Timespan / LTime: signed nanoseconds
            case 0x11:
                value = readMultiVarInteger(in, true, 64).longValue();
                break;
            // RID: fixed unsigned 32-bit
            case 0x12:
                return new RidValue(flags, in.readU32(), idNumber);
            // AID: variable unsigned 32-bit
            case 0x13:
                return new AidValue(flags, readMultiVarInteger(in, false, 32).longValue(), idNumber);
            // Blob: root ID, byte count, bytes
            case 0x14: {
                long rootId = readMultiVarInteger(in, false, 32).longValue();
                if (rootId > 1) {
                    throw new UnsupportedOperationException("Typed multivar blobs are not implemented");
                }
                int length = checkedInt(readMultiVarInteger(in, false, 32).longValue(), "blob size");
                return new BlobValue(flags, rootId, in.readBytes(length), idNumber, new ArrayList<JsonNode>());
            }
            // WString: UTF-8 byte count followed by bytes
            case 0x15: {
                int length = checkedInt(readMultiVarInteger(in, false, 32).longValue(), "string size");
                return new StringValue(flags, new String(in.readBytes(length), StandardCharsets.UTF_8), idNumber);
            }
            // Variant: variable unsigned type ID
            case 0x16:
                value = readMultiVarInteger(in, false, 32).longValue();
                break;
            // Struct: fixed interface ID followed by an ID/value list
            case 0x17: {
                long interfaceId = in.readU32();
                if ((interfaceId > 0x90000000L && interfaceId < 0x9fffffffL) || (interfaceId > 0x02000000L && interfaceId < 0x02ffffffL)) {
                	byte[] date = in.readBytes(8);
                    int transportFlags = checkedInt(in.readVlq(), "packed transport flags");
                    // Count2Present, not the outer datatype's array flag, controls
                    // whether a total byte count follows the per-element size.
                    int elementBytes = checkedInt(in.readVlq(), "packed element byte count");
                    int payloadCount = (transportFlags & BlobValue.PACKED_COUNT2_PRESENT) != 0
                        ? checkedInt(in.readVlq(), "packed payload byte count") : elementBytes;
                    BlobValue packed = new BlobValue(transportFlags, 0, in.readBytes(payloadCount), idNumber, new ArrayList<JsonNode>());
                    packed.typedStructure = true;
                    packed.packedElementByteLength = elementBytes;
                    return packed;
                }
                List<S7Value> children = new ArrayList<S7Value>();
                while (true) {
                    int childId = checkedInt(readMultiVarInteger(in, false, 32).longValue(), "struct item number");
                    if (childId == 0) break;
                    children.add(parseMultiVarValue(in, version, childId));
                }
                return new MultiVarStructValue(flags, idNumber, interfaceId, children,
                        Arrays.copyOfRange(in.data, payloadStart, in.pos));
            }
    
            default:
                throw new UnsupportedOperationException(String.format("Datatype 0x%02X not implemented for get multivar", dataType));
        }
        return new ScalarValue(flags, dataType, idNumber, value,
                Arrays.copyOfRange(in.data, payloadStart, in.pos));
    }

    public static final class MultiVarStructValue extends S7Value {
        private static final long serialVersionUID = 1L;
        private final long interfaceId;
        private final List<S7Value> children;
        private final byte[] payload;

        private MultiVarStructValue(int flags, int idNumber, long interfaceId,
                List<S7Value> children, byte[] payload) {
            super(flags, 0x17, idNumber);
            this.interfaceId = interfaceId;
            this.children = new ArrayList<S7Value>(children);
            this.payload = payload.clone();
        }

        public long getInterfaceId() { return interfaceId; }
        public List<S7Value> getChildren() { return new ArrayList<S7Value>(children); }
        protected String getString() { return "struct"; }
        protected void encodePayload(ByteArrayOutputStream out) { writeBytes(out, payload); }

		public BlobValue getLargestBlob() {
			BlobValue ret = null;
			for (S7Value v : this.children) {
				if (v instanceof BlobValue) {
					if (ret == null) ret = (BlobValue) v;
					else {
						if (((BlobValue) v).value.length > ret.value.length) ret = (BlobValue) v;
					}
				}
			}
			return ret;
		}
    }
	
    private static int readFromVersion(int version, Cursor in) {
		if (version == VERSION_3) {
			return (int) in.readVlq();
		} else {
			return in.readU16();
		}
	}

	private static List<S7Value> parseStruct(Cursor in, int version, AtomicInteger tabs, AtomicInteger enumerator) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<S7Value> children = new ArrayList<S7Value>();
        while (true) {
            int next = in.peekU8();
            
            if (next == 0x00) {
            	in.readU8(); // terminator of list == 0x00 // consume
            	tabs.decrementAndGet();
            	return children;
            }
            if (next == 0xA2) { // end-of-object
                return children;
            }
            
            
            S7Value value = parseValue(in, true, version, tabs, enumerator);
            children.add(value);
        }
	}

	private static S7Object parseObject(Cursor in, int version, AtomicInteger tabs, AtomicInteger enumerator) {

        int marker = in.readU8();
        
        if (marker != OBJECT_START) {
        	// peekNext - TODO LATER -- currently after 128 the integrity/sequence becomes two bytes so it is easy to just check the next one
        	if (in.peekU8() != OBJECT_START) {
                throw new IllegalArgumentException(String.format("Expected A1 at offset 0x%X, got %02X", in.position() - 1, marker));
        	} else {
        		in.readU8();
        	}
        }

        long relationId = in.readU32();
        long classId = in.readVlq();
        long classFlags = in.readVlq();
        long attributeId = in.readVlq();

        S7Object object = new S7Object(relationId, classId, classFlags, attributeId);
        if (attributeId != 0) object.attributeIdFlags = in.readVlq();
        
        while (true) {
            int next = in.peekU8();

            switch (next) {
            	// ---------------- RELATION -----------------
	            case RELATION: {
	                in.readU8(); // consume A4
	                long id = in.readVlq();
	                long additionalValue = in.readU32();
                    object.relations.computeIfAbsent(id, key -> new ArrayList<>()).add(additionalValue);
	                break;
	            }
                // ---------------- ATTRIBUTE ----------------
                case ATTRIBUTE: {
                    in.readU8(); // consume A3
                    long id = in.readVlq();
                    S7Value value = parseValue(in, false, version, tabs, enumerator);
                    object.add(new Attribute(id, value));
                    break;
                }
                // ---------------- CHILD OBJECT ----------------
                case OBJECT_START: {
                	tabs.incrementAndGet();
                    S7Object child = parseObject(in, version, tabs, enumerator);
                    object.addChild(child);
                    break;
                }
                // ---------------- END OBJECT ----------------
                case OBJECT_END: {
                	tabs.decrementAndGet();
                    in.readU8(); // consume A2
                    return object;
                }
                // ----------------- UNKNOWN ------------------
                default:
                    throw new IllegalArgumentException(
                            String.format("Unexpected element %02X " + "inside object at offset 0x%X", next, in.position())
                    );
            }
        }
    }
	
	private static S7Object parseGetMultiVariables(Cursor in, int version) {

        long relationId = 0;
        long classId = 0;
        long classFlags = 0;
        long attributeId = 0;

        S7Object object = new S7Object(relationId, classId, classFlags, attributeId);
        
        while (true) {
            int next = in.peekU8();

            switch (next) {
	            case LIST_TERMINATION:
	            	return object;
	            default:
	            	// read 
	            	 S7Value value = parseValueGetMultiVar(in, version);
	            	 object.add(new Attribute(value.idNumber, value));
            }
        }
    }
	
	public S7AddressList getNextToRead() {
		for (S7AddressList address : this.addressBookList) {
			if (address.readState == ReadState.RECEIVED) continue;
			if (address.readState == ReadState.SENT) return null;
			return address;
		}
		return null;
	}

	public ArrayList<S7AddressList> getReadableAddressList() {
		ArrayList<S7AddressList> toRead = new ArrayList<>();
		if (this.rootObject != null) {
			S7Object plcProgram = this.rootObject.children.get(0);
			for (S7Object child : plcProgram.children) {
				if (child.isDataBlock(false, 0x00L) || child.isProgramBlock(false, 0x00L)) toRead.add(new S7AddressList(child));
			}
		}
		toRead.sort(Comparator.comparingLong(S7AddressList::getRelationId).reversed());
		return toRead;
	}
    
    public AuthorizationData extractSessionKey() {
    	AuthorizationData auth = new AuthorizationData(this);
		auth.authenticate();
		return auth;
    }
    
	public void setAddressBookListItem(S7CommPlusPacket v3p) {
		for (S7AddressList s : this.addressBookList) {
			if (s.relationId == v3p.rootObject.relationId) {
				s.detailedObject = v3p.rootObject;
				s.readState = ReadState.RECEIVED;
			}
		}
	}

	public boolean allRead() {
		for (S7AddressList s : this.addressBookList) {
			if (s.readState != ReadState.RECEIVED) {
				return false;
			}
		}
		return true;
	}
    

	public boolean checkResponse() { // TODO LATER
		return true;
	}


	public boolean checkRoot() {
		try {
			if (this.rootObject != null && this.rootObject.attributes != null && this.rootObject.attributes.size() > 0) {
				StringValue a = (StringValue) this.rootObject.attributes.get(0).value;
				if (a.value.equals(ASROOT)) return true;
			}	
		} catch (Exception e) {
			e.printStackTrace();
		}
		
		return false;
	}


}
