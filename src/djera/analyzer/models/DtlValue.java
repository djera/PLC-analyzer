package djera.analyzer.models;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Siemens DTL calendar fields; no timezone is stored in the PLC value. */
public final class DtlValue {
    private DtlValue() {}
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSSSSS", Locale.ROOT);

    public static String decode(S7CommPlusPacket.S7Value response) {
        S7CommPlusPacket.BlobValue blob = response instanceof S7CommPlusPacket.BlobValue
            ? (S7CommPlusPacket.BlobValue)response
            : response instanceof S7CommPlusPacket.MultiVarStructValue
                ? ((S7CommPlusPacket.MultiVarStructValue)response).getLargestBlob() : null;
        if (blob == null || (blob.isTypedStructure() && !blob.hasSupportedPackedFlags())) return "UNKNOWN";
        return format(blob.getValue(), blob.isNativeOptimizedStructure()
            || (response instanceof S7CommPlusPacket.MultiVarStructValue && blob.idNumber == 5));
    }

    public static String format(byte[] bytes, boolean littleEndian) {
        if (bytes == null || bytes.length != 12) return "UNKNOWN";
        try {
            ByteBuffer data = ByteBuffer.wrap(bytes).order(littleEndian ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
            int year = Short.toUnsignedInt(data.getShort(0));
            long nanos = Integer.toUnsignedLong(data.getInt(8));
            if (year < 1970 || year > 2554 || nanos > 999999999L) return "UNKNOWN";
            return FORMAT.format(LocalDateTime.of(year, bytes[2] & 255, bytes[3] & 255,
                bytes[5] & 255, bytes[6] & 255, bytes[7] & 255, (int)nanos));
        } catch (RuntimeException invalidDate) {
            return "UNKNOWN";
        }
    }
}
