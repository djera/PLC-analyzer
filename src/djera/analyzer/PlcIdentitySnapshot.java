package djera.analyzer;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One-shot, read-only classic-S7 "Read SZL" diagnostic connection for CPU identification
 * (order number/MLFB, version, serial number). Separate from the live S7Comm+ monitoring
 * connection in PLCS7PlusConn - opens its own short-lived socket, same pattern as
 * djera.analyzer.drive.LenzeSnapshot for Lenze drives.
 *
 * Draft: the classic S7 header/SZL byte layout below is assembled from Siemens/Wireshark
 * documentation (SZL-ID 0x0011 index 0x0001 verified against Wireshark dissector source;
 * 0x001C index 0x0005 "serial number of the module" confirmed by name, record length not
 * independently verified). Not yet confirmed against a live PLC. Raw response bytes are
 * always retained so a wrong offset is visible and fixable, not silently wrong.
 */
public final class PlcIdentitySnapshot {
    private PlcIdentitySnapshot() { }

    private static final Object[][] TSAP_CANDIDATES = {
        {"PG, rack 0 slot 1", new byte[] {0x01, 0x00}, new byte[] {0x03, 0x01}},
        {"PG, rack 0 slot 2", new byte[] {0x01, 0x00}, new byte[] {0x03, 0x02}},
        {"PG, rack 0 slot 0", new byte[] {0x01, 0x00}, new byte[] {0x03, 0x00}},
        {"Engineering-station TSAP (known to be in use by live monitoring)", "\0\0".getBytes(StandardCharsets.UTF_8), "SIMATIC-ROOT-ES".getBytes(StandardCharsets.UTF_8)}
    };

    public static Map<String, Object> read(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        result.put("startedAt", System.currentTimeMillis());
        List<Map<String, Object>> attempts = new ArrayList<>();
        result.put("tsapAttempts", attempts);
        List<Map<String, Object>> values = new ArrayList<>();
        result.put("values", values);
        byte[] winningSrcTsap = null;
        byte[] winningDstTsap = null;
        for (Object[] candidate : TSAP_CANDIDATES) {
            String label = (String) candidate[0];
            byte[] srcTsap = (byte[]) candidate[1];
            byte[] dstTsap = (byte[]) candidate[2];
            Map<String, Object> attempt = new LinkedHashMap<>();
            attempt.put("tsap", label);
            attempts.add(attempt);
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(ip, 102), 2500);
                socket.setSoTimeout(2500);
                DataInputStream input = new DataInputStream(socket.getInputStream());

                byte[] cr = Cotp.connectionRequest(0x0000, 0x0001, Cotp.TPDU_SIZE_1024, srcTsap, dstTsap);
                socket.getOutputStream().write(cr);
                byte[] cc = readTpkt(input);
                if (cc.length < 6 || (cc[5] & 0xf0) != 0xd0) throw new IOException("COTP connection refused: " + hex(cc));

                byte[] setupRequest = classicS7Packet(0x01, 1, new byte[] {(byte) 0xF0, 0x00, 0x00, 0x01, 0x00, 0x01, 0x01, (byte) 0xE0}, null);
                socket.getOutputStream().write(setupRequest);
                byte[] setupResponse = readTpkt(input);
                attempt.put("setupResponseHex", hex(setupResponse));
                if (!isS7(setupResponse) || (setupResponse[8] & 255) != 0x03)
                    throw new IOException("Setup Communication rejected: " + hex(setupResponse));

                attempt.put("connectionOk", true);
                winningSrcTsap = srcTsap;
                winningDstTsap = dstTsap;
            } catch (IOException e) {
                attempt.put("connectionOk", false);
                attempt.put("error", e.getMessage());
            }
            if (winningSrcTsap != null) break;
        }
        if (winningSrcTsap != null) {
            List<Map<String, Object>> szlAttempts = new ArrayList<>();
            result.put("szlRequestVariants", szlAttempts);
            // The SZL request itself gets a TCP reset rather than a protocol error, so the exact
            // Userdata data-block encoding is still unconfirmed; try the plausible variants.
            Object[][] dataVariants = {
                {"return_code=0x00, transport_size=0x09 (octet string)", new byte[] {0x00, 0x09}},
                {"return_code=0x00, transport_size=0x00", new byte[] {0x00, 0x00}},
                {"return_code=0xFF, transport_size=0x09", new byte[] {(byte) 0xFF, 0x09}}
            };
            for (Object[] variant : dataVariants) {
                Map<String, Object> szlAttempt = new LinkedHashMap<>();
                szlAttempt.put("variant", variant[0]);
                szlAttempts.add(szlAttempt);
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(ip, 102), 2500);
                    socket.setSoTimeout(2500);
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    byte[] cr = Cotp.connectionRequest(0x0000, 0x0001, Cotp.TPDU_SIZE_1024, winningSrcTsap, winningDstTsap);
                    socket.getOutputStream().write(cr);
                    readTpkt(input);
                    byte[] setupRequest = classicS7Packet(0x01, 1, new byte[] {(byte) 0xF0, 0x00, 0x00, 0x01, 0x00, 0x01, 0x01, (byte) 0xE0}, null);
                    socket.getOutputStream().write(setupRequest);
                    readTpkt(input);

                    byte[] szl0011 = szlRequest(2, 0x0011, 0x0001, (byte[]) variant[1]);
                    socket.getOutputStream().write(szl0011);
                    byte[] response0011 = readTpkt(input);
                    Map<String, Object> decoded = decodeSzlRecords("Module identification (SZL 0x0011/0x0001)", response0011, PlcIdentitySnapshot::decodeModuleIdentification);
                    szlAttempt.put("result", decoded);
                    if (!decoded.containsKey("error")) {
                        values.add(decoded);
                        byte[] szl001c = szlRequest(3, 0x001C, 0x0005, (byte[]) variant[1]);
                        socket.getOutputStream().write(szl001c);
                        byte[] response001c = readTpkt(input);
                        values.add(decodeSzlRecords("Serial number of the module (SZL 0x001C/0x0005)", response001c, PlcIdentitySnapshot::decodeAsciiRecord));
                        break;
                    }
                } catch (IOException e) {
                    szlAttempt.put("error", e.getMessage());
                }
            }
        }
        result.put("ok", !values.isEmpty() && values.stream().noneMatch(value -> value.containsKey("error")));
        result.put("completedAt", System.currentTimeMillis());
        result.put("note", "Draft classic-S7 Read-SZL implementation, not yet verified against live hardware. Raw bytes retained for verification.");
        return result;
    }

    /** Reads one TPKT-framed packet (4-byte header 03 00 <u16 total length>, including itself). */
    private static byte[] readTpkt(DataInputStream input) throws IOException {
        byte[] header = new byte[4];
        input.readFully(header);
        if (header[0] != 0x03 || header[1] != 0x00) throw new IOException("Invalid TPKT header: " + hex(header));
        int length = ((header[2] & 255) << 8) | (header[3] & 255);
        if (length < 4 || length > 8192) throw new IOException("Invalid TPKT length " + length);
        byte[] body = new byte[length - 4];
        input.readFully(body);
        byte[] whole = new byte[length];
        System.arraycopy(header, 0, whole, 0, 4);
        System.arraycopy(body, 0, whole, 4, body.length);
        return whole;
    }

    /** TPKT + COTP DATA header (LI=2, DT=0xF0, TPDU-nr 0 / EOT) + classic S7 header, wrapping a Job (rosctr 0x01) or Userdata (rosctr 0x07) request. */
    private static byte[] classicS7Packet(int rosctr, int pduRef, byte[] parameter, byte[] data) {
        int paramLen = parameter == null ? 0 : parameter.length;
        int dataLen = data == null ? 0 : data.length;
        WireWriter s7 = new WireWriter().u8(0x32).u8(rosctr).u16(0).u16(pduRef).u16(paramLen).u16(dataLen);
        if (parameter != null) s7.bytes(parameter);
        if (data != null) s7.bytes(data);
        byte[] s7Bytes = s7.toByteArray();
        WireWriter cotp = new WireWriter().u8(0x02).u8(0xF0).u8(0x80).bytes(s7Bytes);
        byte[] cotpBytes = cotp.toByteArray();
        int total = 4 + cotpBytes.length;
        return new WireWriter().u8(0x03).u8(0x00).u16(total).bytes(cotpBytes).toByteArray();
    }

    /** Read-SZL is a Userdata (rosctr 0x07) request; same parameter head on both directions, distinguished by the type/funcgroup byte. */
    private static byte[] szlRequest(int pduRef, int szlId, int szlIndex, byte[] returnCodeAndTransportSize) {
        byte[] parameter = {0x00, 0x01, 0x12, 0x04, 0x44, 0x01, (byte) pduRef, 0x00};
        byte[] data = new WireWriter().bytes(returnCodeAndTransportSize).u16(4).u16(szlId).u16(szlIndex).toByteArray();
        return classicS7Packet(0x07, pduRef, parameter, data);
    }

    private static boolean isS7(byte[] packet) {
        return packet.length > 8 && packet[7] == 0x32;
    }

    /**
     * Userdata response data block: return_code(1) transport_size(1) length(2) SZL-ID(2) SZL-index(2)
     * partial_list_length(2) partial_list_count(2), then that many fixed-length records.
     */
    private static Map<String, Object> decodeSzlRecords(String name, byte[] packet, java.util.function.BiFunction<byte[], Integer, Map<String, Object>> recordDecoder) {
        try {
            if (!isS7(packet)) throw new IOException("Not an S7 response");
            int headerStart = 7; // COTP DATA header is 3 bytes after the 4-byte TPKT header
            int s7ParamLen = u16(packet, headerStart + 6);
            int dataStart = headerStart + 10 + s7ParamLen;
            int returnCode = packet[dataStart] & 255;
            if (returnCode != 0xFF && returnCode != 0x00) throw new IOException(String.format("SZL read error 0x%02X", returnCode));
            int szlIdEcho = u16(packet, dataStart + 4);
            int recordLength = u16(packet, dataStart + 8);
            int recordCount = u16(packet, dataStart + 10);
            if (recordLength <= 0 || recordLength > 256 || recordCount < 0 || recordCount > 64)
                throw new IOException("Implausible SZL record size/count (length=" + recordLength + ", count=" + recordCount + ") - byte layout needs correction, see rawHex");
            List<Object> records = new ArrayList<>();
            int recordStart = dataStart + 12;
            for (int i = 0; i < recordCount; i++) {
                records.add(recordDecoder.apply(packet, recordStart + i * recordLength));
            }
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("name", name);
            value.put("szlId", String.format("0x%04X", szlIdEcho));
            value.put("recordLength", recordLength);
            value.put("recordCount", recordCount);
            value.put("records", records);
            value.put("rawHex", hex(packet));
            return value;
        } catch (IOException | RuntimeException e) {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("name", name);
            value.put("error", e.getMessage());
            value.put("rawHex", hex(packet));
            return value;
        }
    }

    /** SZL 0x0011 index 0x0001: 2-byte index, 20-byte ASCII MLFB, 2-byte module type, 2-byte version, 2-byte PG-file release. */
    private static Map<String, Object> decodeModuleIdentification(byte[] packet, int offset) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("index", u16(packet, offset));
        record.put("orderNumber", ascii(packet, offset + 2, 20));
        record.put("moduleTypeId", u16(packet, offset + 22));
        record.put("version", u16(packet, offset + 24));
        record.put("pgFileRelease", u16(packet, offset + 26));
        return record;
    }

    private static Map<String, Object> decodeAsciiRecord(byte[] packet, int offset) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("text", ascii(packet, offset, Math.min(32, packet.length - offset)).trim());
        return record;
    }

    private static String ascii(byte[] data, int offset, int length) {
        if (offset < 0 || length < 0 || offset + length > data.length) return "";
        return new String(data, offset, length, StandardCharsets.US_ASCII).replace("\u0000", " ").trim();
    }

    private static int u16(byte[] data, int offset) {
        return ((data[offset] & 255) << 8) | (data[offset + 1] & 255);
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte value : bytes) result.append(String.format("%02X ", value & 255));
        return result.toString().trim();
    }
}
