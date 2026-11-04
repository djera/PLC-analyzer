package djera.analyzer.program;

import com.google.gson.*;

/** Portable rendering methods are also emitted as JavaScript by generate-ladder.mjs. */
public final class LadderRenderer {
    private LadderRenderer() { }

    private static JsonObject object() { return new JsonObject(); }
    private static JsonObject copy(JsonObject value) { return value.deepCopy(); }
    private static JsonObject object(JsonElement value) { return value != null && value.isJsonObject() ? value.getAsJsonObject() : object(); }
    private static JsonArray array() { return new JsonArray(); }
    private static JsonObject child(JsonObject value, String key) { return object(value.get(key)); }
    private static JsonArray list(JsonObject value, String key) { JsonElement v = value.get(key); return v != null && v.isJsonArray() ? v.getAsJsonArray() : array(); }
    private static String text(JsonObject value, String key) { JsonElement v = value.get(key); return v == null || v.isJsonNull() ? "" : v.getAsString(); }
    private static double number(JsonObject value, String key) { JsonElement v = value.get(key); return v == null || v.isJsonNull() ? 0 : v.getAsDouble(); }
    private static boolean flag(JsonObject value, String key) { JsonElement v = value.get(key); return v != null && !v.isJsonNull() && v.getAsBoolean(); }
    private static boolean has(JsonObject value, String key) { return value.has(key) && !value.get(key).isJsonNull(); }
    private static String[] keys(JsonObject value) {
        java.util.List<String> result = new java.util.ArrayList<>(value.keySet());
        result.sort((a, b) -> {
            long ai = propertyIndex(a), bi = propertyIndex(b);
            return ai < 0 ? bi < 0 ? 0 : 1 : bi < 0 ? -1 : Long.compare(ai, bi);
        });
        return result.toArray(new String[0]);
    }
    private static long propertyIndex(String value) {
        try { long n = Long.parseLong(value); return n >= 0 && n < 4294967295L && Long.toString(n).equals(value) ? n : -1; }
        catch (NumberFormatException e) { return -1; }
    }
    private static int length(JsonArray value) { return value.size(); }
    private static String string(JsonElement value) { return value.getAsString(); }
    private static boolean contains(JsonArray value, String item) { for (JsonElement v : value) if (item.equals(v.getAsString())) return true; return false; }
    private static void add(JsonArray value, String item) { value.add(item); }
    private static void add(JsonArray value, JsonElement item) { value.add(item); }
    private static void put(JsonObject value, String key, String item) { value.addProperty(key, item); }
    private static void put(JsonObject value, String key, double item) { value.addProperty(key, item); }
    private static void put(JsonObject value, String key, boolean item) { value.addProperty(key, item); }
    private static void put(JsonObject value, String key, JsonElement item) { value.add(key, item); }
    private static boolean eq(String a, String b) { return a.equals(b); }
    private static String normalized(String value) { return value.trim().toLowerCase(java.util.Locale.ROOT); }
    private static String numeric(double value) { return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }
    private static String escape(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;"); }
    private static int stringLength(String value) { return value.length(); }
    private static String slice(String value, int from, int to) { return value.substring(from, Math.min(to, value.length())); }
    private static int lastDot(String value) { return value.lastIndexOf('.', 30); }

    // @js-begin
    public static String localKey(JsonObject program, String refId) {
        JsonObject symbol = child(child(program, "symbols"), refId);
        String name = text(symbol, "name");
        return eq(text(symbol, "memAddress"), "") && name.startsWith("#") ? name : "";
    }

    public static boolean writesOperand(JsonObject element, String pin) {
        String direction = text(child(element, "pinDirections"), pin);
        return (eq(text(element, "kind"), "COIL") && eq(pin, "operand")) || eq(direction, "OUTPUT") || eq(direction, "IN_OUT") || eq(direction, "RETURN");
    }

    public static String precedingWriter(JsonObject program, JsonObject network, String consumer, String key) {
        String writer = "";
        for (JsonElement entry : list(network, "executionOrder")) {
            String id = string(entry);
            if (eq(id, consumer)) return writer;
            JsonObject element = child(child(network, "elements"), id);
            for (String pin : keys(child(element, "operandRefs"))) {
                if (writesOperand(element, pin) && eq(localKey(program, text(child(element, "operandRefs"), pin)), key)) writer = id;
            }
        }
        return "";
    }

    public static void requireElement(String id, JsonObject program, JsonObject network, JsonObject required) {
        if (has(required, id)) return;
        put(required, id, true);
        JsonObject element = child(child(network, "elements"), id);
        for (JsonElement entry : list(element, "incoming")) requireElement(text(object(entry), "fromElementId"), program, network, required);
        for (String pin : keys(child(element, "operandRefs"))) {
            if (writesOperand(element, pin) && !eq(text(child(element, "pinDirections"), pin), "IN_OUT")) continue;
            String key = localKey(program, text(child(element, "operandRefs"), pin));
            if (eq(key, "")) continue;
            String writer = precedingWriter(program, network, id, key);
            if (!eq(writer, "")) requireElement(writer, program, network, required);
        }
    }

    public static JsonObject requiredElements(JsonObject program, JsonObject network, JsonArray writerIds) {
        JsonObject required = object();
        for (JsonElement entry : writerIds) requireElement(string(entry), program, network, required);
        return required;
    }

    public static String invert(String state) {
        return eq(state, "ON") ? "OFF" : eq(state, "OFF") ? "ON" : "UNKNOWN";
    }

    public static String any(JsonArray states) {
        if (contains(states, "ON")) return "ON";
        return length(states) == 0 || contains(states, "UNKNOWN") ? "UNKNOWN" : "OFF";
    }

    public static String all(JsonArray states) {
        if (contains(states, "OFF")) return "OFF";
        return length(states) == 0 || contains(states, "UNKNOWN") ? "UNKNOWN" : "ON";
    }

    public static double rank(String id, JsonObject elements, JsonObject members, JsonObject ranks, JsonObject visiting, JsonArray issues) {
        if (has(ranks, id)) return number(ranks, id);
        if (flag(visiting, id)) {
            if (!contains(issues, "A connection cycle needs a dedicated layout.")) add(issues, "A connection cycle needs a dedicated layout.");
            return 0;
        }
        put(visiting, id, true);
        double result = 0;
        for (JsonElement entry : list(child(elements, id), "incoming")) {
            JsonObject edge = object(entry);
            String parent = text(edge, "fromElementId");
            if (has(members, parent)) result = Math.max(result, rank(parent, elements, members, ranks, visiting, issues));
        }
        put(visiting, id, false);
        put(ranks, id, result + 1);
        return result + 1;
    }

    public static void place(String id, double row, JsonObject elements, JsonObject members, JsonObject rows, JsonObject state) {
        if (has(rows, id)) return;
        put(rows, id, row);
        put(state, "maxRow", Math.max(number(state, "maxRow"), row));
        JsonObject parents = object();
        boolean first = true;
        for (JsonElement entry : list(child(elements, id), "incoming")) {
            String parent = text(object(entry), "fromElementId");
            if (!has(members, parent) || has(parents, parent)) continue;
            put(parents, parent, true);
            place(parent, first ? row : number(state, "maxRow") + 1, elements, members, rows, state);
            first = false;
        }
    }

    public static JsonObject layoutNetwork(JsonObject network) {
        JsonObject elements = child(network, "elements");
        JsonObject positions = object();
        JsonArray issues = array();
        double baseRow = 0;
        for (JsonElement entry : list(network, "rungs")) {
            JsonArray ids = list(object(entry), "elementIds");
            JsonObject members = object();
            JsonObject ranks = object();
            JsonObject visiting = object();
            JsonObject rows = object();
            JsonObject state = object();
            JsonArray terminals = array();
            for (JsonElement item : ids) put(members, string(item), true);
            double lastColumn = 3;
            for (JsonElement item : ids) lastColumn = Math.max(lastColumn, rank(string(item), elements, members, ranks, visiting, issues));
            for (JsonElement item : ids) {
                String id = string(item);
                boolean terminal = true;
                for (JsonElement edge : list(child(elements, id), "outgoing")) {
                    if (has(members, text(object(edge), "toElementId"))) terminal = false;
                }
                if (terminal) add(terminals, id);
            }
            boolean first = true;
            for (JsonElement item : terminals) {
                place(string(item), first ? 0 : number(state, "maxRow") + 1, elements, members, rows, state);
                first = false;
            }
            for (JsonElement item : ids) {
                String id = string(item);
                if (!has(rows, id)) place(id, number(state, "maxRow") + 1, elements, members, rows, state);
                JsonObject point = object();
                boolean terminal = contains(terminals, id);
                put(point, "x", 140 + ((terminal ? lastColumn : number(ranks, id)) - 1) * 210);
                put(point, "y", 100 + (baseRow + number(rows, id)) * 105);
                put(point, "terminal", terminal);
                put(positions, id, point);
            }
            baseRow += number(state, "maxRow") + 1.45;
        }
        double width = 820;
        double height = 185;
        for (String id : keys(positions)) {
            width = Math.max(width, number(child(positions, id), "x") + 95);
            height = Math.max(height, number(child(positions, id), "y") + 65);
        }
        for (String id : keys(positions)) {
            JsonObject point = child(positions, id);
            if (flag(point, "terminal")) put(point, "x", width - 90);
        }
        JsonObject result = object();
        put(result, "positions", positions); put(result, "width", width); put(result, "height", height); put(result, "issues", issues);
        return result;
    }

    public static JsonObject sample(String refId, JsonObject program, JsonObject readings, boolean connected, double capturedAt, JsonObject samples) {
        if (has(samples, refId)) return child(samples, refId);
        JsonObject symbol = child(child(program, "symbols"), refId);
        String address = text(symbol, "memAddress");
        JsonObject reading = child(readings, address);
        double age = capturedAt - number(reading, "lastUpdateTime");
        boolean fresh = connected && has(readings, address) && has(reading, "lastUpdateTime") && !flag(reading, "stale") && age >= -1000 && age <= 2000;
        String raw = fresh ? normalized(text(reading, "actualValue")) : "";
        String state = eq(raw, "true") || eq(raw, "1") ? "ON" : eq(raw, "false") || eq(raw, "0") ? "OFF" : "UNKNOWN";
        String reason = !connected ? "Disconnected" : eq(address, "") ? "No matching readable address" : !has(readings, address) ? "Not observed" : !fresh ? "Reading outside the 2-second snapshot window" : eq(state, "UNKNOWN") ? "Not a Boolean reading" : "";
        JsonObject result = object();
        put(result, "refId", refId); put(result, "name", eq(text(symbol, "name"), "") ? refId : text(symbol, "name"));
        put(result, "address", text(symbol, "address")); put(result, "state", state); put(result, "reason", reason);
        put(result, "lastUpdateTime", reading.get("lastUpdateTime")); put(result, "value", reading.get("actualValue"));
        String literal = normalized(text(symbol, "name"));
        if (eq(address, "") && eq(text(symbol, "address"), "") && (eq(literal, "1") || eq(literal, "0"))) {
            boolean value = eq(literal, "1");
            put(result, "state", value ? "ON" : "OFF"); put(result, "reason", "");
            put(result, "value", value);
        }
        put(samples, refId, result);
        return result;
    }

    public static String evaluate(String id, JsonObject program, JsonObject network, JsonObject readings, boolean connected, double capturedAt, JsonObject nodes, JsonObject samples, JsonObject visiting, JsonArray issues, JsonObject memory, boolean ordered) {
        if (has(nodes, id)) return text(child(nodes, id), "output");
        if (flag(visiting, id)) { add(issues, "Connection cycle at element " + id + "; its state is unknown."); return "UNKNOWN"; }
        JsonObject elements = child(network, "elements");
        if (!has(elements, id)) { add(issues, "Missing element " + id); return "UNKNOWN"; }
        JsonObject element = child(elements, id);
        put(visiting, id, true);
        JsonObject pinStates = object();
        for (JsonElement entry : list(element, "incoming")) {
            JsonObject edge = object(entry);
            String pin = text(edge, "toPin");
            if (!has(pinStates, pin)) put(pinStates, pin, array());
            String parent = text(edge, "fromElementId");
            if (ordered) {
                if (!has(nodes, parent)) add(issues, "Upstream element " + parent + " was not evaluated before " + id);
                add(list(pinStates, pin), has(nodes, parent) ? text(child(nodes, parent), "output") : "UNKNOWN");
            } else add(list(pinStates, pin), evaluate(parent, program, network, readings, connected, capturedAt, nodes, samples, visiting, issues, memory, false));
        }
        JsonArray inputs = array();
        for (String pin : keys(pinStates)) {
            String state = any(list(pinStates, pin));
            add(inputs, contains(list(element, "negatedPins"), pin) ? invert(state) : state);
        }
        String kind = text(element, "kind");
        if (eq(kind, "OR") && length(inputs) < number(child(element, "templateValues"), "Card")) add(inputs, "UNKNOWN");
        String input = any(inputs);
        String refId = text(child(element, "operandRefs"), "operand");
        JsonObject operand = object();
        if (!eq(refId, "")) operand = copy(sample(refId, program, readings, connected, capturedAt, samples));
        String key = localKey(program, refId);
        if (!eq(key, "") && has(memory, key)) {
            JsonObject stored = child(memory, key);
            put(operand, "state", text(stored, "state")); put(operand, "value", stored.get("value"));
            put(operand, "reason", "Computed from preceding write"); put(operand, "sourceElementId", text(stored, "sourceElementId"));
            put(operand, "lastUpdateTime", capturedAt);
        }
        for (String pin : keys(child(element, "operandRefs"))) sample(text(child(element, "operandRefs"), pin), program, readings, connected, capturedAt, samples);
        boolean negated = contains(list(element, "negatedPins"), "operand");
        String condition = "UNKNOWN";
        String output = "UNKNOWN";
        String expected = "UNKNOWN";
        if (eq(kind, "POWER_RAIL")) output = "ON";
        else if (eq(kind, "CONTACT")) {
            condition = has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            if (negated) condition = invert(condition);
            JsonArray states = array(); add(states, input); add(states, condition); output = all(states);
        } else if (eq(kind, "COIL")) { output = input; expected = negated ? invert(input) : input; }
        else if (eq(kind, "OR")) output = any(inputs);
        else add(issues, "Unsupported element " + id + ": " + text(element, "gate"));
        if (contains(list(element, "negatedPins"), "out")) output = invert(output);
        for (String pin : keys(child(element, "operandRefs"))) {
            if (!writesOperand(element, pin)) continue;
            String writtenKey = localKey(program, text(child(element, "operandRefs"), pin));
            if (eq(writtenKey, "")) continue;
            JsonObject stored = object();
            String state = eq(kind, "COIL") ? expected : "UNKNOWN";
            put(stored, "state", state); put(stored, "sourceElementId", id);
            if (!eq(state, "UNKNOWN")) put(stored, "value", eq(state, "ON"));
            put(memory, writtenKey, stored);
            if (eq(pin, "operand")) {
                put(operand, "state", state); put(operand, "value", stored.get("value"));
                put(operand, "reason", "Computed local write"); put(operand, "lastUpdateTime", capturedAt);
                put(operand, "sourceElementId", "");
            }
        }
        JsonObject node = object();
        put(node, "id", id); put(node, "kind", kind); put(node, "gate", text(element, "gate"));
        put(node, "input", input); put(node, "condition", condition); put(node, "output", output);
        put(node, "expectedValue", expected); put(node, "negated", negated);
        if (!eq(refId, "")) put(node, "operand", operand);
        if (!eq(refId, "") && !eq(key, "")) put(samples, refId, copy(operand));
        put(nodes, id, node); put(visiting, id, false);
        return output;
    }

    public static void traceOff(String id, JsonObject network, JsonObject nodes, JsonObject visited, JsonArray blockers) {
        if (has(visited, id) || !has(nodes, id) || !eq(text(child(nodes, id), "output"), "OFF")) return;
        put(visited, id, true);
        JsonObject node = child(nodes, id);
        if (eq(text(node, "kind"), "CONTACT") && eq(text(node, "condition"), "OFF")) add(blockers, id);
        String source = text(child(node, "operand"), "sourceElementId");
        if (!eq(source, "")) traceOff(source, network, nodes, visited, blockers);
        for (JsonElement edge : list(child(child(network, "elements"), id), "incoming")) traceOff(text(object(edge), "fromElementId"), network, nodes, visited, blockers);
    }

    public static JsonObject captureSnapshot(JsonObject program, JsonObject network, JsonArray writerIds, JsonObject readings, boolean connected, double capturedAt) {
        JsonObject nodes = object(); JsonObject samples = object(); JsonArray issues = array();
        JsonArray blockers = array(); JsonObject explained = object(); JsonArray connections = array();
        JsonObject memory = object();
        JsonObject required = requiredElements(program, network, writerIds);
        JsonArray executionOrder = array();
        boolean ordered = length(list(network, "executionOrder")) > 0;
        if (ordered) {
            for (JsonElement entry : list(network, "executionOrder")) {
                String id = string(entry);
                if (has(required, id)) {
                    evaluate(id, program, network, readings, connected, capturedAt, nodes, samples, object(), issues, memory, true);
                    add(executionOrder, id);
                }
            }
        } else add(issues, "Execution order unavailable; local write dependencies cannot be resolved.");
        String coilId = "";
        for (JsonElement entry : writerIds) {
            String id = string(entry);
            if (eq(coilId, "")) coilId = id;
            if (!ordered) evaluate(id, program, network, readings, connected, capturedAt, nodes, samples, object(), issues, memory, false);
            else if (!has(nodes, id)) add(issues, "Writer " + id + " is missing from execution order");
            if (eq(text(child(nodes, id), "expectedValue"), "OFF")) traceOff(id, network, nodes, explained, blockers);
        }
        for (String id : keys(nodes)) {
            for (JsonElement entry : list(child(child(network, "elements"), id), "incoming")) {
                if (has(nodes, text(object(entry), "fromElementId"))) add(connections, entry);
            }
        }
        JsonObject result = object();
        put(result, "capturedAt", capturedAt); put(result, "programName", text(program, "name"));
        put(result, "relationId", program.get("relationId")); put(result, "networkRefId", text(network, "refId"));
        put(result, "coilId", coilId); put(result, "writerIds", writerIds); put(result, "nodes", nodes); put(result, "samples", samples);
        put(result, "executionOrder", executionOrder);
        put(result, "blockingContactIds", blockers); put(result, "issues", issues); put(result, "connections", connections);
        return result;
    }

    public static String color(String id, JsonObject snapshot) {
        if (!has(snapshot, "nodes")) return "#15212b";
        JsonObject nodes = child(snapshot, "nodes");
        if (!has(nodes, id)) return "#cbd2da";
        String state = text(child(nodes, id), "output");
        return eq(state, "ON") ? "#128446" : eq(state, "OFF") ? "#c23636" : "#8993a3";
    }

    public static double halfWidth(JsonObject element) { return eq(text(element, "kind"), "OR") ? 0 : 18; }

    public static String renderSvg(JsonObject program, JsonObject network, JsonObject snapshot) {
        JsonObject layout = layoutNetwork(network);
        JsonObject positions = child(layout, "positions"); JsonObject elements = child(network, "elements");
        double width = number(layout, "width"); double height = number(layout, "height");
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + numeric(width) + " " + numeric(height) + "\" role=\"img\" aria-label=\"Ladder network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "\" style=\"display:block;width:100%;min-width:750px;font-family:Arial,sans-serif\">";
        svg += "<rect width=\"" + numeric(width) + "\" height=\"" + numeric(height) + "\" fill=\"white\"/><text x=\"18\" y=\"22\" fill=\"#15212b\" font-size=\"13\" font-weight=\"bold\">" + escape(text(program, "name")) + " · Network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "</text>";
        if (has(snapshot, "capturedAt")) svg += "<text x=\"18\" y=\"42\" fill=\"#5b6778\" font-size=\"11\">Snapshot: " + numeric(number(snapshot, "capturedAt")) + " · green: power ON · red: power OFF · gray: unknown</text>";
        svg += "<line x1=\"44\" x2=\"44\" y1=\"65\" y2=\"" + numeric(height - 25) + "\" stroke=\"" + color("$power", snapshot) + "\" stroke-width=\"2\"/>";
        for (String id : keys(elements)) {
            for (JsonElement entry : list(child(elements, id), "outgoing")) {
                JsonObject edge = object(entry);
                String from = text(edge, "fromElementId"); String to = text(edge, "toElementId");
                if (!has(positions, to) || (!has(positions, from) && !eq(from, "$power"))) continue;
                JsonObject source = child(positions, from); JsonObject target = child(positions, to);
                double x1 = has(positions, from) ? number(source, "x") + halfWidth(child(elements, from)) : 44;
                double y1 = has(positions, from) ? number(source, "y") : number(target, "y");
                double x2 = number(target, "x") - halfWidth(child(elements, to)); double y2 = number(target, "y");
                double bend = eq(text(child(elements, to), "kind"), "OR") ? x2 : x1 + Math.min(48, (x2 - x1) / 2);
                String path = "M " + numeric(x1) + " " + numeric(y1) + " H " + numeric(x2);
                if (y1 != y2) path = "M " + numeric(x1) + " " + numeric(y1) + " H " + numeric(bend) + " V " + numeric(y2) + " H " + numeric(x2);
                String stroke = has(snapshot, "nodes") && !has(child(snapshot, "nodes"), to) ? "#cbd2da" : color(from, snapshot);
                svg += "<path d=\"" + path + "\" fill=\"none\" stroke=\"" + stroke + "\" stroke-width=\"2\"/>";
            }
        }
        for (String id : keys(positions)) {
            JsonObject point = child(positions, id); JsonObject element = child(elements, id);
            JsonObject symbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            String kind = text(element, "kind"); boolean coil = eq(kind, "COIL");
            boolean negated = contains(list(element, "negatedPins"), "operand");
            String label = text(symbol, "name"); if (eq(label, "")) label = eq(kind, "OR") ? "" : text(element, "gate");
            String stroke = color(id, snapshot);
            svg += "<g data-element-id=\"" + escape(id) + "\" transform=\"translate(" + numeric(number(point, "x")) + "," + numeric(number(point, "y")) + ")\"";
            if (coil) svg += " role=\"button\" tabindex=\"0\" aria-label=\"Explain coil " + escape(label) + "\" style=\"cursor:pointer\"";
            svg += "><title>" + escape(text(symbol, "address") + " " + label) + "</title>";
            if (coil) svg += "<rect x=\"-30\" y=\"-65\" width=\"60\" height=\"85\" fill=\"transparent\"/>";
            if (contains(list(snapshot, "blockingContactIds"), id)) svg += "<rect x=\"-30\" y=\"-18\" width=\"60\" height=\"36\" rx=\"5\" fill=\"#ffe5e5\" stroke=\"#c23636\"/>";
            if (contains(list(snapshot, "writerIds"), id) || eq(text(snapshot, "coilId"), id)) svg += "<rect x=\"-29\" y=\"-19\" width=\"58\" height=\"38\" rx=\"5\" fill=\"#eef3ff\" stroke=\"#497bcc\"/>";
            if (eq(kind, "CONTACT") || coil) {
                String path = coil ? "M -18 0 H -12 M 12 0 H 18 M -7 -12 Q -18 0 -7 12 M 7 -12 Q 18 0 7 12" : "M -18 0 H -6 M 6 0 H 18 M -6 -11 V 11 M 6 -11 V 11";
                svg += "<g stroke=\"" + stroke + "\" stroke-width=\"2\" fill=\"none\"><path d=\"" + path + "\"/>";
                if (negated) svg += "<path d=\"M -10 12 L 10 -12\"/>";
                svg += "</g>";
            } else if (eq(kind, "OR")) svg += "<circle r=\"3\" fill=\"" + stroke + "\"/>";
            else svg += "<rect x=\"-18\" y=\"-14\" width=\"36\" height=\"28\" fill=\"#fff3d4\" stroke=\"#b67b17\"/><text text-anchor=\"middle\" y=\"4\" fill=\"#80500b\" font-size=\"11\">?</text>";
            if (!eq(kind, "OR")) {
                svg += "<g font-size=\"12\" text-anchor=\"middle\" fill=\"#007e9b\"><text y=\"-52\">" + escape(text(symbol, "address")) + "</text>";
                int split = stringLength(label) < 28 ? stringLength(label) : lastDot(label) > 0 ? lastDot(label) + 1 : 27;
                svg += "<text y=\"-36\">" + escape(slice(label, 0, split)) + "</text>";
                if (split < stringLength(label)) svg += "<text y=\"-22\">" + escape(slice(label, split, stringLength(label))) + "</text>";
                svg += "</g>";
            }
            JsonObject node = child(child(snapshot, "nodes"), id);
            if (has(node, "operand")) {
                svg += "<text y=\"30\" text-anchor=\"middle\" fill=\"#5b6778\" font-size=\"10\">Value: " + escape(text(child(node, "operand"), "state"));
                if (coil) svg += " · expected: " + escape(text(node, "expectedValue"));
                svg += "</text>";
            }
            if (flag(point, "terminal")) svg += "<line x1=\"18\" x2=\"46\" y1=\"0\" y2=\"0\" stroke=\"" + stroke + "\" stroke-width=\"2\"/>";
            svg += "</g>";
        }
        return svg + "</svg>";
    }
    // @js-end
}
