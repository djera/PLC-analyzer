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
 * (order number/MLFB, version) and component serial numbers. Separate from the live S7Comm+
 * monitoring connection in PLCS7PlusConn - opens its own short-lived socket, same pattern as
 * djera.analyzer.drive.LenzeSnapshot for Lenze drives.
 *
 * Byte layout confirmed against a real S7-1500 (moelven 10.10.11.10) via a Wireshark capture
 * of python-snap7's get_cpu_info()/get_order_code(), not guessed: TSAP {01 00}/{01 01} (the
 * "PG" resource - a different TSAP passes Setup Communication but gets the SZL request reset,
 * presumably a resource without diagnostic access), the Userdata parameter block's type/
 * funcgroup/subfunction/sequence bytes, and that a request always asks for SZL index 0x0000
 * (the whole list), picking the wanted record out of the response afterward.
 */
public final class PlcIdentitySnapshot {
    private PlcIdentitySnapshot() { }

    private static final byte[] SRC_TSAP = {0x01, 0x00};
    private static final byte[] DST_TSAP = {0x01, 0x01};

    public static Map<String, Object> read(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        result.put("startedAt", System.currentTimeMillis());
        List<Map<String, Object>> values = new ArrayList<>();
        result.put("values", values);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, 102), 2500);
            socket.setSoTimeout(2500);
            DataInputStream input = new DataInputStream(socket.getInputStream());

            byte[] cr = Cotp.connectionRequest(0x0000, 0x0001, Cotp.TPDU_SIZE_1024, SRC_TSAP, DST_TSAP);
            socket.getOutputStream().write(cr);
            byte[] cc = readTpkt(input);
            if (cc.length < 6 || (cc[5] & 0xf0) != 0xd0) throw new IOException("COTP connection refused: " + hex(cc));

            byte[] setupRequest = classicS7Packet(0x01, 0, new byte[] {(byte) 0xF0, 0x00, 0x00, 0x01, 0x00, 0x01, 0x01, (byte) 0xE0}, null);
            socket.getOutputStream().write(setupRequest);
            byte[] setupResponse = readTpkt(input);
            if (!isS7(setupResponse) || (setupResponse[8] & 255) != 0x03)
                throw new IOException("Setup Communication rejected: " + hex(setupResponse));

            byte[] response0011 = requestSzl(socket, input, 1, 0x0011);
            Map<String, Object> cpuModule = decodeSzlRecords("Module identification (SZL 0x0011)", response0011, 28, PlcIdentitySnapshot::decodeModuleIdentification);
            values.add(cpuModule);

            byte[] response001c = requestSzl(socket, input, 2, 0x001C);
            Map<String, Object> component = decodeSzlRecords("Component identification (SZL 0x001C)", response001c, 34, PlcIdentitySnapshot::decodeComponentField);
            values.add(component);

            byte[] response0000 = requestSzl(socket, input, 3, 0x0000);
            values.add(decodeAvailableSzlIds("List of supported SZL-IDs (SZL 0x0000)", response0000));

            // Exploratory: confirmed-supported IDs beyond 0x0011/0x001C, record format not yet known.
            for (int szlId : new int[] {0x0024, 0x0074, 0x0131}) {
                byte[] response = requestSzl(socket, input, 4 + szlId, szlId);
                values.add(decodeAvailableSzlIds(String.format("Exploratory SZL 0x%04X", szlId), response));
            }

            result.put("ok", values.stream().noneMatch(value -> value.containsKey("error")));
        } catch (IOException e) {
            result.put("ok", false);
            result.put("error", e.getMessage());
        }
        result.put("completedAt", System.currentTimeMillis());
        return result;
    }

    private static byte[] requestSzl(Socket socket, DataInputStream input, int pduRef, int szlId) throws IOException {
        byte[] parameter = {0x00, 0x01, 0x12, 0x04, 0x11, 0x44, 0x01, 0x00};
        byte[] data = new WireWriter().u8(0xFF).u8(0x09).u16(4).u16(szlId).u16(0x0000).toByteArray();
        socket.getOutputStream().write(classicS7Packet(0x07, pduRef, parameter, data));
        return readTpkt(input);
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

    private static boolean isS7(byte[] packet) {
        return packet.length > 8 && packet[7] == 0x32;
    }

    /**
     * Userdata response: 3-byte parameter head + 1-byte parameter length + that many parameter
     * bytes, then the data block: return_code(1) transport_size(1) length(2) SZL-ID(2)
     * SZL-index(2) partial_list_length(2) partial_list_count(2), then that many fixed-length records.
     */
    private static Map<String, Object> decodeSzlRecords(String name, byte[] packet, int expectedRecordLength, java.util.function.BiFunction<byte[], Integer, Map<String, Object>> recordDecoder) {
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
            if (recordLength != expectedRecordLength || recordCount < 0 || recordCount > 64)
                throw new IOException("Unexpected SZL record size/count (length=" + recordLength + ", expected=" + expectedRecordLength + ", count=" + recordCount + ")");
            List<Object> records = new ArrayList<>();
            int recordStart = dataStart + 12;
            for (int i = 0; i < recordCount; i++) {
                records.add(recordDecoder.apply(packet, recordStart + i * recordLength));
            }
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("name", name);
            value.put("szlId", String.format("0x%04X", szlIdEcho));
            value.put("recordCount", recordCount);
            value.put("records", records);
            return value;
        } catch (IOException | RuntimeException e) {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("name", name);
            value.put("error", e.getMessage());
            value.put("rawHex", hex(packet));
            return value;
        }
    }

    /**
     * SZL 0x0000: the CPU's own list of which SZL-IDs it supports, reported here with the full raw
     * data bytes regardless of what record stride we guess, since this is exploratory - we don't yet
     * know the confirmed record format the way we do for 0x0011/0x001C.
     */
    private static Map<String, Object> decodeAvailableSzlIds(String name, byte[] packet) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("name", name);
        try {
            if (!isS7(packet)) throw new IOException("Not an S7 response");
            int headerStart = 7;
            int s7ParamLen = u16(packet, headerStart + 6);
            int dataStart = headerStart + 10 + s7ParamLen;
            int returnCode = packet[dataStart] & 255;
            if (returnCode != 0xFF && returnCode != 0x00) throw new IOException(String.format("SZL read error 0x%02X", returnCode));
            int recordLength = u16(packet, dataStart + 8);
            int recordCount = u16(packet, dataStart + 10);
            value.put("recordLength", recordLength);
            value.put("recordCount", recordCount);
            int recordStart = dataStart + 12;
            List<String> idsAsIfFourByteRecords = new ArrayList<>();
            for (int offset = recordStart; offset + 4 <= packet.length; offset += 4) {
                idsAsIfFourByteRecords.add(String.format("id=0x%04X flags=0x%04X", u16(packet, offset), u16(packet, offset + 2)));
            }
            value.put("ifFourByteRecords", idsAsIfFourByteRecords);
            value.put("dataHex", hex(java.util.Arrays.copyOfRange(packet, dataStart, packet.length)));
        } catch (IOException | RuntimeException e) {
            value.put("error", e.getMessage());
            value.put("rawHex", hex(packet));
        }
        return value;
    }

    /** SZL 0x0011 index 0x0001: 2-byte index, 20-byte ASCII MLFB/order number, 2-byte module type, 2-byte version, 2-byte PG-file release. */
    private static Map<String, Object> decodeModuleIdentification(byte[] packet, int offset) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("index", u16(packet, offset));
        record.put("orderNumber", ascii(packet, offset + 2, 20));
        record.put("moduleTypeId", u16(packet, offset + 22));
        record.put("version", u16(packet, offset + 24));
        record.put("pgFileRelease", u16(packet, offset + 26));
        return record;
    }

    /** SZL 0x001C: 2-byte index, 32-byte ASCII field. Index meanings per Siemens: 0x0001 PLC name, 0x0002 module name, 0x0003 plant designation, 0x0004 copyright, 0x0005 serial number of the module, 0x0007 module type name, 0x0008 memory-card serial, 0x000b location designation. */
    private static Map<String, Object> decodeComponentField(byte[] packet, int offset) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("index", u16(packet, offset));
        record.put("text", ascii(packet, offset + 2, 32));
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
