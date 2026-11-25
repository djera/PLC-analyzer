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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonGenerator;
import djera.analyzer.models.HardwareConfiguration;
import djera.analyzer.models.S7CommPlusPacket;

public final class ProgramRawDump implements AutoCloseable {
    private static final Pattern HISTORY_BLOCK = Pattern.compile("^(OB|FC|FB)([0-9]+)(?:-|;|$)");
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
        writeProgram(documents, name, blockNumber, 0L);
    }

    public void writeProgram(List<JsonNode> documents, String name, int blockNumber, long relationId) {
        if (writer == null) return;
        String blockType = blockType(documents, blockNumber, relationId);
        try {
            write("------------ " + blockType + ": " + blockNumber + " (" + name + ") SOURCE JSON BEGIN ----------");
            for (JsonNode document : documents) write(document.toPrettyString());
            write("------------ " + blockType + ": " + blockNumber + " SOURCE JSON END ----------");
            for (JsonNode document : documents) {
                JsonNode networks = document.path("Network");
                if (networks.isArray()) {
                    for (JsonNode network : networks) writeNetwork(network, blockType, blockNumber);
                } else if (networks.isObject()) writeNetwork(networks, blockType, blockNumber);
            }
            writer.flush();
        } catch (IOException e) {
            System.err.println("Cannot write raw program output " + path + ": " + e.getMessage());
            close();
        }
    }

    private static String blockType(List<JsonNode> documents, int blockNumber, long relationId) {
        String knownType = S7CommPlusPacket.S7Object.programBlockType(relationId);
        if (!knownType.isEmpty()) return knownType;
        // Without a known relation family, consult only this block's metadata,
        // never its name or references to other blocks inside its networks.
        for (JsonNode document : documents) {
            JsonNode metadata = document.path("IdentES");
            Matcher history = HISTORY_BLOCK.matcher(metadata.path("DownloadHistory").asText());
            if (history.find() && history.group(2).equals(Integer.toString(blockNumber))) return history.group(1);
            if (metadata.has("OB_Constant")) return "OB";
        }
        return "BLOCK";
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

    private void writeNetwork(JsonNode network, String blockType, int blockNumber) throws IOException {
        String label = blockType + "=" + blockNumber + " network=" + network.path("@NetPos").asText()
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
