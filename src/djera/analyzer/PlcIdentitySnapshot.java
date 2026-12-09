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

    /** I&M0 record number per Siemens' SZL-Lists-with-PROFINET/PROFIBUS compendium, table 2-6. */
    private static final int RECORD_IM0 = 0xAFF0;

    public static Map<String, Object> read(String ip) {
        return read(ip, null);
    }

    /** With hardwareId given, also reads that PROFINET module's I&M0 data record (vendor/order/serial/revision) through this CPU. */
    public static Map<String, Object> read(String ip, Integer hardwareId) {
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

            if (hardwareId == null) {
                byte[] response0011 = requestSzl(socket, input, 1, 0x0011);
                values.add(decodeSzlRecords("Module identification (SZL 0x0011)", response0011, 28, PlcIdentitySnapshot::decodeModuleIdentification));

                byte[] response001c = requestSzl(socket, input, 2, 0x001C);
                values.add(decodeSzlRecords("Component identification (SZL 0x001C)", response001c, 34, PlcIdentitySnapshot::decodeComponentField));
            } else {
                byte[] imResponse = requestDataRecord(socket, input, 1, hardwareId, RECORD_IM0, 240);
                values.add(decodeImRecord(String.format("I&M0 (hardware ID %d)", hardwareId), imResponse));
            }

            result.put("ok", values.stream().noneMatch(value -> value.containsKey("error")));
        } catch (IOException e) {
            result.put("ok", false);
            result.put("error", e.getMessage());
        }
        result.put("completedAt", System.currentTimeMillis());
        return result;
    }

    /**
     * Classic S7 "Read Var" (function 0x04) with one item addressed to a PROFINET/PROFIBUS data
     * record - not a separate S7 function, just the normal S7ANY item with area=DATARECORD (0x01),
     * reinterpreting the usual length/DB-number/address slots as MLEN/INDEX(record number)/ID
     * (module hardware ID). Confirmed against Wireshark's s7comm dissector source (s7comm_syntaxid_s7any).
     */
    private static byte[] requestDataRecord(Socket socket, DataInputStream input, int pduRef, int hardwareId, int recordNumber, int maxLen) throws IOException {
        byte[] item = new WireWriter()
            .u8(0x12).u8(0x0A).u8(0x10) // variable-specification type, length=10, syntax ID S7ANY
            .u8(0x02) // transport size: BYTE
            .u16(maxLen) // MLEN
            .u16(recordNumber) // INDEX
            .u8(0x01) // area: DATARECORD
            .u8((hardwareId >> 16) & 0xFF).u8((hardwareId >> 8) & 0xFF).u8(hardwareId & 0xFF) // ID, 3 bytes big-endian
            .toByteArray();
        byte[] parameter = new WireWriter().u8(0x04).u8(0x01).bytes(item).toByteArray();
        socket.getOutputStream().write(classicS7Packet(0x01, pduRef, parameter, null));
        return readTpkt(input);
    }

    /**
     * I&M0 is a fixed PROFINET-standard (not Siemens-specific) 54-byte record: VendorID(2) OrderID(20)
     * SerialNumber(16) HardwareRevision(2) SoftwareRevision(4, same [prefix-char][major][minor][patch]
     * shape already confirmed for Siemens firmware strings) RevisionCounter(2) ProfileID(2)
     * ProfileSpecificType(2) Version(2) Supported(2). Response is a plain Read-Var Ack_Data (not
     * Userdata), so its common header includes the 2-byte error_class/error_code the Userdata-based
     * SZL responses don't have.
     */
    private static Map<String, Object> decodeImRecord(String name, byte[] packet) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("name", name);
        try {
            if (!isS7(packet)) throw new IOException("Not an S7 response");
            int headerStart = 7;
            int s7ParamLen = u16(packet, headerStart + 6);
            int dataStart = headerStart + 12 + s7ParamLen; // +12: common header plus error_class/error_code
            int returnCode = packet[dataStart] & 255;
            if (returnCode != 0xFF) throw new IOException(String.format("Read Record error 0x%02X", returnCode));
            int recordStart = dataStart + 4; // item header: return_code(1) transport_size(1) length(2)
            if (recordStart + 54 > packet.length) throw new IOException("Response shorter than one I&M0 record");
            value.put("vendorId", u16(packet, recordStart));
            value.put("orderId", ascii(packet, recordStart + 2, 20));
            value.put("serialNumber", ascii(packet, recordStart + 22, 16));
            value.put("hardwareRevision", u16(packet, recordStart + 38));
            value.put("softwareRevision", decodeFourByteVersion(packet, recordStart + 40));
            value.put("revisionCounter", u16(packet, recordStart + 44));
            value.put("profileId", u16(packet, recordStart + 46));
            value.put("profileSpecificType", u16(packet, recordStart + 48));
            value.put("version", String.format("%d.%d", packet[recordStart + 50] & 255, packet[recordStart + 51] & 255));
            value.put("supported", u16(packet, recordStart + 52));
        } catch (IOException | RuntimeException e) {
            value.put("error", e.getMessage());
        }
        value.put("rawHex", hex(packet));
        return value;
    }

    private static String decodeFourByteVersion(byte[] packet, int offset) {
        int prefix = packet[offset] & 255;
        if (prefix < 0x41 || prefix > 0x5a) return "";
        return String.format("%c%d.%d.%d", prefix, packet[offset + 1] & 255, packet[offset + 2] & 255, packet[offset + 3] & 255);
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
