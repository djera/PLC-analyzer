package djera.analyzer.program;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.Condition;
import djera.analyzer.models.ProgramNode.Connection;
import djera.analyzer.models.ProgramNode.ControlFlowEdge;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.ElementKind;
import djera.analyzer.models.ProgramNode.Network;
import djera.analyzer.models.ProgramNode.SourceStatement;
import djera.analyzer.models.ProgramNode.Symbol;

/** Read-only STL lifting. Accumulators/status are explicit call-scoped virtual state, never PLC addresses. */
public final class StlNormalizer {
    private StlNormalizer() { }

    private static String attr(JsonNode node, String key) { return node.path("@" + key).asText(""); }
    private static String type(Map<String, Symbol> symbols, String ref) {
        Symbol symbol = symbols.get(ref);
        return symbol == null || symbol.type == null ? "UNKNOWN" : symbol.type.toUpperCase(Locale.ROOT);
    }
    private static String state(Map<String, Symbol> symbols, String name, String type) {
        String ref = "$stl-state:" + name;
        if (!symbols.containsKey(ref)) {
            Symbol symbol = new Symbol(); symbol.refId = ref; symbol.name = "$STL." + name;
            symbol.scope = "STL_STATE"; symbol.accessKind = "Synthetic"; symbol.type = type;
            symbol.bindingStatus = "Virtual state scoped to the current block call; no initial value is established";
            symbols.put(ref, symbol);
        }
        return ref;
    }
    private static String constant(Map<String, Symbol> symbols, boolean value) {
        String ref = "$stl-constant:" + value;
        if (!symbols.containsKey(ref)) {
            Symbol symbol = new Symbol(); symbol.refId = ref; symbol.name = Boolean.toString(value);
            symbol.scope = "Constant"; symbol.type = "BOOL"; symbol.constantValue = symbol.name;
            symbols.put(ref, symbol);
        }
        return ref;
    }
    private static void pin(Element element, String pin, String ref, String type, String direction) {
        if (ref == null || ref.isEmpty()) return;
        element.operandRefs.put(pin, ref); element.pinTypes.put(pin, type); element.pinDirections.put(pin, direction);
    }
    private static Condition condition(String ref, boolean value) {
        Condition condition = new Condition(); condition.symbolRef = ref; condition.requiredValue = value; return condition;
    }
    private static void unresolved(Element element, String reason) {
        element.semantics.putIfAbsent("intendedInstruction", element.instruction);
        element.instruction = "UNRESOLVED"; element.kind = ElementKind.UNKNOWN;
        element.resolutionStatus = "unresolved"; element.unresolvedReason = reason; element.effectsUnknown = true;
    }
    private static String arithmetic(String opcode) {
        if (!opcode.matches("[+*/-][IRD]")) return null;
        return opcode.charAt(0) == '+' ? "ADD" : opcode.charAt(0) == '-' ? "SUB" : opcode.charAt(0) == '*' ? "MUL" : "DIV";
    }
    private static String view(String opcode) {
        return opcode.endsWith("R") ? "REAL" : opcode.endsWith("I") ? "INT" : "DINT";
    }
    private static int width(String type) {
        return Arrays.asList("BYTE", "USINT", "SINT", "CHAR").contains(type) ? 8
            : Arrays.asList("INT", "UINT", "WORD", "S5TIME", "TIMER").contains(type) ? 16
            : Arrays.asList("DINT", "UDINT", "DWORD", "REAL", "TIME").contains(type) ? 32 : -1;
    }
    private static SourceStatement source(ProgramNode program, Network network, JsonNode statement, int position) {
        SourceStatement source = new SourceStatement();
        source.id = attr(statement, "UId"); if (source.id.isEmpty()) source.id = "position-" + position;
        source.position = position; source.opcode = attr(statement.path("Token"), "DispName");
        if (source.opcode.isEmpty() && !attr(statement.path("Token"), "Kw").isEmpty()) source.opcode = "KW:" + attr(statement.path("Token"), "Kw");
        source.operandRef = attr(statement.path("OpdAccess"), "RefId");
        source.labelRef = attr(statement.path("Label").path("OpdAccess"), "RefId");
        source.blockRelationId = program.relationId; source.blockNumber = program.blockNumber;
        source.networkRefId = network.refId; source.networkPosition = network.position;
        String label = name(program.symbols, source.labelRef), operand = name(program.symbols, source.operandRef);
        source.text = (label.isEmpty() ? "" : label + ": ") + source.opcode + (operand.isEmpty() ? "" : " " + operand);
        String immediate = attr(statement.path("UserToken"), "DispName");
        if (!immediate.isEmpty()) source.text += " " + immediate;
        return source;
    }
    private static String name(Map<String, Symbol> symbols, String ref) {
        if (ref.isEmpty()) return "";
        Symbol symbol = symbols.get(ref); return symbol == null ? "<unresolved ref " + ref + ">" : symbol.name;
    }

    public static void normalize(ProgramNode program, Network network, JsonNode statements) {
        network.executionModel = "CONTROL_FLOW"; network.stlNormalizationVersion = 1;
        ArrayList<JsonNode> raw = new ArrayList<>();
        JsonNode list = statements.path("Statement");
        if (list.isArray()) list.forEach(raw::add); else if (list.isObject()) raw.add(list);
        ArrayList<SourceStatement> sources = new ArrayList<>();
        for (int index = 0; index < raw.size(); index++) sources.add(source(program, network, raw.get(index), index + 1));
        Map<String, Integer> labels = new LinkedHashMap<>(); Set<String> ambiguousLabels = new HashSet<>();
        for (int index = 0; index < sources.size(); index++) {
            String label = sources.get(index).labelRef;
            if (!label.isEmpty() && labels.put(label, index) != null) ambiguousLabels.add(label);
        }
        String accu1 = state(program.symbols, "ACCU1", "DWORD"), accu2 = state(program.symbols, "ACCU2", "DWORD");
        String rlo = state(program.symbols, "RLO", "BOOL");
        String status = state(program.symbols, "STATUS", "STL_STATUS");
        Map<Integer, Element> positions = new HashMap<>();
        ArrayList<Element> operations = new ArrayList<>();
        Map<String, Integer> ends = new HashMap<>();
        for (int index = 0; index < sources.size(); index++) {
            SourceStatement source = sources.get(index); String opcode = source.opcode;
            if (opcode.isEmpty() && source.labelRef.isEmpty()) continue;
            Element element = new Element(); element.id = "stl:" + source.id;
            element.gate = "STL"; element.kind = ElementKind.FUNCTION; element.instruction = opcode;
            element.resolutionStatus = "normalized"; element.semantics.put("sourceLanguage", "STL");
            element.semantics.put("initialValues", "not-established");
            int end = index;
            // Only fold a contiguous, single-entry expression with compatible declared types.
            // Retain explicit accumulator effects because following instructions can still read them.
            if (index + 3 < sources.size() && opcode.equals("L") && sources.get(index + 1).opcode.equals("L")
                    && arithmetic(sources.get(index + 2).opcode) != null && sources.get(index + 3).opcode.equals("T")
                    && sources.subList(index + 1, index + 4).stream().allMatch(s -> s.labelRef.isEmpty())) {
                String operation = sources.get(index + 2).opcode, selected = view(operation);
                String first = source.operandRef, second = sources.get(index + 1).operandRef, target = sources.get(index + 3).operandRef;
                if (selected.equals(type(program.symbols, first)) && selected.equals(type(program.symbols, second))
                        && selected.equals(type(program.symbols, target)) && !operation.equals("/I") && !operation.equals("*I") && !operation.equals("/D")) {
                    element.id = "stl:" + sources.get(index + 3).id; element.instruction = arithmetic(operation);
                    pin(element, "IN1", first, selected, "INPUT"); pin(element, "IN2", second, selected, "INPUT");
                    pin(element, "OUT", target, selected, "OUTPUT");
                    element.templateValues.put("SrcType", selected); element.templateValues.put("DestType", selected);
                    element.semantics.put("ACCU1", selected.equals("INT") ? "zero-extend-OUT-low16" : "OUT-bits32");
                    element.semantics.put("ACCU2", selected.equals("INT") ? "zero-extend-IN1-low16" : "IN1-bits32");
                    element.semantics.put("arithmetic", selected.equals("REAL") ? "IEEE754-binary32" : "signed-wrap-" + width(selected));
                    element.semantics.put("status", "apply source arithmetic status effects; L/T do not coerce arithmetic types");
                    pin(element, "$ACCU1", accu1, "DWORD", "OUTPUT"); pin(element, "$ACCU2", accu2, "DWORD", "OUTPUT");
                    pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
                    end = index + 3;
                }
            }
            if (end == index && index + 1 < sources.size() && opcode.equals("L") && sources.get(index + 1).opcode.equals("T")
                    && sources.get(index + 1).labelRef.isEmpty() && !type(program.symbols, source.operandRef).equals("UNKNOWN")
                    && width(type(program.symbols, source.operandRef)) > 0
                    && type(program.symbols, source.operandRef).equals(type(program.symbols, sources.get(index + 1).operandRef))) {
                String selected = type(program.symbols, source.operandRef);
                element.id = "stl:" + sources.get(index + 1).id; element.instruction = "MOVE";
                pin(element, "IN", source.operandRef, selected, "INPUT");
                pin(element, "OUT", sources.get(index + 1).operandRef, selected, "OUTPUT");
                pin(element, "$OLD_ACCU1", accu1, "DWORD", "INPUT");
                pin(element, "$ACCU1", accu1, "DWORD", "OUTPUT"); pin(element, "$ACCU2", accu2, "DWORD", "OUTPUT");
                element.semantics.put("ACCU1", "encode IN bits, zero-extended according to declared width");
                element.semantics.put("ACCU2", "old ACCU1, before loading IN");
                element.semantics.put("atomic", "snapshot inputs before any output/register writes");
                end = index + 1;
            }
            if (end == index) lower(program, element, source, raw.get(index), accu1, accu2, rlo, status);
            if (element.effectsUnknown) {
                pin(element, "$ACCU1", accu1, "DWORD", "IN_OUT"); pin(element, "$ACCU2", accu2, "DWORD", "IN_OUT");
                pin(element, "$RLO", rlo, "BOOL", "IN_OUT"); pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
                pin(element, "$BR", state(program.symbols, "BR", "BOOL"), "BOOL", "IN_OUT");
                element.semantics.put("unknownEffects", "invalidate accumulator/status state; call-visible memory effects are uncertain");
            }
            for (int position = index; position <= end; position++) {
                element.sourceStatements.add(sources.get(position)); positions.put(position, element);
                String original = sources.get(position).opcode;
                if (!original.isEmpty()) network.stlInstructionSupport.put(original,
                    element.resolutionStatus.equals("unresolved") ? "unresolved" : "normalized");
            }
            for (Map.Entry<String, String> operand : element.operandRefs.entrySet()) {
                if (!program.symbols.containsKey(operand.getValue())) unresolved(element, "Missing symbol identity " + operand.getValue());
            }
            network.elements.put(element.id, element); network.executionOrder.add(element.id);
            operations.add(element); ends.put(element.id, end); index = end;
        }
        if (operations.isEmpty()) return;
        edge(network, "$entry", operations.get(0).id, null, false);
        for (int index = 0; index < operations.size(); index++) {
            Element element = operations.get(index); int end = ends.get(element.id);
            SourceStatement source = sources.get(end); String opcode = source.opcode;
            String next = index + 1 < operations.size() ? operations.get(index + 1).id : "$exit";
            if (Arrays.asList("JC", "JCN", "JU").contains(opcode)) {
                Integer target = ambiguousLabels.contains(source.operandRef) ? null : labels.get(source.operandRef);
                Element destination = target == null ? null : positions.get(target);
                if (destination == null) {
                    unresolved(element, "Missing or ambiguous jump label " + source.operandRef);
                    edge(network, element.id, "$unknown", opcode.equals("JU") ? null : condition(element.operandRefs.get("OUT"), opcode.equals("JC")), true);
                } else edge(network, element.id, destination.id, opcode.equals("JU") ? null : condition(element.operandRefs.get("OUT"), opcode.equals("JC")), false);
                if (!opcode.equals("JU")) edge(network, element.id, next, condition(element.operandRefs.get("OUT"), opcode.equals("JCN")), destination == null);
            } else if (opcode.equals("BE") || opcode.equals("BEU")) edge(network, element.id, "$return", null, false);
            else {
                edge(network, element.id, next, null, element.effectsUnknown);
                if ("unknown".equals(element.semantics.get("controlFlow"))) edge(network, element.id, "$unknown", null, true);
            }
            if (element.resolutionStatus.equals("unresolved")) {
                network.issues.add("Unresolved STL operation " + element.id + ": " + element.unresolvedReason);
                for (SourceStatement original : element.sourceStatements)
                    if (!original.opcode.isEmpty()) network.stlInstructionSupport.put(original.opcode, "unresolved");
            }
        }
    }

    private static void edge(Network network, String from, String to, Condition condition, boolean uncertain) {
        ControlFlowEdge edge = new ControlFlowEdge(); edge.fromElementId = from; edge.toElementId = to;
        edge.condition = condition; edge.uncertain = uncertain; network.controlFlowEdges.add(edge);
        // Existing dependency walkers can traverse conservative predecessors. Branch semantics live above.
        if (network.elements.containsKey(from) && network.elements.containsKey(to)) {
            Connection connection = new Connection("stl-flow:" + from + ":" + to, from, "$flow", to, "$flow");
            network.elements.get(from).outgoing.add(connection); network.elements.get(to).incoming.add(connection);
        }
    }

    private static void lower(ProgramNode program, Element element, SourceStatement source, JsonNode raw,
            String a1, String a2, String rlo, String status) {
        String opcode = source.opcode, ref = source.operandRef, operandType = type(program.symbols, ref);
        String arithmetic = arithmetic(opcode);
        if ((opcode.equals("L") || opcode.equals("T")) && width(operandType) < 0) {
            pin(element, "operand", ref, operandType, opcode.equals("T") ? "OUTPUT" : "INPUT");
            unresolved(element, "Unsupported accumulator operand type " + operandType + " for " + opcode); return;
        }
        if (opcode.equals("L")) {
            element.instruction = "STL_LOAD";
            pin(element, "IN", ref, operandType, "INPUT"); pin(element, "ACCU1", a1, "DWORD", "IN_OUT");
            pin(element, "ACCU2", a2, "DWORD", "OUTPUT");
            element.semantics.put("operation", "copy old ACCU1 to ACCU2, then load IN bits into ACCU1 atomically");
            element.semantics.put("loadWidthBits", Integer.toString(width(operandType)));
            element.semantics.put("padding", "zero-extend to 32 bits; no numeric INT-to-REAL conversion");
            if (operandType.equals("TIMER")) element.semantics.put("timerView", "binary remaining timer value for L, not Q status or IEC_TIMER bytes");
        } else if (opcode.equals("T")) {
            element.instruction = "MOVE"; pin(element, "IN", a1, operandType, "INPUT"); pin(element, "OUT", ref, operandType, "OUTPUT");
            element.semantics.put("inputView", "ACCU1 bits interpreted as destination type");
            element.semantics.put("transferWidthBits", Integer.toString(width(operandType)));
        } else if (opcode.equals("/D")) {
            pin(element, "IN1", a2, "DINT", "INPUT"); pin(element, "IN2", a1, "DINT", "INPUT");
            unresolved(element, "DINT division quotient/remainder and status handling is not modeled");
        } else if (arithmetic != null) {
            element.instruction = arithmetic; String selected = view(opcode);
            pin(element, "IN1", a2, selected, "INPUT"); pin(element, "IN2", a1, selected, "INPUT");
            pin(element, "OUT", a1, opcode.equals("*I") || opcode.equals("/I") ? "DINT" : selected, "OUTPUT");
            pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
            element.templateValues.put("SrcType", selected);
            element.semantics.put("operandView", "accumulator bits, not numeric casts");
            element.semantics.put("resultStorage", opcode.endsWith("I") && !opcode.equals("*I") && !opcode.equals("/I")
                ? "low16; preserve ACCU1 high16; wrap signed overflow" : "full32");
            if (opcode.equals("/I")) element.semantics.put("resultStorage", "signed remainder in high16; signed quotient in low16");
            element.semantics.put("ACCU2", "unchanged (S7-1500/two accumulators)");
            element.semantics.put("status", "update arithmetic CC0/CC1/OV/OS according to source opcode");
        } else if (opcode.matches("(==|<>|>=|<=|>|<)[IRD]")) {
            element.instruction = "CMP " + opcode.substring(0, opcode.length() - 1); String selected = view(opcode);
            pin(element, "<Operand1>", a2, selected, "INPUT"); pin(element, "<Operand2>", a1, selected, "INPUT");
            pin(element, "OUT", rlo, "BOOL", "OUTPUT"); pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
            element.templateValues.put("SrcType", selected); element.semantics.put("operandView", "accumulator bits, not numeric casts");
            element.semantics.put("status", "comparison sets RLO, CC0/CC1, clears OR/OV, sets first-check state");
        } else if (opcode.equals("SET") || opcode.equals("CLR")) {
            element.instruction = "MOVE"; pin(element, "IN", constant(program.symbols, opcode.equals("SET")), "BOOL", "INPUT");
            pin(element, "OUT", rlo, "BOOL", "OUTPUT"); pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
            element.semantics.put("status", "reset first-check and OR state");
        } else if (opcode.equals("=") || opcode.equals("S") || opcode.equals("R")) {
            element.instruction = "MOVE";
            pin(element, "IN", opcode.equals("=") ? rlo : constant(program.symbols, opcode.equals("S")), "BOOL", "INPUT");
            pin(element, "OUT", ref, operandType, "OUTPUT");
            if (!opcode.equals("=")) { element.executionCondition = condition(rlo, true); pin(element, "$CONDITION", rlo, "BOOL", "INPUT"); }
            pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
            element.semantics.put("otherwise", "retain destination; no assignment");
            element.semantics.put("status", "reset first-check state");
            if (operandType.equals("TIMER")) {
                element.instruction = "RESET_TIMER"; element.operandRefs.remove("IN"); element.pinDirections.remove("IN"); element.pinTypes.remove("IN");
                if (!opcode.equals("R")) unresolved(element, "Unsupported bit assignment to TIMER");
            }
        } else if (Arrays.asList("A", "AN", "O", "ON", "X", "XN", "A(", "AN(", "O(", "ON(", "X(", "XN(", ")").contains(opcode)) {
            element.instruction = "STL_BOOLEAN"; element.semantics.put("opcode", opcode);
            pin(element, "IN", ref, "BOOL", "INPUT"); pin(element, "RLO", rlo, "BOOL", "IN_OUT");
            pin(element, "STATUS", status, "STL_STATUS", "IN_OUT");
            element.semantics.put("operation", "STL first-check, AND-before-OR and nesting-stack semantics; not a flat unconditional AND/OR");
        } else if (Arrays.asList("JC", "JCN", "JU").contains(opcode)) {
            element.instruction = opcode.equals("JU") ? "JUMP" : "BRANCH";
            if (!opcode.equals("JU")) {
                pin(element, "IN", rlo, "BOOL", "INPUT");
                pin(element, "OUT", state(program.symbols, "BRANCH:" + source.networkRefId + ":" + source.id, "BOOL"), "BOOL", "OUTPUT");
                element.semantics.put("OUT", "snapshot IN before applying any jump/status effects; edges test this snapshot");
            }
            element.semantics.put("targetLabelRef", ref); element.semantics.put("opcode", opcode);
            element.semantics.put("conditionTiming", "evaluate branch condition before applying jump status effects");
            pin(element, "STATUS", status, "STL_STATUS", "IN_OUT");
        } else if (opcode.equals("TAK")) {
            element.instruction = "SWAP"; pin(element, "IN_OUT1", a1, "DWORD", "IN_OUT"); pin(element, "IN_OUT2", a2, "DWORD", "IN_OUT");
        } else if (opcode.equals("EXP")) {
            element.instruction = "EXP"; pin(element, "IN", a1, "REAL", "INPUT"); pin(element, "OUT", a1, "REAL", "OUTPUT");
            pin(element, "STATUS", status, "STL_STATUS", "IN_OUT"); element.semantics.put("operandView", "IEEE754-binary32 accumulator bits");
        } else if (opcode.equals("SD") || opcode.equals("SF") || opcode.equals("SP")) {
            element.instruction = opcode; pin(element, "<Operand1>", a1, "S5TIME", "INPUT"); pin(element, "in", rlo, "BOOL", "INPUT");
            pin(element, "<Operand2>", ref, "TIMER", "IN_OUT"); pin(element, "STATUS", status, "STL_STATUS", "IN_OUT");
            element.semantics.put("timing", "S5 timer state/history required; do not decode as IEC_TIMER");
        } else if (opcode.equals("SAVE")) {
            element.instruction = "MOVE"; pin(element, "IN", rlo, "BOOL", "INPUT"); pin(element, "OUT", state(program.symbols, "BR", "BOOL"), "BOOL", "OUTPUT");
        } else if (opcode.equals("BE") || opcode.equals("BEU")) element.instruction = "RETURN";
        else if (opcode.equals("NOP") || opcode.isEmpty()) element.instruction = "NOP";
        else if (opcode.equals("CALL")) {
            element.kind = ElementKind.CALL; element.calleeSymbolRefId = ref;
            element.interfaceSymbolRefId = attr(raw.path("CallInfo"), "RefId");
            element.semantics.put("callInfo", raw.path("CallInfo").toString());
            Symbol callee = program.symbols.get(ref);
            if (callee != null) {
                element.calleeBlockNumber = callee.calleeBlockNumber; element.calleeBlockRid = callee.calleeBlockRid;
                element.calleeBlockType = callee.calleeBlockType;
            }
            pin(element, "callee", ref, "BLOCK", "INPUT");
            element.resolutionStatus = "unresolved"; element.unresolvedReason = "Call effects require the callee and exact parameter/instance binding";
            element.effectsUnknown = true;
        } else {
            pin(element, "operand", ref, operandType, "UNKNOWN"); unresolved(element, "Unsupported STL opcode " + opcode);
            element.semantics.put("controlFlow", "unknown");
        }
    }
}
