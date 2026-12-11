package djera.analyzer.program;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.CallBinding;
import djera.analyzer.models.ProgramNode.Condition;
import djera.analyzer.models.ProgramNode.ControlFlowEdge;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.ElementKind;
import djera.analyzer.models.ProgramNode.Network;
import djera.analyzer.models.ProgramNode.SourceStatement;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.models.ProgramNode.StructuredAccess;
import djera.analyzer.models.ProgramNode.AccessSelector;

/** Lift the exported SCL syntax tree, never reparsed display text or assumed CPU values. */
public final class SclNormalizer {
    private static final Map<String, String> COMPARISONS = Map.of("EQ", "CMP ==", "NE", "CMP <>", "GT", "CMP >",
        "GE", "CMP >=", "LT", "CMP <", "LE", "CMP <=");
    private static final Map<String, String> OPERATIONS = Map.ofEntries(
        Map.entry("ExprAdd", "ADD"), Map.entry("ExprSub", "SUB"), Map.entry("ExprTermM", "MUL"),
        Map.entry("ExprTermD", "DIV"), Map.entry("ExprTermMod", "MOD"), Map.entry("ExprTermO", "MOD"),
        Map.entry("ExprAnd", "AND"), Map.entry("ExprOr", "OR"), Map.entry("ExprXor", "XOR"),
        Map.entry("ExprCompE", "EQ"), Map.entry("ExprCompU", "NE"), Map.entry("ExprEquG", "GT"),
        Map.entry("ExprEquEG", "GE"), Map.entry("ExprEquL", "LT"), Map.entry("ExprEquLE", "LE"),
        Map.entry("ExprUnaryN", "NOT"), Map.entry("ExprUnaryM", "NEG"));

    private final ProgramNode program;
    private final Network network;
    private final Map<String, String> symbols = new LinkedHashMap<>();
    private final Map<String, String> instanceInstructionRefs = new LinkedHashMap<>();
    private final List<String> regions = new ArrayList<>();
    private List<Exit> tails = new ArrayList<>();
    private String guard;
    private String loopExit;
    private int sequence;

    private static final class Exit {
        final String id;
        final Condition condition;
        Exit(String id, Condition condition) { this.id = id; this.condition = condition; }
    }

    private SclNormalizer(ProgramNode program, Network network) {
        this.program = program; this.network = network;
        tails.add(new Exit(ProgramNode.POWER_RAIL_ID, null));
    }

    public static void normalize(ProgramNode program, Network network, JsonNode source) {
        network.executionModel = "CONTROL_FLOW";
        network.sclNormalizationVersion = 4;
        network.sclSourceJson = source.toString();
        SclNormalizer normalizer = new SclNormalizer(program, network);
        normalizer.symbols(source.path("Symbols"));
        normalizer.statements(source.path("RootStatements"));
        normalizer.emit(source, "NETWORK_EXIT");
    }

    private static String attr(JsonNode node, String key) { return node.path("@" + key).asText(""); }
    private static List<JsonNode> list(JsonNode node) {
        List<JsonNode> result = new ArrayList<>();
        if (node.isArray()) node.forEach(result::add); else if (node.isObject()) result.add(node);
        return result;
    }
    private String type(String ref) {
        Symbol symbol = program.symbols.get(ref);
        return symbol == null || symbol.type == null ? "UNKNOWN" : symbol.type;
    }
    private static Condition condition(String ref, boolean value) {
        Condition result = new Condition(); result.symbolRef = ref; result.requiredValue = value; return result;
    }
    private void edge(String from, String to, Condition condition) {
        ControlFlowEdge edge = new ControlFlowEdge(); edge.fromElementId = from;
        edge.toElementId = to; edge.condition = condition; network.controlFlowEdges.add(edge);
    }
    private String virtual(JsonNode source, String suffix, String type) {
        String ref = "$scl:" + network.refId + ":" + attr(source, "UId") + ":" + suffix;
        Symbol symbol = new Symbol(); symbol.refId = ref; symbol.name = ref;
        symbol.scope = "SCL_STATE"; symbol.type = type; symbol.accessKind = "Synthetic";
        symbol.runtimeValuePolicy = "EXPRESSION_STATE";
        symbol.bindingStatus = "Call-scoped expression state; no initial value established";
        program.symbols.putIfAbsent(ref, symbol); return ref;
    }
    private String literal(String id, String value, String type) {
        String ref = "$scl-literal:" + network.refId + ":" + id;
        Symbol symbol = new Symbol(); symbol.refId = ref; symbol.name = value;
        symbol.scope = "Constant"; symbol.constantValue = value; symbol.type = type;
        program.symbols.putIfAbsent(ref, symbol); return ref;
    }
    private void symbols(JsonNode table) {
        table.fields().forEachRemaining(category -> {
            for (JsonNode entry : list(category.getValue())) {
                String id = attr(entry, "SymID"), ref = attr(entry, "RefId");
                if (!id.isEmpty() && program.symbols.containsKey(ref)) symbols.put(id, ref);
                else if (category.getKey().equals("LiteralConst") && !id.isEmpty())
                    symbols.put(id, literal(id, attr(entry, "Name"), attr(entry, "Typ")));
            }
        });
        for (JsonNode instance : list(table.path("Instance"))) {
            String instruction = symbols.get(attr(instance, "TypeSymID"));
            if (instruction == null) instruction = symbols.get(attr(instance, "BlockInterfaceSymID"));
            if (instruction != null) instanceInstructionRefs.put(attr(instance, "SymID"), instruction);
        }
    }
    private String reference(JsonNode variable) { return symbols.get(attr(variable, "SyId")); }
    private void pin(Element element, String pin, String ref, String direction) {
        if (element.instruction != null && element.instruction.startsWith("CMP ") && pin.matches("IN[12]"))
            pin = "<Operand" + pin.substring(2) + ">";
        if ("MOVE".equals(element.instruction) && "IN1".equals(pin)) pin = "IN";
        if (ref != null) StlNormalizer.pin(element, pin, ref, type(ref), direction);
    }
    private Element emit(JsonNode source, String instruction) {
        Element element = new Element();
        String uid = attr(source, "UId");
        element.id = "scl:" + (uid.isEmpty() ? "generated" : uid) + ":" + instruction;
        if (network.elements.containsKey(element.id)) element.id += ":" + sequence;
        element.kind = ElementKind.FUNCTION; element.gate = "SCL";
        element.instruction = COMPARISONS.getOrDefault(instruction, instruction);
        ++sequence; element.resolutionStatus = "normalized";
        element.executionCondition = guard == null ? null : condition(guard, true);
        element.semantics.put("sourceLanguage", "SCL");
        element.semantics.put("initialValues", "not-established");
        SourceStatement location = new SourceStatement(); location.id = uid;
        location.position = sequence; location.opcode = attr(source, "SI");
        location.blockRelationId = program.relationId; location.blockNumber = program.blockNumber;
        location.networkRefId = network.refId; location.networkPosition = network.position;
        location.text = attr(source, "TE");
        if (location.text.isEmpty()) location.text = text(source);
        if (!regions.isEmpty()) location.regionIds = new ArrayList<>(regions);
        element.sourceStatements.add(location);
        for (Exit tail : tails) edge(tail.id, element.id, tail.condition);
        tails = new ArrayList<>(); tails.add(new Exit(element.id, null));
        network.elements.put(element.id, element); network.executionOrder.add(element.id);
        return element;
    }
    private String text(JsonNode source) {
        if (source.has("SymVa")) return attr(source.path("SymVa"), "ODN");
        if (source.has("Const")) return attr(source.path("Const"), "TE");
        List<String> children = new ArrayList<>();
        for (JsonNode child : list(source.path("Expression"))) children.add(text(child));
        return attr(source, "SI") + (children.isEmpty() ? "" : "(" + String.join(", ", children) + ")");
    }
    private void unresolved(Element element, String reason) {
        element.semantics.put("intendedInstruction", element.instruction);
        element.instruction = "UNRESOLVED"; element.resolutionStatus = "unresolved";
        element.effectsUnknown = true; element.unresolvedReason = reason;
        network.issues.add("SCL " + element.id + ": " + reason);
        System.err.println("UNRESOLVED SCL: program=" + program.name + " block=" + program.blockNumber
            + " network=" + network.position + " element=" + element.id + " reason=" + reason);
    }
    private static boolean indexed(JsonNode node) {
        if ("ExprInd".equals(attr(node, "SI"))) return true;
        for (JsonNode child : list(node.path("Expression"))) if (indexed(child)) return true;
        return false;
    }
    private String lvalue(JsonNode node) {
        // A dynamic element selector must never become its array's/root's fixed address.
        if (indexed(node)) return null;
        return reference(node.path("SymVa"));
    }
    private StructuredAccess access(JsonNode source) {
        String kind = attr(source, "SI");
        List<JsonNode> args = list(source.path("Expression"));
        if (kind.equals("ExprPrimE") && args.size() == 1) return access(args.get(0));
        if (kind.equals("ExprPrimD") && source.has("SymVa")) {
            String ref = reference(source.path("SymVa"));
            if (ref == null) return null;
            StructuredAccess path = new StructuredAccess(); path.rootSymbolRefId = ref; return path;
        }
        if ((!kind.equals("ExprDot") && !kind.equals("ExprInd")) || args.isEmpty()) return null;
        StructuredAccess path = access(args.get(0)); if (path == null) return null;
        if (kind.equals("ExprDot")) {
            AccessSelector field = new AccessSelector(); field.kind = "FIELD";
            field.name = attr(source.path("SymVa"), "ODN"); field.symbolRef = reference(source.path("SymVa"));
            field.type = attr(source, "Result");
            if (field.name.isEmpty()) return null;
            path.selectors.add(field);
        } else {
            if (args.size() < 2) return null;
            for (int i = 1; i < args.size(); i++) {
                AccessSelector index = new AccessSelector(); index.kind = "INDEX";
                index.symbolRef = expression(args.get(i)); index.type = type(index.symbolRef);
                path.selectors.add(index);
            }
        }
        return path;
    }
    private void accessPins(Element element, StructuredAccess path, String direction) {
        path.direction = direction; element.structuredAccess = path;
        pin(element, "BASE", path.rootSymbolRefId, direction.equals("WRITE") ? "IN_OUT" : "INPUT");
        int index = 0;
        for (AccessSelector selector : path.selectors) if (selector.kind.equals("INDEX"))
            pin(element, "INDEX" + (++index), selector.symbolRef, "INPUT");
        element.semantics.put("accessResolution", "Resolve typed field/index selectors against the root; no absolute address is guessed");
    }
    private String expression(JsonNode node) {
        String kind = attr(node, "SI"), resultType = attr(node, "Result");
        List<JsonNode> args = list(node.path("Expression"));
        if (kind.equals("ExprPrimE") && args.size() == 1) return expression(args.get(0));
        if (kind.equals("ExprPrimC")) {
            String ref = reference(node.path("Const"));
            return ref != null ? ref : literal(attr(node, "UId"), attr(node.path("Const"), "TE"), resultType);
        }
        if ((kind.equals("ExprPrimD") || kind.equals("ExprDot")) && !indexed(node) && node.has("SymVa")) {
            String ref = lvalue(node); if (ref != null) return ref;
        }
        if (node.has("FctCa")) return call(node.path("FctCa"), resultType);
        if (indexed(node) && (kind.equals("ExprInd") || kind.equals("ExprDot"))) {
            StructuredAccess path = access(node);
            if (path != null) {
                Element read = emit(node, "STRUCT_READ"); accessPins(read, path, "READ");
                String result = virtual(node, "result", resultType); pin(read, "OUT", result, "OUTPUT");
                return result;
            }
        }
        List<String> inputs = new ArrayList<>();
        for (JsonNode argument : args) inputs.add(expression(argument));
        String operation = OPERATIONS.get(kind);
        Element element = emit(node, operation == null ? kind : operation);
        for (int i = 0; i < inputs.size(); i++) pin(element, "IN" + (i + 1), inputs.get(i), "INPUT");
        String result = virtual(node, "result", resultType); pin(element, "OUT", result, "OUTPUT");
        element.templateValues.put("DestType", resultType);
        element.templateValues.put("SrcType", resultType);
        element.semantics.put("operationResultType", attr(node, "OperationResult").isEmpty() ? resultType : attr(node, "OperationResult"));
        element.semantics.put("sclExpressionKind", kind);
        if ("MOD".equals(operation)) {
            element.semantics.put("calculation", "Signed integer remainder IN1 - trunc(IN1 / IN2) * IN2; nonzero result has the dividend sign");
            element.semantics.put("zeroDivisor", "Arithmetic error/invalid result; never infer zero or an established value");
        }
        if (operation == null || (operation.equals("NOT") || operation.equals("NEG") ? inputs.size() != 1 : inputs.size() != 2)) {
            pin(element, "$SYMBOL", reference(node.path("SymVa")), "INPUT");
            unresolved(element, "Unsupported SCL expression/access " + kind);
        }
        return result;
    }
    private static String formalName(JsonNode parameter, int index) {
        String formal = attr(parameter.path("SymPa"), "FormalName");
        if (formal.isEmpty()) formal = attr(parameter.path("SymPa"), "ODN");
        return formal.isEmpty() ? "$ARG" + index : formal;
    }
    private String edgeInstruction(JsonNode source) {
        JsonNode callee = source.path("Sub");
        String ref = instanceInstructionRefs.get(attr(callee, "SyId"));
        if (ref == null && "InstructionInstance".equals(attr(callee, "SI")) && source.has("SymVa"))
            ref = reference(callee);
        Symbol instruction = program.symbols.get(ref);
        return instruction != null && "Instruction".equals(instruction.scope) && "R_TRIG".equals(instruction.name)
            ? ref : null;
    }
    private String call(JsonNode source, String resultType) {
        String name = attr(source.path("Sub"), "ODN");
        boolean builtin = "Instruction".equals(attr(source.path("Sub"), "SI")) && !source.has("SymVa");
        boolean timerCall = SclTimeOperations.timer(source);
        String edgeInstruction = edgeInstruction(source);
        List<JsonNode> parameters = list(source.path("Fold").path("Param"));
        List<String> refs = new ArrayList<>();
        Map<String, StructuredAccess> accesses = new LinkedHashMap<>();
        for (int i = 0; i < parameters.size(); i++) {
            JsonNode parameter = parameters.get(i), value = parameter.path("Expression");
            String formal = formalName(parameter, i), kind = attr(parameter, "SI");
            if (kind.equals("ParaOut") || kind.equals("ParaInOut") || builtin && SclBuiltins.byReference(name, formal)) {
                String ref = lvalue(value);
                StructuredAccess path;
                if (ref != null) { path = new StructuredAccess(); path.rootSymbolRefId = ref; }
                else path = access(value);
                if (path != null) {
                    path.direction = kind.equals("ParaOut") ? "WRITE" : kind.equals("ParaInOut") ? "READ_WRITE" : "READ";
                    accesses.put(formal, path); ref = path.rootSymbolRefId;
                }
                refs.add(ref);
            } else refs.add(expression(value));
        }
        Element element = emit(source, "CALL");
        element.calleeSymbolRefId = reference(source.path("Sub"));
        element.instanceSymbolRefId = reference(source.path("SymVa"));
        if (edgeInstruction != null) {
            element.calleeSymbolRefId = edgeInstruction;
            if (!source.has("SymVa")) element.instanceSymbolRefId = reference(source.path("Sub"));
        }
        element.semantics.put("calleeName", name);
        if (!accesses.isEmpty()) element.parameterAccesses = new LinkedHashMap<>(accesses);
        for (int i = 0; i < parameters.size(); i++) {
            JsonNode parameter = parameters.get(i);
            String formal = formalName(parameter, i);
            String direction = "ParaOut".equals(attr(parameter, "SI")) ? "OUTPUT"
                : "ParaInOut".equals(attr(parameter, "SI")) ? "IN_OUT" : "INPUT";
            pin(element, formal, refs.get(i), direction);
            StructuredAccess path = accesses.get(formal);
            if (path != null) {
                int index = 0;
                for (AccessSelector selector : path.selectors) if (selector.kind.equals("INDEX"))
                    pin(element, formal + "$INDEX" + (++index), selector.symbolRef, "INPUT");
            }
            CallBinding binding = new CallBinding(); binding.formalName = formal;
            binding.actualSymbolRefId = refs.get(i); binding.direction = direction;
            binding.actualType = path == null ? type(refs.get(i)) : attr(parameter.path("Expression"), "Result");
            binding.expressionJson = parameter.path("Expression").toString();
            binding.resolutionStatus = refs.get(i) == null ? "unresolved actual" : path != null && !path.selectors.isEmpty()
                ? "exact structured reference with runtime selectors" : "exact syntax binding";
            element.callBindings.add(binding);
        }
        boolean voidMemoryCall = builtin && SclMemoryAccess.writes(name) && "VOID".equals(resultType);
        boolean voidInstanceCall = (timerCall || edgeInstruction != null) && "VOID".equals(resultType);
        String returnType = builtin && SclTimeOperations.supports(name) ? SclTimeOperations.resultType(name)
            : builtin && SclMemoryAccess.supports(name) && !SclMemoryAccess.writes(name)
            ? SclMemoryAccess.readType(source, name, resultType) : builtin ? SclBuiltins.resultType(name, resultType) : resultType;
        String result = voidMemoryCall || voidInstanceCall ? null : virtual(source, "return", returnType);
        if (result != null) pin(element, "RET_VAL", result, "OUTPUT");
        if (timerCall) {
            if (!voidInstanceCall || !SclTimeOperations.normalizeTimer(program, element))
                unresolved(element, "Invalid SCL TON instance, parameter bindings or void-result use");
        } else if (edgeInstruction != null) {
            if (!voidInstanceCall || !SclBuiltins.normalizeRisingEdge(program, element))
                unresolved(element, "Invalid SCL R_TRIG instance, parameter bindings or void-result use");
        } else if (builtin && SclTimeOperations.supports(name)) {
            if (!SclTimeOperations.normalize(program, element, name))
                unresolved(element, "Invalid SCL clock/time parameter bindings: " + name);
        } else if (builtin && SclMemoryAccess.supports(name)) {
            if (SclMemoryAccess.writes(name) && !voidMemoryCall || !SclMemoryAccess.normalize(program, element, source, name))
                unresolved(element, "Invalid SCL memory access type, signature or void-result use: " + name);
        } else if (builtin && parameters.size() == 1 && "ParaIn".equals(attr(parameters.get(0), "SI")) && name.matches("(?i)(BOOL|BYTE|WORD|DWORD|LWORD|SINT|USINT|INT|UINT|DINT|UDINT|LINT|ULINT|REAL|LREAL)_TO_(BOOL|BYTE|WORD|DWORD|LWORD|SINT|USINT|INT|UINT|DINT|UDINT|LINT|ULINT|REAL|LREAL)")) {
            element.instruction = "CONVERT";
            String[] types = name.toUpperCase(Locale.ROOT).split("_TO_");
            element.templateValues.put("SrcType", types[0]); element.templateValues.put("DestType", types[1]);
            element.semantics.put("operation", name);
        } else if (builtin && Set.of("SHL", "SHR", "ROL", "ROR").contains(name)) {
            element.instruction = name; element.semantics.put("operation", name);
        } else if (!builtin || !SclBuiltins.normalize(program, element, name)) {
            unresolved(element, "SCL call effects not established or invalid parameter bindings: " + name);
        }
        return result;
    }
    private String combined(JsonNode source, String parent, String branch, boolean positive) {
        String selected = branch;
        if (!positive) {
            Element invert = emit(source, "NOT"); pin(invert, "IN1", branch, "INPUT");
            selected = virtual(source, "not:" + sequence, "Bool"); pin(invert, "OUT", selected, "OUTPUT");
        }
        if (parent == null) return selected;
        Element conjunction = emit(source, "AND"); pin(conjunction, "IN1", parent, "INPUT");
        pin(conjunction, "IN2", selected, "INPUT");
        String result = virtual(source, "guard:" + sequence, "Bool"); pin(conjunction, "OUT", result, "OUTPUT");
        return result;
    }
    private void statements(JsonNode container) {
        for (JsonNode statement : list(container.path("Statement"))) statement(statement);
    }
    private static String assignmentOperation(String kind) {
        switch (kind) {
            case "STAss": return "MOVE";
            case "STMinAss": return "SUB";
            case "STPlAss": case "STPlusAss": return "ADD";
            default: return null;
        }
    }
    private static List<JsonNode> assignmentOperands(JsonNode statement) {
        List<JsonNode> args = list(statement.path("Expression"));
        return args.size() == 1 ? list(args.get(0).path("Expression")) : args;
    }
    private void assignment(JsonNode source, JsonNode destination, JsonNode input, String operation) {
        String target = lvalue(destination);
        StructuredAccess path = target == null ? access(destination) : null;
        String targetType = target == null ? attr(destination, "Result") : type(target);
        if (path != null && !operation.equals("MOVE")) {
            StructuredAccess readPath = new StructuredAccess();
            readPath.rootSymbolRefId = path.rootSymbolRefId;
            readPath.selectors.addAll(path.selectors);
            Element read = emit(source, "STRUCT_READ"); accessPins(read, readPath, "READ");
            target = virtual(source, "prior", targetType); pin(read, "OUT", target, "OUTPUT");
        }
        String value = expression(input);
        if (operation.equals("MOVE") && path != null) {
            Element write = emit(source, "STRUCT_WRITE"); accessPins(write, path, "WRITE");
            pin(write, "IN", value, "INPUT");
            write.templateValues.put("SrcType", type(value)); write.templateValues.put("DestType", targetType);
            return;
        }
        Element element = emit(source, operation);
        pin(element, "IN1", operation.equals("MOVE") ? value : target, "INPUT");
        if (!operation.equals("MOVE")) pin(element, "IN2", value, "INPUT");
        element.templateValues.put("SrcType", type(value)); element.templateValues.put("DestType", targetType);
        if (target == null) {
            knownOperands(element, source);
            unresolved(element, "SCL assignment target is not an exact reference");
        } else if (path == null) {
            pin(element, "OUT", target, "OUTPUT");
        } else {
            String result = virtual(source, "assigned", targetType); pin(element, "OUT", result, "OUTPUT");
            Element write = emit(source, "STRUCT_WRITE"); accessPins(write, path, "WRITE");
            pin(write, "IN", result, "INPUT");
            write.templateValues.put("SrcType", targetType); write.templateValues.put("DestType", targetType);
        }
    }
    private void regionStatements(JsonNode container) {
        if (container.has("Statement")) statements(container);
        else if (container.isContainerNode()) container.forEach(this::regionStatements);
    }
    private void region(JsonNode source) {
        regions.add(attr(source, "UId"));
        try {
            regionStatements(source);
        } finally {
            regions.remove(regions.size() - 1);
        }
    }
    private void statement(JsonNode source) {
        String kind = attr(source, "SI");
        if (kind.equals("STSim")) { emit(source, "NOP"); return; }
        if (kind.equals("STRegion")) { region(source); return; }
        String operation = assignmentOperation(kind);
        if (operation != null) {
            List<JsonNode> args = assignmentOperands(source);
            if (args.size() == 2) {
                assignment(source, args.get(0), args.get(1), operation); return;
            }
        }
        if (kind.startsWith("IF")) { branch(source); return; }
        if (kind.equals("STWHI")) { whileLoop(source); return; }
        if (kind.equals("STFOR")) { forLoop(source); return; }
        if (kind.equals("STCAS")) { caseStatement(source); return; }
        if (kind.equals("STEXI") || kind.equals("STRET")) {
            Element exit = emit(source, kind.equals("STRET") ? "BLOCK_RETURN" : "LOOP_EXIT");
            if (kind.equals("STEXI") && loopExit != null) edge(exit.id, loopExit, null);
            else if (kind.equals("STEXI")) unresolved(exit, "EXIT has no enclosing established loop");
            tails.clear(); return;
        }
        if (kind.equals("STSub")) {
            JsonNode callSource = source.has("InstCa") ? source.path("InstCa") : source.path("FctCa");
            boolean voidCall = SclMemoryAccess.writes(attr(callSource.path("Sub"), "ODN"))
                || SclTimeOperations.timer(callSource) || edgeInstruction(callSource) != null;
            call(callSource, voidCall ? "VOID" : "UNKNOWN"); return;
        }
        // Preserve the complete AST and known operands at an uncertain boundary.
        // Do not flatten unknown branch/loop bodies into sequential assignments.
        Element unknown = emit(source, kind); knownOperands(unknown, source);
        unresolved(unknown, "Unsupported SCL statement/control construct " + kind);
    }
    private void knownOperands(Element element, JsonNode node) {
        if (node.has("SymVa")) pin(element, "$KNOWN" + element.operandRefs.size(), reference(node.path("SymVa")), "INPUT");
        String kind = attr(node, "SI");
        if (assignmentOperation(kind) != null) {
            List<JsonNode> args = assignmentOperands(node);
            if (!args.isEmpty()) possibleWrite(element, args.get(0));
        }
        if (kind.equals("ParaOut") || kind.equals("ParaInOut")) possibleWrite(element, node.path("Expression"));
        if (kind.equals("STFOR")) {
            List<JsonNode> args = list(node.path("Fold").path("Expression"));
            if (!args.isEmpty()) possibleWrite(element, args.get(0));
        }
        if (node.isContainerNode()) node.elements().forEachRemaining(child -> knownOperands(element, child));
    }
    private void possibleWrite(Element element, JsonNode target) {
        String ref = lvalue(target);
        if (ref == null) {
            // Conservative root dependency for an unresolved indexed write, never a fabricated member address.
            JsonNode root = target;
            while (!list(root.path("Expression")).isEmpty()) root = list(root.path("Expression")).get(0);
            ref = reference(root.path("SymVa"));
        }
        pin(element, "$POSSIBLE_WRITE" + element.operandRefs.size(), ref, "IN_OUT");
    }
    private void branch(JsonNode source) {
        JsonNode fold = source.path("Fold");
        List<JsonNode> conditions = list(fold.path("Expression")), bodies = list(fold.path("Statements"));
        if (conditions.isEmpty() || bodies.size() < conditions.size() || bodies.size() > conditions.size() + 1) {
            Element unknown = emit(source, "IF"); knownOperands(unknown, source);
            unresolved(unknown, "Unrecognized SCL IF branch layout"); return;
        }
        String previous = guard;
        List<Exit> exits = new ArrayList<>();
        for (int i = 0; i < conditions.size(); i++) {
            String pathGuard = guard;
            String test = expression(conditions.get(i));
            Element branch = emit(conditions.get(i), "BRANCH"); pin(branch, "IN", test, "INPUT");
            tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(test, true)));
            guard = combined(source, pathGuard, test, true); statements(bodies.get(i)); exits.addAll(tails);
            guard = pathGuard;
            tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(test, false)));
            guard = combined(source, pathGuard, test, false);
        }
        if (bodies.size() > conditions.size()) statements(bodies.get(bodies.size() - 1));
        exits.addAll(tails); tails = exits; guard = previous; emit(source, "MERGE");
    }
    private void whileLoop(JsonNode source) {
        String previous = guard, previousExit = loopExit;
        Element head = emit(source, "LOOP_HEADER");
        loopExit = "scl:" + attr(source, "UId") + ":LOOP_END";
        String test = expression(source.path("Fold").path("Expression"));
        Element branch = emit(source, "BRANCH"); pin(branch, "IN", test, "INPUT");
        tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(test, true)));
        guard = combined(source, previous, test, true);
        statements(source.path("Fold").path("Statements"));
        for (Exit tail : tails) edge(tail.id, head.id, tail.condition);
        tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(test, false)));
        guard = previous; Element end = emit(source, "LOOP_END");
        // Explicit exit edges target this stable ID.
        if (!end.id.equals(loopExit)) throw new IllegalStateException("Ambiguous SCL loop source ID");
        loopExit = previousExit;
    }

    private String capture(JsonNode source, String label, String input, String type) {
        String result = virtual(source, label, type);
        Element move = emit(source, "MOVE"); pin(move, "IN1", input, "INPUT"); pin(move, "OUT", result, "OUTPUT");
        move.templateValues.put("SrcType", type(input)); move.templateValues.put("DestType", type);
        move.semantics.put("loopEntryCapture", label); return result;
    }
    private void forLoop(JsonNode source) {
        JsonNode fold = source.path("Fold");
        List<JsonNode> args = list(fold.path("Expression"));
        if ((args.size() != 3 && args.size() != 4) || lvalue(args.get(0)) == null) {
            Element unknown = emit(source, "FOR"); knownOperands(unknown, source);
            unresolved(unknown, "FOR requires an exact counter and start/limit/optional step expressions"); return;
        }
        String counter = lvalue(args.get(0)), initial = expression(args.get(1));
        Element initialize = emit(source, "MOVE"); pin(initialize, "IN1", initial, "INPUT"); pin(initialize, "OUT", counter, "OUTPUT");
        initialize.templateValues.put("DestType", type(counter));
        // TIA SCL: establish the run tag, then retain limit and step at loop entry.
        // Expressions here are outside the back edge, including runtime function calls.
        String limit = capture(source, "for-limit", expression(args.get(2)), type(counter));
        String stepInput = args.size() == 4 ? expression(args.get(3)) : literal(attr(source, "UId") + ":step", "1", type(counter));
        String step = capture(source, "for-step", stepInput, type(counter));
        Long increment = null;
        Symbol stepSymbol = program.symbols.get(stepInput);
        if (stepSymbol != null && "Constant".equals(stepSymbol.scope)) {
            try { increment = Long.parseLong(stepSymbol.constantValue); }
            catch (NumberFormatException ignored) { /* The typed evaluator handles non-decimal source literals. */ }
        }
        if (increment != null && increment == 0) {
            Element unknown = emit(source, "FOR"); knownOperands(unknown, source);
            unresolved(unknown, "Zero FOR step: no loop execution is inferred"); return;
        }
        String previous = guard, previousExit = loopExit;
        Element header = emit(source, "LOOP_HEADER");
        header.semantics.put("limitEvaluation", "Captured once at loop entry, after run-tag initialization");
        header.semantics.put("stepEvaluation", "Captured once at loop entry; omitted BY defaults to +1");
        Element test = emit(source, increment == null ? "FOR_CONDITION" : increment > 0 ? "LE" : "GE");
        if (increment == null) {
            pin(test, "COUNTER", counter, "INPUT"); pin(test, "LIMIT", limit, "INPUT"); pin(test, "STEP", step, "INPUT");
            test.semantics.put("condition", "STEP>0: COUNTER<=LIMIT; STEP<0: COUNTER>=LIMIT");
            test.semantics.put("zeroStep", "Invalid/unestablished step: report uncertainty or source runtime error, never infer a false condition");
        } else { pin(test, "IN1", counter, "INPUT"); pin(test, "IN2", limit, "INPUT"); }
        String condition = virtual(source, "for-condition", "Bool"); pin(test, "OUT", condition, "OUTPUT");
        Element branch = emit(source, "BRANCH"); pin(branch, "IN", condition, "INPUT");
        loopExit = "scl:" + attr(source, "UId") + ":LOOP_END";
        tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(condition, true)));
        guard = combined(source, previous, condition, true); statements(fold.path("Statements"));
        Element advance = emit(source, "ADD"); pin(advance, "IN1", counter, "INPUT");
        pin(advance, "IN2", step, "INPUT"); pin(advance, "OUT", counter, "OUTPUT");
        advance.templateValues.put("SrcType", type(counter)); advance.templateValues.put("DestType", type(counter));
        advance.semantics.put("overflow", "Honor the declared run-tag type and bound evaluation; do not silently assume termination after overflow");
        edge(advance.id, header.id, null);
        tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(condition, false)));
        guard = previous; emit(source, "LOOP_END"); loopExit = previousExit;
    }

    private String caseComparison(JsonNode label, String operation, String selector, String bound, String resultName) {
        Element test = emit(label, operation);
        pin(test, "IN1", selector, "INPUT");
        pin(test, "IN2", bound, "INPUT");
        String result = virtual(label, resultName, "Bool");
        pin(test, "OUT", result, "OUTPUT");
        return result;
    }

    private String caseMatch(JsonNode label, String selector) {
        // CPU exports inclusive ranges inside CaseSRange; keep the outer label UID
        // on the lowered operations so their source identity does not move to the wrapper.
        boolean wrappedRange = label.has("CaseSRange");
        List<JsonNode> values = list((wrappedRange ? label.path("CaseSRange") : label).path("Expression"));
        if (!wrappedRange && values.size() == 1) return caseComparison(label, "EQ", selector, expression(values.get(0)), "case-equal");
        if (values.size() == 2) {
            String lower = expression(values.get(0));
            String upper = expression(values.get(1));
            String atLeast = caseComparison(label, "GE", selector, lower, "case-lower");
            String atMost = caseComparison(label, "LE", selector, upper, "case-upper");
            Element both = emit(label, "AND");
            pin(both, "IN1", atLeast, "INPUT");
            pin(both, "IN2", atMost, "INPUT");
            String result = virtual(label, "case-range", "Bool");
            pin(both, "OUT", result, "OUTPUT");
            return result;
        }
        Element unknown = emit(label, "CASE_RANGE");
        pin(unknown, "SELECTOR", selector, "INPUT");
        knownOperands(unknown, label);
        String result = virtual(label, "match", "Bool");
        pin(unknown, "OUT", result, "OUTPUT");
        unresolved(unknown, "Unrecognized CASE label or range");
        return result;
    }

    private void caseStatement(JsonNode source) {
        JsonNode fold = source.path("Fold");
        String selector = expression(fold.path("Expression")), previous = guard;
        // Snapshot once so a case body cannot change the selector for a later arm.
        Element capture = emit(source, "MOVE"); pin(capture, "IN1", selector, "INPUT");
        String selected = virtual(source, "case-selector", type(selector)); pin(capture, "OUT", selected, "OUTPUT");
        List<Exit> exits = new ArrayList<>();
        for (JsonNode item : list(fold.path("CaseElem"))) {
            List<JsonNode> ranges = list(item.path("CaseRange"));
            String match = null;
            for (JsonNode range : ranges) {
                String label = caseMatch(range, selected);
                if (match == null) match = label;
                else {
                    Element either = emit(range, "OR"); pin(either, "IN1", match, "INPUT"); pin(either, "IN2", label, "INPUT");
                    match = virtual(range, "case-any", "Bool"); pin(either, "OUT", match, "OUTPUT");
                }
            }
            if (match == null) {
                Element unknown = emit(item, "CASE_ARM");
                match = virtual(item, "match", "Bool"); pin(unknown, "OUT", match, "OUTPUT");
                unresolved(unknown, "CASE arm has no established label");
            }
            String pathGuard = guard;
            Element branch = emit(item, "BRANCH"); pin(branch, "IN", match, "INPUT");
            tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(match, true)));
            guard = combined(item, pathGuard, match, true); statements(item.path("Statements")); exits.addAll(tails);
            guard = pathGuard; tails = new ArrayList<>(); tails.add(new Exit(branch.id, condition(match, false)));
            guard = combined(item, pathGuard, match, false);
        }
        // The exported CASE ELSE body, if present, follows all failed arm tests.
        for (JsonNode body : list(fold.path("Statements"))) statements(body);
        exits.addAll(tails); tails = exits; guard = previous; emit(source, "MERGE");
    }
}
