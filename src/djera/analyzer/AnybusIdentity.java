package djera.analyzer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HMS Industrial Networks' Anybus CompactCom PROFINET modules carry no serial/firmware in
 * their SNMP sysDescr at all (just a static family description, confirmed live), but do run a
 * small built-in diagnostics web page (netinfo.htm) with exactly those fields in a plain HTML
 * table - also confirmed live. Read-only GET, same safety class as the SNMP/DCP reads
 * elsewhere here. java.net.http.HttpClient needs Java 11; this box runs Java 8.
 */
public final class AnybusIdentity {
    private AnybusIdentity() { }

    private static final Pattern TITLE_PATTERN = Pattern.compile("<title>([^<]+)</title>");
    private static final Pattern SERIAL_PATTERN = Pattern.compile("Serial#:</td>\\s*<td[^>]*>([^<]+)</td>");
    private static final Pattern FIRMWARE_PATTERN = Pattern.compile("Firmware version:</td>\\s*<td[^>]*>([^<]+)</td>");

    public static Map<String, Object> read(String ip) {
        Map<String, Object> result = new LinkedHashMap<>();
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http://" + ip + "/netinfo.htm");
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(2000);
            connection.setRequestMethod("GET");
            int status = connection.getResponseCode();
            if (status != 200) {
                result.put("ok", false);
                result.put("error", "HTTP " + status);
                return result;
            }
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.ISO_8859_1))) {
                String line;
                while ((line = reader.readLine()) != null) body.append(line).append('\n');
            }
            String html = body.toString();
            result.put("ok", true);
            result.put("manufacturer", "HMS Industrial Networks");
            Matcher title = TITLE_PATTERN.matcher(html);
            if (title.find()) result.put("model", title.group(1).trim());
            Matcher serial = SERIAL_PATTERN.matcher(html);
            if (serial.find()) result.put("serialNumber", serial.group(1).trim());
            Matcher firmware = FIRMWARE_PATTERN.matcher(html);
            if (firmware.find()) result.put("firmwareVersion", firmware.group(1).trim());
        } catch (IOException e) {
            result.put("ok", false);
            result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            if (connection != null) connection.disconnect();
        }
        return result;
    }
}
