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
        try (ServerSocket server = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            AtomicReference<Throwable> error = new AtomicReference<>();
            Thread thread = new Thread(() -> {
                try (Socket socket = server.accept()) { socket.setSoTimeout(5000); device.respond(socket); }
                catch (Throwable failure) { error.set(failure); }
            });
            thread.setDaemon(true); thread.start();
            Map<String, Object> result = LenzeSnapshot.read(request(profile), server.getLocalPort());
            thread.join(6000);
            check(!thread.isAlive(), "Mock connection must finish");
            if (error.get() != null) throw new AssertionError(result.toString(), error.get());
            return result;
        }
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Map<String, Object> modbus = exchange("i550-modbus", socket -> {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            byte[] query = new byte[12]; input.readFully(query);
            check(query[7] == 3 && query[8] == 7 && (query[9] & 255) == 208 && query[11] == 13, "Read-only FC03 at offset 2000");
            byte[] response = new byte[35];
            response[1] = 1; response[5] = 29; response[6] = 1; response[7] = 3; response[8] = 26;
            response[11] = 0x13; response[12] = (byte) 0x88; // 5000 -> 50.00 Hz
            for (int i = 0; i < response.length; i += 3) socket.getOutputStream().write(response, i, Math.min(3, response.length - i));
            check(input.read() == -1, "One-shot Modbus connection closes after read");
        });
        check(Boolean.TRUE.equals(modbus.get("ok")), "Modbus succeeds");
        List<Map<String, Object>> registers = (List<Map<String, Object>>) modbus.get("values");
        check(registers.size() == 13 && ((Number) registers.get(1).get("value")).doubleValue() == 50, "Register decoding and frequency scaling");

        Map<String, Object> gci = exchange("9400-gci", socket -> {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            int[] codes = {51, 52, 53, 54, 61, 168, 183, 200};
            for (int i = 0; i < codes.length; i++) {
                byte[] query = new byte[28]; input.readFully(query);
                check(query[0] == 1 && (query[1] & 255) == 0x82 && query[2] == 0 && (query[3] & 255) == i, "Only GCI read requests");
                check((query[12] & 255) == codes[i] && query[16] == 0 && query[20] == 0, "Code and no write payload");
                byte[] header = {1, (byte) 0x82, (byte) 0x80, (byte) i, 20, 0, 0, 0};
                byte[] body = new byte[i == 7 ? 27 : 20];
                body[2] = (byte) (i == 7 ? 10 : 3); body[4] = (byte) codes[i];
                ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN).putInt(12, i == 0 ? -1234 : 43);
                if (i == 5) { body[0] = 2; body[1] = (byte) 0x90; }
                if (i == 7) { body[11] = 7; System.arraycopy(new byte[] {'E','9','4','A','F','H',0}, 0, body, 20, 7); }
                socket.getOutputStream().write(header); socket.getOutputStream().write(body);
            }
            check(input.read() == -1, "One-shot GCI connection closes");
        });
        List<Map<String, Object>> parameters = (List<Map<String, Object>>) gci.get("values");
        check(Boolean.TRUE.equals(gci.get("ok")) && parameters.size() == 8, "GCI partial parameter success");
        check(((Number) parameters.get(0).get("value")).intValue() == -1234, "Signed GCI native value");
        check(parameters.get(5).containsKey("error"), "GCI errors retained without inventing values");
        check("E94AFH".equals(parameters.get(7).get("value")), "Appended GCI product string");

        Map<String, Object> malformed = exchange("i550-modbus", socket -> {
            byte[] request = new byte[12]; new DataInputStream(socket.getInputStream()).readFully(request);
            socket.getOutputStream().write(new byte[] {0, 9, 0, 0, 0, 3, 1});
        });
        check(Boolean.FALSE.equals(malformed.get("ok")) && malformed.containsKey("error"), "Reject mismatched transaction");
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
            archive.save(modbus); archive.save(gci);
            check(archive.list().size() == 2, "Separate snapshots persisted");
            check(archive.read((String) gci.get("snapshotId")).getAsJsonArray("values").size() == 8, "Archived data restored without a drive read");
            try { archive.read("../outside"); throw new AssertionError("Unsafe ID accepted"); } catch (IllegalArgumentException expected) { }
        } finally {
            try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(directory)) { for (Path file : files) Files.delete(file); }
            Files.delete(directory);
        }
        System.out.println("Passed FU read-only protocol, framing, closure, error and archive checks");
    }
}
