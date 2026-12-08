package djera.analyzer.models;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import djera.analyzer.AuthorizationData;
import djera.analyzer.models.S7CommPlusPacket.*;

/** Real CreateObject response and mixed-width object IDs; no PLC connection. */
public final class CreateObjectParserSmokeTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static byte[] fixture() throws Exception {
        String hex = Files.readString(Path.of("electron/tests/fixtures/create-object-cpu1516-response.hex")).replaceAll("\\s", "");
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte)Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        return bytes;
    }

    private static S7CommPlusPacket parse(byte[] capture) {
        List<IllegalArgumentException> errors = new ArrayList<>();
        S7CommPlusPacket packet = S7CommPlusPacket.parseTcpPayload(capture, errors::add);
        check(errors.isEmpty(), "CreateObject must parse without swallowed errors: " + errors);
        check(packet.rootObject != null && packet.rootObject.getRelationId() == 288 && packet.rootObject.getClassId() == 287,
            "Object IDs must leave the cursor aligned with the A1 object");
        return packet;
    }

    private static Attribute attribute(S7CommPlusPacket packet, long id) {
        return packet.rootObject.attributes.stream().filter(a -> a.getId() == id).findFirst().orElseThrow();
    }

    private static byte[] withIds(byte[] capture, long[] ids) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(capture, 0, 21); // through the response transport flags
        bytes.write(0); // successful return code
        bytes.write(ids.length);
        for (long id : ids) S7CommPlusPacket.writeVlq(bytes, id);
        bytes.write(capture, 27, capture.length - 27); // original A1 object and trailer
        byte[] changed = bytes.toByteArray();
        changed[2] = (byte)(changed.length >>> 8); changed[3] = (byte)changed.length;
        int bodyLength = changed.length - 15;
        changed[9] = (byte)(bodyLength >>> 8); changed[10] = (byte)bodyLength;
        return changed;
    }

    public static void main(String[] args) throws Exception {
        byte[] capture = fixture(), original = capture.clone();
        S7CommPlusPacket packet = parse(capture);
        check(packet.function == Function.CREATE_OBJECT && packet.opcode == Opcode.RESPONSE && packet.sequenceNumber == 1,
            "Captured response header is retained");
        check(Arrays.equals((byte[])packet.requestData.get("retCode"), new byte[] {0}), "Successful return code");
        check(Arrays.equals((byte[])packet.requestData.get("object_id_1"), new byte[] {(byte)0x87, 0x14})
                && Arrays.equals((byte[])packet.requestData.get("object_id_2"), new byte[] {(byte)0x87, 0x15}),
            "Both two-byte IDs retain their original encoding");
        check(attribute(packet, 233).getString().equals("00:181B7B0847D11694"), "Requested public key is decoded");
        check(attribute(packet, 301).getString().equals("OMSP.REL.9024.08"), "CPU build string is decoded");
        check(((USintArr)attribute(packet, 303).value).value.length == 20, "Authentication challenge is intact");
        Struct version = (Struct)attribute(packet, AuthorizationData.SESSION_VERSION).value;
        for (int id : new int[] {0x823f, 0x8240}) {
            S7Value field = version.getValues().stream().filter(v -> v.idNumber == id).findFirst().orElseThrow();
            check(((StringValue)field).value.equals("1;6ES7 516-3FN01-0AB0;V2.5"), "CPU identity and version are decoded");
        }
        AuthorizationData auth = packet.extractSessionKey();
        check(auth.primaryObject == 916 && auth.actualPublicKey.length == 40 && auth.challenge.length == 20,
            "Authentication uses the variable-length session ID and correct local key");
        check(auth.sessionKey.length == 24 && auth.encryptedBlob.length == 180, "Captured response completes offline session-key derivation");
        check(Arrays.equals(capture, original), "Parsing and authentication do not modify the capture");

        long[] ids = {1, 916, 0x4000, 0x200000, 0x80000000L};
        S7CommPlusPacket mixed = parse(withIds(capture, ids));
        for (int i = 0; i < ids.length; i++) {
            byte[] encoded = (byte[])mixed.requestData.get("object_id_" + (i + 1));
            check(encoded.length == i + 1 && AuthorizationData.decodeBiasedVlq(encoded) == ids[i],
                "Mixed one-through-five-byte IDs keep their encoding and value");
        }
        byte[] truncated = Arrays.copyOf(capture, 24);
        truncated[22] = 1; truncated[23] = (byte)0x87;
        try {
            S7CommPlusPacket.parseTcpPayload(truncated);
            throw new AssertionError("Unterminated object ID must fail");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("Unexpected end of buffer"), "Truncated VLQ fails explicitly");
        }
        System.out.println("CreateObject variable-length IDs, captured CPU identity and authentication passed");
    }
}
