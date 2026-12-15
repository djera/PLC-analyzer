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
 * confirmed present only for MoviDriveB in the applet's catalogs - read as a best-effort extra
 * since it costs nothing on devices that don't implement it, they just error on that one read).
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
        new ParamDef(8311, 0, "firmwareVersionRaw", false),
        new ParamDef(8300, 0, "flashPartNumberRaw", false),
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

    // MoviDriveB-only in the applet's catalogs; still worth trying generically (best-effort).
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
            if (result.get("firmwareVersionRaw") != null) {
                result.put("firmwareVersion", String.valueOf(result.get("firmwareVersionRaw")));
            }
            if (result.get("hardwareVersionRaw") != null) {
                result.put("hardwareVersion", String.valueOf(result.get("hardwareVersionRaw")));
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
}
