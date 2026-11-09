package djera.analyzer.models;

import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.JsonNode;

/** A station referenced by a HW_DEVICE constant in the uploaded metadata. */
public final class Device implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final Pattern XML_ESCAPE = Pattern.compile("_x([0-9a-fA-F]{4})_");
    public final String name;
    public final int hardwareId;
    public String ipAddress;
    public String subnetMask;
    public String gateway;

    public Map<String, Object> addressData() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("hardwareId", hardwareId);
        result.put("ipAddress", ipAddress);
        result.put("subnetMask", subnetMask);
        result.put("gateway", gateway);
        return result;
    }

    public Device(String name, int hardwareId) {
        this.name = name;
        this.hardwareId = hardwareId;
    }

    public static void collect(List<JsonNode> documents, Map<Integer, Device> devices) {
        if (documents == null) return;
        for (JsonNode document : documents) {
            if (document == null) continue;
            JsonNode identifiers = document.path("IdentContainer").path("Ident");
            if (identifiers.isArray()) {
                for (JsonNode identifier : identifiers) collectIdentifier(identifier, devices);
            } else if (identifiers.isObject()) collectIdentifier(identifiers, devices);
        }
    }

    private static void collectIdentifier(JsonNode identifier, Map<Integer, Device> devices) {
        JsonNode constant = identifier.path("Access").path("Constant");
        if (!"HW_DEVICE".equalsIgnoreCase(constant.path("@Type").asText())) return;
        String value = constant.path("@ValueString").asText("").trim();
        int hardwareId;
        try { hardwareId = Integer.parseInt(value); }
        catch (NumberFormatException e) { return; }
        if (hardwareId < 0 || hardwareId > 65535) return;
        String encodedName = identifier.path("@Name").asText("");
        Matcher matcher = XML_ESCAPE.matcher(encodedName);
        StringBuffer name = new StringBuffer();
        while (matcher.find()) matcher.appendReplacement(name,
                Matcher.quoteReplacement(String.valueOf((char)Integer.parseInt(matcher.group(1), 16))));
        matcher.appendTail(name);
        devices.putIfAbsent(hardwareId, new Device(name.toString(), hardwareId));
    }
}
