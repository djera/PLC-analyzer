package djera.analyzer.drive;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public final class LenzeSnapshotTest {
    interface Device { void respond(Socket socket) throws Exception; }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static LenzeSnapshot.Request request(String profile) {
        LenzeSnapshot.Request request = new LenzeSnapshot.Request();
        request.ip = "127.0.0.1"; request.profile = profile; request.requestId = "test-request"; return request;
    }

    static Map<String, Object> exchange(String profile, Device device) throws Exception {
        return exchange(request(profile), device);
    }

    static Map<String, Object> exchange(LenzeSnapshot.Request query, Device device) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            AtomicReference<Throwable> error = new AtomicReference<>();
            Thread thread = new Thread(() -> {
                try (Socket socket = server.accept()) { socket.setSoTimeout(5000); device.respond(socket); }
                catch (Throwable failure) { error.set(failure); }
            });
            thread.setDaemon(true); thread.start();
            Map<String, Object> result = LenzeSnapshot.read(query, server.getLocalPort());
            thread.join(6000);
            check(!thread.isAlive(), "Mock connection must finish");
            if (error.get() != null) throw new AssertionError(result.toString(), error.get());
            return result;
        }
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Map<String, Object> gci = exchange("9400-gci", socket -> {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            int[] codes = {51, 52, 53, 54, 61, 168, 183, 200, 99, 201};
            for (int i = 0; i < codes.length; i++) {
                byte[] query = new byte[28]; input.readFully(query);
                check(query[0] == 1 && (query[1] & 255) == 0x82 && query[2] == 0 && (query[3] & 255) == i, "Only GCI read requests");
                check((query[12] & 255) == codes[i] && query[16] == 0 && query[20] == 0, "Code and no write payload");
                byte[] header = {1, (byte) 0x82, (byte) 0x80, (byte) i, 20, 0, 0, 0};
                byte[] body = new byte[i >= 7 ? 27 : 20];
                body[2] = (byte) (i >= 7 ? 10 : 3); body[4] = (byte) codes[i];
                ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN).putInt(12, i == 0 ? -1234 : 43);
                if (i == 5) { body[0] = 2; body[1] = (byte) 0x90; }
                if (i >= 7) { body[11] = 7; System.arraycopy(new byte[] {'E','9','4','A','F','H',0}, 0, body, 20, 7); }
                socket.getOutputStream().write(header); socket.getOutputStream().write(body);
            }
            check(input.read() == -1, "One-shot GCI connection closes");
        });
        List<Map<String, Object>> parameters = (List<Map<String, Object>>) gci.get("values");
        check(Boolean.TRUE.equals(gci.get("ok")) && parameters.size() == 10, "GCI partial parameter success");
        check(((Number) parameters.get(0).get("value")).intValue() == -1234, "Signed GCI native value");
        check(parameters.get(5).containsKey("error"), "GCI errors retained without inventing values");
        check("E94AFH".equals(parameters.get(7).get("value")), "Appended GCI product string");
        check("E94AFH".equals(parameters.get(8).get("value")), "Firmware string is acquired");
        LenzeSnapshot.Request moduleIdentity = request("9400-gci");
        moduleIdentity.parameters = java.util.Arrays.asList("13900:0", "13901:0", "13902:0", "14900:0", "14901:0", "14902:0", "203:2", "204:2");
        Map<String, Object> moduleResult = exchange(moduleIdentity, socket -> {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            int[] codes = {13900, 13901, 13902, 14900, 14901, 14902, 203, 204};
            for (int i = 0; i < codes.length; i++) {
                byte[] query = new byte[28]; input.readFully(query);
                check((query[1] & 255) == 0x82 && (query[12] & 255) == (codes[i] & 255) && (query[13] & 255) == (codes[i] >> 8), "9400 module C-code encoded without index conversion");
                check(query[16] == (i < 6 ? 0 : 2), "Power-section hardware subcode");
                byte[] body = new byte[24]; body[2] = 10; body[4] = query[12]; body[5] = query[13]; body[8] = query[16]; body[11] = 4;
                System.arraycopy(new byte[] {'t','e','s','t'}, 0, body, 20, 4);
                socket.getOutputStream().write(new byte[] {1, (byte) 0x82, (byte) 0x80, (byte) i, 24, 0, 0, 0});
                socket.getOutputStream().write(body);
            }
            check(input.read() == -1, "Module identification snapshot closes");
        });
        check(Boolean.TRUE.equals(moduleResult.get("ok")) && ((List<?>) moduleResult.get("values")).size() == 8, "9400 selected module and hardware identities");
        for (int subcode = 1; subcode <= 6; subcode++) {
            final int component = subcode;
            check(LenzeSnapshot.parameters("9400-gci").stream().anyMatch(parameter -> parameter.code == 203 && parameter.subcode == component), "Hardware type available for component " + component);
            check(LenzeSnapshot.parameters("9400-gci").stream().anyMatch(parameter -> parameter.code == 204 && parameter.subcode == component), "Serial number available for component " + component);
        }

        LenzeSnapshot.Request selected = request("i550-gci");
        selected.parameters = java.util.Arrays.asList(0x2000 + ":4", 0x2DDD + ":0", 0x2382 + ":5");
        Map<String, Object> i550 = exchange(selected, socket -> {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            int[] indices = {0x2000, 0x2DDD, 0x2382};
            for (int i = 0; i < indices.length; i++) {
                byte[] query = new byte[28]; input.readFully(query);
                check((query[1] & 255) == 0x82 && (query[12] & 255) == (indices[i] & 255) && (query[13] & 255) == (indices[i] >> 8), "i550 uses object indices directly");
                check(query[16] == (i == 0 ? 4 : i == 2 ? 5 : 0), "Selected firmware/MAC subindex is encoded");
                byte[] body = new byte[i == 0 ? 27 : i == 2 ? 26 : 20];
                body[2] = (byte) (i == 0 ? 10 : i == 2 ? 11 : 3);
                body[4] = query[12]; body[5] = query[13]; body[8] = query[16];
                if (i == 0) System.arraycopy(new byte[] {'5','.','4','.','0','0',0}, 0, body, 20, 7);
                else if (i == 2) { body[11] = 6; System.arraycopy(new byte[] {0,10,(byte) 134,1,2,3}, 0, body, 20, 6); }
                else ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN).putInt(12, 500);
                byte[] header = {1, (byte) 0x82, (byte) 0x80, (byte) i, (byte) body.length, 0, 0, 0};
                socket.getOutputStream().write(header);
                for (int offset = 0; offset < body.length; offset += 3) socket.getOutputStream().write(body, offset, Math.min(3, body.length - offset));
            }
            check(input.read() == -1, "Only selected parameters sent; connection closes");
        });
        List<Map<String, Object>> i550Values = (List<Map<String, Object>>) i550.get("values");
        check(Boolean.TRUE.equals(i550.get("ok")) && i550Values.size() == 3, "Only selected i550 parameters read");
        check("5.4.00".equals(i550Values.get(0).get("value")), "i550 firmware with length in GCI header");
        check("00:0A:86:01:02:03".equals(i550Values.get(2).get("value")), "i550 MAC formatting");
        check(((List<?>) i550.get("parameters")).size() == 3, "Selection retained in snapshot");
        check(LenzeSnapshot.parameters("i550-gci").stream().anyMatch(parameter -> parameter.code == 0x2000 && parameter.subcode == 4 && parameter.defaultSelected), "Control unit firmware is the default");
        check(LenzeSnapshot.parameters("i550-gci").stream().noneMatch(parameter -> parameter.code == 0x100A && parameter.defaultSelected), "Interface-dependent software object is optional");

        int[] identificationSubcodes = {4, 5, 10, 11, 14, 15, 17};
        LenzeSnapshot.Request identification = request("i550-gci");
        identification.parameters = new java.util.ArrayList<>();
        for (int subcode : identificationSubcodes) {
            identification.parameters.add("8192:" + subcode);
            check(LenzeSnapshot.parameters("i550-gci").stream().anyMatch(parameter -> parameter.code == 0x2000 && parameter.subcode == subcode && parameter.defaultSelected), "Identification subcode selected by default: " + subcode);
        }
        Map<String, Object> identityResult = exchange(identification, socket -> {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            String[] identities = {"07.00.01.12", "IOFW51AR70", "00248", "IDFW5CXXXX", "", "05.00.00.23", ""};
            for (int i = 0; i < identificationSubcodes.length; i++) {
                byte[] query = new byte[28]; input.readFully(query);
                check(query[12] == 0 && query[13] == 32 && query[16] == identificationSubcodes[i], "Exact i550 identification index/subindex");
                byte[] text = identities[i].getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
                byte[] body = new byte[20 + text.length]; body[2] = 10; body[5] = 32; body[8] = query[16];
                System.arraycopy(text, 0, body, 20, text.length);
                socket.getOutputStream().write(new byte[] {1, (byte) 0x82, (byte) 0x80, (byte) i, (byte) body.length, 0, 0, 0});
                socket.getOutputStream().write(body);
            }
            check(input.read() == -1, "Identification-only snapshot closes");
        });
        List<Map<String, Object>> identities = (List<Map<String, Object>>) identityResult.get("values");
        check(identities.size() == 7 && "07.00.01.12".equals(identities.get(0).get("value")), "CU firmware text decoded");
        check("".equals(identities.get(4).get("value")) && "".equals(identities.get(6).get("value")), "Empty identification remains empty");
        check("05.00.00.23".equals(identities.get(5).get("value")), "Communication firmware text decoded");

        LenzeSnapshot.Request macRequest = request("9400-gci");
        macRequest.parameters = java.util.Arrays.asList("13003:0", "14003:0");
        Map<String, Object> macResult = exchange(macRequest, socket -> {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            for (int i = 0; i < 2; i++) {
                byte[] query = new byte[28]; input.readFully(query);
                int code = i == 0 ? 13003 : 14003;
                check((query[1] & 255) == 0x82 && query[16] == 0 && query[17] == 0, "One read at MAC subcode zero");
                check((query[12] & 255) == (code & 255) && (query[13] & 255) == (code >> 8), "Correct MXI MAC code");
                byte[] body = new byte[26]; body[2] = 11; body[4] = query[12]; body[5] = query[13]; body[11] = 6;
                System.arraycopy(new byte[] {0,10,(byte) 134,1,2,(byte) (3 + i)}, 0, body, 20, 6);
                // Cover both GCI framing variants: full length, or a standard area followed by a string.
                socket.getOutputStream().write(new byte[] {1, (byte) 0x82, (byte) 0x80, (byte) i, (byte) (i == 0 ? 26 : 20), 0, 0, 0});
                socket.getOutputStream().write(body);
            }
            check(input.read() == -1, "MAC snapshot closes");
        });
        List<Map<String, Object>> macValues = (List<Map<String, Object>>) macResult.get("values");
        check(macValues.size() == 2 && "00:0A:86:01:02:03".equals(macValues.get(0).get("value")), "MXI1 MAC OCTET_STRING formatted");
        check("00:0A:86:01:02:04".equals(macValues.get(1).get("value")), "MXI2 MAC OCTET_STRING formatted");

        LenzeSnapshot.Request invalidMac = request("9400-gci"); invalidMac.parameters = java.util.Collections.singletonList("14003:0");
        Map<String, Object> shortMac = exchange(invalidMac, socket -> {
            byte[] query = new byte[28]; new DataInputStream(socket.getInputStream()).readFully(query);
            byte[] body = new byte[25]; body[2] = 11; body[4] = query[12]; body[5] = query[13]; body[11] = 5;
            socket.getOutputStream().write(new byte[] {1, (byte) 0x82, (byte) 0x80, 0, 25, 0, 0, 0}); socket.getOutputStream().write(body);
        });
        Map<String, Object> shortValue = ((List<Map<String, Object>>) shortMac.get("values")).get(0);
        check(shortValue.containsKey("error") && !shortValue.containsKey("value"), "Short MAC must not produce a fabricated address");

        LenzeSnapshot.Request rejected = request("i550-modbus");
        try { rejected.validate(); throw new AssertionError("Modbus accepted"); } catch (IllegalArgumentException expected) { }
        rejected = request("9400-gci"); rejected.parameters = java.util.Collections.emptyList();
        try { rejected.validate(); throw new AssertionError("Empty selection accepted"); } catch (IllegalArgumentException expected) { }
        rejected.parameters = java.util.Collections.singletonList("4096:999");
        try { rejected.validate(); throw new AssertionError("Unknown parameter accepted"); } catch (IllegalArgumentException expected) { }

        Map<String, Object> truncated = exchange("9400-gci", socket -> {
            byte[] request = new byte[28]; new DataInputStream(socket.getInputStream()).readFully(request);
            socket.getOutputStream().write(new byte[] {1, (byte) 0x82});
        });
        check(Boolean.FALSE.equals(truncated.get("ok")), "Truncated response must not succeed");
        LenzeSnapshot.Request invalid = request("9400-gci"); invalid.ip = "10.999.1.1";
        try { invalid.validate(); throw new AssertionError("Invalid IP accepted"); } catch (IllegalArgumentException expected) { }

        Path directory = Files.createTempDirectory("fu-archive-test-");
        try {
            FuSnapshotArchive archive = new FuSnapshotArchive(directory);
            archive.save(i550); archive.save(gci);
            check(archive.list().size() == 2, "Separate snapshots persisted");
            check(archive.read((String) gci.get("snapshotId")).getAsJsonArray("values").size() == 10, "Archived data restored without a drive read");
            try { archive.read("../outside"); throw new AssertionError("Unsafe ID accepted"); } catch (IllegalArgumentException expected) { }
        } finally {
            try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(directory)) { for (Path file : files) Files.delete(file); }
            Files.delete(directory);
        }
        System.out.println("Passed FU read-only protocol, framing, closure, error and archive checks");
    }
}
