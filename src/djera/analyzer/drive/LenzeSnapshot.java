package djera.analyzer.drive;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One-shot, read-only GCI diagnostic connection. */
public final class LenzeSnapshot {
    private LenzeSnapshot() { }

    public static final class Parameter {
        public final String id, name, address;
        public final int code, subcode, count;
        public final boolean defaultSelected;
        Parameter(String profile, String name, int code, int subcode, int count, boolean selected) {
            this.code = code; this.subcode = subcode; this.count = count; this.name = name; this.defaultSelected = selected;
            this.id = code + ":" + subcode;
            this.address = ("9400-gci".equals(profile) ? String.format("C%05d/%d", code, subcode) : String.format("0x%04X:%03d", code, subcode))
                    + (count > 1 ? "…" + (subcode + count - 1) : "");
        }
    }

    public static List<Parameter> parameters(String profile) {
        List<Parameter> result = new ArrayList<>();
        if ("9400-gci".equals(profile)) {
            int[] codes = {51, 52, 53, 54, 61, 168, 183, 200, 99};
            String[] names = {"Actual speed", "Motor voltage", "DC-bus voltage", "Motor current", "Heatsink temperature", "Error number", "Device status", "Firmware product type", "Firmware version"};
            for (int i = 0; i < codes.length; i++) result.add(new Parameter(profile, names[i], codes[i], 0, 1, true));
            result.add(new Parameter(profile, "Firmware compilation date · drive", 201, 0, 1, true));
            for (int slot = 1; slot <= 2; slot++) {
                int base = slot == 1 ? 13900 : 14900;
                result.add(new Parameter(profile, "Firmware product type · MXI" + slot, base, 0, 1, false));
                result.add(new Parameter(profile, "Firmware compilation date · MXI" + slot, base + 1, 0, 1, false));
                result.add(new Parameter(profile, "Firmware version · MXI" + slot, base + 2, 0, 1, false));
            }
            String[] components = {"control card", "power section", "MXI1", "MXI2", "memory module", "safety module"};
            for (int i = 0; i < components.length; i++) {
                boolean selected = components[i].equals("control card");
                result.add(new Parameter(profile, "Hardware type · " + components[i], 203, i + 1, 1, selected));
                result.add(new Parameter(profile, "Serial number · " + components[i], 204, i + 1, 1, selected));
            }
            result.add(new Parameter(profile, "MAC address · PROFINET MXI1", 13003, 0, 1, true));
            result.add(new Parameter(profile, "MAC address · PROFINET MXI2", 14003, 0, 1, true));
        } else if ("i550-gci".equals(profile)) {
            int[] indices = {0x2DDD, 0x2B0E, 0x2D88, 0x2D89, 0x2D87, 0x6077, 0x2D4F, 0x603F};
            String[] names = {"Output frequency", "Frequency setpoint", "Motor current", "Motor voltage", "DC-bus voltage", "Actual torque", "Motor thermal utilisation", "Error code"};
            for (int i = 0; i < indices.length; i++) result.add(new Parameter(profile, names[i], indices[i], 0, 1, true));
            result.add(new Parameter(profile, "Product code", 0x2000, 1, 1, true));
            result.add(new Parameter(profile, "Serial number", 0x2000, 2, 1, true));
            result.add(new Parameter(profile, "Firmware version · control unit", 0x2000, 4, 1, true));
            result.add(new Parameter(profile, "Firmware type · control unit", 0x2000, 5, 1, true));
            result.add(new Parameter(profile, "Firmware version · power unit", 0x2000, 10, 1, true));
            result.add(new Parameter(profile, "Firmware type · power unit", 0x2000, 11, 1, true));
            result.add(new Parameter(profile, "Firmware version · module", 0x2000, 14, 1, true));
            result.add(new Parameter(profile, "Firmware version · network option", 0x2000, 15, 1, true));
            result.add(new Parameter(profile, "Firmware subtype · control unit", 0x2000, 17, 1, true));
            result.add(new Parameter(profile, "Manufacturer device name · interface dependent", 0x1008, 0, 1, false));
            result.add(new Parameter(profile, "Manufacturer hardware version · interface dependent", 0x1009, 0, 1, true));
            result.add(new Parameter(profile, "Manufacturer software version · interface dependent", 0x100A, 0, 1, false));
            result.add(new Parameter(profile, "MAC address · PROFINET", 0x2382, 5, 1, true));
            result.add(new Parameter(profile, "MAC address · EtherNet/IP", 0x23A2, 5, 1, true));
            result.add(new Parameter(profile, "CU type code", 0x2002, 4, 1, true));
            result.add(new Parameter(profile, "PU type code", 0x2002, 5, 1, true));
            result.add(new Parameter(profile, "CU serial number", 0x2002, 6, 1, true));
            result.add(new Parameter(profile, "PU serial number", 0x2002, 7, 1, true));
        } else throw new IllegalArgumentException("Select i550 GCI or 9400 GCI");
        return result;
    }

    private static List<Parameter> selectedParameters(Request request) {
        List<Parameter> catalog = parameters(request.profile);
        if (request.parameters == null) {
            catalog.removeIf(parameter -> !parameter.defaultSelected); return catalog;
        }
        if (request.parameters.isEmpty() || request.parameters.size() > catalog.size()) throw new IllegalArgumentException("Select at least one parameter");
        List<Parameter> selected = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String id : request.parameters) {
            Parameter match = null;
            for (Parameter parameter : catalog) if (parameter.id.equals(id)) match = parameter;
            if (match == null || !seen.add(id)) throw new IllegalArgumentException("Invalid or duplicate parameter: " + id);
            selected.add(match);
        }
        return selected;
    }

    public static final class Request {
        public String ip;
        public String profile;
        public String requestId;
        public List<String> parameters;

        public void validate() {
            if (ip == null || !ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) throw new IllegalArgumentException("A drive IPv4 address is required");
            for (String part : ip.split("\\.")) if (Integer.parseInt(part) > 255) throw new IllegalArgumentException("Invalid drive IPv4 address");
            selectedParameters(this);
            if (requestId == null || requestId.isEmpty() || requestId.length() > 100) throw new IllegalArgumentException("requestId is required");
        }
    }

    /** Shared HTTP/WebSocket capture, including identical archive metadata and errors. */
    public static Map<String, Object> capture(Request request) {
        Map<String, Object> result = read(request);
        try {
            new FuSnapshotArchive(Paths.get(System.getProperty("iba.fuSnapshotDirectory", "fu-snapshots"))).save(result);
        } catch (IOException error) {
            result.put("archiveError", "Snapshot could not be saved: " + error.getMessage());
        }
        return result;
    }

    public static Map<String, Object> read(Request request) {
        return read(request, 9410);
    }

    static Map<String, Object> read(Request request, int port) {
        request.validate();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requestId", request.requestId);
        result.put("ip", request.ip);
        result.put("profile", request.profile);
        List<Parameter> selected = selectedParameters(request);
        result.put("parameters", selected);
        result.put("startedAt", System.currentTimeMillis());
        result.put("modelVerified", false);
        List<Map<String, Object>> values = new ArrayList<>();
        result.put("values", values);
        result.put("port", port);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(request.ip, port), 2500);
            socket.setSoTimeout(2500);
            readGci(socket, selected, values);
            result.put("ok", values.stream().anyMatch(value -> !value.containsKey("error")));
        } catch (IOException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        result.put("completedAt", System.currentTimeMillis());
        result.put("note", "One-shot reads; values may span drive cycles. Profile is selected, not auto-detected. Raw values are retained for firmware/scaling verification.");
        return result;
    }

    private static void readGci(Socket socket, List<Parameter> parameters, List<Map<String, Object>> values) throws IOException {
        // Service 0x82: 9400 uses C-codes; i-series uses object indices in the same P1 field.
        long deadline = System.nanoTime() + 12000000000L;
        DataInputStream input = new DataInputStream(socket.getInputStream());
        int transaction = 0;
        for (Parameter parameter : parameters) {
            List<Map<String, Object>> parts = new ArrayList<>();
            for (int offset = 0; offset < parameter.count; offset++) {
                if (Thread.currentThread().isInterrupted() || System.nanoTime() >= deadline) throw new IOException("Drive snapshot deadline exceeded");
                parts.add(readGciParameter(socket, input, parameter, parameter.subcode + offset, transaction++));
            }
            if (parameter.count == 1) values.add(parts.get(0));
            else {
                Map<String, Object> value = row(parameter.name, parameter.address, parts);
                byte[] mac = new byte[6]; boolean valid = true;
                for (int i = 0; i < parts.size(); i++) {
                    Object raw = parts.get(i).get("raw");
                    if (parts.get(i).containsKey("error") || !(raw instanceof Number) || ((Number) raw).longValue() < 0 || ((Number) raw).longValue() > 255) valid = false;
                    else mac[i] = ((Number) raw).byteValue();
                }
                if (valid) { value.put("value", macAddress(mac)); value.put("unit", "MAC"); }
                else value.put("error", "MAC address unavailable for this interface; inspect raw parameter results");
                if (valid) value.put("rawHex", hex(mac)); values.add(value);
            }
        }
    }

    private static Map<String, Object> readGciParameter(Socket socket, DataInputStream input, Parameter parameter, int subcode, int transaction) throws IOException {
            byte[] request = new byte[28];
            request[0] = 1; request[1] = (byte) 0x82; request[3] = (byte) transaction; request[4] = 20;
            request[12] = (byte) parameter.code; request[13] = (byte) (parameter.code >> 8);
            request[16] = (byte) subcode; request[17] = (byte) (subcode >> 8);
            socket.getOutputStream().write(request);
            byte[] header = new byte[8]; input.readFully(header);
            int length = unsigned16(header, 4, true);
            if (header[0] != 1 || (header[1] & 255) != 0x82 || (header[2] & 255) != 0x80 || (header[3] & 255) != transaction || length < 20 || length > 1024)
                throw new IOException("Invalid GCI read response header");
            byte[] body = new byte[length]; input.readFully(body);
            if ((body[2] & 255) == 10 || (body[2] & 255) == 11) {
                int characters = body[11] & 255;
                if (body.length < 20 + characters) {
                    int previousLength = body.length; body = Arrays.copyOf(body, 20 + characters);
                    input.readFully(body, previousLength, body.length - previousLength);
                }
            }
            if (unsigned16(body, 4, true) != parameter.code || unsigned16(body, 8, true) != subcode) throw new IOException("GCI parameter response mismatch");
            Map<String, Object> value = row(parameter.name, parameter.address, null);
            value.put("rawHex", hex(body));
            int error = unsigned16(body, 0, true);
            if (error != 0) value.put("error", String.format("GCI error 0x%04X", error) + (error == 0x840E ? ": unknown parameter (not exposed by this device/interface)" : ""));
            else {
                int type = body[2] & 255; value.put("dataType", type);
                Object raw = decodeGci(type, body);
                value.put("raw", raw); value.put("value", raw);
                // Engineering scaling varies by code/firmware; expose native values explicitly.
                value.put("unit", "native");
                if (parameter.name.startsWith("MAC address") && parameter.count == 1) {
                    if (type == 11 && body.length == 26) {
                        value.put("value", macAddress(Arrays.copyOfRange(body, 20, 26))); value.put("unit", "MAC");
                    } else {
                        value.remove("value"); value.remove("unit");
                        value.put("error", "Expected a six-byte MAC OCTET_STRING; inspect raw response");
                    }
                }
            }
            return value;
    }

    private static String macAddress(byte[] bytes) {
        StringBuilder value = new StringBuilder();
        for (byte octet : bytes) { if (value.length() > 0) value.append(':'); value.append(String.format("%02X", octet & 255)); }
        return value.toString();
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
                if (count == 0) count = body.length - 20;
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
