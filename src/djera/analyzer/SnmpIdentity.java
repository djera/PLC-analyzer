package djera.analyzer;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain SNMPv1 GET of sysDescr (OID 1.3.6.1.2.1.1.1.0) - a universal, standard, read-only
 * network-management OID every SNMP agent supports, unrelated to PROFINET's AR mechanism
 * entirely. Confirmed live on both device families on this line: Siemens ET200SP modules and
 * Lenze drives both put hardware/firmware version and serial number into this one field, just
 * in slightly different text layouts (e.g. "FW:" vs "SW:"), parsed generically below.
 *
 * SNMPv1's BER (ASN.1) encoding is hand-rolled here rather than via a library, since the
 * message shape needed (one GET-REQUEST, one OCTET STRING in the response) is narrow enough
 * that a general ASN.1 implementation isn't warranted.
 */
public final class SnmpIdentity {
    private SnmpIdentity() { }

    private static final int SNMP_PORT = 161;
    private static final byte[] SYSDESCR_OID = {0x2B, 0x06, 0x01, 0x02, 0x01, 0x01, 0x01, 0x00}; // 1.3.6.1.2.1.1.1.0

    private static final Pattern HW_PATTERN = Pattern.compile("HW:\\s*([^,]+)");
    private static final Pattern FW_PATTERN = Pattern.compile("(?:FW|SW):\\s*([^,]+)");
    private static final Pattern SN_PATTERN = Pattern.compile("SN:\\s*(.+)$");

    private static final Pattern SIKO_PATTERN = Pattern.compile("SIKO-\\S+\\s+\\S+\\s+(\\d+)\\s+(\\d+)\\s*V\\s*(\\d+)\\s*(\\d+)\\s*(\\d+)");

    public static Map<String, Object> readSysDescr(String ip, String community) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        IOException lastError = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setSoTimeout(1500);
                byte[] request = buildGetRequest(community == null || community.isEmpty() ? "public" : community, SYSDESCR_OID);
                socket.send(new DatagramPacket(request, request.length, InetAddress.getByName(ip), SNMP_PORT));

                byte[] buffer = new byte[2048];
                DatagramPacket response = new DatagramPacket(buffer, buffer.length);
                socket.receive(response);
                byte[] data = Arrays.copyOf(response.getData(), response.getLength());

                String sysDescr = parseGetResponseString(data);
                result.put("ok", true);
                result.put("sysDescr", sysDescr);
                result.putAll(parseIdentityFields(sysDescr));
                return result;
            } catch (IOException e) {
                lastError = e;
            }
        }
        result.put("ok", false);
        result.put("error", lastError.getMessage() == null ? lastError.getClass().getSimpleName() : lastError.getMessage());
        return result;
    }

    private static Map<String, Object> parseIdentityFields(String sysDescr) {
        Map<String, Object> fields = new LinkedHashMap<>();
        Matcher hw = HW_PATTERN.matcher(sysDescr);
        if (hw.find()) fields.put("hardwareVersion", hw.group(1).trim());
        Matcher fw = FW_PATTERN.matcher(sysDescr);
        if (fw.find()) fields.put("firmwareVersion", fw.group(1).trim());
        Matcher sn = SN_PATTERN.matcher(sysDescr);
        if (sn.find()) fields.put("serialNumber", sn.group(1).trim());
        if (fields.isEmpty()) {
            Matcher siko = SIKO_PATTERN.matcher(sysDescr);
            if (siko.find()) {
                fields.put("hardwareVersion", siko.group(2));
                fields.put("firmwareVersion", "V" + siko.group(3) + "." + siko.group(4) + "." + siko.group(5));
                fields.put("serialNumber", siko.group(1));
            }
        }
        return fields;
    }

    // =========================================================================
    // BER encoding (request)
    // =========================================================================

    private static byte[] buildGetRequest(String community, byte[] oid) {
        int requestId = new SecureRandom().nextInt(0x7fffffff);

        byte[] varbind = tlv(0x30, concat(tlv(0x06, oid), tlv(0x05, new byte[0])));
        byte[] varbindList = tlv(0x30, varbind);
        byte[] pduBody = concat(
            tlv(0x02, encodeInt(requestId)),
            tlv(0x02, encodeInt(0)), // error-status
            tlv(0x02, encodeInt(0)), // error-index
            varbindList
        );
        byte[] pdu = tlv(0xA0, pduBody); // GetRequest-PDU

        byte[] message = concat(
            tlv(0x02, encodeInt(0)), // version: SNMPv1
            tlv(0x04, community.getBytes(StandardCharsets.US_ASCII)),
            pdu
        );
        return tlv(0x30, message);
    }

    private static byte[] tlv(int tag, byte[] content) {
        byte[] lengthBytes = encodeLength(content.length);
        byte[] result = new byte[1 + lengthBytes.length + content.length];
        result[0] = (byte) tag;
        System.arraycopy(lengthBytes, 0, result, 1, lengthBytes.length);
        System.arraycopy(content, 0, result, 1 + lengthBytes.length, content.length);
        return result;
    }

    private static byte[] encodeLength(int length) {
        if (length < 0x80) return new byte[] {(byte) length};
        List<Byte> bytes = new ArrayList<>();
        int remaining = length;
        while (remaining > 0) {
            bytes.add(0, (byte) (remaining & 0xFF));
            remaining >>>= 8;
        }
        byte[] result = new byte[1 + bytes.size()];
        result[0] = (byte) (0x80 | bytes.size());
        for (int i = 0; i < bytes.size(); i++) result[1 + i] = bytes.get(i);
        return result;
    }

    private static byte[] encodeInt(int value) {
        if (value == 0) return new byte[] {0};
        List<Byte> bytes = new ArrayList<>();
        int v = value;
        while (v != 0) {
            bytes.add(0, (byte) (v & 0xFF));
            v >>>= 8;
        }
        if ((bytes.get(0) & 0x80) != 0) bytes.add(0, (byte) 0x00); // keep it a positive INTEGER
        byte[] result = new byte[bytes.size()];
        for (int i = 0; i < bytes.size(); i++) result[i] = bytes.get(i);
        return result;
    }

    private static byte[] concat(byte[]... arrays) {
        int total = 0;
        for (byte[] a : arrays) total += a.length;
        byte[] result = new byte[total];
        int pos = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, result, pos, a.length);
            pos += a.length;
        }
        return result;
    }

    // =========================================================================
    // BER decoding (response) - walks the exact fixed shape of a GetResponse-PDU
    // with one VarBind, rather than a general ASN.1 parser.
    // =========================================================================

    private static String parseGetResponseString(byte[] data) throws IOException {
        int[] pos = {0};
        expectTag(data, pos, 0x30); // outer SEQUENCE
        readLength(data, pos);

        expectTag(data, pos, 0x02); // version
        skip(pos, readLength(data, pos));

        expectTag(data, pos, 0x04); // community
        skip(pos, readLength(data, pos));

        int pduTag = nextTag(data, pos);
        if (pduTag != 0xA2) throw new IOException("Unexpected PDU tag: 0x" + Integer.toHexString(pduTag));
        readLength(data, pos);

        expectTag(data, pos, 0x02); // request-id
        skip(pos, readLength(data, pos));

        expectTag(data, pos, 0x02); // error-status
        int errorStatus = readIntValue(data, pos, readLength(data, pos));
        if (errorStatus != 0) throw new IOException("SNMP error-status: " + errorStatus);

        expectTag(data, pos, 0x02); // error-index
        skip(pos, readLength(data, pos));

        expectTag(data, pos, 0x30); // variable-bindings
        readLength(data, pos);
        expectTag(data, pos, 0x30); // first VarBind
        readLength(data, pos);

        expectTag(data, pos, 0x06); // name (OID)
        skip(pos, readLength(data, pos));

        int valueTag = nextTag(data, pos);
        int valueLen = readLength(data, pos);
        if (valueTag != 0x04) throw new IOException("Unexpected value tag: 0x" + Integer.toHexString(valueTag));
        byte[] valueBytes = Arrays.copyOfRange(data, pos[0], pos[0] + valueLen);
        return new String(valueBytes, StandardCharsets.ISO_8859_1);
    }

    private static int nextTag(byte[] data, int[] pos) {
        return data[pos[0]++] & 0xFF;
    }

    private static void expectTag(byte[] data, int[] pos, int expectedTag) throws IOException {
        int tag = nextTag(data, pos);
        if (tag != expectedTag) throw new IOException("Expected tag 0x" + Integer.toHexString(expectedTag) + " but got 0x" + Integer.toHexString(tag));
    }

    private static int readLength(byte[] data, int[] pos) {
        int first = data[pos[0]++] & 0xFF;
        if ((first & 0x80) == 0) return first;
        int numBytes = first & 0x7F;
        int len = 0;
        for (int i = 0; i < numBytes; i++) len = (len << 8) | (data[pos[0]++] & 0xFF);
        return len;
    }

    private static void skip(int[] pos, int length) {
        pos[0] += length;
    }

    private static int readIntValue(byte[] data, int[] pos, int length) {
        int value = 0;
        for (int i = 0; i < length; i++) value = (value << 8) | (data[pos[0]++] & 0xFF);
        return value;
    }
}
