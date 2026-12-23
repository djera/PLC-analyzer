package djera.control.dbstorage;

import djera.analyzer.models.DBValue;
import djera.session.manager.RecordingSession.Sample;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.FilterOutputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** Versioned, lossless delta/value encoding inside a checksummed zlib stream. */
final class RecordingChunkCodec {
    static final int VERSION = 1;
    private static final int MAGIC = 0x52435331;
    private static final int MAX_ROWS = 1_000_000;
    private static final int MAX_BYTES = 64 * 1024 * 1024;
    static final Comparator<Row> TIME_ORDER = Comparator.comparingLong((Row row) -> row.timestamp)
        .thenComparingLong(row -> row.producer).thenComparingLong(row -> row.sequence);

    static final class Row {
        final long signal, timestamp, producer, sequence;
        final BigDecimal integer;
        final Double real;
        final String text;
        Row(long signal, long timestamp, long producer, long sequence, BigDecimal integer, Double real, String text) {
            this.signal = signal; this.timestamp = timestamp; this.producer = producer; this.sequence = sequence;
            this.integer = integer; this.real = real; this.text = text;
        }
        static Row fromSample(Sample sample, long signal, long producer) {
            BigDecimal integer = null; Double real = null; String text = sample.value;
            if (sample.type != null && sample.value != null) {
                try {
                    switch (sample.type) {
                        case BOOL:
                            if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
                                integer = Boolean.parseBoolean(text) ? BigDecimal.ONE : BigDecimal.ZERO; text = null;
                            }
                            break;
                        case BYTE: case WORD: case DWORD: case INT: case DINT: case USINT:
                        case UINT: case UDINT: case ULINT: case LINT: case TIME: case TIMESTAMP: case TIMESPAN: case RID:
                            BigDecimal number = new BigDecimal(text);
                            if (number.stripTrailingZeros().scale() <= 0
                                    && number.abs().compareTo(new BigDecimal("100000000000000000000")) < 0) {
                                integer = number.setScale(0); text = null;
                            }
                            break;
                        case REAL: case LREAL: real = Double.parseDouble(text); text = null; break;
                        default: break;
                    }
                } catch (NumberFormatException ignored) { /* Keep the original text representation. */ }
            }
            return new Row(signal, sample.timestampNs, producer, sample.sequence, integer, real, text);
        }
        static Row fromSql(ResultSet rows) throws SQLException {
            return new Row(rows.getLong(1), rows.getLong(2), rows.getLong(3), rows.getLong(4),
                rows.getBigDecimal(5), (Double)rows.getObject(6), rows.getString(7));
        }
        Object value() {
            if (integer != null) return integer;
            if (real != null) return Double.isFinite(real) ? real : real.toString();
            return text;
        }
        BigDecimal numeric() {
            return integer != null ? integer : real != null && Double.isFinite(real) ? BigDecimal.valueOf(real) : null;
        }
    }

    static byte[] encode(List<Row> rows) throws IOException {
        if (rows.size() > MAX_ROWS) throw new IOException("Recording chunk row limit exceeded");
        ArrayList<Row> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingLong((Row row) -> row.signal).thenComparing(TIME_ORDER));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Deflater compressor = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream output = new DataOutputStream(new LimitedOutput(new DeflaterOutputStream(bytes, compressor)))) {
            output.writeInt(MAGIC); variable(output, sorted.size());
            long signal = 0, timestamp = 0, sequence = 0;
            for (Row row : sorted) {
                signed(output, row.signal - signal);
                if (row.signal != signal) { timestamp = 0; sequence = 0; }
                signed(output, row.timestamp - timestamp); signed(output, row.sequence - sequence);
                signal = row.signal; timestamp = row.timestamp; sequence = row.sequence;
                int integerKind = row.integer == null ? 0 : row.integer.signum() == 0 ? 1
                    : row.integer.compareTo(BigDecimal.ONE) == 0 ? 2 : row.integer.toBigIntegerExact().bitLength() > 63 ? 3 : 0;
                int flags = (row.integer == null ? 0 : 1) | (row.real == null ? 0 : 2)
                    | (row.text == null ? 0 : 4) | integerKind << 3;
                output.writeByte(flags);
                if (row.integer != null && integerKind == 0) signed(output, row.integer.longValueExact());
                if (integerKind == 3) blob(output, row.integer.toBigIntegerExact().toByteArray());
                if (row.real != null) output.writeLong(Double.doubleToRawLongBits(row.real));
                if (row.text != null) blob(output, row.text.getBytes(StandardCharsets.UTF_8));
            }
        } finally { compressor.end(); }
        return bytes.toByteArray();
    }

    static int decode(byte[] payload, long producer, Consumer<Row> consumer) throws IOException {
        try (DataInputStream input = new DataInputStream(new LimitedInflater(payload))) {
            if (input.readInt() != MAGIC) throw new IOException("Unknown recording chunk format");
            long count = variable(input);
            if (count < 0 || count > MAX_ROWS) throw new IOException("Invalid recording chunk row count");
            long signal = 0, timestamp = 0, sequence = 0;
            for (long i = 0; i < count; i++) {
                long next = signal + signed(input);
                if (next != signal) { timestamp = 0; sequence = 0; }
                signal = next; timestamp += signed(input); sequence += signed(input);
                int flags = input.readUnsignedByte(), kind = flags >>> 3;
                if ((flags & ~31) != 0 || (flags & 1) == 0 && kind != 0) throw new IOException("Invalid recording chunk value flags");
                BigDecimal integer = null; Double real = null; String text = null;
                if ((flags & 1) != 0) integer = kind == 1 ? BigDecimal.ZERO : kind == 2 ? BigDecimal.ONE
                    : kind == 3 ? new BigDecimal(new BigInteger(blob(input))) : BigDecimal.valueOf(signed(input));
                if ((flags & 2) != 0) real = Double.longBitsToDouble(input.readLong());
                if ((flags & 4) != 0) text = new String(blob(input), StandardCharsets.UTF_8);
                consumer.accept(new Row(signal, timestamp, producer, sequence, integer, real, text));
            }
            if (input.read() != -1) throw new IOException("Trailing recording chunk data");
            return (int)count;
        }
    }

    private static void blob(DataOutputStream output, byte[] bytes) throws IOException {
        if (bytes.length > MAX_BYTES) throw new IOException("Recording chunk value too large");
        variable(output, bytes.length); output.write(bytes);
    }
    private static byte[] blob(DataInputStream input) throws IOException {
        long length = variable(input);
        if (length < 0 || length > MAX_BYTES) throw new IOException("Invalid recording chunk value length");
        byte[] bytes = new byte[(int)length]; input.readFully(bytes); return bytes;
    }
    private static void signed(DataOutputStream output, long value) throws IOException { variable(output, value << 1 ^ value >> 63); }
    private static long signed(DataInputStream input) throws IOException { long value = variable(input); return value >>> 1 ^ -(value & 1); }
    private static void variable(DataOutputStream output, long value) throws IOException {
        while ((value & ~127L) != 0) { output.writeByte((int)value & 127 | 128); value >>>= 7; }
        output.writeByte((int)value);
    }
    private static long variable(DataInputStream input) throws IOException {
        long result = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int next = input.readUnsignedByte();
            if (shift == 63 && (next & 254) != 0) throw new IOException("Recording chunk integer overflow");
            result |= (long)(next & 127) << shift;
            if ((next & 128) == 0) return result;
        }
        throw new IOException("Invalid recording chunk integer");
    }
    private static final class LimitedInflater extends InflaterInputStream {
        private int remaining = MAX_BYTES;
        LimitedInflater(byte[] bytes) { super(new ByteArrayInputStream(bytes)); }
        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            int read = super.read(bytes, offset, Math.min(length, remaining + 1));
            if (read > remaining) throw new IOException("Recording chunk decompression limit exceeded");
            if (read > 0) remaining -= read;
            return read;
        }
    }
    private static final class LimitedOutput extends FilterOutputStream {
        private int remaining = MAX_BYTES;
        LimitedOutput(OutputStream output) { super(output); }
        @Override public void write(int value) throws IOException {
            if (remaining == 0) throw new IOException("Recording chunk encoding limit exceeded");
            out.write(value); remaining--;
        }
        @Override public void write(byte[] bytes, int offset, int length) throws IOException {
            if (length > remaining) throw new IOException("Recording chunk encoding limit exceeded");
            out.write(bytes, offset, length); remaining -= length;
        }
    }
}
