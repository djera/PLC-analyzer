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
 * Plain SNMPv1 GET of sysDescr and sysObjectID (OIDs 1.3.6.1.2.1.1.1.0 and .2.0) - universal,
 * standard, read-only network-management OIDs every SNMP agent supports, unrelated to
 * PROFINET's AR mechanism entirely. sysDescr carries hardware/firmware version and serial
 * number, in a few different vendor text layouts, parsed generically below. sysObjectID
 * carries the vendor's IANA Private Enterprise Number (the 1.3.6.1.4.1.<n> arc), a
 * structured, vendor-agnostic way to get the manufacturer name without depending on DCP at
 * all - useful at sites where this host has no Layer-2 path to the PROFINET devices (DCP is
 * a non-routable Ethernet broadcast) but plain routed SNMP still reaches them fine.
 *
 * SNMPv1's BER (ASN.1) encoding is hand-rolled here rather than via a library, since the
 * message shape needed (one GET-REQUEST, one value in the response) is narrow enough that a
 * general ASN.1 implementation isn't warranted.
 */
public final class SnmpIdentity {
    private SnmpIdentity() { }

    private static final int SNMP_PORT = 161;
    private static final byte[] SYSDESCR_OID = {0x2B, 0x06, 0x01, 0x02, 0x01, 0x01, 0x01, 0x00}; // 1.3.6.1.2.1.1.1.0
    private static final byte[] SYSOBJECTID_OID = {0x2B, 0x06, 0x01, 0x02, 0x01, 0x01, 0x02, 0x00}; // 1.3.6.1.2.1.1.2.0
    // LLDP-MIB's lldpLocSysDesc - richer than some devices' own sysDescr (e.g. SEW-EURODRIVE
    // drives report bare "SEW Profinet Device" over plain SNMP but the fuller "SEW Profinet
    // Device DFE/DFS" here) - confirmed live. Fixed scalar OID, no per-device index needed.
    private static final byte[] LLDP_SYSDESC_OID = {0x28, (byte) 0xC4, 0x62, 0x01, 0x01, 0x02, 0x01, 0x03, 0x04, 0x00}; // 1.0.8802.1.1.2.1.3.4.0
    // LLDP-MIB's lldpLocChassisId(Subtype) - a universal, vendor-agnostic MAC address source
    // that doesn't depend on DCP at all, confirmed live on every device family checked so far.
    // Only trust the value as a MAC when the subtype is 4 (macAddress), per the MIB's own spec.
    private static final byte[] LLDP_CHASSIS_ID_SUBTYPE_OID = {0x28, (byte) 0xC4, 0x62, 0x01, 0x01, 0x02, 0x01, 0x03, 0x01, 0x00}; // 1.0.8802.1.1.2.1.3.1.0
    private static final byte[] LLDP_CHASSIS_ID_OID = {0x28, (byte) 0xC4, 0x62, 0x01, 0x01, 0x02, 0x01, 0x03, 0x02, 0x00}; // 1.0.8802.1.1.2.1.3.2.0
    private static final int LLDP_CHASSIS_ID_SUBTYPE_MAC = 4;

    private static final Pattern HW_PATTERN = Pattern.compile("HW:\\s*([^,]+)");
    private static final Pattern FW_PATTERN = Pattern.compile("(?:FW|SW):\\s*([^,]+)");
    private static final Pattern SN_PATTERN = Pattern.compile("SN:\\s*(.+)$");
    private static final Pattern TRAILING_UNLABELED_SERIAL_PATTERN = Pattern.compile("(?:FW|SW):\\s*[^,]+,\\s*([^,]+)$");

    // Several vendors' SNMP agents share this same unlabeled layout: some descriptive words,
    // then a run of digits for the serial, then a hardware-variant digit, then "V major minor
    // patch" for firmware - confirmed live for SIKO-AP20, Beckhoff EL6631 and Lenze IOFW51ARXX.
    private static final Pattern STRUCTURED_PATTERN = Pattern.compile("^(.+?)\\s+(\\d{6,})\\s+(\\d+)\\s*V\\s*(\\d+)\\s*(\\d+)\\s*(\\d+)\\s*$");

    private static final Pattern LABELED_PREFIX_PATTERN = Pattern.compile("^([^,]+),\\s*(.+?)\\s*,\\s*(?=(?:HW|FW|SW|SN):)");

    /** IANA Private Enterprise Numbers (sysObjectID's 1.3.6.1.4.1.<n> arc) - only decode the ones we've confirmed live on real devices. */
    private static final Map<String, String> SNMP_VENDOR_NAMES = new LinkedHashMap<>();
    static {
        SNMP_VENDOR_NAMES.put("26381", "Lenze");
    }

    private static final Map<String, String> KNOWN_PRODUCT_MANUFACTURERS = new LinkedHashMap<>();
    static {
        KNOWN_PRODUCT_MANUFACTURERS.put("ServoDrive", "Lenze");
    }

    private static final Map<String, String> STRUCTURED_MODEL_MANUFACTURERS = new LinkedHashMap<>();
    static {
        STRUCTURED_MODEL_MANUFACTURERS.put("IOFW51ARXX", "Lenze");
        STRUCTURED_MODEL_MANUFACTURERS.put("EL6631-0010", "Beckhoff");
    }

    private static final Pattern SEW_PATTERN = Pattern.compile("^SEW Profinet Device\\s*(.*)$");

    private static final Pattern ANYBUS_XGATEWAY_PATTERN = Pattern.compile("^Anybus X-gateway\\s+Anybus X-gateway\\s+([A-Za-z0-9]+)\\s+(\\d+)\\s*V\\s*(\\d+)\\s*(\\d+)\\s*(\\d+)\\s*$");
    private static final String HELMHOLZ_PN_SWITCH_PREFIX = "Helmholz PN-Switch,";

    public static Map<String, Object> readSysDescr(String ip, String community) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        String resolvedCommunity = community == null || community.isEmpty() ? "public" : community;
        IOException lastError = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String sysDescr = decodeOctetString(parseResponseValue(exchange(ip, resolvedCommunity, SYSDESCR_OID), 0x04));
                result.put("ok", true);
                result.put("sysDescr", sysDescr);
                result.putAll(parseIdentityFields(sysDescr));
                try {
                    String sysObjectId = decodeOid(parseResponseValue(exchange(ip, resolvedCommunity, SYSOBJECTID_OID), 0x06));
                    result.put("sysObjectId", sysObjectId);
                    String vendor = SNMP_VENDOR_NAMES.get(enterpriseNumber(sysObjectId));
                    if (vendor != null) result.put("manufacturer", vendor);
                } catch (IOException sysObjectIdError) {
                    // best-effort on top of a working sysDescr read; leave manufacturer unset
                }
                if (sysDescr.contains("Anybus CompactCom")) {
                    Map<String, Object> webInfo = AnybusIdentity.read(ip);
                    if (Boolean.TRUE.equals(webInfo.get("ok"))) {
                        for (String key : new String[] {"manufacturer", "model", "serialNumber", "firmwareVersion"}) {
                            if (webInfo.get(key) != null) result.put(key, webInfo.get(key));
                        }
                    }
                }
                Matcher anybusXgateway = ANYBUS_XGATEWAY_PATTERN.matcher(sysDescr.trim());
                if (anybusXgateway.find()) {
                    result.put("manufacturer", "HMS Industrial Networks");
                    result.put("model", "Anybus X-gateway");
                    result.put("serialNumber", anybusXgateway.group(1));
                    result.put("hardwareVersion", anybusXgateway.group(2));
                    result.put("firmwareVersion", "V" + anybusXgateway.group(3) + "." + anybusXgateway.group(4) + "." + anybusXgateway.group(5));
                }
                if (sysDescr.trim().startsWith(HELMHOLZ_PN_SWITCH_PREFIX)) {
                    result.put("manufacturer", "Helmholz GmbH & Co. KG");
                    String model = sysDescr.trim().substring(HELMHOLZ_PN_SWITCH_PREFIX.length()).trim();
                    if (!model.isEmpty()) result.put("model", model);
                }
                if (!result.containsKey("manufacturer")) {
                    try {
                        String lldpDescr = decodeOctetString(parseResponseValue(exchange(ip, resolvedCommunity, LLDP_SYSDESC_OID), 0x04));
                        Matcher sew = SEW_PATTERN.matcher(lldpDescr);
                        if (sew.find()) {
                            result.put("manufacturer", "SEW-EURODRIVE");
                            String model = sew.group(1).trim();
                            if (!model.isEmpty()) result.put("model", model);
                        }
                    } catch (IOException lldpError) {
                        // best-effort; leave manufacturer unset
                    }
                }
                try {
                    int chassisIdSubtype = decodeInt(parseResponseValue(exchange(ip, resolvedCommunity, LLDP_CHASSIS_ID_SUBTYPE_OID), 0x02));
                    if (chassisIdSubtype == LLDP_CHASSIS_ID_SUBTYPE_MAC) {
                        byte[] chassisId = parseResponseValue(exchange(ip, resolvedCommunity, LLDP_CHASSIS_ID_OID), 0x04);
                        if (chassisId.length == 6) result.put("macAddress", decodeMac(chassisId));
                    }
                } catch (IOException chassisIdError) {
                    // best-effort; leave macAddress unset
                }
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
        if (sn.find()) {
            fields.put("serialNumber", sn.group(1).trim());
        } else {
            Matcher trailingSerial = TRAILING_UNLABELED_SERIAL_PATTERN.matcher(sysDescr);
            if (trailingSerial.find()) fields.put("serialNumber", trailingSerial.group(1).trim());
        }

        Matcher prefix = LABELED_PREFIX_PATTERN.matcher(sysDescr);
        if (prefix.find()) {
            String leading = prefix.group(1).trim();
            String knownManufacturer = KNOWN_PRODUCT_MANUFACTURERS.get(leading);
            if (knownManufacturer != null) {
                fields.put("manufacturer", knownManufacturer);
                fields.put("model", leading);
            } else {
                fields.put("manufacturer", leading);
                String[] segments = prefix.group(2).split(",");
                fields.put("model", segments[segments.length - 1].trim());
            }
        }

        if (fields.isEmpty()) {
            Matcher structured = STRUCTURED_PATTERN.matcher(sysDescr);
            if (structured.find()) {
                String[] prefixTokens = structured.group(1).trim().split("\\s+");
                String model = prefixTokens[prefixTokens.length - 1];
                fields.put("model", model);
                String manufacturer = STRUCTURED_MODEL_MANUFACTURERS.get(model);
                if (manufacturer != null) fields.put("manufacturer", manufacturer);
                fields.put("serialNumber", structured.group(2));
                fields.put("hardwareVersion", structured.group(3));
                fields.put("firmwareVersion", "V" + structured.group(4) + "." + structured.group(5) + "." + structured.group(6));
            }
        }
        return fields;
    }

    private static String enterpriseNumber(String oid) {
        String prefix = "1.3.6.1.4.1.";
        if (!oid.startsWith(prefix)) return null;
        String rest = oid.substring(prefix.length());
        int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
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

    private static byte[] exchange(String ip, String community, byte[] oid) throws IOException {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(1500);
            byte[] request = buildGetRequest(community, oid);
            socket.send(new DatagramPacket(request, request.length, InetAddress.getByName(ip), SNMP_PORT));

            byte[] buffer = new byte[2048];
            DatagramPacket response = new DatagramPacket(buffer, buffer.length);
            socket.receive(response);
            return Arrays.copyOf(response.getData(), response.getLength());
        }
    }

    private static String decodeOctetString(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    private static int decodeInt(byte[] bytes) {
        int value = 0;
        for (byte b : bytes) value = (value << 8) | (b & 0xFF);
        return value;
    }

    private static String decodeMac(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format("%02x", bytes[i] & 0xFF));
        }
        return sb.toString();
    }

    private static String decodeOid(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        int first = bytes[0] & 0xFF;
        sb.append(first / 40).append('.').append(first % 40);
        int pos = 1;
        while (pos < bytes.length) {
            long value = 0;
            int b;
            do {
                b = bytes[pos++] & 0xFF;
                value = (value << 7) | (b & 0x7F);
            } while ((b & 0x80) != 0 && pos < bytes.length);
            sb.append('.').append(value);
        }
        return sb.toString();
    }

    // =========================================================================
    // BER decoding (response) - walks the exact fixed shape of a GetResponse-PDU
    // with one VarBind, rather than a general ASN.1 parser.
    // =========================================================================

    private static byte[] parseResponseValue(byte[] data, int expectedValueTag) throws IOException {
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
        if (valueTag != expectedValueTag) throw new IOException("Unexpected value tag: 0x" + Integer.toHexString(valueTag));
        return Arrays.copyOfRange(data, pos[0], pos[0] + valueLen);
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
