package djera.analyzer;

import org.pcap4j.core.BpfProgram.BpfCompileMode;
import org.pcap4j.core.PcapHandle;
import org.pcap4j.core.PcapNativeException;
import org.pcap4j.core.PcapNetworkInterface;
import org.pcap4j.core.PcapNetworkInterface.PromiscuousMode;
import org.pcap4j.core.Pcaps;
import org.pcap4j.core.RawPacketListener;
import org.pcap4j.packet.UnknownPacket;

import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PROFINET DCP ("Discovery and Configuration Protocol") Identify - broadcasts a passive
 * discovery request and collects the responses. This is the only DCP operation used here:
 * it establishes no Application Relationship and cannot disturb a device's existing
 * connection to its real IO-Controller, unlike Connect/get-param/set-param/read/write/
 * set-ip/signal/reset, none of which are implemented.
 *
 * Byte layout (frame_id/service_id/service_type/xid/block structure) confirmed against the
 * profinet-py library's dcp.py/protocol.py source (github.com/f0rw4rd/profinet-py), not
 * guessed - reimplemented independently here, not copied (that project is GPL-3.0-only).
 */
public final class ProfinetDiscovery {
    private ProfinetDiscovery() { }

    private static final byte[] DCP_MULTICAST_MAC = {0x01, 0x0e, (byte) 0xcf, 0x00, 0x00, 0x00};
    private static final int ETHERTYPE_PROFINET = 0x8892;
    private static final int ETHERTYPE_VLAN = 0x8100;

    private static final int FRAME_ID_IDENTIFY_REQUEST = 0xFEFE;
    private static final int FRAME_ID_IDENTIFY_RESPONSE = 0xFEFF;
    private static final int SERVICE_ID_IDENTIFY = 0x05;
    private static final int SERVICE_TYPE_REQUEST = 0x00;
    private static final int SERVICE_TYPE_RESPONSE = 0x01;

    private static final int OPT_IP = 0x01;
    private static final int SUBOPT_IP_ADDRESS = 0x02;
    private static final int OPT_DEVICE = 0x02;
    private static final int SUBOPT_DEVICE_TYPE = 0x01;
    private static final int SUBOPT_NAME_OF_STATION = 0x02;
    private static final int SUBOPT_DEVICE_ID = 0x03;
    private static final int SUBOPT_DEVICE_ROLE = 0x04;

    public static Map<String, Object> discover(String interfaceName, int timeoutSeconds) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("interface", interfaceName);
        List<Map<String, Object>> devices = new ArrayList<>();
        result.put("devices", devices);
        try {
            PcapNetworkInterface nif = Pcaps.getDevByName(interfaceName);
            if (nif == null) throw new IllegalArgumentException("No such interface: " + interfaceName);
            byte[] srcMac = localMac(interfaceName);

            PcapHandle handle = nif.openLive(65536, PromiscuousMode.NONPROMISCUOUS, 50);
            Map<String, Map<String, Object>> byMac = new LinkedHashMap<>();
            Thread captureThread = null;
            try {
                handle.setFilter("ether proto 0x8892 and ether[14:2] == 0xfeff", BpfCompileMode.OPTIMIZE);

                int xid = new SecureRandom().nextInt(0x7fffffff);
                handle.sendPacket(new UnknownPacket.Builder().rawData(buildIdentifyRequest(srcMac, xid)).build());

                // getNextRawPacket()'s per-call timeout, and breakLoop()'s cooperative flag, both
                // only take effect between packet deliveries - with zero matching traffic the
                // native blocking read never wakes up to check either. Forcibly closing the handle
                // (below, in finally) is what actually interrupts it on this box's capture backend.
                captureThread = new Thread(() -> {
                    try {
                        handle.loop(-1, (RawPacketListener) raw -> {
                            Map<String, Object> device = parseIdentifyResponse(raw);
                            if (device != null) byMac.put((String) device.get("mac"), device);
                        });
                    } catch (Exception ignored) {
                        // Expected: closing the handle below causes loop() to return/throw.
                    }
                });
                captureThread.start();
                captureThread.join(timeoutSeconds * 1000L);
            } finally {
                handle.close();
                if (captureThread != null) {
                    try {
                        captureThread.join(1000);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
            // Only safe to read byMac now that the capture thread is confirmed stopped.
            devices.addAll(byMac.values());
            result.put("ok", true);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return result;
    }

    private static byte[] localMac(String interfaceName) throws Exception {
        NetworkInterface ni = NetworkInterface.getByName(interfaceName);
        if (ni == null || ni.getHardwareAddress() == null)
            throw new IllegalArgumentException("Cannot read MAC address for interface " + interfaceName);
        return ni.getHardwareAddress();
    }

    private static byte[] buildIdentifyRequest(byte[] srcMac, int xid) {
        byte[] frame = new byte[14 + 12 + 4];
        int p = 0;
        System.arraycopy(DCP_MULTICAST_MAC, 0, frame, p, 6); p += 6;
        System.arraycopy(srcMac, 0, frame, p, 6); p += 6;
        p = putU16(frame, p, ETHERTYPE_PROFINET);
        p = putU16(frame, p, FRAME_ID_IDENTIFY_REQUEST);
        frame[p++] = (byte) SERVICE_ID_IDENTIFY;
        frame[p++] = (byte) SERVICE_TYPE_REQUEST;
        p = putU32(frame, p, xid);
        p = putU16(frame, p, 0x0080); // response delay, 10ms units (~1.28s)
        p = putU16(frame, p, 4);      // DCPDataLength: size of the single block below
        // Block: option=ALL(0xFF), suboption=ALL(0xFF), length=0, no payload
        frame[p++] = (byte) 0xFF;
        frame[p++] = (byte) 0xFF;
        p = putU16(frame, p, 0);
        return frame;
    }

    private static Map<String, Object> parseIdentifyResponse(byte[] raw) {
        if (raw.length < 14) return null;
        int pos = 12;
        int etherType = u16(raw, pos); pos += 2;
        if (etherType == ETHERTYPE_VLAN) {
            pos += 2; // skip 802.1Q TCI
            etherType = u16(raw, pos); pos += 2;
        }
        if (etherType != ETHERTYPE_PROFINET) return null;
        if (raw.length < pos + 12) return null;

        int frameId = u16(raw, pos);
        int serviceId = raw[pos + 2] & 0xFF;
        int serviceType = raw[pos + 3] & 0xFF;
        int dcpLength = u16(raw, pos + 10);
        if (frameId != FRAME_ID_IDENTIFY_RESPONSE || serviceId != SERVICE_ID_IDENTIFY || serviceType != SERVICE_TYPE_RESPONSE)
            return null;

        int blocksStart = pos + 12;
        int remaining = Math.min(dcpLength, raw.length - blocksStart);

        Map<String, Object> device = new LinkedHashMap<>();
        device.put("mac", macToString(Arrays.copyOfRange(raw, 6, 12)));
        List<String> roles = new ArrayList<>();
        device.put("roles", roles);

        int p = blocksStart;
        while (remaining >= 4) {
            int option = raw[p] & 0xFF;
            int suboption = raw[p + 1] & 0xFF;
            int blockLen = u16(raw, p + 2);
            if (p + 4 + blockLen > raw.length) break;
            // Response blocks carry a leading 2-byte status field within their declared length.
            byte[] payload = blockLen > 2 ? Arrays.copyOfRange(raw, p + 6, p + 4 + blockLen) : new byte[0];
            applyBlock(device, roles, option, suboption, payload);
            int consume = 4 + blockLen + (blockLen % 2);
            p += consume;
            remaining -= consume;
        }
        return device;
    }

    private static void applyBlock(Map<String, Object> device, List<String> roles, int option, int suboption, byte[] payload) {
        if (option == OPT_DEVICE && suboption == SUBOPT_NAME_OF_STATION) {
            device.put("name", asciiTrim(payload));
        } else if (option == OPT_DEVICE && suboption == SUBOPT_DEVICE_TYPE) {
            device.put("deviceType", asciiTrim(payload));
        } else if (option == OPT_DEVICE && suboption == SUBOPT_DEVICE_ID && payload.length >= 4) {
            device.put("vendorId", ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF));
            device.put("deviceId", ((payload[2] & 0xFF) << 8) | (payload[3] & 0xFF));
        } else if (option == OPT_DEVICE && suboption == SUBOPT_DEVICE_ROLE && payload.length >= 1) {
            int role = payload[0] & 0xFF;
            if ((role & 0x01) != 0) roles.add("IO Device");
            if ((role & 0x02) != 0) roles.add("IO Controller");
            if ((role & 0x04) != 0) roles.add("IO Multidevice");
            if ((role & 0x08) != 0) roles.add("PN Supervisor");
        } else if (option == OPT_IP && suboption == SUBOPT_IP_ADDRESS && payload.length >= 12) {
            device.put("ip", ipToString(payload, 0));
            device.put("netmask", ipToString(payload, 4));
            device.put("gateway", ipToString(payload, 8));
        }
    }

    private static int putU16(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 1] = (byte) (value & 0xFF);
        return offset + 2;
    }

    private static int putU32(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >>> 24) & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 3] = (byte) (value & 0xFF);
        return offset + 4;
    }

    private static int u16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static String macToString(byte[] mac) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < mac.length; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format("%02x", mac[i] & 0xFF));
        }
        return sb.toString();
    }

    private static String ipToString(byte[] b, int off) {
        return (b[off] & 0xFF) + "." + (b[off + 1] & 0xFF) + "." + (b[off + 2] & 0xFF) + "." + (b[off + 3] & 0xFF);
    }

    private static String asciiTrim(byte[] b) {
        int len = b.length;
        while (len > 0 && b[len - 1] == 0) len--;
        return new String(b, 0, len, StandardCharsets.US_ASCII);
    }

    /** Derives the server's bridge interface for a PLC subnet IP (moelven convention: 10.10.1X.y -> brY1X0). */
    public static String bridgeInterfaceFor(String ip) {
        String[] parts = ip.split("\\.");
        if (parts.length != 4) throw new IllegalArgumentException("Not an IPv4 address: " + ip);
        int thirdOctet = Integer.parseInt(parts[2]);
        return "br" + (1000 + thirdOctet * 10);
    }
}
