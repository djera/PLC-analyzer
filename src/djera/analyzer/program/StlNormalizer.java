package djera.analyzer.program;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.Condition;
import djera.analyzer.models.ProgramNode.CallBinding;
import djera.analyzer.models.ProgramNode.Connection;
import djera.analyzer.models.ProgramNode.ControlFlowEdge;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.ElementKind;
import djera.analyzer.models.ProgramNode.Network;
import djera.analyzer.models.ProgramNode.MemoryAccess;
import djera.analyzer.models.ProgramNode.SourceStatement;
import djera.analyzer.models.ProgramNode.Symbol;

/** Read-only STL lifting. Accumulators/status are explicit call-scoped virtual state, never PLC addresses. */
public final class StlNormalizer {
    private StlNormalizer() { }

    private static final Set<String> CONVERSIONS = Set.of("BTI", "ITB", "BTD", "ITD", "DTB", "DTR",
        "INVI", "INVD", "NEGI", "NEGD", "NEGR", "CAW", "CAD", "RND", "TRUNC", "RND+", "RND-");
    private static final Set<String> WORD_LOGIC = Set.of("AW", "OW", "XOW", "AD", "OD", "XOD");
    private static final Set<String> SHIFTS = Set.of("SSI", "SSD", "SLW", "SRW", "SLD", "SRD", "RLD", "RRD", "RLDA", "RRDA");

    private static String attr(JsonNode node, String key) { return node.path("@" + key).asText(""); }
    private static String type(Map<String, Symbol> symbols, String ref) {
        Symbol symbol = symbols.get(ref);
        return symbol == null || symbol.type == null ? "UNKNOWN" : symbol.type.toUpperCase(Locale.ROOT);
    }
    static String state(Map<String, Symbol> symbols, String name, String type) {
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
    static void pin(Element element, String pin, String ref, String type, String direction) {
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
            : Arrays.asList("INT", "UINT", "WORD", "S5TIME", "TIMER", "HW_ANY").contains(type) ? 16
            : Arrays.asList("DINT", "UDINT", "DWORD", "REAL", "TIME").contains(type) ? 32 : -1;
    }
    private static SourceStatement source(ProgramNode program, Network network, JsonNode statement, int position) {
        SourceStatement source = new SourceStatement();
        source.id = attr(statement, "UId"); if (source.id.isEmpty()) source.id = "position-" + position;
        JsonNode token = statement.path("Token"); if (token.isArray()) token = token.path(0);
        source.position = position; source.opcode = attr(token, "DispName");
        if (source.opcode.isEmpty() && !attr(token, "Kw").isEmpty()) source.opcode = "KW:" + attr(token, "Kw");
        source.operandRef = attr(statement.path("OpdAccess"), "RefId");
        source.labelRef = attr(statement.path("Label").path("OpdAccess"), "RefId");
        source.blockRelationId = program.relationId; source.blockNumber = program.blockNumber;
        source.networkRefId = network.refId; source.networkPosition = network.position;
        String label = name(program.symbols, source.labelRef), operand = name(program.symbols, source.operandRef);
        source.text = (label.isEmpty() ? "" : label + ": ") + source.opcode + (operand.isEmpty() ? "" : " " + operand);
        if (statement.path("Token").isArray()) source.text += " [compound tokens: " + statement.path("Token") + "]";
        String immediate = attr(statement.path("UserToken"), "DispName");
        if (!immediate.isEmpty()) source.text += " " + immediate;
        return source;
    }
    private static String name(Map<String, Symbol> symbols, String ref) {
        if (ref.isEmpty()) return "";
        Symbol symbol = symbols.get(ref); return symbol == null ? "<unresolved ref " + ref + ">" : symbol.name;
    }

    public static void normalize(ProgramNode program, Network network, JsonNode statements) {
        network.executionModel = "CONTROL_FLOW"; network.stlNormalizationVersion = 2;
        ArrayList<JsonNode> raw = new ArrayList<>();
        JsonNode list = statements.path("Statement");
        if (list.isArray()) list.forEach(raw::add); else if (list.isObject()) raw.add(list);
        Map<String, List<MemoryAccess>> resolvedMemory = StlIndirectResolver.resolve(program, network, raw);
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
                    && sources.subList(index + 1, index + 4).stream().allMatch(s -> s.labelRef.isEmpty())
                    && raw.subList(index, index + 4).stream().noneMatch(s -> s.path("Token").isArray())) {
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
                    && sources.get(index + 1).labelRef.isEmpty() && !raw.get(index).path("Token").isArray()
                    && !raw.get(index + 1).path("Token").isArray() && !type(program.symbols, source.operandRef).equals("UNKNOWN")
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
            if (end == index && resolvedMemory.containsKey(source.id)) {
                element.resolvedMemoryAccesses.addAll(resolvedMemory.get(source.id));
                boolean read = source.opcode.equals("L");
                element.instruction = read ? "STL_MEMORY_READ" : "STL_MEMORY_WRITE";
                pin(element, "ADDRESS", source.operandRef, "DWORD", "INPUT");
                pin(element, "DB_REGISTER", state(program.symbols, "DB_REGISTER", "UINT"), "UINT", "INPUT");
                pin(element, "ACCU1", accu1, "DWORD", read ? "IN_OUT" : "INPUT");
                if (read) pin(element, "ACCU2", accu2, "DWORD", "OUTPUT");
                element.semantics.put("addressResolution", "bounded constant/loop analysis; all executed access occurrences retained");
                element.semantics.put("pointerUnit", "bits; byteOffset=pointer/8; byte alignment verified");
                element.semantics.put("operation", read ? "load raw DB bits into ACCU1, zero-extend; old ACCU1 moves to ACCU2"
                    : "store ACCU1 low widthBits into DB; preserve accumulators and status");
                element.semantics.put("dataValues", "not evaluated; sourceAccessId tracks stored value provenance");
                element.semantics.put("byteOrder", "BIG_ENDIAN standard DB memory");
                element.semantics.put("rawStatement", raw.get(index).toString());
            } else if (end == index) lower(program, element, source, raw.get(index), accu1, accu2, rlo, status);
            if (element.effectsUnknown) {
                pin(element, "$ACCU1", accu1, "DWORD", "IN_OUT"); pin(element, "$ACCU2", accu2, "DWORD", "IN_OUT");
                pin(element, "$RLO", rlo, "BOOL", "IN_OUT"); pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
                pin(element, "$BR", state(program.symbols, "BR", "BOOL"), "BOOL", "IN_OUT");
                pin(element, "$DB_REGISTER", state(program.symbols, "DB_REGISTER", "UINT"), "UINT", "IN_OUT");
                pin(element, "$DI_REGISTER", state(program.symbols, "DI_REGISTER", "UINT"), "UINT", "IN_OUT");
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
        // A network exit preserves call-scoped state and continues with the next network.
        // It is a concrete terminal so consumers never need to resolve it as a PLC instruction.
        Element exit = new Element(); exit.id = "$exit"; exit.gate = "STL";
        exit.kind = ElementKind.FUNCTION; exit.instruction = "NETWORK_EXIT"; exit.resolutionStatus = "normalized";
        exit.semantics.put("synthetic", "true"); exit.semantics.put("controlFlow", "next-network");
        exit.semantics.put("state", "preserve accumulator, status and local state; no assignments");
        network.elements.put(exit.id, exit);
        if (operations.isEmpty()) { edge(network, "$entry", "$exit", null, false); return; }
        edge(network, "$entry", operations.get(0).id, null, false);
        for (int index = 0; index < operations.size(); index++) {
            Element element = operations.get(index); int end = ends.get(element.id);
            SourceStatement source = sources.get(end); String opcode = source.opcode;
            String next = index + 1 < operations.size() ? operations.get(index + 1).id : "$exit";
            if (Arrays.asList("JC", "JCN", "JCB", "JU").contains(opcode)) {
                boolean taken = !opcode.equals("JCN");
                Integer target = ambiguousLabels.contains(source.operandRef) ? null : labels.get(source.operandRef);
                Element destination = target == null ? null : positions.get(target);
                if (destination == null) {
                    unresolved(element, "Missing or ambiguous jump label " + source.operandRef);
                    edge(network, element.id, "$unknown", opcode.equals("JU") ? null : condition(element.operandRefs.get("OUT"), taken), true);
                } else edge(network, element.id, destination.id, opcode.equals("JU") ? null : condition(element.operandRefs.get("OUT"), taken), false);
                if (!opcode.equals("JU")) edge(network, element.id, next, condition(element.operandRefs.get("OUT"), !taken), destination == null);
            } else if (opcode.equals("BE") || opcode.equals("BEU")) edge(network, element.id, "$return", null, false);
            else if (opcode.equals("$exit")) edge(network, element.id, "$exit", null, false);
            else {
                edge(network, element.id, next, null, element.effectsUnknown);
                if ("unknown".equals(element.semantics.get("controlFlow"))) edge(network, element.id, "$unknown", null, true);
            }
            if (element.resolutionStatus.equals("unresolved")) {
                network.issues.add("Unresolved STL operation " + element.id + ": " + element.unresolvedReason);
                System.err.printf("UNRESOLVED STL instruction: program=%s block=%d network=%d networkRef=%s element=%s opcode=%s text=%s reason=%s%n",
                    program.name, program.blockNumber, network.position, network.refId, element.id,
                    source.opcode, source.text, element.unresolvedReason);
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
        if (raw.path("Token").isArray()) {
            pin(element, "addressOperand", ref, operandType, "INPUT");
            pin(element, "DB_REGISTER", state(program.symbols, "DB_REGISTER", "UINT"), "UINT", "INPUT");
            element.semantics.put("rawStatement", raw.toString());
            unresolved(element, "Compound/indirect operand addressing is not modeled; address operand is not the loaded/stored value");
            return;
        }
        if (CONVERSIONS.contains(opcode)) {
            conversion(element, opcode, a1, status);
            if (!ref.isEmpty() || !attr(raw.path("UserToken"), "DispName").isEmpty()) {
                pin(element, "operand", explicitOperand(program, source, raw), operandType, "UNKNOWN");
                unresolved(element, "Unexpected operand for accumulator conversion " + opcode);
            }
            return;
        }
        if (WORD_LOGIC.contains(opcode)) { wordLogic(program, element, source, raw, a1, a2, status); return; }
        if (SHIFTS.contains(opcode)) { shift(program, element, source, raw, a1, a2, status); return; }
        if (opcode.equals("OPN")) {
            element.instruction = "OPEN_DB"; pin(element, "DB", ref, "BLOCK_DB", "INPUT");
            pin(element, "OUT", state(program.symbols, "DB_REGISTER", "UINT"), "UINT", "OUTPUT");
            Symbol block = program.symbols.get(ref);
            if (block == null || !"DB".equals(block.calleeBlockType) || block.calleeBlockNumber == null)
                unresolved(element, "OPN requires a verified direct DB reference; indirect DB selection is not established");
            else {
                element.semantics.put("dbNumber", Integer.toString(block.calleeBlockNumber));
                element.semantics.put("operation", "set DB register to the referenced DB number; subsequent unqualified DB accesses use this context");
                element.semantics.put("preservedState", "ACCU1, ACCU2, DI register, RLO and status unchanged");
                element.semantics.put("addressing", "non-optimized DB context only; do not invent member addresses");
            }
            return;
        }
        if (opcode.equals("FP") || opcode.equals("FN")) {
            element.instruction = "STL_EDGE"; element.semantics.put("opcode", opcode);
            pin(element, "IN", rlo, "BOOL", "INPUT"); pin(element, "OUT", rlo, "BOOL", "OUTPUT");
            pin(element, "MEMORY", ref, "BOOL", "IN_OUT");
            element.semantics.put("operation", opcode.equals("FP") ? "OUT = IN and not old MEMORY; MEMORY = IN atomically" : "OUT = not IN and old MEMORY; MEMORY = IN atomically");
            element.semantics.put("history", "previous edge-memory value must be established; never assume zero at block entry");
            element.semantics.put("preservedState", "accumulators and status bits other than RLO unchanged");
            if (!operandType.equals("BOOL")) unresolved(element, "Edge memory operand must be BOOL");
            return;
        }
        if (opcode.equals("INC")) {
            element.instruction = "ADD"; pin(element, "IN1", a1, "USINT", "INPUT");
            String operand = explicitOperand(program, source, raw); pin(element, "IN2", operand, "USINT", "INPUT");
            pin(element, "OUT", a1, "USINT", "OUTPUT"); element.semantics.put("opcode", opcode);
            element.semantics.put("resultStorage", "low8 modulo256; preserve ACCU1 bits8..31; no carry into upper bytes");
            element.semantics.put("preservedState", "ACCU2, RLO and all status bits unchanged");
            Symbol amount = program.symbols.get(operand);
            try {
                int value = Integer.parseInt(amount == null ? "" : amount.constantValue);
                if (value < 0 || value > 255) throw new NumberFormatException();
                element.semantics.put("increment", Integer.toString(value));
            } catch (NumberFormatException error) { unresolved(element, "INC requires a constant in 0..255"); }
            return;
        }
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
        } else if (Arrays.asList("JC", "JCN", "JCB", "JU").contains(opcode)) {
            element.instruction = opcode.equals("JU") ? "JUMP" : "BRANCH";
            if (!opcode.equals("JU")) {
                pin(element, "IN", rlo, "BOOL", "INPUT");
                pin(element, "OUT", state(program.symbols, "BRANCH:" + source.networkRefId + ":" + source.id, "BOOL"), "BOOL", "OUTPUT");
                element.semantics.put("OUT", "snapshot IN before applying any jump/status effects; edges test this snapshot");
            }
            element.semantics.put("targetLabelRef", ref); element.semantics.put("opcode", opcode);
            element.semantics.put("conditionTiming", "evaluate branch condition before applying jump status effects");
            pin(element, "STATUS", status, "STL_STATUS", "IN_OUT");
            if (opcode.equals("JCB")) {
                pin(element, "BR", state(program.symbols, "BR", "BOOL"), "BOOL", "OUTPUT");
                pin(element, "$RLO", rlo, "BOOL", "OUTPUT");
                element.semantics.put("status", "copy original IN to BR and branch snapshot; set RLO=1, OR=0, first-check=0 on both paths; preserve other flags");
            }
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
        } else if (opcode.equals("$exit")) {
            element.instruction = "NETWORK_EXIT"; element.semantics.put("controlFlow", "next-network");
            element.semantics.put("state", "preserve accumulator, status and local state; no assignments");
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
            bindCall(program, element, source, raw, callee);
            element.resolutionStatus = "unresolved"; element.unresolvedReason = "Call effects are not evaluated; available parameter and instance bindings are retained";
            element.effectsUnknown = true;
            StlIoEffects.apply(program, element, callee);
        } else {
            pin(element, "operand", ref, operandType, "UNKNOWN"); unresolved(element, "Unsupported STL opcode " + opcode);
            element.semantics.put("controlFlow", "unknown");
        }
    }

    private static void bindCall(ProgramNode program, Element element, SourceStatement source, JsonNode raw, Symbol callee) {
        JsonNode info = raw.path("CallInfo");
        Symbol declaration = program.symbols.get(element.interfaceSymbolRefId);
        if (declaration == null) declaration = callee;
        if (declaration != null) {
            element.pinDirections.putAll(declaration.parameterDirections);
            element.pinTypes.putAll(declaration.parameterTypes);
            Map<String, String> templates = declaration.instructionTemplates.get(source.networkRefId + ":" + attr(info, "UId"));
            if (templates == null) templates = declaration.instructionTemplates.get(source.networkRefId + ":" + attr(raw.path("OpdAccess"), "UId"));
            if (templates != null) {
                element.templateValues.putAll(templates);
                for (Map.Entry<String, String> parameter : declaration.parameterTemplates.entrySet())
                    if (templates.containsKey(parameter.getValue())) element.pinTypes.put(parameter.getKey(), templates.get(parameter.getValue()));
            }
        }
        JsonNode instance = raw.has("Instance") ? raw.path("Instance") : info.path("Instance");
        String instanceRef = attr(instance, "RefId");
        if (!instanceRef.isEmpty()) {
            element.instanceSymbolRefId = instanceRef;
            Symbol symbol = program.symbols.get(instanceRef);
            if (symbol != null) {
                element.instanceName = symbol.name;
                element.instanceDbNumber = symbol.dbNumber != null ? symbol.dbNumber
                    : "DB".equals(symbol.calleeBlockType) ? symbol.calleeBlockNumber : null;
                element.semantics.put("instanceBinding", "explicit-symbol-reference");
            } else element.semantics.put("instanceBinding", "unresolved-symbol-reference");
        } else element.semantics.put("instanceBinding", "not-specified");
        JsonNode expressions = info.path("ParaExpression");
        ArrayList<JsonNode> parameters = new ArrayList<>();
        if (expressions.isArray()) expressions.forEach(parameters::add); else if (expressions.isObject()) parameters.add(expressions);
        Map<String, Integer> names = new HashMap<>();
        for (JsonNode expression : parameters) names.merge(attr(expression, "DispName"), 1, Integer::sum);
        for (JsonNode expression : parameters) {
            CallBinding binding = new CallBinding();
            binding.formalName = attr(expression, "DispName"); binding.formalNumber = attr(expression, "FPNum");
            binding.sourceId = attr(expression, "UId"); binding.expressionJson = expression.toString();
            binding.actualSymbolRefId = attr(expression.path("OpdAccess"), "RefId");
            Symbol actual = program.symbols.get(binding.actualSymbolRefId);
            binding.actualType = actual == null ? null : actual.type;
            binding.declaredType = element.pinTypes.get(binding.formalName);
            binding.direction = element.pinDirections.get(binding.formalName);
            boolean direct = expression.path("OpdAccess").isObject();
            for (Iterator<String> fields = expression.fieldNames(); fields.hasNext();) {
                String field = fields.next();
                if (!field.startsWith("@") && !field.equals("OpdAccess") && !field.equals("LC")) direct = false;
            }
            boolean exact = direct && actual != null && !binding.formalName.isEmpty() && names.get(binding.formalName) == 1;
            binding.resolutionStatus = exact ? "exact-symbol-reference" : "unresolved-expression";
            element.callBindings.add(binding);
            if (exact) {
                pin(element, binding.formalName, binding.actualSymbolRefId,
                    binding.declaredType == null ? type(program.symbols, binding.actualSymbolRefId) : binding.declaredType,
                    binding.direction == null ? "UNKNOWN" : binding.direction);
            }
        }
    }

    private static void conversion(Element element, String opcode, String a1, String status) {
        String input = "DWORD", output = "DWORD", operation = opcode;
        switch (opcode) {
            case "BTI": input = "WORD"; output = "INT"; operation = "BCD_TO_INT"; break;
            case "ITB": input = "INT"; output = "WORD"; operation = "INT_TO_BCD"; break;
            case "BTD": input = "DWORD"; output = "DINT"; operation = "BCD_TO_INT"; break;
            case "DTB": input = "DINT"; output = "DWORD"; operation = "INT_TO_BCD"; break;
            case "ITD": input = "INT"; output = "DINT"; operation = "SIGN_EXTEND"; break;
            case "DTR": input = "DINT"; output = "REAL"; operation = "INT_TO_REAL"; break;
            case "INVI": input = output = "WORD"; operation = "INV"; break;
            case "INVD": operation = "INV"; break;
            case "NEGI": input = output = "INT"; operation = "NEG"; break;
            case "NEGD": input = output = "DINT"; operation = "NEG"; break;
            case "NEGR": input = output = "REAL"; operation = "NEG"; break;
            case "CAW": input = output = "WORD"; operation = "SWAP_BYTES"; break;
            case "CAD": operation = "SWAP_BYTES"; break;
            default: input = "REAL"; output = "DINT"; operation = "REAL_TO_INT"; break;
        }
        element.instruction = operation.equals("INV") || operation.equals("NEG") || operation.equals("SWAP_BYTES") ? operation : "CONV";
        pin(element, "IN", a1, input, "INPUT"); pin(element, "OUT", a1, output, "OUTPUT");
        element.templateValues.put("SrcType", input); element.templateValues.put("DestType", output);
        element.semantics.put("opcode", opcode); element.semantics.put("operation", operation);
        element.semantics.put("operandView", "ACCU1 raw bits interpreted as SrcType; snapshot before writing OUT");
        element.semantics.put("resultStorage", width(output) == 16 ? "low16; preserve ACCU1 high16" : "full32");
        element.semantics.put("ACCU2", "unchanged"); element.semantics.put("RLO", "unchanged");
        if (opcode.startsWith("RND") || opcode.equals("TRUNC")) {
            element.semantics.put("rounding", opcode.equals("RND") ? "nearest-ties-to-even" : opcode.equals("RND+") ? "ceiling" : opcode.equals("RND-") ? "floor" : "toward-zero");
            element.semantics.put("invalidInput", "NaN, infinity or rounded result outside DINT: retain ACCU1 bits; set OV and OS");
        }
        if (opcode.equals("DTR")) element.semantics.put("rounding", "IEEE754-binary32 nearest-ties-to-even");
        if (opcode.equals("BTI") || opcode.equals("BTD") || opcode.equals("ITB") || opcode.equals("DTB")) {
            boolean word = width(input) == 16;
            element.semantics.put("bcdDigits", word ? "3" : "7"); element.semantics.put("bcdSignBit", word ? "15" : "31");
            boolean decode = opcode.equals("BTI") || opcode.equals("BTD");
            if (decode) element.semantics.put("bcdUnusedBits", word ? "12..14" : "28..30");
            else element.semantics.put("bcdSignEncoding", "top nibble 0 for nonnegative, F for negative");
            element.semantics.put("invalidInput", decode
                ? "BCD digit >9: set OV/OS; no established converted value; CPU-specific error behavior"
                : "integer magnitude exceeds BCD range: retain ACCU1 bits; set OV/OS");
        }
        boolean changesStatus = Set.of("BTI", "ITB", "BTD", "DTB", "NEGI", "NEGD", "RND", "TRUNC", "RND+", "RND-").contains(opcode);
        if (changesStatus) {
            pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
            element.semantics.put("status", opcode.startsWith("NEG") ? "set CC0/CC1/OV; OS sticky on signed minimum overflow" : "apply source conversion OV/OS; preserve other status bits");
        } else element.semantics.put("status", "unchanged");
    }

    // UserToken literals are retained as constants, separate from captured or assumed values.
    private static String explicitOperand(ProgramNode program, SourceStatement source, JsonNode raw) {
        if (!source.operandRef.isEmpty()) return source.operandRef;
        String literal = attr(raw.path("UserToken"), "DispName");
        if (literal.isEmpty()) return "";
        String ref = "$stl-literal:" + source.networkRefId + ":" + source.id;
        Symbol symbol = new Symbol(); symbol.refId = ref; symbol.name = literal; symbol.constantValue = literal;
        symbol.scope = "Constant"; symbol.type = "DWORD"; program.symbols.put(ref, symbol); return ref;
    }

    private static void wordLogic(ProgramNode program, Element element, SourceStatement source, JsonNode raw,
            String a1, String a2, String status) {
        String opcode = source.opcode, selected = opcode.endsWith("W") ? "WORD" : "DWORD";
        String operand = explicitOperand(program, source, raw);
        element.instruction = opcode.startsWith("X") ? "XOR" : opcode.startsWith("A") ? "AND" : "OR";
        pin(element, "IN1", a1, selected, "INPUT"); pin(element, "IN2", operand.isEmpty() ? a2 : operand, selected, "INPUT");
        pin(element, "OUT", a1, selected, "OUTPUT"); pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
        element.templateValues.put("SrcType", selected); element.semantics.put("opcode", opcode);
        element.semantics.put("resultStorage", selected.equals("WORD") ? "low16; preserve ACCU1 high16" : "full32");
        element.semantics.put("status", "CC0=0; CC1=(result!=0); OV=0; other status bits unchanged");
        element.semantics.put("ACCU2", "unchanged"); element.semantics.put("RLO", "unchanged");
        if (!operand.isEmpty() && (!program.symbols.containsKey(operand) || program.symbols.get(operand).constantValue == null
                || program.symbols.get(operand).constantValue.isEmpty()))
            unresolved(element, "Word-logic explicit operand must be a constant");
    }

    private static void shift(ProgramNode program, Element element, SourceStatement source, JsonNode raw,
            String a1, String a2, String status) {
        String opcode = source.opcode;
        boolean carry = opcode.equals("RLDA") || opcode.equals("RRDA"), rotate = opcode.startsWith("RL") || opcode.startsWith("RR");
        boolean signed = opcode.equals("SSI") || opcode.equals("SSD"), word = opcode.equals("SSI") || opcode.endsWith("W");
        String selected = word ? "WORD" : "DWORD", operand = explicitOperand(program, source, raw);
        element.instruction = rotate ? (opcode.startsWith("RL") ? "ROL" : "ROR") : (opcode.startsWith("SL") ? "SHL" : "SHR");
        pin(element, "IN", a1, selected, "INPUT"); pin(element, "OUT", a1, selected, "OUTPUT");
        pin(element, "$STATUS", status, "STL_STATUS", "IN_OUT");
        if (!carry) pin(element, "N", operand.isEmpty() ? a2 : operand, "USINT", "INPUT");
        element.templateValues.put("SrcType", selected); element.semantics.put("opcode", opcode);
        element.semantics.put("mode", carry ? "rotate-through-CC1" : rotate ? "rotate" : signed ? "arithmetic-right" : "logical");
        element.semantics.put("countSource", carry ? "one" : operand.isEmpty() ? "ACCU2-low8" : "explicit-constant");
        element.semantics.put("resultStorage", word ? "low16; preserve ACCU1 high16" : "full32");
        element.semantics.put("ACCU2", "unchanged"); element.semantics.put("RLO", "unchanged");
        element.semantics.put("countSemantics", carry ? "single step; old CC1 fills vacated bit; shifted-out bit becomes CC1"
            : rotate ? "count>32 uses modulo32; count32 preserves value but updates carry from full rotation; count0 preserves value"
                : "do not mask count to width; excessive count saturates to zero or sign fill");
        element.semantics.put("status", carry ? "CC1=shifted-out bit; CC0=0; other status unchanged"
            : "CC1=last shifted-out bit (zero count: CC1=0 on S7-1500); positive count resets CC0/OV; OS and RLO unchanged");
        if (carry && !operand.isEmpty()) unresolved(element, "Rotate-through-CC1 takes no count operand");
        else if (!operand.isEmpty()) {
            Symbol symbol = program.symbols.get(operand);
            String literal = symbol == null ? "" : symbol.constantValue;
            try {
                int count = Integer.parseInt(literal);
                int maximum = word ? 15 : 32;
                if (count < 0 || count > maximum) throw new NumberFormatException();
                element.semantics.put("count", Integer.toString(count));
            } catch (NumberFormatException exception) { unresolved(element, "Invalid or nonconstant shift count"); }
        }
    }
}
