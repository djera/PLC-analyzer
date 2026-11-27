package djera.session.manager;

import java.util.*;
import com.google.gson.*;
import djera.analyzer.models.*;
import djera.analyzer.program.LadderRenderer;

public final class SignalExplorer {
    /** Export compact per-block traces using cached readings, without issuing PLC requests. */
    public static JsonArray blockDefinitions(List<ProgramNode> programs, Map<String, DBValue> values, boolean connected) {
        Gson gson = new Gson();
        JsonObject readings = new JsonObject();
        for (Map.Entry<String, DBValue> entry : values.entrySet()) {
            DBValue value = entry.getValue();
            if (value.actualValue == null) continue;
            JsonObject reading = new JsonObject();
            reading.addProperty("actualValue", value.actualValue);
            reading.addProperty("lastUpdateTime", value.lastUpdateTime);
            readings.add(entry.getKey(), reading);
        }
        JsonArray blocks = new JsonArray();
        long capturedAt = System.currentTimeMillis();
        for (ProgramNode source : programs) {
            JsonObject program = gson.toJsonTree(source).getAsJsonObject();
            boolean hasStl = source.networks.stream().anyMatch(network -> "STL".equals(network.language) || "SCL".equals(network.language));
            JsonObject memory = hasStl ? new JsonObject() : LadderRenderer.initialLocalMemory(program, capturedAt);
            JsonObject trace = new JsonObject();
            trace.addProperty("capturedAt", capturedAt);
            trace.addProperty("localInitialization", hasStl ? "Not established for STL/SCL block/call" : "Assumed FALSE/0 at block entry");
            if (hasStl) trace.addProperty("evaluationStatus", "requires_control_flow_evaluation");
            trace.addProperty("readingSource", "Cached readings; no fresh PLC read");
            JsonArray networks = new JsonArray();
            if (memory.size() > 1) {
                List<ProgramNode.Network> ordered = new ArrayList<>(source.networks);
                ordered.sort(Comparator.comparingInt(network -> network.position));
                for (ProgramNode.Network sourceNetwork : ordered) {
                    JsonObject network = gson.toJsonTree(sourceNetwork).getAsJsonObject();
                    JsonArray ids = new JsonArray();
                    for (String id : sourceNetwork.executionOrder) ids.add(id);
                    JsonObject snapshot = LadderRenderer.captureNetworkSnapshot(program, network, ids, readings, connected, capturedAt, memory);
                    JsonObject uses = new JsonObject();
                    for (Map.Entry<String, JsonElement> entry : snapshot.getAsJsonObject("nodes").entrySet()) {
                        JsonObject node = entry.getValue().getAsJsonObject();
                        JsonObject inputs = node.getAsJsonObject("localInputs");
                        JsonObject indices = node.getAsJsonObject("indexInputs");
                        if (inputs.size() == 0 && indices.size() == 0) continue;
                        JsonObject use = new JsonObject();
                        use.add("localInputs", inputs); use.add("indexInputs", indices);
                        uses.add(entry.getKey(), use);
                    }
                    if (uses.size() > 0 || snapshot.getAsJsonArray("issues").size() > 0) {
                        JsonObject item = new JsonObject();
                        item.addProperty("networkRefId", sourceNetwork.refId);
                        item.addProperty("networkPosition", sourceNetwork.position);
                        item.add("uses", uses); item.add("issues", snapshot.get("issues"));
                        networks.add(item);
                    }
                }
            }
            JsonObject locals = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : memory.entrySet())
                if (entry.getKey().startsWith("local:")) locals.add(entry.getKey().substring(6), entry.getValue());
            trace.add("localValues", locals); trace.add("localWrites", memory.has("$localWrites") ? memory.get("$localWrites") : new JsonArray());
            trace.add("networks", networks); program.add("localTrace", trace); blocks.add(program);
        }
        return blocks;
    }

    public static final class Reference {
        public final ProgramNode program;
        public final ProgramNode.Network network;
        public final String elementId;
        public final String pin;
        Reference(ProgramNode program, ProgramNode.Network network, String elementId, String pin) {
            this.program = program; this.network = network; this.elementId = elementId; this.pin = pin;
        }
    }

    public static Map<String, List<Reference>> index(List<ProgramNode> programs) {
        Map<String, List<Reference>> result = new LinkedHashMap<>();
        for (ProgramNode program : programs) for (ProgramNode.Network network : program.networks)
            for (ProgramNode.Element element : network.elements.values())
                for (Map.Entry<String, String> operand : element.operandRefs.entrySet()) {
                    ProgramNode.Symbol symbol = program.symbols.get(operand.getValue());
                    String direction = element.pinDirections.get(operand.getKey());
                    if (direction == null) {
                        for (Map.Entry<String, String> pin : element.pinDirections.entrySet())
                            if (pin.getKey().equalsIgnoreCase(operand.getKey())) direction = pin.getValue();
                    }
                    if (direction == null && operand.getKey().matches("(?i)out[0-9]+"))
                        direction = element.pinDirections.get("OUT1");
                    if (symbol == null || symbol.memAddress == null) continue;
                    boolean coil = element.kind == ProgramNode.ElementKind.COIL && "operand".equals(operand.getKey());
                    boolean latch = ("SR".equals(element.instruction) || "RS".equals(element.instruction))
                            && "operand".equals(operand.getKey());
                    if (coil || latch || "OUTPUT".equals(direction) || "IN_OUT".equals(direction) || "RETURN".equals(direction))
                        result.computeIfAbsent(symbol.memAddress, key -> new ArrayList<>())
                            .add(new Reference(program, network, element.id, operand.getKey()));
                }
        // IEC Q/ET may have no wire operand: the packed instance still has a defining timer block.
        for (ProgramNode program : programs) for (ProgramNode.Network network : program.networks)
            for (ProgramNode.Element element : network.elements.values()) if (element.timerMemAddress != null) {
                List<Reference> references = result.computeIfAbsent(element.timerMemAddress, key -> new ArrayList<>());
                if (references.stream().noneMatch(reference -> reference.program == program && reference.network == network && reference.elementId.equals(element.id)))
                    references.add(new Reference(program, network, element.id, "$timer"));
            }
        return result;
    }

    private static List<Reference> expandLocalWriters(List<Reference> writers) {
        List<ProgramNode> programs = new ArrayList<>();
        for (Reference writer : writers) if (!programs.contains(writer.program)) programs.add(writer.program);
        return withTimerWriters(writers, index(programs));
    }

    /** Include S5/IEC timer definitions behind contacts, preserving every writer and stopping cycles. */
    public static List<Reference> withTimerWriters(List<Reference> writers, Map<String, List<Reference>> timerWriters) {
        Map<String, Reference> expanded = new LinkedHashMap<>();
        List<Reference> pending = new ArrayList<>(writers);
        Gson gson = new Gson();
        Set<String> visited = new HashSet<>();
        for (int cursor = 0; cursor < pending.size(); cursor++) {
            Reference writer = pending.get(cursor);
            if (!visited.add(writer.program.relationId + "|" + writer.network.refId + "|" + writer.elementId)) continue;
            JsonObject program = gson.toJsonTree(writer.program).getAsJsonObject();
            JsonArray ids = new JsonArray(); ids.add(writer.elementId);
            JsonArray plan = LadderRenderer.explorationPlan(program, gson.toJsonTree(writer.network).getAsJsonObject(), ids);
            for (ProgramNode.Network network : writer.program.networks) for (JsonElement entry : plan) {
                JsonObject step = entry.getAsJsonObject();
                if (!network.refId.equals(step.get("networkRefId").getAsString())) continue;
                for (JsonElement id : step.getAsJsonArray("writerIds")) {
                    String elementId = id.getAsString();
                    Reference reference = network == writer.network && elementId.equals(writer.elementId)
                            ? writer : new Reference(writer.program, network, elementId, "operand");
                    expanded.putIfAbsent(writer.program.relationId + "|" + network.refId + "|" + elementId + "|" + reference.pin, reference);
                    JsonObject required = LadderRenderer.requiredElements(program, gson.toJsonTree(network).getAsJsonObject(), singletonId(elementId));
                    for (String requiredId : required.keySet()) {
                        ProgramNode.Element element = network.elements.get(requiredId);
                        if (element == null || element.kind != ProgramNode.ElementKind.CONTACT) continue;
                        ProgramNode.Symbol symbol = writer.program.symbols.get(element.operandRefs.get("operand"));
                        if (symbol == null || symbol.memAddress == null
                                || (!"Timer".equalsIgnoreCase(symbol.type) && symbol.timerMember == null)) continue;
                        for (Reference producer : timerWriters.getOrDefault(symbol.memAddress, Collections.emptyList()))
                            if (LadderRenderer.s5Timer(gson.toJsonTree(producer.network.elements.get(producer.elementId)).getAsJsonObject())
                                    || producer.network.elements.get(producer.elementId).timerMemAddress != null) pending.add(producer);
                    }
                }
            }
        }
        return new ArrayList<>(expanded.values());
    }

    private static JsonArray singletonId(String id) {
        JsonArray ids = new JsonArray(); ids.add(id); return ids;
    }

    public static Set<String> dependencies(List<Reference> writers) {
        Set<String> addresses = new LinkedHashSet<>();
        Gson gson = new Gson();
        for (Reference writer : expandLocalWriters(writers)) {
            JsonObject program = gson.toJsonTree(writer.program).getAsJsonObject();
            JsonObject network = gson.toJsonTree(writer.network).getAsJsonObject();
            JsonArray ids = new JsonArray(); ids.add(writer.elementId);
            JsonObject required = LadderRenderer.requiredElements(program, network, ids);
            for (String id : required.keySet()) {
                ProgramNode.Element element = writer.network.elements.get(id);
                if (element == null) continue;
                if (element.timerMemAddress != null) addresses.add(element.timerMemAddress);
                for (String refId : element.operandRefs.values()) {
                    ProgramNode.Symbol symbol = writer.program.symbols.get(refId);
                    if (symbol != null && symbol.memAddress != null && !symbol.memAddress.isEmpty()) addresses.add(symbol.memAddress);
                }
            }
        }
        return addresses;
    }

    @SuppressWarnings("unchecked")
    public static JsonElement render(Map<String, Object> payload) {
        Gson gson = new Gson();
        Map<String, List<Reference>> groups = new LinkedHashMap<>();
        for (Reference writer : expandLocalWriters((List<Reference>) payload.get("writers"))) {
            String key = writer.program.relationId + "|" + writer.network.refId;
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(writer);
        }
        JsonObject readings = gson.toJsonTree(payload.get("readings")).getAsJsonObject();
        double capturedAt = ((Number) payload.get("capturedAt")).doubleValue();
        boolean connected = Boolean.TRUE.equals(payload.get("connected"));
        JsonArray images = new JsonArray();
        for (List<Reference> writers : groups.values()) {
            Reference first = writers.get(0);
            JsonObject program = gson.toJsonTree(first.program).getAsJsonObject();
            JsonObject network = gson.toJsonTree(first.network).getAsJsonObject();
            Set<String> ids = new LinkedHashSet<>();
            JsonArray locations = new JsonArray();
            for (Reference writer : writers) {
                ids.add(writer.elementId);
                JsonObject location = new JsonObject();
                location.addProperty("elementId", writer.elementId); location.addProperty("pin", writer.pin);
                locations.add(location);
            }
            JsonArray writerIds = gson.toJsonTree(ids).getAsJsonArray();
            JsonObject snapshot = LadderRenderer.captureSnapshot(program, network, writerIds, readings, connected, capturedAt);
            JsonArray issues = snapshot.getAsJsonArray("issues");
            for (String issue : first.network.issues) issues.add(issue);
            for (JsonElement issue : LadderRenderer.layoutNetwork(network).getAsJsonArray("issues")) issues.add(issue);
            issues.add("Values were acquired for this request and may span PLC scans; cross-call and instance context are not traced.");
            JsonObject image = new JsonObject();
            image.addProperty("blockName", first.program.name); image.addProperty("blockNumber", first.program.blockNumber);
            image.addProperty("relationId", first.program.relationId); image.addProperty("networkRefId", first.network.refId);
            image.addProperty("networkPosition", first.network.position); image.add("writers", locations);
            image.add("snapshot", snapshot); image.addProperty("svg", LadderRenderer.renderSvg(program, network, snapshot));
            images.add(image);
        }
        JsonObject result = new JsonObject();
        result.addProperty("ip", String.valueOf(payload.get("ip")));
        result.addProperty("memAddress", String.valueOf(payload.get("memAddress")));
        result.add("capturedAt", gson.toJsonTree(payload.get("capturedAt"))); result.add("images", images);
        JsonArray issues = new JsonArray();
        if (images.size() == 0) issues.add("No bound writer found; local parameters and instance context are not traced.");
        result.add("issues", issues);
        return result;
    }
}
