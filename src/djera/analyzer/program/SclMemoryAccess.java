package djera.analyzer.program;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.CallBinding;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.IndirectMemoryEffect;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.models.ProgramNode.ValueCondition;

/** Raw memory effects, separate from value computations and logical/S7CommPlus addresses. */
final class SclMemoryAccess {
    private static final Set<String> READS = Set.of("PEEK", "PEEK_WORD", "PEEK_DWORD", "PEEK_BOOL");
    private static final Set<String> WRITES = Set.of("POKE", "POKE_BOOL");
    private static final Map<String, Integer> WIDTHS = Map.of("BOOL", 1, "BYTE", 8, "WORD", 16, "DWORD", 32, "LWORD", 64);
    private static final Pattern VALUE_TEMPLATE = Pattern.compile("Template[0-9]+='value_type ([^']+)'", Pattern.CASE_INSENSITIVE);

    private SclMemoryAccess() { }
    static boolean supports(String name) { return READS.contains(name) || WRITES.contains(name); }
    static boolean writes(String name) { return WRITES.contains(name); }

    private static String selectedType(JsonNode source) {
        Matcher template = VALUE_TEMPLATE.matcher(source.path("Sub").path("@Deco").asText(""));
        if (!template.find()) return null;
        String[] parts = template.group(1).replaceAll("(?i)_x002c_", ",").split(",");
        return parts.length < 3 ? "UNKNOWN" : parts[parts.length - 1].trim().toUpperCase(Locale.ROOT);
    }
    static String readType(JsonNode source, String name, String declared) {
        if (name.equals("PEEK_BOOL")) return "Bool";
        if (name.equals("PEEK_WORD")) return "Word";
        if (name.equals("PEEK_DWORD")) return "DWord";
        String selected = selectedType(source);
        // Generic PEEK is context/template selected; never force a declared DWORD to BYTE.
        if (selected != null) return selected;
        return declared != null && WIDTHS.containsKey(declared.toUpperCase(Locale.ROOT)) ? declared : "UNKNOWN";
    }

    static boolean normalize(ProgramNode program, Element element, JsonNode source, String name) {
        boolean write = writes(name), bit = name.endsWith("_BOOL");
        Map<String, CallBinding> parameters = new LinkedHashMap<>();
        for (CallBinding binding : element.callBindings) {
            String formal = binding.formalName.toUpperCase(Locale.ROOT);
            if (parameters.putIfAbsent(formal, binding) != null || binding.actualSymbolRefId == null) return false;
            if (!program.symbols.containsKey(binding.actualSymbolRefId)) return false;
            if (!binding.direction.equals(formal.equals("ENO") ? "OUTPUT" : "INPUT")) return false;
        }
        for (String required : List.of("AREA", "DBNUMBER", "BYTEOFFSET")) if (!parameters.containsKey(required)) return false;
        if (parameters.containsKey("BITOFFSET") != bit || parameters.containsKey("VALUE") != write) return false;
        Set<String> allowed = Set.of("AREA", "DBNUMBER", "BYTEOFFSET", "BITOFFSET", "VALUE", "ENO");
        if (!allowed.containsAll(parameters.keySet())) return false;
        String dataType;
        if (!write) {
            Symbol result = program.symbols.get(element.operandRefs.get("RET_VAL"));
            if (result == null) return false;
            dataType = result.type;
        } else if (bit) dataType = "Bool";
        else {
            dataType = selectedType(source);
            // A compiled value_type overrides the pre-conversion actual (e.g. LINT literal -> BYTE).
            if (dataType == null) dataType = parameters.get("VALUE").actualType;
        }
        String compiledType = selectedType(source);
        if (compiledType != null && !compiledType.equalsIgnoreCase(dataType)) return false;
        CallBinding eno = parameters.get("ENO");
        if (eno != null && (!"Bool".equalsIgnoreCase(eno.actualType)
                || element.parameterAccesses != null && element.parameterAccesses.containsKey(eno.formalName)
                    && !element.parameterAccesses.get(eno.formalName).selectors.isEmpty())) return false;
        Integer width = dataType == null ? null : WIDTHS.get(dataType.toUpperCase(Locale.ROOT));
        if (width == null || (width == 1) != bit) return false;

        IndirectMemoryEffect effect = new IndirectMemoryEffect();
        effect.direction = write ? "WRITE" : "READ"; effect.widthBits = width; effect.dataType = dataType;
        effect.areaSymbolRefId = parameters.get("AREA").actualSymbolRefId;
        effect.dbNumberSymbolRefId = parameters.get("DBNUMBER").actualSymbolRefId;
        effect.byteOffsetSymbolRefId = parameters.get("BYTEOFFSET").actualSymbolRefId;
        if (bit) effect.bitOffsetSymbolRefId = parameters.get("BITOFFSET").actualSymbolRefId;
        if (write) effect.valueSymbolRefId = parameters.get("VALUE").actualSymbolRefId;
        else effect.resultSymbolRefId = element.operandRefs.get("RET_VAL");
        if (parameters.containsKey("ENO")) {
            effect.enoSymbolRefId = parameters.get("ENO").actualSymbolRefId;
            effect.effectCondition = new ValueCondition(); effect.effectCondition.symbolRef = effect.enoSymbolRefId;
            effect.effectCondition.operator = "=="; effect.effectCondition.value = "true";
        }
        element.indirectMemoryEffect = effect; element.instruction = name;
        element.semantics.put("operation", name);
        element.semantics.put("areas", "0x01=peripheral input (read); 0x02=peripheral output (write); 0x81=input process image; 0x82=output process image; 0x83=memory; 0x84=standard DB");
        element.semantics.put("addressResolution", "Evaluate AREA, DBNUMBER, BYTEOFFSET and optional BITOFFSET from established call state; mask byte offset to its low 16 bits; never invent a symbolic memAddress or LID");
        element.semantics.put("validation", "Require a permitted area for this direction, DBNUMBER=0 outside DB, an existing non-optimized DB for area 0x84, valid bit selector and accessible memory range");
        element.semantics.put("transfer", "Raw bit-string transfer; no numeric conversion based on the catalog type at the addressed memory");
        element.semantics.put("runtimeValuePolicy", "Read from CPU capture or established execution memory; unknown address, validity or memory contents remain UNKNOWN");
        element.semantics.put("failureBehavior", "Access error/ENO failure is not a successful zero/false read or a proven write; preserve uncertainty and source error handling");
        if (write) element.semantics.put("destinationEffect", bit ? "Replace only the selected bit; preserve the other bits of its byte" : "Replace only the selected raw memory span; preserve surrounding memory");
        for (Map.Entry<String, CallBinding> parameter : parameters.entrySet()) {
            String type = parameter.getKey().equals("AREA") ? "Byte"
                : parameter.getKey().equals("DBNUMBER") ? ("DB_ANY".equalsIgnoreCase(parameter.getValue().actualType) ? "DB_ANY" : "DInt")
                : parameter.getKey().equals("BYTEOFFSET") ? "DInt"
                : parameter.getKey().equals("BITOFFSET") ? "Int"
                : parameter.getKey().equals("VALUE") ? dataType : "Bool";
            element.pinTypes.put(parameter.getValue().formalName, type);
        }
        element.templateValues.put("value_type", dataType);
        if (write) element.semantics.put("returnValue", "VOID; no RET_VAL or invented success result");
        return true;
    }
}
