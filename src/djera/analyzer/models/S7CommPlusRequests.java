package djera.analyzer.models;

import java.io.Serializable;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import djera.analyzer.AuthorizationData;
import djera.analyzer.SiemensCsiKeyFlags;
import djera.analyzer.integrity.HarpoPacketDigest;
import djera.analyzer.models.S7CommPlusPacket.AidValue;
import djera.analyzer.models.S7CommPlusPacket.Attribute;
import djera.analyzer.models.S7CommPlusPacket.BlobValue;
import djera.analyzer.models.S7CommPlusPacket.Function;
import djera.analyzer.models.S7CommPlusPacket.GetVariableSubstreamedRequest;
import djera.analyzer.models.S7CommPlusPacket.ItemAddress;
import djera.analyzer.models.S7CommPlusPacket.Opcode;
import djera.analyzer.models.S7CommPlusPacket.RidValue;
import djera.analyzer.models.S7CommPlusPacket.S7Object;
import djera.analyzer.models.S7CommPlusPacket.S7Value;
import djera.analyzer.models.S7CommPlusPacket.StringValue;
import djera.analyzer.models.S7CommPlusPacket.Struct;
import djera.analyzer.models.S7CommPlusPacket.StructField;
import djera.analyzer.models.S7CommPlusPacket.UDIntValue;
import djera.analyzer.models.S7CommPlusPacket.UIntArr;
import djera.analyzer.models.S7CommPlusPacket.UIntValue;
import djera.analyzer.models.S7CommPlusPacket.ULIntValue;
import djera.analyzer.models.S7CommPlusPacket.USIntValue;

public class S7CommPlusRequests {
	
	interface RequestBody extends Serializable {
        void encode(ByteArrayOutputStream out);
  	}
	
    public static final class ObjectQualifier implements Serializable {
        private static final long serialVersionUID = 1L;
        private final long id;
        private final List<StructField> fields = new ArrayList<StructField>();

        ObjectQualifier(long id) {
            this.id = id;
        }

        ObjectQualifier add(long id, S7Value value) {
            fields.add(new StructField(id, value));
            return this;
        }

        void encode(ByteArrayOutputStream out) {
            S7CommPlusPacket.writeU32(out, id);
            for (StructField field : fields)
                field.encode(out);
            S7CommPlusPacket.writeU8(out, 0x00);
        }
    }
    
    public static ObjectQualifier getDefaultObject() {
        return new ObjectQualifier(1256).add(1257, new RidValue(0)).add(1258, new AidValue(0)).add(1259, new UDIntValue(0));
    }
    
    private static final class ExploreRequest implements RequestBody {
        private final long requestSetId;
        private final int requestId;
        private final boolean childrenRecursive;
        private final int unknown3;
        private final boolean includeParents;
        private final long[] objectIds;
        private final long[] addresses;
        private final int integrityId;

        private ExploreRequest(long requestSetId, int requestId, boolean childrenRecursive, int unknown3, boolean includeParents, long[] objectIds, long[] addresses, int integrityId) {
            this.requestSetId = requestSetId;
            this.requestId = requestId;
            this.childrenRecursive = childrenRecursive;
            this.unknown3 = unknown3;
            this.includeParents = includeParents;
            this.objectIds = objectIds.clone();
            this.addresses = addresses.clone();
            this.integrityId = integrityId;
        }

        public void encode(ByteArrayOutputStream out) {
        	S7CommPlusPacket.writeU32(out, requestSetId);
        	S7CommPlusPacket.writeU8(out, requestId);
        	S7CommPlusPacket.writeU8(out, childrenRecursive ? 1 : 0);
        	S7CommPlusPacket.writeU8(out, unknown3);
        	S7CommPlusPacket.writeU8(out, includeParents ? 1 : 0);
        	S7CommPlusPacket.writeVlq(out, objectIds.length);
        	S7CommPlusPacket.writeVlq(out, addresses.length);
            for (long objectId : objectIds) S7CommPlusPacket.writeVlq(out, objectId);
            for (long address : addresses) S7CommPlusPacket.writeVlq(out, address);
            S7CommPlusPacket.writeVlq(out, integrityId);
            S7CommPlusPacket.writeBytes(out, new byte[5]);
        }
    }
    
    /** GetMultiVariables request set; field count includes all address fields. */
    public static final class GetMultiVariablesRequest implements RequestBody {
        private final long linkId;
        private final ItemAddress[] addresses;
        private final ObjectQualifier qualifier;
        private final long integrityId;
        
        // Example blockInterface.txt for DB3
		/* Read DB3.DBX0.0 and the REAL at DB3.DBD46 after browsing completes.
		 * In structBlock.txt this is Live_BIt, whose @LID is 23 (decimal).
		 * Real has @LID 30 and @StdO 368 bits (= byte offset 46).
		 * Symbolic reads require that LID, not the byte/bit offset or type RID.
		 * Use the current PLC's LID if its declaration has changed.
		 * Response decoding must be added before enabling this example. */
        
        public GetMultiVariablesRequest(long linkId, ItemAddress[] addresses,
                ObjectQualifier qualifier, long integrityId) {
            this.linkId = linkId;
            this.addresses = addresses.clone();
            this.qualifier = qualifier;
            this.integrityId = integrityId;
        }

        public void encode(ByteArrayOutputStream out) {
        	S7CommPlusPacket.writeU32(out, linkId);
        	S7CommPlusPacket.writeVlq(out, addresses.length);
            long fieldCount = 0;
            for (ItemAddress address : addresses) fieldCount += 4L + address.lids.length;
            S7CommPlusPacket.writeVlq(out, fieldCount);
            for (ItemAddress address : addresses) address.encode(out);
            qualifier.encode(out);
            S7CommPlusPacket.writeVlq(out, integrityId);
            S7CommPlusPacket.writeU32(out, 0);
        }
    }
    
    /** Symbolic variable writes (0x0542), with one typed value per address. */
    public static final class SetMultiVariablesRequest implements RequestBody {
        private final ItemAddress[] addresses;
        private final S7Value[] values;
        private final ObjectQualifier qualifier;
        private final long integrityId;

        /* Example: write the DINT at DB184.DBD34 to 666.
         * This PLC uses access area 0x8a0e0043L and the complete LID path [12, 9].
         * 34 is the byte offset, not a LID.
         *
         * long[] db184DIntLidPath = new long[] {12L, 9L};
         * SetMultiVariablesRequest body = new SetMultiVariablesRequest(
         *     new ItemAddress[] { new ItemAddress(0x8a0e0043L,
         *         S7CommPlusPacket.AccessSubArea.DB_VALUE_ACTUAL, db184DIntLidPath) },
         *     new S7Value[] { new S7CommPlusPacket.DIntValue(666) },
         *     getDefaultObject(), writeIntegrityId);
         * S7CommPlusPacket packet = v3SetMultiVariables(authData, sequenceNumber, body);
         *
         * Use Function.SET_MULTIVARIABLES when wrapping this body in a packet.
         * writeIntegrityId is the session's write integrity counter.
         */
        public SetMultiVariablesRequest(SetMultiVariablesData data,
                ObjectQualifier qualifier, long integrityId) {
            this(data == null ? null : data.addresses, data == null ? null : data.values,
                    qualifier, integrityId);
        }

        public SetMultiVariablesRequest(ItemAddress[] addresses, S7Value[] values,
                ObjectQualifier qualifier, long integrityId) {
            if (addresses == null || values == null || addresses.length != values.length)
                throw new IllegalArgumentException("address/value count mismatch");
            if (qualifier == null) throw new IllegalArgumentException("Missing object qualifier");
            for (int i = 0; i < addresses.length; i++) {
                if (addresses[i] == null || values[i] == null)
                    throw new IllegalArgumentException("Missing address/value at index " + i);
            }
            this.addresses = addresses.clone();
            this.values = values.clone();
            this.qualifier = qualifier;
            this.integrityId = integrityId;
        }

        public void encode(ByteArrayOutputStream out) {
            S7CommPlusPacket.writeU32(out, 0); // InObjectId: symbolic variable access
            S7CommPlusPacket.writeVlq(out, values.length);
            long fieldCount = 0;
            for (ItemAddress address : addresses) fieldCount += 4L + address.lids.length;
            S7CommPlusPacket.writeVlq(out, fieldCount);
            for (ItemAddress address : addresses) address.encode(out);
            for (int i = 0; i < values.length; i++) {
                S7CommPlusPacket.writeVlq(out, i + 1L);
                values[i].encode(out);
            }
            S7CommPlusPacket.writeU8(out, 0);
            qualifier.encode(out);
            S7CommPlusPacket.writeVlq(out, integrityId);
            S7CommPlusPacket.writeU32(out, 0);
        }
    }

    /** Object-attribute writes used by the existing session setup. */
    private static final class SetObjectMultiVariablesRequest implements RequestBody {
        private final long objectId;
        private final List<Long> addresses;
        private final List<S7Value> values;
        private final int fill;
        private final ObjectQualifier qualifier;

        private SetObjectMultiVariablesRequest(long objectId, List<Long> addresses, List<S7Value> values, int fill, ObjectQualifier qualifier) {
            if (addresses.size() != values.size()) throw new IllegalArgumentException("address/value count mismatch");
            this.objectId = objectId;
            this.addresses = addresses;
            this.values = values;
            this.fill = fill;
            this.qualifier = qualifier;
        }

        public void encode(ByteArrayOutputStream out) {
        	S7CommPlusPacket.writeU32(out, objectId);
        	S7CommPlusPacket.writeVlq(out, values.size());       // item count
        	S7CommPlusPacket.writeVlq(out, addresses.size());    // item address count

            for (long address : addresses)
            	S7CommPlusPacket.writeVlq(out, address);

            for (int i = 0; i < values.size(); i++) {
            	S7CommPlusPacket.writeVlq(out, i + 1L);          // item number
                values.get(i).encodeStruct(out);
            }

            S7CommPlusPacket.writeU8(out, fill);
            qualifier.encode(out);
        }
    }
    
    static final class CreateObjectRequest implements RequestBody {
        private final long requestSetId;
        private final S7Value requestSetValue;
        private final long unknown1;
        private final S7Object rootObject;
        private final Long integrityId;

        CreateObjectRequest(long requestSetId, S7Value requestSetValue, long unknown1, S7Object rootObject) {
            this(requestSetId, requestSetValue, unknown1, rootObject, null);
        }

        CreateObjectRequest(long requestSetId, S7Value requestSetValue, long unknown1,
                S7Object rootObject, Long integrityId) {
            this.requestSetId = requestSetId;
            this.requestSetValue = requestSetValue;
            this.unknown1 = unknown1;
            this.rootObject = rootObject;
            this.integrityId = integrityId;
        }

        public void encode(ByteArrayOutputStream out) {
        	S7CommPlusPacket.writeU32(out, requestSetId);
            requestSetValue.encode(out);
            S7CommPlusPacket.writeU32(out, unknown1);
            if (integrityId != null) S7CommPlusPacket.writeVlq(out, integrityId);
            rootObject.encode(out);
        }
    }

    /**
     * Build-only S7-1517 example for the DINT at DBD168, using the supplied
     * symbolic address 0x8a0e0043 / [12, 9]. No byte offset or DINT payload is
     * sent: the notification's datatype identifies the returned value.
     *
     * Example (after session setup; obtain sessionId2 from the second returned ID):
     * S7CommPlusPacket packet = v3CreateDintSubscriptionExample(
     *     authData, sequenceNumber, sessionId2, writeIntegrityId, 100);
     * byte[] requestBytes = packet.encodeTcpPayload();
     *
     * Reference: thomas-v2/S7CommPlusDriver, Subscriptions/Subscription.cs.
     * Its V2 subscription body is wrapped here in this driver's signed V3 framing;
     * this adaptation still needs testing on the target CPU/firmware.
     * This is the first subscription (relation ID 0x7fffc001, change counter 1).
     * Save the returned subscription object ID and handle NOTIFICATION messages:
     * reference ID 1 identifies this DINT. Route 0x14 sends changed values and
     * may send empty notifications on unchanged cycles. Credit -1 is unlimited.
     */
    public static S7CommPlusPacket v3CreateDintSubscriptionExample(AuthorizationData authData,
            int sequenceNumber, long sessionId2, long writeIntegrityId, int cycleTimeMs) {
        if (authData == null || authData.getSessionKey() == null
                || authData.getSessionKey().length < HarpoPacketDigest.SESSION_KEY_LENGTH)
            throw new IllegalArgumentException("A derived session key is required");
        if (sessionId2 <= 0 || sessionId2 > 0xffffffffL)
            throw new IllegalArgumentException("The second session/container ID is required");
        if (writeIntegrityId < 0 || writeIntegrityId > 0xffffffffL)
            throw new IllegalArgumentException("Invalid write integrity ID");
        if (cycleTimeMs < 1 || cycleTimeMs > 65535)
            throw new IllegalArgumentException("Cycle time must be 1..65535 ms; start testing at 100 ms");

        // UDInt address array: change header, unsubscribe count, subscribe count,
        // item header, notification reference, reserved, area, CRC, subarea, LIDs.
        final long[] references = {0x80010000L, 0, 1, 0x80040003L, 1, 0,
                0x8a0e0043L, 0, S7CommPlusPacket.AccessSubArea.DB_VALUE_ACTUAL.code(), 12, 9};
        S7Value referenceList = new S7Value(0x20, 0x04, 0) {
            private static final long serialVersionUID = 1L;
            protected String getString() { return Arrays.toString(references); }
            protected void encodePayload(ByteArrayOutputStream out) {
                S7CommPlusPacket.writeVlq(out, references.length);
                for (long field : references) S7CommPlusPacket.writeVlq(out, field);
            }
        };
        S7Object subscription = new S7Object(0x7fffc001L, 1001, 0, 0)
                .add(new Attribute(233, new StringValue("DINT_DBD168")))
                .add(new Attribute(1082, new USIntValue(0))) // function class
                .add(new Attribute(1002, new UIntValue(0))) // missed sendings
                .add(new Attribute(1003, subscriptionLiteral(0x09, new byte[] {0}))) // LInt zero
                .add(new Attribute(1040, new USIntValue(0x14))) // route mode
                .add(new Attribute(1041, new S7CommPlusPacket.BoolValue(true)))
                .add(new Attribute(1048, referenceList))
                .add(new Attribute(1049, new UDIntValue(cycleTimeMs)))
                .add(new Attribute(1051, new USIntValue(0))) // disabled
                .add(new Attribute(1052, new USIntValue(0))) // count
                .add(new Attribute(1053, subscriptionLiteral(0x07, new byte[] {(byte) 0xff, (byte) 0xff})))
                .add(new Attribute(1054, new UIntValue(65535))) // ticks
                .add(new Attribute(1055, new USIntValue(0)));
        CreateObjectRequest body = new CreateObjectRequest(sessionId2, new UDIntValue(0),
                0, subscription, writeIntegrityId);
        S7CommPlusPacket packet = new S7CommPlusPacket(S7CommPlusPacket.VERSION_3,
                Opcode.REQUEST, Function.CREATE_OBJECT, sequenceNumber, authData.primaryObject,
                0x34, body, new byte[4], null, null);
        packet.integritySessionKey = Arrays.copyOf(authData.getSessionKey(), HarpoPacketDigest.SESSION_KEY_LENGTH);
        return packet;
    }

    private static S7Value subscriptionLiteral(int dataType, final byte[] payload) {
        return new S7Value(0, dataType, 0) {
            private static final long serialVersionUID = 1L;
            protected String getString() { return Arrays.toString(payload); }
            protected void encodePayload(ByteArrayOutputStream out) {
                S7CommPlusPacket.writeBytes(out, payload);
            }
        };
    }

    public static S7CommPlusPacket v1CommInit(int sequenceNumber) {
        S7Object subscriptionContainer = new S7Object(211, 255, 0, 0)
                .add(new Attribute(233, new StringValue("SubscriptionContainer")));

        S7Object serverSession = new S7Object(211, 287, 0, 0)
                .add(new Attribute(233, new StringValue("ServerSession_10000010")))
                .add(new Attribute(289, new StringValue("0:::OPC Server_1::VM/")))
                .add(new Attribute(296, new StringValue("S7_Verbindung_1")))
                .add(new Attribute(297, new StringValue("SIMATIC NET PC Software")))
                .add(new Attribute(298, new StringValue(":::\"OPC Server_1\"::VM/")))
                .add(new Attribute(299, new UDIntValue(2)))
                .add(new Attribute(300, new RidValue(0x10000010L)))
                .add(new Attribute(301, new StringValue(String.valueOf(sequenceNumber))))
                .addChild(subscriptionContainer);

        return new S7CommPlusPacket(
                Opcode.REQUEST, Function.CREATE_OBJECT, sequenceNumber, 0x00000120L, 0x36,
                285, new UDIntValue(0), 0, serverSession,
                new byte[] {0, 0, 0, 0});
    }
    
    /** V3 GetVarSubstreamed request represented by wat3.json. 
     * @param sequenceNumber 
     * @param integritySequence */
    public static S7CommPlusPacket v3GetVariableSubstreamed(AuthorizationData authData, int sequenceNumber, GetVariableSubstreamedRequest body) {
        if (authData != null && authData.tls) {
            return tlsPacket(authData, sequenceNumber, Function.GET_VAR_SUBSTREAMED, 0x34, body::encodeTls);
        }
        if (authData == null || authData.getSessionKey() == null) {
            throw new IllegalStateException("Authentication must derive a session key before creating a V3 packet");
        }
        return v3GetVariableSubstreamed(authData.getSessionKey(), authData.primaryObject, sequenceNumber, body);
    }

    /** V3 GetVarSubstreamed request represented by wat3.json. 
     * @param integritySequence 
     * @param body */
    public static S7CommPlusPacket v3GetVariableSubstreamed(byte[] sessionKey, long primaryObject, int sequenceNumber, GetVariableSubstreamedRequest body) {
        if (sessionKey == null || sessionKey.length < HarpoPacketDigest.SESSION_KEY_LENGTH) {
            throw new IllegalArgumentException("sessionKey must contain at least 24 bytes");
        }

        S7CommPlusPacket packet = new S7CommPlusPacket(
        		S7CommPlusPacket.VERSION_3,
                Opcode.REQUEST,
                Function.GET_VAR_SUBSTREAMED,
                sequenceNumber,
                primaryObject,
                0x34,
                body,
                new byte[0],
                null,
                null);
        
        packet.integritySessionKey = Arrays.copyOf(sessionKey, HarpoPacketDigest.SESSION_KEY_LENGTH);
        return packet;
    }
    
    public static S7CommPlusPacket v3GetMultiVariables(AuthorizationData authData,
            int sequenceNumber, GetMultiVariablesRequest body) {
        if (authData != null && authData.tls) return tlsPacket(authData, sequenceNumber, Function.GET_MULTIVARIABLES, 0x34, body);
        if (authData == null || authData.getSessionKey() == null) {
            throw new IllegalStateException("Authentication must derive a session key before creating a V3 packet");
        }
        return v3GetMultiVariables(authData.getSessionKey(), authData.primaryObject, sequenceNumber, body);
    }
    
    public static S7CommPlusPacket v3GetMultiVariables(byte[] sessionKey, long primaryObject, int sequenceNumber, GetMultiVariablesRequest body) {
        if (sessionKey == null || sessionKey.length < HarpoPacketDigest.SESSION_KEY_LENGTH) {
            throw new IllegalArgumentException("sessionKey must contain at least 24 bytes");
        }
        S7CommPlusPacket packet = new S7CommPlusPacket(S7CommPlusPacket.VERSION_3, Opcode.REQUEST, Function.GET_MULTIVARIABLES, sequenceNumber, primaryObject, 0x34,
                body, new byte[0], null, null);
        packet.integritySessionKey = Arrays.copyOf(sessionKey, HarpoPacketDigest.SESSION_KEY_LENGTH);
        return packet;
    }

    public static S7CommPlusPacket v3SetMultiVariables(AuthorizationData authData,
            int sequenceNumber, SetMultiVariablesRequest body) {
        if (authData != null && authData.tls) return tlsPacket(authData, sequenceNumber, Function.SET_MULTIVARIABLES, 0x34, body);
        if (authData == null || authData.getSessionKey() == null) {
            throw new IllegalStateException("Authentication must derive a session key before creating a V3 packet");
        }
        return v3SetMultiVariables(authData.getSessionKey(), authData.primaryObject, sequenceNumber, body);
    }

    public static S7CommPlusPacket v3SetMultiVariables(byte[] sessionKey, long primaryObject,
            int sequenceNumber, SetMultiVariablesRequest body) {
        if (sessionKey == null || sessionKey.length < HarpoPacketDigest.SESSION_KEY_LENGTH) {
            throw new IllegalArgumentException("sessionKey must contain at least 24 bytes");
        }
        S7CommPlusPacket packet = new S7CommPlusPacket(S7CommPlusPacket.VERSION_3, Opcode.REQUEST,
                Function.SET_MULTIVARIABLES, sequenceNumber, primaryObject, 0x34,
                body, new byte[0], null, null);
        packet.integritySessionKey = Arrays.copyOf(sessionKey, HarpoPacketDigest.SESSION_KEY_LENGTH);
        return packet;
    }

    /** V3 Explore request represented by json. */
    public static S7CommPlusPacket v3ExploreASRoot(AuthorizationData authData, int sequenceNumber) {
        if (authData == null || (!authData.tls && authData.getSessionKey() == null)) {
            throw new IllegalStateException("Authentication must derive a session key before creating a V3 packet");
        }
        
        ExploreRequest request = new ExploreRequest(
                3,
                0,
                true,
                0,
                true,
                new long[0],
                new long[] {233, 2521, 2523, 4578, 2548, 4271, 8249},
                authData.tls ? authData.readIntegritySequence : 1);
        
        if (authData.tls) return tlsPacket(authData, sequenceNumber, Function.EXPLORE, 0x34, request);
        return v3Explore(authData.getSessionKey(), authData.primaryObject, sequenceNumber, request);
    }
    
    /**
     * Experimental device-discovery probe of ObjectRoot (0xC9).
     * Requests recursive children without limiting the returned attributes.
     * Compare the response with known HW_DEVICE constants, e.g. 1133.
     * A HW_DEVICE identifier is not a relation ID, and no hardware-ID filter
     * has been verified, so 1133 is deliberately not encoded as an object ID.
     * This helper only constructs the packet; the caller handles its response.
     */
    public static S7CommPlusPacket v3ExploreDevices(AuthorizationData authData, int sequenceNumber) {
        return v3ExploreDevices(authData, 0xC9L, sequenceNumber);
    }

    /**
     * Explore one experimental discovery target. For example, 0xC9 is
     * ObjectRoot and 0x02000093 is the HW_DEVICE type-information ID.
     * These are separate targets; a station hardware ID is not a child selector.
     */
    public static S7CommPlusPacket v3ExploreDevices(AuthorizationData authData, long relationId, int sequenceNumber) {
        return v3ExploreDevices(authData, relationId, sequenceNumber, true);
    }

    /** Explore a discovery target with explicit control over child recursion. */
    public static S7CommPlusPacket v3ExploreDevices(AuthorizationData authData, long relationId,
            int sequenceNumber, boolean childrenRecursive) {
        if (relationId < 0 || relationId > 0xffffffffL)
            throw new IllegalArgumentException("Explore relationId must be an unsigned 32-bit value");
        return exploreObject(authData, relationId, sequenceNumber, childrenRecursive);
    }

    /** V3 Explore request represented by DB_3 from wireshark */
    public static S7CommPlusPacket v3ExploreDB(AuthorizationData authData, long relationId, int sequenceNumber) {
        return exploreObject(authData, relationId, sequenceNumber, true);
    }

    private static S7CommPlusPacket exploreObject(AuthorizationData authData, long relationId,
            int sequenceNumber, boolean childrenRecursive) {
        if (authData == null || (!authData.tls && authData.getSessionKey() == null)) {
            throw new IllegalStateException("Authentication must derive a session key before creating a V3 packet");
        }
        
        ExploreRequest request = new ExploreRequest(
        		relationId,
                0,
                childrenRecursive,
                0,
                false,
                new long[0],
                new long[] {},
                authData.readIntegritySequence);
        
        if (authData.tls) return tlsPacket(authData, sequenceNumber, Function.EXPLORE, 0x34, request);
        return v3Explore(authData.getSessionKey(), authData.primaryObject, sequenceNumber, request);
    }

    /** V3 Explore request represented by wat4.json. */
    public static S7CommPlusPacket v3Explore(byte[] sessionKey, long primaryObject, int sequenceNumber, ExploreRequest request) {
        if (sessionKey == null || sessionKey.length < HarpoPacketDigest.SESSION_KEY_LENGTH) {
            throw new IllegalArgumentException("sessionKey must contain at least 24 bytes");
        }

        S7CommPlusPacket packet = new S7CommPlusPacket(
        		S7CommPlusPacket.VERSION_3,
                Opcode.REQUEST,
                Function.EXPLORE,
                sequenceNumber,
                primaryObject,
                0x36,
                request,
                new byte[0],
                null,
                null);
        
        packet.integritySessionKey = Arrays.copyOf(sessionKey, HarpoPacketDigest.SESSION_KEY_LENGTH);
        return packet;
    }
    
    private static S7CommPlusPacket tlsPacket(AuthorizationData auth, int sequence, Function function, int flags, RequestBody body) {
        return new S7CommPlusPacket(S7CommPlusPacket.VERSION_2, Opcode.REQUEST, function,
                sequence, auth.primaryObject, flags, body, new byte[0], null, null);
    }

    public static S7CommPlusPacket initSsl(int sequenceNumber) {
        return new S7CommPlusPacket(S7CommPlusPacket.VERSION_1, Opcode.REQUEST, Function.INIT_SSL,
                sequenceNumber, 0, 0x30, out -> {}, new byte[4], null, null);
    }

    public static S7CommPlusPacket tlsSessionSetup(AuthorizationData auth, int sequenceNumber) {
        if (auth.serverSessionVersion == null) throw new IllegalStateException("CreateObject response is missing SESSION_VERSION");
        // TLS PLCs normally return a scalar version; retain its original datatype.
        RequestBody body = out -> {
            S7CommPlusPacket.writeU32(out, auth.primaryObject);
            S7CommPlusPacket.writeVlq(out, 1);
            S7CommPlusPacket.writeVlq(out, 1);
            S7CommPlusPacket.writeVlq(out, AuthorizationData.SESSION_VERSION);
            S7CommPlusPacket.writeVlq(out, 1);
            if (auth.serverSessionVersion instanceof Struct) {
                S7CommPlusPacket.writeU8(out, 0);
                S7CommPlusPacket.writeU8(out, 0x17);
                S7CommPlusPacket.writeU32(out, 0x13a);
                for (S7Value field : ((Struct) auth.serverSessionVersion).getValues()) {
                    S7CommPlusPacket.writeVlq(out, field.idNumber);
                    (field.idNumber == 319 ? new StringValue("") : field).encode(out);
                }
                S7CommPlusPacket.writeU8(out, 0);
            } else {
                auth.serverSessionVersion.encode(out);
            }
            S7CommPlusPacket.writeU8(out, 0);
            getDefaultObject().encode(out);
            S7CommPlusPacket.writeU32(out, 0);
        };
        return tlsPacket(auth, sequenceNumber, Function.SET_MULTIVARIABLES, 0x34, body);
    }

    private static BigInteger deriveDescriptorKeyId(byte[] key) {
        byte[] keyId = new byte[8];
        AuthorizationData.deriveKeyId(key, keyId, 0);
        // Interpret the derived ID as an unsigned little-endian integer before VLQ encoding.
        for (int i = 0; i < keyId.length / 2; i++) {
            byte first = keyId[i];
            keyId[i] = keyId[keyId.length - 1 - i];
            keyId[keyId.length - 1 - i] = first;
        }
        return new BigInteger(1, keyId);
    }

    public static S7CommPlusPacket v2SetMultiVariable(AuthorizationData authData, int sequenceNumber) {
        if (authData == null || authData.generatedKey == null || authData.encryptedBlob == null) {
            throw new IllegalStateException("Authentication must generate the key blob before session setup");
        }
        Struct publicKey = new Struct(0x8e0b, 0x721)
                .add(0x8e22, new ULIntValue(deriveDescriptorKeyId(authData.actualPublicKey)))
                .add(0x8e23, new UDIntValue(SiemensCsiKeyFlags.getCommPublicKeyFlags(authData.family)))
                .add(0x8e24, new UDIntValue(0));

        Struct symmetricKey = new Struct(0x8e0c, 0x721)
                .add(0x8e22, new ULIntValue(deriveDescriptorKeyId(authData.generatedKey.getKey2())))
                .add(0x8e23, new UDIntValue(SiemensCsiKeyFlags.getSymmetricKeyFlags(authData.family) | 0x10000))
                .add(0x8e24, new UDIntValue(0));

        byte[] encryptedKeyBlob = authData.encryptedBlob;

        Struct securityData = new Struct(0, 0x708)
                .add(0x8e09, new UDIntValue(0))
                .add(0x8e0a, new USIntValue(0))
                .add(0, publicKey)
                .add(0, symmetricKey)
                .add(0x8e0d, new BlobValue(0, encryptedKeyBlob));

        if (authData.serverSessionVersion == null) {
            throw new IllegalStateException("CreateObject response is missing ServerSessionVersion (" + AuthorizationData.SESSION_VERSION + ")");
        }
        Struct connectionData = new Struct(0, 0x13a);
        for (S7Value field : ((Struct) authData.serverSessionVersion).getValues()) {
            long fieldId = field.idNumber;
            if (fieldId == 0x823f) {
                connectionData.add(fieldId, new StringValue(""));
            } else {
                connectionData.add(fieldId, field);
            }
        }

        S7Value addressArray = new UIntArr(2);
        
        ObjectQualifier qualifier = new ObjectQualifier(1256)
                .add(1257, new RidValue(0))
                .add(1258, new AidValue(0))
                .add(1259, new UDIntValue(0));

        SetObjectMultiVariablesRequest request = new SetObjectMultiVariablesRequest(
                authData.primaryObject,
                Arrays.asList(1830L, (long) AuthorizationData.SESSION_VERSION, 305L),
                Arrays.asList(securityData, connectionData, addressArray),
                0x00,
                qualifier);
        
        return new S7CommPlusPacket(
        		S7CommPlusPacket.VERSION_2,
                Opcode.REQUEST,
                Function.SET_MULTIVARIABLES,
                sequenceNumber,
                authData.primaryObject,
                0x34,
                request,
                new byte[] {0, 0, 0, 0},
                null,
                null
         );
    }
}
