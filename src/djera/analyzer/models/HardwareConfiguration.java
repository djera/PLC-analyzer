package djera.analyzer.models;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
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

    /**
     * Debug: dump every attribute of the device object with this hardware ID, plus its whole
     * descendant subtree (submodules/ports/etc) with class IDs and attributes - looking for
     * whatever carries the PROFINET diagnostic/logical address (LADDR) used by RDREC, since
     * attribute 2266 (the hardwareId we already use) turned out not to be it.
     */
    public static Map<String, Object> dumpDeviceAttributes(S7CommPlusPacket packet, int hardwareId) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (packet == null || packet.rootObject == null) {
            result.put("error", "No live device data for this session");
            return result;
        }
        S7Object found = findDevice(packet.rootObject, hardwareId);
        if (found == null) {
            result.put("error", "No device object with hardwareId " + hardwareId + " found in the current session tree");
            return result;
        }
        result.put("subtree", dumpObject(found, 0));
        return result;
    }

    private static S7Object findDevice(S7Object object, int hardwareId) {
        if (object.getClassId() == 2395 && number(attribute(object, 2266)) == hardwareId) return object;
        for (S7Object child : object.children) {
            S7Object found = findDevice(child, hardwareId);
            if (found != null) return found;
        }
        return null;
    }

    private static Map<String, Object> dumpObject(S7Object object, int depth) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("relationId", object.getRelationId());
        node.put("classId", object.getClassId());
        Map<String, String> attributes = new LinkedHashMap<>();
        for (Attribute attribute : object.attributes) {
            try {
                attributes.put(String.valueOf(attribute.getId()), attribute.getString());
            } catch (RuntimeException e) {
                attributes.put(String.valueOf(attribute.getId()), "<unreadable: " + e.getMessage() + ">");
            }
        }
        node.put("attributes", attributes);
        if (depth < 4) {
            List<Map<String, Object>> children = new ArrayList<>();
            for (S7Object child : object.children) children.add(dumpObject(child, depth + 1));
            node.put("children", children);
        } else {
            node.put("children", "<truncated at depth 4>");
        }
        return node;
    }

    private static String ipv4(byte[] bytes, int offset) {
        return (bytes[offset] & 255) + "." + (bytes[offset + 1] & 255) + "."
            + (bytes[offset + 2] & 255) + "." + (bytes[offset + 3] & 255);
    }

    /** Compact, on-demand logical network view. Relations never imply physical cable links. */
    public static Map<String, Object> network(S7CommPlusPacket packet) {
        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, Object>> controllers = new ArrayList<>(), unassigned = new ArrayList<>();
        result.put("available", packet != null && packet.rootObject != null);
        result.put("controllers", controllers);
        result.put("unassignedDevices", unassigned);
        if (packet == null || packet.rootObject == null) return result;
        Map<Integer, Device> devices = new LinkedHashMap<>();
        for (Device device : devices(packet)) devices.put(device.hardwareId, device);
        Map<Long, S7Object> objects = new LinkedHashMap<>(), parents = new LinkedHashMap<>();
        index(packet.rootObject, null, objects, parents);
        Map<Long, Map<String, Object>> controllerNodes = new LinkedHashMap<>();
        Set<Long> assigned = new LinkedHashSet<>();
        for (S7Object object : objects.values()) {
            if (object.getClassId() != 2285) continue;
            List<Map<String, Object>> ports = new ArrayList<>(), networks = new ArrayList<>(), systems = new ArrayList<>();
            for (long id : related(object, 2270)) {
                S7Object port = objects.get(id);
                if (port != null && port.getClassId() == 2386) ports.add(node(port));
            }
            for (long id : related(object, 4590)) {
                S7Object subnet = objects.get(id);
                if (subnet != null) networks.add(node(subnet));
            }
            Set<Long> systemIds = new LinkedHashSet<>(related(object, 2381));
            for (long id : related(object, 2270))
                if (objects.containsKey(id) && objects.get(id).getClassId() == 2400) systemIds.add(id);
            for (long id : systemIds) {
                S7Object system = objects.get(id);
                if (system == null || system.getClassId() != 2400) continue;
                Map<String, Object> systemNode = node(system);
                List<Map<String, Object>> members = new ArrayList<>();
                Set<Long> memberIds = new LinkedHashSet<>(related(system, 2270));
                for (S7Object child : system.children) if (child.getClassId() == 2395) memberIds.add(child.getRelationId());
                for (long memberId : memberIds) {
                    S7Object device = objects.get(memberId);
                    if (device != null && device.getClassId() == 2395) {
                        members.add(deviceNode(device, devices)); assigned.add(memberId);
                    }
                }
                systemNode.put("devices", members); systems.add(systemNode);
            }
            if (ports.isEmpty() && networks.isEmpty() && systems.isEmpty()) continue;
            S7Object controller = parents.get(object.getRelationId());
            while (controller != null && controller.getClassId() != 2131)
                controller = parents.get(controller.getRelationId());
            if (controller == null) controller = packet.rootObject;
            Map<String, Object> controllerNode = controllerNodes.get(controller.getRelationId());
            if (controllerNode == null) {
                controllerNode = node(controller); controllerNode.put("interfaces", new ArrayList<Map<String, Object>>());
                controllerNodes.put(controller.getRelationId(), controllerNode); controllers.add(controllerNode);
            }
            Map<String, Object> interfaceNode = node(object);
            Device address = new Device("", -1);
            collect(object, address, new LinkedHashMap<Integer, Device>());
            interfaceNode.put("ipAddress", address.ipAddress);
            interfaceNode.put("ports", ports); interfaceNode.put("networks", networks); interfaceNode.put("ioSystems", systems);
            interfaces(controllerNode).add(interfaceNode);
        }
        for (S7Object object : objects.values())
            if (object.getClassId() == 2395 && !assigned.contains(object.getRelationId())) unassigned.add(deviceNode(object, devices));
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> interfaces(Map<String, Object> controller) {
        return (List<Map<String, Object>>)controller.get("interfaces");
    }

    private static void index(S7Object object, S7Object parent, Map<Long, S7Object> objects, Map<Long, S7Object> parents) {
        objects.put(object.getRelationId(), object);
        if (parent != null) parents.put(object.getRelationId(), parent);
        for (S7Object child : object.children) index(child, object, objects, parents);
    }

    private static List<Long> related(S7Object object, long relation) {
        return object.relations == null ? Collections.emptyList() : object.relations.getOrDefault(relation, Collections.emptyList());
    }

    private static Map<String, Object> node(S7Object object) {
        Map<String, Object> node = new LinkedHashMap<>();
        S7Value name = attribute(object, 233);
        node.put("name", name == null ? "" : name.getString());
        node.put("relationId", object.getRelationId());
        long hwId = number(attribute(object, 2266));
        node.put("hardwareId", hwId < 0 ? null : hwId);
        return node;
    }

    private static Map<String, Object> deviceNode(S7Object object, Map<Integer, Device> devices) {
        Map<String, Object> node = node(object);
        Device device = devices.get((int)number(attribute(object, 2266)));
        node.put("ipAddress", device == null ? null : device.ipAddress);
        node.put("ioMappings", device == null ? Collections.emptyList() : device.ioMappings);
        List<Map<String, Object>> ports = new ArrayList<>();
        collectPorts(object, ports);
        node.put("ports", ports);
        return node;
    }

    private static void collectPorts(S7Object object, List<Map<String, Object>> ports) {
        S7Value name = attribute(object, 233);
        if (object.getClassId() == 2386 || ((object.getClassId() == 2394 || object.getClassId() == 2998) && name != null
                && name.getString().matches("(?i)^port[ _]?[0-9].*"))) ports.add(node(object));
        for (S7Object child : object.children) collectPorts(child, ports);
    }
}
