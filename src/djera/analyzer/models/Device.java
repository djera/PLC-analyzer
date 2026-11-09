package djera.analyzer.models;

import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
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
    public final long relationId;
    public final long networkParametersRelationId;
    public volatile String status = "PENDING";
    public volatile String ipAddress;
    public volatile String subnetMask;
    public volatile String gateway;
    public volatile String error;
    public volatile long lastUpdateTime;
    public volatile Map<String, Object> deviceData;
    /** Complete reassembled, decrypted response telegram, before value decoding. */
    public volatile String rawResponseHex;

    public void retainResponse(byte[] response) {
        StringBuilder hex = new StringBuilder(response.length * 2);
        for (byte part : response) {
            hex.append(Character.forDigit((part & 255) >>> 4, 16));
            hex.append(Character.forDigit(part & 15, 16));
        }
        rawResponseHex = hex.toString();
    }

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
        this.relationId = 0x88E10000L | hardwareId;
        this.networkParametersRelationId = 0x08DD0000L | hardwareId;
    }

    /** Decode only the observed network-parameter record, retaining all attributes. */
    public void applyNetworkParameters(S7CommPlusPacket response) {
        if (response == null || response.rootObject == null)
            throw new IllegalArgumentException("Device Explore returned no object");
        Object code = response.requestData == null ? null : response.requestData.get("retCode");
        if (code instanceof byte[]) for (byte part : (byte[])code)
            if (part != 0) throw new IllegalArgumentException("Device Explore was rejected by the CPU");
        S7CommPlusPacket.S7Object object = response.rootObject;
        if (object.getRelationId() != networkParametersRelationId || object.getClassId() != 3589)
            throw new IllegalArgumentException("Unexpected Network Parameters object");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("relationId", object.getRelationId());
        data.put("classId", object.getClassId());
        data.put("classFlags", object.getClassFlags());
        data.put("attributeId", object.getAttributeId());
        ArrayList<Map<String, Object>> attributes = new ArrayList<>();
        byte[] address = null;
        for (S7CommPlusPacket.Attribute attribute : object.attributes) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("attributeId", attribute.getId());
            entry.put("value", attribute.value.inspection());
            attributes.add(entry);
            if (attribute.getId() == 233) data.put("name", attribute.getString());
            if (attribute.getId() == 3587 && attribute.value instanceof S7CommPlusPacket.BlobValue) {
                S7CommPlusPacket.BlobValue blob = (S7CommPlusPacket.BlobValue)attribute.value;
                S7CommPlusPacket.BlobValue entry4097 = blob.getSparseEntry(4097);
                address = entry4097 == null ? null : entry4097.getValue();
            }
        }
        data.put("attributes", attributes);
        deviceData = data;
        // The captured record starts 30 00 00 10 01 00 00 00, then IPv4,
        // subnet mask and router. These are configuration data, not reachability.
        byte[] header = {0x30, 0, 0, 0x10, 1, 0, 0, 0};
        if (address == null || address.length < 20)
            throw new IllegalArgumentException("No supported IPv4 configuration record in attribute 3587");
        for (int i = 0; i < header.length; i++) if (address[i] != header[i])
            throw new IllegalArgumentException("Unrecognized IPv4 configuration record; raw attributes retained");
        ipAddress = ipv4(address, 8);
        subnetMask = ipv4(address, 12);
        gateway = ipv4(address, 16);
        error = null;
        lastUpdateTime = System.currentTimeMillis();
        status = "READY";
    }

    private static String ipv4(byte[] bytes, int offset) {
        return (bytes[offset] & 255) + "." + (bytes[offset + 1] & 255) + "."
                + (bytes[offset + 2] & 255) + "." + (bytes[offset + 3] & 255);
    }

    public void fail(String message) {
        error = message;
        lastUpdateTime = System.currentTimeMillis();
        status = "ERROR";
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
