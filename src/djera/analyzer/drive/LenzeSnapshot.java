package djera.analyzer.drive;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One-shot, read-only Modbus TCP or GCI diagnostic connection. */
public final class LenzeSnapshot {
    private LenzeSnapshot() { }

    public static final class Request {
        public String ip;
        public String profile;
        public String requestId;
        public int unitId = 1;

        public void validate() {
            if (ip == null || !ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new IllegalArgumentException("A drive IPv4 address is required");
            for (String part : ip.split("\\.")) if (Integer.parseInt(part) > 255) throw new IllegalArgumentException("Invalid drive IPv4 address");
            if (!"i550-modbus".equals(profile) && !"9400-gci".equals(profile)) throw new IllegalArgumentException("Select i550 Modbus TCP or 9400 GCI");
            if (unitId < 0 || unitId > 255) throw new IllegalArgumentException("Modbus unit ID must be 0–255");
            if (requestId == null || requestId.isEmpty() || requestId.length() > 100) throw new IllegalArgumentException("requestId is required");
        }
    }

    public static Map<String, Object> read(Request request) {
        return read(request, "i550-modbus".equals(request.profile) ? 502 : 9410);
    }

    static Map<String, Object> read(Request request, int port) {
        request.validate();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requestId", request.requestId);
        result.put("ip", request.ip);
        result.put("profile", request.profile);
        result.put("startedAt", System.currentTimeMillis());
        result.put("modelVerified", false);
        List<Map<String, Object>> values = new ArrayList<>();
        result.put("values", values);
        result.put("port", port);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(request.ip, port), 2500);
            socket.setSoTimeout(2500);
            if ("i550-modbus".equals(request.profile)) readModbus(socket, request.unitId, values);
            else readGci(socket, values);
            result.put("ok", values.stream().anyMatch(value -> !value.containsKey("error")));
        } catch (IOException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        result.put("completedAt", System.currentTimeMillis());
        result.put("note", "One-shot reads; values may span drive cycles. Profile is selected, not auto-detected. Raw values are retained for firmware/scaling verification.");
        return result;
    }

    private static void readModbus(Socket socket, int unit, List<Map<String, Object>> values) throws IOException {
        // FC03, register 42001 -> zero-based holding-register offset 2000; 13 words.
        byte[] request = {0, 1, 0, 0, 0, 6, (byte) unit, 3, 7, (byte) 208, 0, 13};
        socket.getOutputStream().write(request);
        DataInputStream input = new DataInputStream(socket.getInputStream());
        byte[] header = new byte[7]; input.readFully(header);
        int length = unsigned16(header, 4, false);
        if (unsigned16(header, 0, false) != 1 || unsigned16(header, 2, false) != 0 || (header[6] & 255) != unit || length < 3 || length > 254)
            throw new IOException("Invalid Modbus response header");
        byte[] body = new byte[length - 1]; input.readFully(body);
        if ((body[0] & 255) == 131) throw new IOException("Modbus exception " + (body[1] & 255));
        if (body.length != 28 || body[0] != 3 || (body[1] & 255) != 26) throw new IOException("Invalid Modbus register response");
        String[] names = {"AC drive status word", "Output frequency", "Error code", "Drive status", "Motor voltage (raw)", "Motor current (raw)",
            "Current actual value (raw)", "Apparent power high word", "Apparent power low word", "Actual value (raw)", "DC-bus voltage (raw)", "Digital inputs", "Torque actual value (raw)"};
        for (int i = 0; i < names.length; i++) {
            int raw = unsigned16(body, 2 + i * 2, false);
            Map<String, Object> value = row(names[i], "HR" + (42001 + i), raw);
            if (i == 1) { value.put("value", raw / 100.0); value.put("unit", "Hz"); }
            else value.put("value", raw);
            value.put("rawHex", String.format("%04X", raw));
            values.add(value);
        }
    }

    private static void readGci(Socket socket, List<Map<String, Object>> values) throws IOException {
        // E94AYCEN read-parameter service 0x82; never send service 0x83 (write).
        int[] codes = {51, 52, 53, 54, 61, 168, 183, 200};
        String[] names = {"Actual speed", "Motor voltage", "DC-bus voltage", "Motor current", "Heatsink temperature", "Error number", "Device status", "Product type"};
        long deadline = System.nanoTime() + 12000000000L;
        DataInputStream input = new DataInputStream(socket.getInputStream());
        for (int i = 0; i < codes.length; i++) {
            if (Thread.currentThread().isInterrupted() || System.nanoTime() >= deadline) throw new IOException("Drive snapshot deadline exceeded");
            byte[] request = new byte[28];
            request[0] = 1; request[1] = (byte) 0x82; request[3] = (byte) i; request[4] = 20;
            request[12] = (byte) codes[i]; request[13] = (byte) (codes[i] >> 8);
            socket.getOutputStream().write(request);
            byte[] header = new byte[8]; input.readFully(header);
            int length = unsigned16(header, 4, true);
            if (header[0] != 1 || (header[1] & 255) != 0x82 || (header[2] & 255) != 0x80 || (header[3] & 255) != i || length < 20 || length > 1024)
                throw new IOException("Invalid GCI read response header");
            byte[] body = new byte[length]; input.readFully(body);
            if ((body[2] & 255) == 10 || (body[2] & 255) == 11) {
                int characters = body[11] & 255;
                if (body.length < 20 + characters) {
                    int previousLength = body.length; body = Arrays.copyOf(body, 20 + characters);
                    input.readFully(body, previousLength, body.length - previousLength);
                }
            }
            if (unsigned16(body, 4, true) != codes[i] || unsigned16(body, 8, true) != 0) throw new IOException("GCI parameter response mismatch");
            Map<String, Object> value = row(names[i], String.format("C%05d/0", codes[i]), null);
            value.put("rawHex", hex(body));
            int error = unsigned16(body, 0, true);
            if (error != 0) value.put("error", String.format("GCI error 0x%04X", error));
            else {
                int type = body[2] & 255; value.put("dataType", type);
                Object raw = decodeGci(type, body);
                value.put("raw", raw); value.put("value", raw);
                // Engineering scaling varies by code/firmware; expose native values explicitly.
                value.put("unit", "native");
            }
            values.add(value);
        }
    }

    private static Object decodeGci(int type, byte[] body) {
        ByteBuffer buffer = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
        switch (type) {
            case 1: return (int) body[12];
            case 2: return (int) buffer.getShort(12);
            case 3: return buffer.getInt(12);
            case 4: return Long.toString(buffer.getLong(12));
            case 5: case 12: return body[12] & 255;
            case 6: case 13: return buffer.getShort(12) & 65535;
            case 7: case 14: return Integer.toUnsignedLong(buffer.getInt(12));
            case 8: return Long.toUnsignedString(buffer.getLong(12));
            case 9: float number = buffer.getFloat(12); return Float.isFinite(number) ? number : "UNKNOWN";
            case 10:
                int count = body[11] & 255;
                return count <= body.length - 20 ? new String(body, 20, count, StandardCharsets.ISO_8859_1).replace("\u0000", "") : "UNKNOWN";
            default: return hex(Arrays.copyOfRange(body, 12, body.length));
        }
    }

    private static int unsigned16(byte[] bytes, int offset, boolean littleEndian) {
        return littleEndian ? (bytes[offset] & 255) | (bytes[offset + 1] & 255) << 8 : (bytes[offset] & 255) << 8 | (bytes[offset + 1] & 255);
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte value : bytes) result.append(String.format("%02X", value & 255));
        return result.toString();
    }

    private static Map<String, Object> row(String name, String address, Object raw) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("name", name); value.put("address", address); value.put("raw", raw);
        value.put("readAt", System.currentTimeMillis());
        return value;
    }
}
