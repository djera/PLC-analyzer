package djera.analyzer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import djera.analyzer.helpers.PropUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client for the terminal-info service (ansible-terminal role "terminal-info"): a small
 * API-key-gated TCP service running directly on the kiosk, replacing the SSH+dmidecode read for
 * any terminal that has it. Not yet on every terminal, so TerminalIdentity falls back to SSH
 * when this comes back empty. Commands beyond "hardware" (os, packages, ...) are for on-demand
 * CRA software-inventory lookups, not the main BOM scan.
 */
public final class TerminalInfoClient {
    private TerminalInfoClient() { }

    private static final int CONNECT_TIMEOUT_MS = 1000;
    private static final int DEFAULT_PORT = 17621;

    public static Map<String, Object> readHardware(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        JsonObject data = request(ip, "hardware", 5000, result);
        if (data == null) return result;
        for (String key : new String[] { "manufacturer", "model", "hardwareVersion", "firmwareVersion", "serialNumber", "macAddress" }) {
            if (data.has(key)) result.put(key, data.get(key).getAsString());
        }
        result.put("ok", true);
        result.put("via", "terminal-info");
        return result;
    }

    public static Map<String, Object> readOs(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        JsonObject data = request(ip, "os", 5000, result);
        if (data == null) return result;
        result.put("ok", true);
        result.put("data", data);
        return result;
    }

    public static Map<String, Object> readPackages(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        String apiKey = PropUtils.properties.getProperty("terminal-info-api-key");
        if (apiKey == null) {
            result.put("ok", false);
            result.put("error", "Missing terminal-info-api-key in application.properties");
            return result;
        }
        int port = resolvePort();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(60000);
            JsonObject response = exchange(socket, apiKey, "packages");
            if (!response.has("ok") || !response.get("ok").getAsBoolean()) {
                result.put("ok", false);
                result.put("error", response.has("error") ? response.get("error").getAsString() : "Terminal info service returned an error");
                return result;
            }
            JsonArray packages = response.getAsJsonArray("data");
            result.put("ok", true);
            result.put("data", packages);
        } catch (IOException | RuntimeException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return result;
    }

    private static JsonObject request(String ip, String command, int readTimeoutMs, Map<String, Object> result) {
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
            JsonObject response = exchange(socket, apiKey, command);
            if (!response.has("ok") || !response.get("ok").getAsBoolean()) {
                result.put("ok", false);
                result.put("error", response.has("error") ? response.get("error").getAsString() : "Terminal info service returned an error");
                return null;
            }
            return response.getAsJsonObject("data");
        } catch (IOException | RuntimeException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return null;
        }
    }

    private static JsonObject exchange(Socket socket, String apiKey, String command) throws IOException {
        OutputStream out = socket.getOutputStream();
        out.write((apiKey + " " + command + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
        BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        String line = reader.readLine();
        if (line == null) throw new IOException("No response from terminal info service");
        JsonElement parsed = JsonParser.parseString(line);
        return parsed.getAsJsonObject();
    }

    private static int resolvePort() {
        String portProperty = PropUtils.properties.getProperty("terminal-info-port");
        return portProperty != null ? Integer.parseInt(portProperty.trim()) : DEFAULT_PORT;
    }
}
