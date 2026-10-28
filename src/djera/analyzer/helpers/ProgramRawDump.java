package djera.analyzer.helpers;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import com.fasterxml.jackson.databind.JsonNode;

public final class ProgramRawDump implements AutoCloseable {
    private BufferedWriter writer;
    private Path path;

    public ProgramRawDump(String ip) {
        try {
            Path directory = Paths.get("logs", "program-raw").toAbsolutePath();
            Files.createDirectories(directory);
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS"));
            path = Files.createTempFile(directory, "program-" + ip.replaceAll("[^a-zA-Z0-9._-]", "_") + "-" + timestamp + "-", ".txt");
            writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
            write("PLC: " + ip + " | Started: " + timestamp);
            System.out.println("Raw program output: " + path);
        } catch (IOException e) {
            System.err.println("Cannot open raw program output: " + e.getMessage());
        }
    }

    public void writeProgram(List<JsonNode> documents, String name, int blockNumber) {
        if (writer == null) return;
        try {
            write("------------ FC: " + blockNumber + " (" + name + ") SOURCE JSON BEGIN ----------");
            for (JsonNode document : documents) write(document.toPrettyString());
            write("------------ FC: " + blockNumber + " SOURCE JSON END ----------");
            for (JsonNode document : documents) {
                JsonNode networks = document.path("Network");
                if (networks.isArray()) {
                    for (JsonNode network : networks) writeNetwork(network, blockNumber);
                } else if (networks.isObject()) writeNetwork(networks, blockNumber);
            }
            writer.flush();
        } catch (IOException e) {
            System.err.println("Cannot write raw program output " + path + ": " + e.getMessage());
            close();
        }
    }

    private void writeNetwork(JsonNode network, int blockNumber) throws IOException {
        String label = "FC=" + blockNumber + " network=" + network.path("@NetPos").asText()
                + " refId=" + network.path("@RefID").asText();
        write("------------ RAW NETWORK BEGIN: " + label + " ----------");
        write(network.toPrettyString());
        write("------------ RAW NETWORK END: " + label + " ----------");
    }

    private void write(String text) throws IOException {
        writer.write(text);
        writer.newLine();
    }

    @Override
    public void close() {
        if (writer == null) return;
        try {
            writer.close();
        } catch (IOException e) {
            System.err.println("Cannot close raw program output " + path + ": " + e.getMessage());
        } finally {
            writer = null;
        }
    }
}
