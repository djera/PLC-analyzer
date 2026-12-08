import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.program.SclNormalizer;

public final class SclNormalizerSmokeTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static int uid;

    private static ObjectNode node(String kind) {
        return JSON.createObjectNode().put("@SI", kind).put("@UId", Integer.toString(++uid));
    }

    private static ObjectNode variable(String ref, String type) {
        ObjectNode result = node("ExprPrimD").put("@Result", type);
        result.putObject("SymVa").put("@SyId", ref).put("@ODN", ref);
        return result;
    }

    private static ObjectNode literal(int value) {
        ObjectNode result = node("ExprPrimC").put("@Result", "DInt");
        result.putObject("Const").put("@TE", Integer.toString(value));
        return result;
    }

    private static ObjectNode assign(String target, ObjectNode value) {
        ObjectNode statement = node("STAss");
        statement.putArray("Expression").add(variable(target, "DInt")).add(value);
        return statement;
    }

    private static ObjectNode parameter(String name, String kind, ObjectNode value) {
        ObjectNode parameter = node(kind);
        parameter.putObject("SymPa").put("@FormalName", name);
        parameter.set("Expression", value);
        return parameter;
    }

    private static ObjectNode builtin(String name, ObjectNode... parameters) {
        ObjectNode expression = node("ExprPrimF").put("@Result", "DInt");
        ObjectNode call = expression.putObject("FctCa").put("@UId", Integer.toString(++uid));
        call.putObject("Sub").put("@ODN", name).put("@SI", "Instruction");
        call.putObject("Fold").putArray("Param").addAll(List.of(parameters));
        return expression;
    }

    private static ProgramNode.Symbol symbol(ProgramNode program, String ref, String type, String... path) {
        ProgramNode.Symbol symbol = new ProgramNode.Symbol();
        symbol.refId = ref;
        symbol.name = ref;
        symbol.type = type;
        symbol.scope = "Local";
        symbol.interfacePath.addAll(List.of(path));
        program.symbols.put(ref, symbol);
        return symbol;
    }

    private static Element instruction(ProgramNode.Network network, String operation) {
        return network.elements.values().stream().filter(e -> operation.equals(e.instruction)).findFirst().orElseThrow();
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        ProgramNode program = new ProgramNode();
        program.name = "SCL construct coverage";
        symbol(program, "counter", "DInt");
        symbol(program, "array", "Array");
        symbol(program, "value", "Real");
        symbol(program, "clock", "Bool");
        symbol(program, "instance", "Multi_FB", "edge").accessKind = "MultiInstanceAccess";
        symbol(program, "instance-q", "Bool", "edge", "Q");
        symbol(program, "pulse", "Bool");
        ProgramNode.Symbol edgeInstruction = symbol(program, "edge-library", null);
        edgeInstruction.name = "R_TRIG";
        edgeInstruction.scope = "Instruction";

        ObjectNode source = JSON.createObjectNode();
        ObjectNode symbols = source.putObject("Symbols");
        var tags = symbols.putArray("LocalTag");
        for (String ref : program.symbols.keySet()) tags.addObject().put("@RefId", ref).put("@SymID", ref);
        symbols.putObject("Instance").put("@RefId", "instance").put("@SymID", "instance").put("@TypeSymID", "edge-library");
        var statements = source.putObject("RootStatements").putArray("Statement");
        ObjectNode region = node("STRegion");
        statements.add(region);
        var regionBody = region.putObject("Fold").putObject("Statements").putArray("Statement");
        ObjectNode plus = node("STPlAss");
        plus.putObject("Expression").putArray("Expression").add(variable("counter", "DInt")).add(literal(1));
        regionBody.add(plus);

        ObjectNode selection = node("STCAS");
        ObjectNode select = selection.putObject("Fold");
        select.set("Expression", variable("counter", "DInt"));
        ObjectNode arm = select.putArray("CaseElem").addObject().put("@UId", "arm");
        var labels = arm.putArray("CaseRange");
        labels.addObject().put("@UId", "range").putArray("Expression").add(literal(2)).add(literal(5));
        labels.addObject().put("@UId", "scalar").set("Expression", literal(9));
        arm.putObject("Statements").set("Statement", assign("counter", literal(10)));
        select.putObject("Statements").set("Statement", assign("counter", literal(20)));
        regionBody.add(selection);

        ObjectNode indexed = node("ExprInd").put("@Result", "DInt");
        indexed.putArray("Expression").add(variable("array", "Array")).add(literal(3));
        ObjectNode indexedPlus = node("STPlAss");
        indexedPlus.putObject("Expression").putArray("Expression").add(indexed).add(literal(1));
        statements.add(indexedPlus);

        for (String name : List.of("LOWER_BOUND", "UPPER_BOUND")) {
            statements.add(assign("counter", builtin(name, parameter("ARR", "ParaIn", variable("array", "Array")),
                parameter("DIM", "ParaIn", literal(1)))));
        }
        for (String name : List.of("MIN", "MAX")) {
            statements.add(assign("counter", builtin(name, parameter("IN1", "ParaIn", literal(1)),
                parameter("IN2", "ParaIn", literal(2)), parameter("IN3", "ParaIn", literal(3)))));
        }
        statements.add(assign("counter", builtin("FLOOR", parameter("IN", "ParaIn", variable("value", "Real")))));
        statements.add(assign("counter", builtin("LIMIT", parameter("MN", "ParaIn", literal(1)),
            parameter("IN", "ParaIn", variable("counter", "DInt")), parameter("MX", "ParaIn", literal(8)))));

        ObjectNode invocation = node("STSub");
        ObjectNode instanceCall = invocation.putObject("InstCa").put("@UId", "trigger");
        instanceCall.putObject("Sub").put("@ODN", "#some-instance").put("@SI", "FB").put("@SyId", "instance");
        instanceCall.putObject("Fold").putArray("Param")
            .add(parameter("CLK", "ParaIn", variable("clock", "Bool")))
            .add(parameter("Q", "ParaOut", variable("pulse", "Bool")));
        statements.add(invocation);

        ProgramNode.Network network = new ProgramNode.Network();
        network.language = "SCL";
        network.position = 1;
        network.refId = "network";
        Element rail = new Element();
        rail.id = ProgramNode.POWER_RAIL_ID;
        rail.kind = ProgramNode.ElementKind.POWER_RAIL;
        network.elements.put(rail.id, rail);
        program.networks.add(network);
        SclNormalizer.normalize(program, network, source);
        ProgramNodeParser.resolveCalls(List.of(program));
        check(network.elements.values().stream().noneMatch(e -> e.effectsUnknown), network.issues.toString());

        Element add = instruction(network, "ADD");
        check("counter".equals(add.operandRefs.get("IN1")) && "counter".equals(add.operandRefs.get("OUT")), "+= reads and writes its target");
        check(add.sourceStatements.get(0).regionIds.equals(List.of(region.get("@UId").asText())), "Region recorded on enclosed operation");
        check(instruction(network, "LOWER_BOUND").sourceStatements.get(0).regionIds == null, "Region ends at its closing scope");
        Element read = instruction(network, "STRUCT_READ");
        Element write = instruction(network, "STRUCT_WRITE");
        check(read.operandRefs.get("BASE").equals(write.operandRefs.get("BASE"))
              && read.operandRefs.get("INDEX1").equals(write.operandRefs.get("INDEX1")), "Indexed += reads and writes the same selector");
        check("IN_OUT".equals(write.pinDirections.get("BASE")), "Indexed += exposes its root write");

        Element branch = instruction(network, "BRANCH");
        Element either = instruction(network, "OR");
        check(either.operandRefs.get("OUT").equals(branch.operandRefs.get("IN")), "Range and scalar labels both reach the CASE branch");
        Element range = instruction(network, "AND");
        check(Set.of(instruction(network, "CMP >=").operandRefs.get("OUT"), instruction(network, "CMP <=").operandRefs.get("OUT"))
              .equals(Set.of(range.operandRefs.get("IN1"), range.operandRefs.get("IN2"))), "CASE range includes both bounds");
        List<ProgramNode.ControlFlowEdge> alternatives = new ArrayList<>();
        for (ProgramNode.ControlFlowEdge edge : network.controlFlowEdges) {
            if (branch.id.equals(edge.fromElementId)) alternatives.add(edge);
        }
        check(alternatives.size() == 2 && alternatives.stream().anyMatch(edge -> edge.condition.requiredValue)
              && alternatives.stream().anyMatch(edge -> !edge.condition.requiredValue), "CASE keeps both control-flow branches");

        for (String name : List.of("LOWER_BOUND", "UPPER_BOUND")) {
            Element bounds = instruction(network, name);
            check(bounds.operandRefs.keySet().equals(Set.of("ARR", "DIM", "RET_VAL")), "Array and dimension dependencies exported");
            check("array".equals(bounds.parameterAccesses.get("ARR").rootSymbolRefId), "Bounds preserve the array view");
        }
        for (String name : List.of("MIN", "MAX"))
            check(instruction(network, name).operandRefs.keySet().equals(Set.of("IN1", "IN2", "IN3", "RET_VAL")), "Every input exported");
        check(instruction(network, "FLOOR").operandRefs.keySet().equals(Set.of("IN", "RET_VAL")), "FLOOR bindings");
        check(instruction(network, "LIMIT").operandRefs.keySet().equals(Set.of("MN", "IN", "MX", "RET_VAL")), "LIMIT bindings");

        Element edge = instruction(network, "R_TRIG");
        check("edge-library".equals(edge.calleeSymbolRefId) && "instance".equals(edge.instanceSymbolRefId), "Compiler instance resolves to the instruction");
        check(edge.operandRefs.equals(Map.of("CLK", "clock", "Q", "pulse", "$INSTANCE", "instance", "$Q:instance-q", "instance-q")), "Instance and Q bindings retained");
        check("IN_OUT".equals(edge.pinDirections.get("$INSTANCE")) && "rising".equals(edge.semantics.get("edgeClassification")), "Persistent rising-edge memory exported");
        System.out.println("SCL assignment, bound, numeric, CASE, region and rising-edge exports passed");
    }
}
