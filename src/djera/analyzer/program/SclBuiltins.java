package djera.analyzer.program;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.BlockCopyEffect;
import djera.analyzer.models.ProgramNode.CallBinding;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.models.ProgramNode.ValueCondition;

/** Verified SCL builtin contracts. Evaluation belongs to the control-flow consumer. */
final class SclBuiltins {
    private static final Map<String, List<String>> INPUTS = Map.ofEntries(
        Map.entry("MOVE_BLK_VARIANT", List.of("SRC", "COUNT", "SRC_INDEX", "DEST_INDEX", "DEST")),
        Map.entry("CountOfElements", List.of("IN")), Map.entry("ABS_REAL", List.of("IN")),
        Map.entry("INT_TO_STRING", List.of("IN")), Map.entry("STRING_TO_DINT", List.of("IN")),
        Map.entry("LEFT", List.of("IN", "L")), Map.entry("DELETE", List.of("IN", "L", "P")),
        Map.entry("LEN", List.of("IN")), Map.entry("CONCAT", List.of("IN1", "IN2")),
        Map.entry("LOWER_BOUND", List.of("ARR", "DIM")), Map.entry("UPPER_BOUND", List.of("ARR", "DIM")),
        Map.entry("FLOOR", List.of("IN")), Map.entry("LIMIT", List.of("MN", "IN", "MX")));

    private SclBuiltins() { }

    static boolean byReference(String name, String formal) {
        return name.equals("MOVE_BLK_VARIANT") && Set.of("SRC", "DEST").contains(formal)
            || name.equals("CountOfElements") && formal.equals("IN")
            || (name.equals("LOWER_BOUND") || name.equals("UPPER_BOUND")) && formal.equals("ARR");
    }

    static String resultType(String name, String declared) {
        switch (name) {
            case "MOVE_BLK_VARIANT": case "LEN": return "Int";
            case "CountOfElements": return "UDInt";
            case "ABS_REAL": return "Real";
            case "INT_TO_STRING": case "LEFT": case "DELETE": case "CONCAT": return "String";
            case "STRING_TO_DINT": case "LOWER_BOUND": case "UPPER_BOUND": return "DInt";
            default: return declared;
        }
    }

    static boolean normalizeRisingEdge(ProgramNode program, Element element) {
        Symbol instance = program.symbols.get(element.instanceSymbolRefId);
        if (instance == null || !("R_TRIG".equalsIgnoreCase(instance.type)
                || "MultiInstanceAccess".equals(instance.accessKind))) return false;
        if (element.callBindings.size() < 1 || element.callBindings.size() > 2) return false;
        Set<String> parameters = new HashSet<>();
        for (CallBinding binding : element.callBindings) {
            if (!parameters.add(binding.formalName) || !"BOOL".equalsIgnoreCase(binding.actualType)) return false;
            if ("CLK".equals(binding.formalName) && "INPUT".equals(binding.direction)
                    && binding.actualSymbolRefId != null) continue;
            if (!"Q".equals(binding.formalName) || !"OUTPUT".equals(binding.direction)
                    || binding.actualSymbolRefId == null) return false;
        }
        if (!parameters.contains("CLK")) return false;

        element.instruction = "R_TRIG";
        element.instanceName = instance.name;
        StlNormalizer.pin(element, "$INSTANCE", element.instanceSymbolRefId, instance.type, "IN_OUT");
        if (!instance.interfacePath.isEmpty()) {
            List<String> qPath = new ArrayList<>(instance.interfacePath);
            qPath.add("Q");
            for (Symbol member : program.symbols.values()) {
                if (Objects.equals(member.scope, instance.scope) && qPath.equals(member.interfacePath)
                        && "BOOL".equalsIgnoreCase(member.type) && !member.refId.equals(element.operandRefs.get("Q")))
                    StlNormalizer.pin(element, "$Q:" + member.refId, member.refId, member.type, "OUTPUT");
            }
        }
        element.semantics.put("operation", "R_TRIG");
        element.semantics.put("edgeClassification", "rising");
        element.semantics.put("instanceState", "Q depends on CLK and the previous CLK saved in this instance. The call stores the current CLK in the same instance.");
        element.semantics.put("runtimeValuePolicy", "Use established instance history or a CPU reading. No initial edge memory is assumed.");
        return true;
    }

    static boolean normalize(ProgramNode program, Element element, String name) {
        List<String> required = INPUTS.get(name);
        if (name.equals("MIN") || name.equals("MAX")) {
            if (element.callBindings.size() < 2) return false;
            required = new ArrayList<>();
            for (int i = 1; i <= element.callBindings.size(); i++) required.add("IN" + i);
        }
        if (required == null || element.callBindings.size() != required.size()) return false;
        for (String formal : required) {
            CallBinding selected = null;
            for (CallBinding binding : element.callBindings) if (formal.equals(binding.formalName)) {
                if (selected != null) return false;
                selected = binding;
            }
            if (selected == null || selected.actualSymbolRefId == null) return false;
            String direction = formal.equals("DEST") ? "OUTPUT" : "INPUT";
            if (!direction.equals(selected.direction)) return false;
        }
        element.instruction = name.equals("CountOfElements") ? "COUNT_OF_ELEMENTS" : name.equals("ABS_REAL") ? "ABS" : name;
        element.semantics.put("operation", name);
        element.semantics.put("runtimeValuePolicy", "Evaluate only from established inputs, types and shape; no initial or captured values are invented");
        element.semantics.put("implicitConversions", "Apply formal parameter types before the operation; actual input types remain on callBindings");
        switch (name) {
            case "LOWER_BOUND": case "UPPER_BOUND":
                element.pinTypes.put("DIM", "UDInt");
                element.semantics.put("calculation", "Read the declared " + (name.equals("LOWER_BOUND") ? "lower" : "upper")
                    + " bound of the one-based dimension DIM in ARR. The result depends on the array shape.");
                break;
            case "MIN": case "MAX":
                element.semantics.put("calculation", name.equals("MIN")
                    ? "Select the smallest of the numbered inputs" : "Select the largest of the numbered inputs");
                break;
            case "FLOOR":
                element.semantics.put("calculation", "Round IN toward negative infinity to the declared result type");
                break;
            case "LIMIT":
                element.semantics.put("calculation", "Limit IN to the interval from MN through MX");
                break;
            case "MOVE_BLK_VARIANT":
                element.pinTypes.put("SRC", "Variant"); element.pinTypes.put("DEST", "Variant");
                element.pinTypes.put("COUNT", "UDInt");
                element.pinTypes.put("SRC_INDEX", "DInt"); element.pinTypes.put("DEST_INDEX", "DInt");
                BlockCopyEffect copy = new BlockCopyEffect();
                copy.sourceSymbolRefId = element.operandRefs.get("SRC");
                copy.destinationSymbolRefId = element.operandRefs.get("DEST");
                copy.countSymbolRefId = element.operandRefs.get("COUNT");
                copy.sourceIndexSymbolRefId = element.operandRefs.get("SRC_INDEX");
                copy.destinationIndexSymbolRefId = element.operandRefs.get("DEST_INDEX");
                copy.statusSymbolRefId = element.operandRefs.get("RET_VAL");
                copy.writeCondition = new ValueCondition(); copy.writeCondition.symbolRef = copy.statusSymbolRefId;
                copy.writeCondition.operator = "=="; copy.writeCondition.value = "0";
                copy.failureBehavior = "No destination write on validation error; preserve destination and expose the actual status, never assume success";
                element.blockCopyEffect = copy;
                StlNormalizer.pin(element, "$DEST_BEFORE", copy.destinationSymbolRefId,
                    program.symbols.get(copy.destinationSymbolRefId).type, "INPUT");
                element.semantics.put("copyRange", "COUNT elements at zero-based SRC_INDEX and DEST_INDEX relative to the supplied views, independent of declared array lower bounds");
                element.semantics.put("validation", "Require established compatible element types, valid count, source and destination ranges and writable destination; scalar views require index 0 and count 1; BOOL source is not permitted");
                element.semantics.put("destinationEffect", "Replace only the selected destination elements on status 0; preserve all other elements");
                element.semantics.put("aliasing", "Source and destination may alias; retain this as one range-copy operation, do not invent a scalar copy order for overlapping ranges");
                break;
            case "CountOfElements":
                element.pinTypes.put("IN", "Variant");
                element.semantics.put("shapeEffect", "Product of (upper bound - lower bound + 1) over all dimensions of the referenced array; no array element contents are needed");
                element.semantics.put("boolArrayPadding", "Variant Array-of-BOOL count includes fill elements to the next byte boundary");
                element.semantics.put("invalidInput", "Return 0 with unsuccessful status if the established runtime variant does not reference an array; an unknown shape is UNKNOWN, not 0");
                break;
            case "ABS_REAL":
                element.pinTypes.put("IN", "Real");
                element.templateValues.put("SrcType", "Real"); element.templateValues.put("DestType", "Real");
                element.semantics.put("calculation", "Absolute value after conversion of IN to IEEE754 binary32 REAL; retain REAL edge cases");
                break;
            case "INT_TO_STRING": case "STRING_TO_DINT":
                element.instruction = "CONVERT";
                String sourceType = name.equals("INT_TO_STRING") ? "Int" : "String";
                String destinationType = name.equals("INT_TO_STRING") ? "String" : "DInt";
                element.pinTypes.put("IN", sourceType);
                element.templateValues.put("SrcType", sourceType); element.templateValues.put("DestType", destinationType);
                element.semantics.put("conversion", name.equals("INT_TO_STRING")
                    ? "Signed decimal representation of an INT, including the leading + or - sign"
                    : "Siemens STRING numeric conversion: skip leading spaces, optional sign, consume admissible numeric prefix; honor DINT range and report invalid layout or overflow rather than assuming 0");
                break;
            case "LEN":
                element.semantics.put("calculation", "Current character count of a valid STRING, not declared capacity or encoded byte length"); break;
            case "LEFT":
                element.pinTypes.put("L", "Int");
                element.semantics.put("calculation", "Leftmost L characters; clamp to current string length; L=0 gives empty string; negative L is an error with empty result"); break;
            case "DELETE":
                element.pinTypes.put("L", "Int"); element.pinTypes.put("P", "Int");
                element.semantics.put("calculation", "Remove L characters starting at one-based P; L=0 leaves input unchanged; extend-to-end deletion when range exceeds length");
                element.semantics.put("invalidInput", "L<0 or P<=0: empty result and unsuccessful status; P beyond current length: unchanged input and unsuccessful status"); break;
            case "CONCAT":
                element.semantics.put("calculation", "Concatenate IN1 then IN2, preserving character order"); break;
            default: throw new IllegalStateException("Missing SCL builtin contract " + name);
        }
        if (Set.of("LEFT", "DELETE", "CONCAT", "INT_TO_STRING").contains(name))
            element.semantics.put("stringCapacity", "Apply established declared destination capacity and Siemens truncation/status rules; do not guess a missing capacity");
        Symbol result = program.symbols.get(element.operandRefs.get("RET_VAL"));
        if (result != null) {
            result.type = resultType(name, result.type);
            element.pinTypes.put("RET_VAL", result.type);
        }
        return true;
    }
}
