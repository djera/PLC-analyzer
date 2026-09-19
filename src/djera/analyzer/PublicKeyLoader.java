package djera.analyzer;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class PublicKeyLoader {

    private static final Path KEY_DIRECTORY = Paths.get("resources", "keys").toAbsolutePath().normalize();

    private PublicKeyLoader() {
        // Utility class; prevent construction.
    }

    public static byte[] read(String folderName, String fileName) throws IOException {

        Path keyPath = KEY_DIRECTORY.resolve(folderName).resolve(fileName + ".bin").normalize();

        if (!keyPath.startsWith(KEY_DIRECTORY)) {
            throw new IllegalArgumentException("Invalid public-key path: " + keyPath);
        }

        if (!Files.isRegularFile(keyPath)) {
            throw new FileNotFoundException("Public-key file not found: " + keyPath);
        }

        return Files.readAllBytes(keyPath);
    }
}