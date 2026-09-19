package djera.analyzer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

final class WireWriter {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    WireWriter u8(int value) {
        out.write(value & 0xff);
        return this;
    }

    WireWriter u16(int value) {
        out.write((value >>> 8) & 0xff);
        out.write(value & 0xff);
        return this;
    }

    WireWriter u32(long value) {
        out.write((int) ((value >>> 24) & 0xff));
        out.write((int) ((value >>> 16) & 0xff));
        out.write((int) ((value >>> 8) & 0xff));
        out.write((int) (value & 0xff));
        return this;
    }

    WireWriter bytes(byte[] value) {
        try {
			out.write(value);
		} catch (IOException e) {
			e.printStackTrace();
		}
        return this;
    }

    byte[] toByteArray() {
        return out.toByteArray();
    }
}
