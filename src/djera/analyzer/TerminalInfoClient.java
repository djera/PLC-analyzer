package djera.analyzer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import djera.analyzer.helpers.PropUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Client for the terminal-info service (ansible-terminal role "terminal-info"): a small
 * API-key-gated TCP service running directly on the kiosk, replacing the SSH+dmidecode read for
 * any terminal that has it. Not yet on every terminal, so TerminalIdentity falls back to SSH
 * when this comes back empty. Commands beyond "hardware" (os, packages, ...) are for on-demand
 * CRA software-inventory lookups, not the main BOM scan. The service stores each command's last
 * result under ~/bom on the terminal. Mode MODE_DEFAULT serves the stored copy if present, else
 * generates and stores it; MODE_REFRESH always regenerates; MODE_CHECK only reports whether a
 * stored copy exists, without ever generating one.
 */
public final class TerminalInfoClient {
    private TerminalInfoClient() { }

    public static final String MODE_DEFAULT = "";
    public static final String MODE_REFRESH = "refresh";
    public static final String MODE_CHECK = "check";

    private static final int CONNECT_TIMEOUT_MS = 1000;
    private static final int DEFAULT_PORT = 17621;

    public static Map<String, Object> readHardware(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        JsonElement data = request(ip, "hardware", MODE_DEFAULT, 5000, result);
        if (data == null) return result;
        JsonObject hardware = data.getAsJsonObject();
        for (String key : new String[] { "manufacturer", "model", "hardwareVersion", "firmwareVersion", "serialNumber", "macAddress" }) {
            if (hardware.has(key)) result.put(key, hardware.get(key).getAsString());
        }
        result.put("via", "terminal-info");
        return result;
    }

    public static Map<String, Object> readOs(String ip, String mode) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        JsonElement data = request(ip, "os", mode, 5000, result);
        if (data != null) result.put("data", data);
        return result;
    }

    public static Map<String, Object> readPackages(String ip, String mode) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        JsonElement data = request(ip, "packages", mode, 60000, result);
        if (data != null) result.put("data", data);
        return result;
    }

    private static JsonElement request(String ip, String command, String mode, int readTimeoutMs, Map<String, Object> result) {
        String apiKey = PropUtils.properties.getProperty("terminal-info-api-key");
        if (apiKey == null) {
            result.put("ok", false);
            result.put("error", "Missing terminal-info-api-key in application.properties");
            return null;
        }
        int port = resolvePort();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(readTimeoutMs);
            JsonObject response = exchange(socket, apiKey, command, mode);
            if (!response.has("ok") || !response.get("ok").getAsBoolean()) {
                result.put("ok", false);
                result.put("error", response.has("error") ? response.get("error").getAsString() : "Terminal info service returned an error");
                return null;
            }
            if (response.has("exists")) result.put("exists", response.get("exists").getAsBoolean());
            if (response.has("generating")) result.put("generating", response.get("generating").getAsBoolean());
            if (response.has("generatedAt")) result.put("generatedAt", response.get("generatedAt").getAsString());
            if (response.has("alreadyStored")) result.put("alreadyStored", response.get("alreadyStored").getAsBoolean());
            result.put("ok", true);
            return response.has("data") ? response.get("data") : null;
        } catch (IOException | RuntimeException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return null;
        }
    }

    private static JsonObject exchange(Socket socket, String apiKey, String command, String mode) throws IOException {
        OutputStream out = socket.getOutputStream();
        String line = mode.isEmpty() ? apiKey + " " + command + "\n" : apiKey + " " + command + " " + mode + "\n";
        out.write(line.getBytes(StandardCharsets.UTF_8));
        out.flush();
        InputStream in = socket.getInputStream();
        byte[] lengthBytes = readFully(in, 4);
        int length = ((lengthBytes[0] & 0xFF) << 24) | ((lengthBytes[1] & 0xFF) << 16) | ((lengthBytes[2] & 0xFF) << 8) | (lengthBytes[3] & 0xFF);
        byte[] compressed = readFully(in, length);
        String json = new String(gunzip(compressed), StandardCharsets.UTF_8);
        JsonElement parsed = JsonParser.parseString(json);
        return parsed.getAsJsonObject();
    }

    private static byte[] readFully(InputStream in, int length) throws IOException {
        byte[] buffer = new byte[length];
        int read = 0;
        while (read < length) {
            int count = in.read(buffer, read, length - read);
            if (count < 0) throw new IOException("Connection closed before expected data was received");
            read += count;
        }
        return buffer;
    }

    private static byte[] gunzip(byte[] compressed) throws IOException {
        try (GZIPInputStream gzipIn = new GZIPInputStream(new ByteArrayInputStream(compressed));
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = gzipIn.read(buffer)) != -1) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    private static int resolvePort() {
        String portProperty = PropUtils.properties.getProperty("terminal-info-port");
        return portProperty != null ? Integer.parseInt(portProperty.trim()) : DEFAULT_PORT;
    }
}
