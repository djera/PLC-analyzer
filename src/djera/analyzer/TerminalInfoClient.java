package djera.analyzer;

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
 * when this comes back empty.
 */
public final class TerminalInfoClient {
    private TerminalInfoClient() { }

    private static final int CONNECT_TIMEOUT_MS = 1000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int DEFAULT_PORT = 17621;

    public static Map<String, Object> readHardware(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        String apiKey = PropUtils.properties.getProperty("terminal-info-api-key");
        if (apiKey == null) {
            result.put("ok", false);
            result.put("error", "Missing terminal-info-api-key in application.properties");
            return result;
        }
        String portProperty = PropUtils.properties.getProperty("terminal-info-port");
        int port = portProperty != null ? Integer.parseInt(portProperty.trim()) : DEFAULT_PORT;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            OutputStream out = socket.getOutputStream();
            out.write((apiKey + " hardware\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String line = reader.readLine();
            if (line == null) throw new IOException("No response from terminal info service");
            JsonObject response = JsonParser.parseString(line).getAsJsonObject();
            if (!response.has("ok") || !response.get("ok").getAsBoolean()) {
                result.put("ok", false);
                result.put("error", response.has("error") ? response.get("error").getAsString() : "Terminal info service returned an error");
                return result;
            }
            JsonObject data = response.getAsJsonObject("data");
            for (String key : new String[] { "manufacturer", "model", "hardwareVersion", "firmwareVersion", "serialNumber" }) {
                if (data.has(key)) result.put(key, data.get(key).getAsString());
            }
            result.put("ok", true);
        } catch (IOException | RuntimeException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return result;
    }
}
