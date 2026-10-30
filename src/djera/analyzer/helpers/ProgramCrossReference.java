package djera.analyzer.helpers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.Connection;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.ElementKind;
import djera.analyzer.models.ProgramNode.Network;
import djera.analyzer.models.ProgramNode.Symbol;

/**
 * Java port of frontend/src/app/containers/IBA/programCrossReference.js - traces a PLC signal
 * (DB/offset/bit) through Call chains into the ladder logic that uses it, as readable text.
 * Kept logically identical to the JS version (same traversal, same text format) so iba2 can serve
 * the same trace over HTTP that the frontend already computes in-browser.
 */
public final class ProgramCrossReference {
    private ProgramCrossReference() {}

    public static final class Target {
        public final int db;
        public final long offset;
        public final Integer bit; // null = whole byte/word, not a single bit

        public Target(int db, long offset, Integer bit) {
            this.db = db;
            this.offset = offset;
            this.bit = bit;
        }
    }

    public static final class Reference {
        public final ProgramNode program;
        public final Network network;

        Reference(ProgramNode program, Network network) {
            this.program = program;
            this.network = network;
        }
    }

    private static final class Ref {
        final ProgramNode program;
        final String refId;

        Ref(ProgramNode program, String refId) {
            this.program = program;
            this.refId = refId;
        }
    }

    private static boolean symbolMatches(Symbol symbol, Target target) {
        if (symbol.dbNumber == null || symbol.byteOffset == null) return false;
        if (symbol.dbNumber.intValue() != target.db) return false;
        if (symbol.byteOffset.longValue() != target.offset) return false;
        if (target.bit == null) return true;
        return symbol.bitNumber != null && symbol.bitNumber.intValue() == target.bit.intValue();
    }

    public static String programKind(ProgramNode program) {
        long pair = (program.relationId >>> 16) & 0xffffL;
        if (pair == 0x8a13L) return "FC";
        if (pair == 0x8a32L) return "OB";
        return "FB";
    }

    private static Map<Integer, List<ProgramNode>> programsByBlockNumber(List<ProgramNode> programs) {
        Map<Integer, List<ProgramNode>> map = new HashMap<>();
        for (ProgramNode program : programs) {
            map.computeIfAbsent(program.blockNumber, k -> new ArrayList<>()).add(program);
        }
        return map;
    }

    private static ProgramNode resolveCallee(Map<Integer, List<ProgramNode>> byBlockNumber, Symbol callee) {
        List<ProgramNode> candidates = byBlockNumber.get(callee.calleeBlockNumber);
        if (candidates == null || candidates.isEmpty()) return null;
        if (candidates.size() == 1) return candidates.get(0);
        for (ProgramNode candidate : candidates) {
            if (programKind(candidate).equals(callee.calleeBlockType)) return candidate;
        }
        return candidates.get(0);
    }

    private static String localSymbolRefId(ProgramNode program, String name) {
        String target = ("#" + name).toLowerCase();
        for (Map.Entry<String, Symbol> entry : program.symbols.entrySet()) {
            String symbolName = entry.getValue().name;
            if (symbolName != null && symbolName.toLowerCase().equals(target)) return entry.getKey();
        }
        return null;
    }

    public static List<Reference> findSignalReferences(List<ProgramNode> programs, Target target) {
        Map<Integer, List<ProgramNode>> byBlockNumber = programsByBlockNumber(programs);
        List<Reference> references = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        Deque<Ref> queue = new ArrayDeque<>();
        for (ProgramNode program : programs) {
            for (Map.Entry<String, Symbol> entry : program.symbols.entrySet()) {
                if (symbolMatches(entry.getValue(), target)) queue.add(new Ref(program, entry.getKey()));
            }
        }
        while (!queue.isEmpty()) {
            Ref head = queue.poll();
            String key = head.program.relationId + ":" + head.refId;
            if (!visited.add(key)) continue;
            for (Network network : head.program.networks) {
                List<Element> matchedElements = new ArrayList<>();
                List<List<String>> matchedPinNames = new ArrayList<>();
                for (Element element : network.elements.values()) {
                    List<String> pins = new ArrayList<>();
                    for (Map.Entry<String, String> pinEntry : element.operandRefs.entrySet()) {
                        if (pinEntry.getValue().equals(head.refId)) pins.add(pinEntry.getKey());
                    }
                    if (!pins.isEmpty()) {
                        matchedElements.add(element);
                        matchedPinNames.add(pins);
                    }
                }
                if (!matchedElements.isEmpty()) references.add(new Reference(head.program, network));
                for (int i = 0; i < matchedElements.size(); i++) {
                    Element element = matchedElements.get(i);
                    if (element.kind != ElementKind.CALL) continue;
                    Symbol callee = head.program.symbols.get(element.calleeSymbolRefId);
                    ProgramNode calleeProgram = (callee != null && callee.calleeBlockNumber != null)
                            ? resolveCallee(byBlockNumber, callee) : null;
                    if (calleeProgram == null) continue;
                    for (String pinName : matchedPinNames.get(i)) {
                        String localRefId = localSymbolRefId(calleeProgram, pinName);
                        if (localRefId != null) queue.add(new Ref(calleeProgram, localRefId));
                    }
                }
            }
        }
        return references;
    }

    private static String operandLabel(ProgramNode program, String refId) {
        Symbol symbol = program.symbols.get(refId);
        if (symbol == null) return "Unresolved(" + refId + ")";
        if (symbol.name != null && !symbol.name.isEmpty()) return symbol.name;
        if (symbol.address != null && !symbol.address.isEmpty()) return symbol.address;
        return refId;
    }

    private static String elementLabel(ProgramNode program, Element element) {
        String refId = element.operandRefs.get("operand");
        String name = refId != null ? operandLabel(program, refId) : null;
        boolean negatedOperand = element.negatedPins.contains("operand");
        ElementKind kind = element.kind;
        if (kind == ElementKind.CONTACT) return (negatedOperand ? "NOT " : "") + "Contact(" + (name != null ? name : "?") + ")";
        if (kind == ElementKind.COIL) return (negatedOperand ? "NOT " : "") + "Coil(" + (name != null ? name : "?") + ")";
        if (kind == ElementKind.OR) return "Or";
        if (kind == ElementKind.POWER_RAIL) return "PowerRail";
        if (kind == ElementKind.CALL) return "Call(" + (element.gate != null ? element.gate : "?") + ")";
        String label = element.instruction != null ? element.instruction : element.gate;
        StringBuilder pins = new StringBuilder();
        for (Map.Entry<String, String> entry : element.operandRefs.entrySet()) {
            if (pins.length() > 0) pins.append(", ");
            pins.append(entry.getKey()).append('=').append(operandLabel(program, entry.getValue()));
        }
        return label + (pins.length() > 0 ? "(" + pins + ")" : "");
    }

    private static String describeRung(ProgramNode program, Network network, String startId, Set<String> visited) {
        List<String> steps = new ArrayList<>();
        List<String> currentIds = new ArrayList<>();
        currentIds.add(startId);
        while (!currentIds.isEmpty()) {
            String id = currentIds.remove(0);
            if (!visited.add(id)) continue;
            Element element = network.elements.get(id);
            if (element == null) continue;
            steps.add(elementLabel(program, element));
            List<String> next = new ArrayList<>();
            for (Connection edge : element.outgoing) next.add(edge.toElementId);
            currentIds = next;
        }
        return String.join(" -> ", steps);
    }

    public static String describeNetworkText(ProgramNode program, Network network) {
        List<String> lines = new ArrayList<>();
        lines.add(program.name + " · Network " + network.position + ": " + network.title);
        Set<String> visited = new LinkedHashSet<>();
        visited.add(ProgramNode.POWER_RAIL_ID);
        Element rail = network.elements.get(ProgramNode.POWER_RAIL_ID);
        List<String> starts = new ArrayList<>();
        if (rail != null) for (Connection edge : rail.outgoing) starts.add(edge.toElementId);
        for (int i = 0; i < starts.size(); i++) {
            Set<String> rungVisited = new LinkedHashSet<>();
            rungVisited.add(ProgramNode.POWER_RAIL_ID);
            String text = describeRung(program, network, starts.get(i), rungVisited);
            if (text != null && !text.isEmpty()) lines.add("  Rung " + (i + 1) + ": " + text);
            visited.addAll(rungVisited);
        }
        for (String id : network.elements.keySet()) {
            if (visited.contains(id)) continue;
            lines.add("  Standalone: " + elementLabel(program, network.elements.get(id)));
            visited.add(id);
        }
        if (!network.issues.isEmpty()) lines.add("  Issues: " + String.join(" · ", network.issues));
        return String.join("\n", lines);
    }

    public static String describeSignalReferences(List<ProgramNode> programs, Target target) {
        List<Reference> references = findSignalReferences(programs, target);
        if (references.isEmpty()) return "No program logic found referencing this signal.";
        Set<String> seen = new LinkedHashSet<>();
        List<String> blocks = new ArrayList<>();
        for (Reference reference : references) {
            String key = reference.program.relationId + ":" + reference.network.refId;
            if (!seen.add(key)) continue;
            blocks.add(describeNetworkText(reference.program, reference.network));
        }
        return String.join("\n\n", blocks);
    }
}