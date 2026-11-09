package djera.analyzer.models;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import djera.analyzer.models.S7CommPlusPacket.Attribute;
import djera.analyzer.models.S7CommPlusPacket.BlobValue;
import djera.analyzer.models.S7CommPlusPacket.S7Object;
import djera.analyzer.models.S7CommPlusPacket.S7Value;
import djera.analyzer.models.S7CommPlusPacket.Struct;

/** Extract device and submodule addresses from the normal Explore object tree. */
public final class HardwareConfiguration {
    private HardwareConfiguration() { }

    public static ArrayList<Device> devices(S7CommPlusPacket packet) {
        S7Object root = packet == null ? null : packet.rootObject;
        if (root == null || root.getRelationId() != 2 || root.getClassId() != 2496)
            throw new IllegalArgumentException("Expected HWConfiguration object from Explore 0x02");
        Map<Integer, Device> devices = new LinkedHashMap<>();
        collect(root, null, devices);
        return new ArrayList<>(devices.values());
    }

    private static void collect(S7Object object, Device device, Map<Integer, Device> devices) {
        long hwId = number(attribute(object, 2266));
        S7Value nameValue = attribute(object, 233);
        String name = nameValue == null ? "" : nameValue.getString();
        if (object.getClassId() == 2395 && hwId >= 0 && hwId <= 65535)
            device = devices.computeIfAbsent((int)hwId, id -> new Device(name, id));
        if (device != null) {
            S7Value parameters = attribute(object, 3587);
            if (object.getClassId() == 3589 && parameters instanceof BlobValue) {
                BlobValue ipv4 = ((BlobValue)parameters).getSparseEntry(4097);
                if (ipv4 != null) {
                    byte[] bytes = ipv4.getValue(), header = {0x30, 0, 0, 0x10, 1, 0, 0, 0};
                    boolean supported = bytes.length >= 20;
                    for (int i = 0; supported && i < header.length; i++) supported = bytes[i] == header[i];
                    if (supported) {
                        device.ipAddress = ipv4(bytes, 8);
                        device.subnetMask = ipv4(bytes, 12);
                        device.gateway = ipv4(bytes, 16);
                    }
                }
            }
            S7Value layout = attribute(object, 2316);
            if (layout instanceof Struct && ((Struct)layout).getStructId() == 3495 && hwId >= 0 && hwId <= 65535) {
                Map<Long, S7Value> fields = new LinkedHashMap<>();
                for (S7Value field : ((Struct)layout).getValues()) fields.put(field.idNumber, field);
                addMapping(device, name, "INPUT", number(fields.get(3496L)), number(fields.get(3497L)), (int)hwId);
                addMapping(device, name, "OUTPUT", number(fields.get(3498L)), number(fields.get(3499L)), (int)hwId);
            }
        }
        for (S7Object child : object.children) collect(child, device, devices);
    }

    private static S7Value attribute(S7Object object, long id) {
        for (Attribute attribute : object.attributes) if (attribute.getId() == id) return attribute.value;
        return null;
    }

    private static long number(S7Value value) {
        if (value == null) return -1;
        try { return Long.parseLong(value.getString()); }
        catch (NumberFormatException e) { return -1; }
    }

    private static void addMapping(Device device, String name, String direction, long address, long length, int hwIo) {
        if (address >= 0 && length > 0 && length <= Integer.MAX_VALUE)
            device.ioMappings.add(new Device.IoMapping(name, direction, address, (int)length, hwIo, device.hardwareId));
    }

    private static String ipv4(byte[] bytes, int offset) {
        return (bytes[offset] & 255) + "." + (bytes[offset + 1] & 255) + "."
            + (bytes[offset + 2] & 255) + "." + (bytes[offset + 3] & 255);
    }
}
