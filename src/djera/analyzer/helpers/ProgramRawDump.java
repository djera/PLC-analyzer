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
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonGenerator;
import djera.analyzer.models.HardwareConfiguration;
import djera.analyzer.models.S7CommPlusPacket;

public final class ProgramRawDump implements AutoCloseable {
    private BufferedWriter writer;
    private Path path;

    public ProgramRawDump(String ip) {
        if (PropUtils.properties == null || !Boolean.parseBoolean(
                PropUtils.properties.getProperty("dump-raw-program", "false").trim())) return;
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

    public void writeDeviceData(S7CommPlusPacket packet, byte[] response) {
        if (writer == null || response == null) return;
        try {
            write("------------ HARDWARE CONFIGURATION 0x02 RESPONSE HEX BEGIN ----------");
            char[] digits = "0123456789ABCDEF".toCharArray();
            for (int offset = 0; offset < response.length; offset += 16) {
                StringBuilder line = new StringBuilder(String.format("%08X  ", offset));
                for (int i = offset; i < Math.min(offset + 16, response.length); i++)
                    line.append(digits[(response[i] & 255) >>> 4]).append(digits[response[i] & 15]).append(' ');
                write(line.toString());
            }
            write("------------ HARDWARE CONFIGURATION 0x02 RESPONSE HEX END ----------");
            if (packet != null && packet.rootObject != null) {
                write("------------ HARDWARE CONFIGURATION OBJECT JSON BEGIN ----------");
                ObjectMapper mapper = new ObjectMapper();
                mapper.setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY);
                mapper.getFactory().disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
                mapper.writerWithDefaultPrettyPrinter().writeValue(writer, packet.rootObject);
                writer.newLine();
                write("------------ HARDWARE CONFIGURATION OBJECT JSON END ----------");
                write("------------ DEVICE ADDRESS BOOK JSON BEGIN ----------");
                mapper.writerWithDefaultPrettyPrinter().writeValue(writer, HardwareConfiguration.devices(packet));
                writer.newLine();
                write("------------ DEVICE ADDRESS BOOK JSON END ----------");
            }
            writer.flush();
        } catch (IOException | RuntimeException e) {
            System.err.println("Cannot write raw hardware output " + path + ": " + e.getMessage());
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
