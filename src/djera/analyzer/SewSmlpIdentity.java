package djera.analyzer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SEW-EURODRIVE's SMLP protocol - a proprietary plain-TCP (port 300) parameter channel used by
 * SEW's own "MT-Web-Diagnosis" engineering applet (served by the device's own embedded web UI)
 * to read/write MOVILINK parameters. Reverse-engineered by decompiling that applet's class
 * files (no official spec available) - reconstructed here from its SMLPParam.read() method:
 * a 12-byte header (fixed 00 01, 4-byte sub-channel/sub-address routing, message type 0x86,
 * 3 reserved bytes, big-endian payload length) followed by an 8-byte MOVILINK payload (service
 * byte, sub-index, big-endian index, 4 reserved/data bytes). Read (service 0x31) and write
 * (service 0x32) are different op-codes at the point the device firmware dispatches the
 * request - this class only ever sends 0x31, never 0x32.
 *
 * Parameter indices below are SEW's own documented "mandatory parameters" (index 8300-8328,
 * confirmed identical across every SEW device-type parameter catalog shipped inside the
 * applet - DFE/MFT gateways and MoviDrive/MoviTrac/MM_D inverters alike) plus the gateway-
 * specific serial-number block (9701) and an inverter-specific hardware-version field (9005,
 * confirmed present only in MoviDriveB's catalog, read here as a best-effort extra on every
 * device - see decodeHardwareVersion's plausibility guard below for why).
 *
 * Index 8300 is what the applet's own "Device Overview" panel actually labels and formats as
 * "Firmware Version" (confirmed via SMLPDevice.getFirmwareString(), which reads exactly this
 * index and nothing else) - not 8311, which the parameter catalog happens to label "Software
 * Version" but which SewParamIndexScaling.isFirmware() does not recognise as a version field
 * at all (confirmed: isFirmware() returns true only for indices 8300/8364/8365/8931). 8300's
 * raw value isn't a plain number or a simple linear scale (scalingNumerator/Denominator/Offset
 * are all identity in the catalog) - it's formatted by a specific routine, ParamDataCalc's
 * getFirmwareVersionText(long), reconstructed in decodeFirmwareVersion below byte-for-byte from
 * its decompiled bytecode (confirmed live: raw 2822091625 -> "18220916.25", matching the SEW
 * convention of encoding a date-coded build identifier rather than a plain semver string).
 */
public final class SewSmlpIdentity {
    private SewSmlpIdentity() { }

    private static final int SMLP_PORT = 300;
    private static final int SOCKET_TIMEOUT_MS = 2000;
    private static final byte SMLP_PAR_TYPE = (byte) 0x86;
    private static final byte SMLP_PAR_SRV_READ = 0x31;
    private static final byte SMLP_PAR_ERRMASK = (byte) 0x80;

    private static final class ParamDef {
        final int index;
        final int subIndex;
        final String field;
        final boolean ascii;
        ParamDef(int index, int subIndex, String field, boolean ascii) {
            this.index = index;
            this.subIndex = subIndex;
            this.field = field;
            this.ascii = ascii;
        }
    }

    // Universal across every SEW device-type catalog found in the applet.
    private static final ParamDef[] MANDATORY_PARAMS = {
        new ParamDef(8301, 0, "deviceTypeRaw", false),
        new ParamDef(8300, 0, "firmwareVersionRaw", false),
    };

    // Gateway-family only (DFE/MFT); harmless best-effort elsewhere - just errors out.
    private static final ParamDef[] SERIAL_PARAMS = {
        new ParamDef(9701, 18, "serialNumberDisplay", false),
        new ParamDef(9701, 100, "prodNumber0_3", true),
        new ParamDef(9701, 101, "prodNumber4_7", true),
        new ParamDef(9701, 102, "prodNumber8_11", true),
        new ParamDef(9701, 103, "prodNumber12_15", true),
        new ParamDef(9701, 104, "prodNumber16_19", true),
        new ParamDef(9701, 105, "prodNumber20_23", true),
    };

    // MoviDriveB-only in the applet's catalogs; still worth trying on any device (best-effort -
    // see decodeHardwareVersion's plausibility guard for devices that don't implement it).
    private static final ParamDef HARDWARE_VERSION = new ParamDef(9005, 0, "hardwareVersionRaw", false);

    public static Map<String, Object> read(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, SMLP_PORT), SOCKET_TIMEOUT_MS);
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();

            StringBuilder productionNumber = new StringBuilder();
            boolean anyFieldRead = false;
            for (ParamDef def : MANDATORY_PARAMS) {
                anyFieldRead |= readOneParam(out, in, def, result, null);
            }
            for (ParamDef def : SERIAL_PARAMS) {
                anyFieldRead |= readOneParam(out, in, def, result, def.field.startsWith("prodNumber") ? productionNumber : null);
            }
            anyFieldRead |= readOneParam(out, in, HARDWARE_VERSION, result, null);

            if (productionNumber.length() > 0) {
                result.put("serialNumber", productionNumber.toString().trim());
            } else if (result.get("serialNumberDisplay") != null) {
                result.put("serialNumber", String.valueOf(result.get("serialNumberDisplay")));
            }
            Object firmwareRaw = result.get("firmwareVersionRaw");
            if (firmwareRaw instanceof Long) {
                result.put("firmwareVersion", decodeFirmwareVersion((Long) firmwareRaw));
            }
            Object hardwareRaw = result.get("hardwareVersionRaw");
            if (hardwareRaw instanceof Long && isPlausibleHardwareVersion((Long) hardwareRaw)) {
                result.put("hardwareVersion", String.valueOf(hardwareRaw));
            } else {
                result.remove("hardwareVersionRaw");
            }
            result.put("ok", anyFieldRead);
        } catch (IOException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return result;
    }

    /** Returns true if this specific parameter was read successfully (best-effort per field, same as the rest of this read). */
    private static boolean readOneParam(OutputStream out, InputStream in, ParamDef def, Map<String, Object> result, StringBuilder asciiAccumulator) {
        try {
            byte[] frame = new byte[20];
            frame[0] = 0x00;
            frame[1] = 0x01;
            // SMLPAddress left at 0,0,0,0 (bytes 2-5) - direct connection, no gateway sub-routing.
            frame[6] = SMLP_PAR_TYPE;
            frame[10] = 0x00;
            frame[11] = 0x08;
            frame[12] = SMLP_PAR_SRV_READ;
            frame[13] = (byte) (def.subIndex & 0xFF);
            frame[14] = (byte) ((def.index >> 8) & 0xFF);
            frame[15] = (byte) (def.index & 0xFF);

            out.write(frame);
            out.flush();

            byte[] response = new byte[20];
            int read = 0;
            while (read < response.length) {
                int n = in.read(response, read, response.length - read);
                if (n < 0) return false;
                read += n;
            }

            if ((response[12] & SMLP_PAR_ERRMASK) != 0) return false;

            if (def.ascii) {
                for (int i = 16; i <= 19; i++) {
                    char c = (char) (response[i] & 0xFF);
                    if (c != 0) asciiAccumulator.append(c);
                }
            } else {
                long value = ((response[16] & 0xFFL) << 24) | ((response[17] & 0xFFL) << 16)
                        | ((response[18] & 0xFFL) << 8) | (response[19] & 0xFFL);
                result.put(def.field, value);
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Reconstructed byte-for-byte from ParamDataCalc.getFirmwareVersionText(long)'s decompiled
     * bytecode - this is the exact routine the vendor's own applet uses to turn index 8300's raw
     * value into the "Firmware Version" shown in its Device Overview panel. Confirmed live:
     * raw 2822091625 -> "18220916.25". Not a plain semver string - SEW encodes a date-coded
     * build identifier here, with a quirky leading-digit remap (a majorStr starting with "1"
     * drops its first digit and appends "x"; starting with "2" replaces it with "1") that only
     * makes sense for majorStr lengths over 4; shorter values fall back to the plain major.minor
     * form the same way the length<=1 case does, rather than replicate the original's crash on
     * a too-short substring.
     */
    private static String decodeFirmwareVersion(long rawValue) {
        long major;
        long minor;
        if (rawValue < 0) {
            long adjusted = (rawValue & 2147483647L) + 1147483648L;
            major = adjusted / 100;
            minor = adjusted % 100;
        } else {
            major = rawValue / 100;
            minor = rawValue % 100;
        }
        String majorStr = String.valueOf(major);
        int len = majorStr.length();
        if (len <= 4) {
            return major + "." + minor;
        }
        String lastDigit = majorStr.substring(len - 1, len);
        boolean remap = false;
        String prefix = "";
        String suffix = lastDigit;
        if (majorStr.startsWith("1")) {
            remap = true;
            suffix = "x";
        } else if (majorStr.startsWith("2")) {
            remap = true;
            prefix = "1";
        }
        String middle = majorStr.substring(remap ? 1 : 0, len - 4);
        String tail = majorStr.substring(len - 4, len - 1);
        return prefix + middle + tail + suffix + "." + minor;
    }

    /**
     * No protocol-level signal distinguishes "device doesn't implement this index" from "real
     * data" here - confirmed live that a gateway without index 9005 returns a normal-looking
     * (non-error) response containing 0x55556666, not a clean error. This rejects that exact
     * two-pair-repeat byte shape as a pragmatic guard, but it's a heuristic based on one observed
     * garbage sample, not a confirmed signal - revisit once tested against a real MoviDriveB.
     */
    private static boolean isPlausibleHardwareVersion(long rawValue) {
        if (rawValue == 0) return true;
        byte b0 = (byte) ((rawValue >> 24) & 0xFF);
        byte b1 = (byte) ((rawValue >> 16) & 0xFF);
        byte b2 = (byte) ((rawValue >> 8) & 0xFF);
        byte b3 = (byte) (rawValue & 0xFF);
        return !(b0 == b1 && b2 == b3);
    }
}
