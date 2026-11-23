package djera.analyzer.drive;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Separate FU history; never registers a monitored PLC session. */
public final class FuSnapshotArchive {
    private final Path directory;
    private final Gson gson = new Gson();

    public FuSnapshotArchive(Path directory) { this.directory = directory; }

    public void save(Map<String, Object> result) throws IOException {
        Files.createDirectories(directory);
        String id = UUID.randomUUID().toString();
        result.put("snapshotId", id);
        result.put("savedAt", System.currentTimeMillis());
        Path temporary = Files.createTempFile(directory, ".snapshot-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) { gson.toJson(result, writer); }
            Files.move(temporary, directory.resolve(id + ".json"), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException error) {
            result.remove("snapshotId"); result.remove("savedAt"); throw error;
        } finally { Files.deleteIfExists(temporary); }
    }

    public JsonObject read(String id) throws IOException {
        if (id == null || !UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException("Invalid FU snapshot ID");
        try (Reader reader = Files.newBufferedReader(directory.resolve(id + ".json"), StandardCharsets.UTF_8)) {
            return gson.fromJson(reader, JsonObject.class);
        }
    }

    public List<JsonObject> list() throws IOException {
        List<JsonObject> result = new ArrayList<>();
        if (!Files.isDirectory(directory)) return result;
        try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.json")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                JsonObject snapshot = read(name.substring(0, name.length() - 5));
                JsonObject summary = new JsonObject();
                for (String key : new String[] {"snapshotId", "ip", "profile", "startedAt", "completedAt", "savedAt", "ok", "error"})
                    if (snapshot.has(key)) summary.add(key, snapshot.get(key));
                result.add(summary);
            }
        }
        result.sort(Comparator.comparingLong((JsonObject value) -> value.get("savedAt").getAsLong()).reversed());
        return result;
    }
}
