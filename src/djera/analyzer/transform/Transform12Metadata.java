package djera.analyzer.transform;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class Transform12Metadata {
    static final byte[] DATA = load();
    private Transform12Metadata() {}

    private static byte[] load() {
        InputStream input = Transform12Metadata.class.getResourceAsStream("Transform12Metadata.bin");
        if (input == null) throw new ExceptionInInitializerError("Missing Transform12Metadata.bin resource");
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
            return output.toByteArray();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        } finally {
            try { input.close(); } catch (IOException ignored) {}
        }
    }
}
