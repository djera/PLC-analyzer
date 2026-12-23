package djera.analyzer;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import djera.analyzer.helpers.PropUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TerminalIdentity {
    private TerminalIdentity() { }

    private static final int SSH_PORT = 22;
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int COMMAND_TIMEOUT_MS = 8000;
    private static final String BIOS_MARKER = "---BIOS---";

    private static final Pattern MANUFACTURER_PATTERN = Pattern.compile("(?m)^\\s*Manufacturer:\\s*(.+)$");
    private static final Pattern PRODUCT_NAME_PATTERN = Pattern.compile("(?m)^\\s*Product Name:\\s*(.+)$");
    private static final Pattern VERSION_PATTERN = Pattern.compile("(?m)^\\s*Version:\\s*(.+)$");
    private static final Pattern SERIAL_PATTERN = Pattern.compile("(?m)^\\s*Serial Number:\\s*(.+)$");

    public static Map<String, Object> read(String ip) {
        Map<String, Object> viaInfoService = TerminalInfoClient.readHardware(ip);
        if (Boolean.TRUE.equals(viaInfoService.get("ok"))) return viaInfoService;
        Map<String, Object> result = readViaSsh(ip);
        result.put("infoServiceError", viaInfoService.get("error"));
        return result;
    }

    private static Map<String, Object> readViaSsh(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ip", ip);
        String user = PropUtils.properties.getProperty("terminal-ssh-user");
        String password = PropUtils.properties.getProperty("terminal-ssh-password");
        if (user == null || password == null) {
            result.put("ok", false);
            result.put("error", "Missing terminal-ssh-user/terminal-ssh-password in application.properties");
            return result;
        }
        Session session = null;
        try {
            JSch jsch = new JSch();
            session = jsch.getSession(user, ip, SSH_PORT);
            session.setPassword(password.getBytes(StandardCharsets.UTF_8));
            session.setConfig("StrictHostKeyChecking", "no");
            session.connect(CONNECT_TIMEOUT_MS);

            String output = exec(session, "sudo -n dmidecode -t system; echo '" + BIOS_MARKER + "'; sudo -n dmidecode -t bios");
            int markerIndex = output.indexOf(BIOS_MARKER);
            String systemBlock = markerIndex >= 0 ? output.substring(0, markerIndex) : output;
            String biosBlock = markerIndex >= 0 ? output.substring(markerIndex + BIOS_MARKER.length()) : "";

            putIfMeaningful(result, "manufacturer", firstMatch(MANUFACTURER_PATTERN, systemBlock));
            putIfMeaningful(result, "model", firstMatch(PRODUCT_NAME_PATTERN, systemBlock));
            putIfMeaningful(result, "hardwareVersion", firstMatch(VERSION_PATTERN, systemBlock));
            putIfMeaningful(result, "serialNumber", firstMatch(SERIAL_PATTERN, systemBlock));
            putIfMeaningful(result, "firmwareVersion", firstMatch(VERSION_PATTERN, biosBlock));
            result.put("ok", true);
            result.put("via", "terminal-ssh");
        } catch (JSchException | IOException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            if (session != null && session.isConnected()) session.disconnect();
        }
        return result;
    }

    private static String exec(Session session, String command) throws JSchException, IOException {
        ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand(command);
        channel.setInputStream(null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        channel.setOutputStream(out);
        channel.setErrStream(out);
        channel.connect(CONNECT_TIMEOUT_MS);
        long deadline = System.currentTimeMillis() + COMMAND_TIMEOUT_MS;
        try {
            while (!channel.isClosed()) {
                if (System.currentTimeMillis() > deadline) throw new IOException("Command timed out: " + command);
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for command", e);
                }
            }
        } finally {
            channel.disconnect();
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String firstMatch(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private static void putIfMeaningful(Map<String, Object> result, String key, String value) {
        if (value == null || value.isEmpty()) return;
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("not specified") || lower.equals("default string") || lower.startsWith("to be filled")) return;
        result.put(key, value);
    }
}
