package djera.analyzer;

import java.io.FileNotFoundException;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.models.S7CommPlusPacket.*;
import djera.session.manager.Session;

/** Offline connection diagnostics: no PLC connection or authentication exchange. */
public final class AuthorizationDiagnosticsSmokeTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static S7CommPlusPacket response(String descriptor) {
        S7CommPlusPacket packet = new S7CommPlusPacket(Opcode.RESPONSE, Function.CREATE_OBJECT,
            1, 0, 0, 0, null, 0, null, new byte[0]);
        packet.requestData = new HashMap<>();
        packet.requestData.put("object_id_1", new byte[] {1});
        packet.rootObject = new S7Object(1, 0, 0, 0);
        packet.rootObject.add(new Attribute(1, new StringValue(descriptor)));
        packet.rootObject.add(new Attribute(AuthorizationData.SESSION_VERSION, new Struct(0, 0).add(1, new UDIntValue(3))));
        packet.rootObject.add(new Attribute(2, new StringValue("Test CPU 1515; firmware test")));
        packet.rootObject.add(new Attribute(3, new USintArr(new byte[18])));
        return packet;
    }

    public static void main(String[] args) throws Exception {
        String keyId = "0448ACCBD5A0BFD2";
        AuthorizationData loaded = new AuthorizationData(response("00:" + keyId));
        check(loaded.family == AuthorizationData.Family.CPU1500, "Key family is retained");
        check(Arrays.equals(loaded.actualPublicKey, Files.readAllBytes(Path.of("resources", "keys", "00", keyId + ".bin"))),
            "Diagnostic logging preserves the loaded public key");

        S7CommPlusPacket missing = response("00:TEST-MISSING-PUBLIC-KEY");
        PLCS7PlusConn connection = new PLCS7PlusConn(new Session(), "diagnostic-test", "127.0.0.1", (short)5);
        Method log = PLCS7PlusConn.class.getDeclaredMethod("logConnectionInformation", S7CommPlusPacket.class, byte[].class);
        log.setAccessible(true);
        byte[] rawResponse = new byte[] {0, 1, 2, 0x7f, (byte)0x80, (byte)0xff};
        log.invoke(connection, missing, rawResponse);
        S7CommPlusPacket noObject = response("00:" + keyId);
        noObject.rootObject = null;
        ByteArrayOutputStream capturedLog = new ByteArrayOutputStream();
        PrintStream previousError = System.err;
        try (PrintStream diagnostics = new PrintStream(capturedLog, true, StandardCharsets.UTF_8.name())) {
            System.setErr(diagnostics);
            log.invoke(connection, missing, rawResponse);
            check(!capturedLog.toString(StandardCharsets.UTF_8.name()).contains("response payload"),
                "Normal CreateObject response does not dump authentication bytes");
            capturedLog.reset();
            log.invoke(connection, noObject, rawResponse);
        } finally {
            System.setErr(previousError);
        }
        String missingObjectLog = capturedLog.toString(StandardCharsets.UTF_8.name());
        check(missingObjectLog.contains("CPU/session information unavailable in CreateObject response")
                && missingObjectLog.contains("PLC 127.0.0.1 CreateObject response payload (6 bytes, hex): 00 01 02 7F 80 FF"),
            "Missing CreateObject root logs the complete original response, byte count and PLC IP");
        try {
            missing.extractSessionKey();
            throw new AssertionError("Missing key must fail before authentication");
        } catch (IllegalStateException error) {
            check(error.getCause() instanceof FileNotFoundException, "Original file error is preserved");
            check(error.getMessage().contains("family=00") && error.getMessage().contains("keyId=TEST-MISSING-PUBLIC-KEY")
                    && error.getMessage().contains(Path.of("resources", "keys", "00", "TEST-MISSING-PUBLIC-KEY.bin").toAbsolutePath().toString()),
                "Failure reports the requested key and absolute path");
        }
        S7CommPlusPacket incomplete = response("00:" + keyId);
        incomplete.rootObject.attributes.clear();
        try {
            new AuthorizationData(incomplete);
            throw new AssertionError("Incomplete authentication response must fail immediately");
        } catch (IllegalArgumentException error) {
            check(error.getMessage().contains("public-key descriptor or authentication challenge"), "Incomplete setup is explicit");
        }
        check(new AuthorizationData(incomplete, true).tls, "TLS does not require legacy public-key files");
        for (String invalid : new String[] {"00:", "00", "99:" + keyId}) {
            try {
                new AuthorizationData(response(invalid));
                throw new AssertionError("Invalid descriptor must fail: " + invalid);
            } catch (IllegalArgumentException expected) { }
        }
        try {
            PublicKeyLoader.read("../..", "invalid");
            throw new AssertionError("Key paths cannot escape the key directory");
        } catch (IllegalArgumentException expected) { }
        System.out.println("Public-key lookup, CPU diagnostics and authentication failures passed");
    }
}
