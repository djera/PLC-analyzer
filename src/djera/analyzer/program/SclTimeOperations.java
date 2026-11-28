package djera.analyzer.program;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.CallBinding;
import djera.analyzer.models.ProgramNode.ClockEffect;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.models.ProgramNode.TimerEffect;
import djera.analyzer.models.ProgramNode.ValueCondition;

/** Time and persistent-instance contracts; no host clock, PLC writes or elapsed-time simulation. */
final class SclTimeOperations {
    private SclTimeOperations() { }
    static boolean timer(JsonNode source) {
        return "TON".equals(source.path("Sub").path("@ODN").asText())
            && "InstructionInstance".equals(source.path("Sub").path("@SI").asText()) && source.has("SymVa");
    }
    static boolean supports(String name) { return Set.of("RD_SYS_T", "WR_SYS_T", "T_DIFF").contains(name); }
    static String resultType(String name) { return name.equals("T_DIFF") ? "Time" : "Int"; }
    private static String type(String type) {
        if (type == null) return "UNKNOWN";
        String normalized = type.toUpperCase(Locale.ROOT);
        return normalized.equals("DATE_AND_TIME") ? "DT" : normalized;
    }
    private static boolean timestamp(String type) { return Set.of("DT", "DTL", "LDT").contains(type(type)); }
    private static Map<String, CallBinding> bindings(Element element) {
        Map<String, CallBinding> result = new LinkedHashMap<>();
        for (CallBinding binding : element.callBindings) {
            if (binding.actualSymbolRefId == null || result.putIfAbsent(binding.formalName.toUpperCase(Locale.ROOT), binding) != null) return null;
        }
        return result;
    }
    private static boolean parameter(Map<String, CallBinding> bindings, String pin, String direction) {
        return bindings.containsKey(pin) && direction.equals(bindings.get(pin).direction);
    }
    static boolean normalize(ProgramNode program, Element element, String name) {
        Map<String, CallBinding> bindings = bindings(element);
        if (bindings == null || !program.symbols.containsKey(element.operandRefs.get("RET_VAL"))) return false;
        if (name.equals("T_DIFF")) {
            if (bindings.size() != 2 || !parameter(bindings, "IN1", "INPUT") || !parameter(bindings, "IN2", "INPUT")) return false;
            String first = type(bindings.get("IN1").actualType), second = type(bindings.get("IN2").actualType);
            if (!first.equals(second) || !Set.of("DT", "DTL", "LDT", "DATE", "TOD", "LTOD").contains(first)) return false;
            element.templateValues.put("date_type", bindings.get("IN1").actualType);
            element.templateValues.put("time_type", "Time");
            element.semantics.put("calculation", "IN1 minus IN2, using the declared timestamp format; return signed TIME in milliseconds");
            element.semantics.put("validation", "Require established valid timestamps and source-specific TIME range/error behavior; do not silently wrap overflow or replace unknown input with zero");
            element.semantics.put("runtimeValuePolicy", "Evaluate from established timestamp inputs; no clock read or host-time substitution");
        } else {
            boolean read = name.equals("RD_SYS_T");
            String formal = read ? "OUT" : "IN";
            if (bindings.size() != 1 || !parameter(bindings, formal, read ? "OUTPUT" : "INPUT")
                    || !timestamp(bindings.get(formal).actualType)) return false;
            ClockEffect effect = new ClockEffect(); effect.direction = read ? "READ" : "WRITE";
            effect.dataSymbolRefId = bindings.get(formal).actualSymbolRefId;
            effect.statusSymbolRefId = element.operandRefs.get("RET_VAL");
            effect.effectCondition = new ValueCondition(); effect.effectCondition.symbolRef = effect.statusSymbolRefId;
            effect.effectCondition.operator = "=="; effect.effectCondition.value = "0";
            element.clockEffect = effect;
            element.templateValues.put("date_type", bindings.get(formal).actualType);
            element.semantics.put("runtimeValuePolicy", "CPU clock data/status require established CPU evidence; never use the analyzer host clock or assume status zero");
            element.semantics.put("clockEffect", read ? "Read CPU UTC module time into OUT on success" : "Set the CPU UTC module clock from IN on success; this export does not execute the write");
            element.semantics.put("failureBehavior", "Do not establish a valid OUT timestamp or a successful clock change when status is unknown or nonzero");
            program.symbols.get(effect.statusSymbolRefId).runtimeValuePolicy = "CPU_CAPTURE_ONLY";
        }
        element.instruction = name; element.semantics.put("operation", name);
        program.symbols.get(element.operandRefs.get("RET_VAL")).type = resultType(name);
        element.pinTypes.put("RET_VAL", resultType(name));
        return true;
    }

    static boolean normalizeTimer(ProgramNode program, Element element) {
        Symbol instance = program.symbols.get(element.instanceSymbolRefId);
        Map<String, CallBinding> bindings = bindings(element);
        if (instance == null || !Set.of("IEC_TIMER", "TON_TIME").contains(type(instance.type)) || bindings == null
                || !parameter(bindings, "IN", "INPUT") || !parameter(bindings, "PT", "INPUT")
                || !Set.of("IN", "PT", "Q", "ET").containsAll(bindings.keySet())) return false;
        if (!"BOOL".equals(type(bindings.get("IN").actualType)) || !"TIME".equals(type(bindings.get("PT").actualType))) return false;
        if (bindings.containsKey("Q") && (!parameter(bindings, "Q", "OUTPUT") || !"BOOL".equals(type(bindings.get("Q").actualType)))) return false;
        if (bindings.containsKey("ET") && (!parameter(bindings, "ET", "OUTPUT") || !"TIME".equals(type(bindings.get("ET").actualType)))) return false;
        TimerEffect effect = new TimerEffect(); effect.operation = "TON"; effect.instanceSymbolRefId = element.instanceSymbolRefId;
        effect.inputSymbolRefId = bindings.get("IN").actualSymbolRefId; effect.presetSymbolRefId = bindings.get("PT").actualSymbolRefId;
        if (bindings.containsKey("Q")) effect.qMemberRefs.add(bindings.get("Q").actualSymbolRefId);
        if (bindings.containsKey("ET")) effect.elapsedMemberRefs.add(bindings.get("ET").actualSymbolRefId);
        // Reuse declared member identities, including implicit reads of #instance.Q later in the block.
        if (!instance.interfacePath.isEmpty()) for (Symbol member : program.symbols.values()) {
            int prefix = instance.interfacePath.size();
            if (!Objects.equals(instance.scope, member.scope) || member.interfacePath.size() != prefix + 1
                    || !member.interfacePath.subList(0, prefix).equals(instance.interfacePath)) continue;
            String name = member.interfacePath.get(prefix);
            if (name.equalsIgnoreCase("Q") && "BOOL".equals(type(member.type))) {
                if (!effect.qMemberRefs.contains(member.refId)) effect.qMemberRefs.add(member.refId);
                StlNormalizer.pin(element, "$Q:" + member.refId, member.refId, member.type, "OUTPUT");
            } else if (name.equalsIgnoreCase("ET") && "TIME".equals(type(member.type))) {
                if (!effect.elapsedMemberRefs.contains(member.refId)) effect.elapsedMemberRefs.add(member.refId);
                StlNormalizer.pin(element, "$ET:" + member.refId, member.refId, member.type, "OUTPUT");
            }
        }
        element.instruction = "TON"; element.timerEffect = effect; element.instanceName = instance.name;
        element.timerMemAddress = instance.memAddress;
        StlNormalizer.pin(element, "$INSTANCE", element.instanceSymbolRefId, instance.type, "IN_OUT");
        element.semantics.put("operation", "TON");
        element.semantics.put("instanceState", "Persistent IEC timer state belongs to this exact instance and caller binding; no initial state is established");
        element.semantics.put("timing", "A rising IN starts the on-delay and latches PT; Q sets after the delay while IN remains true; IN false resets Q and ET; use source-version timer rules");
        element.semantics.put("runtimeValuePolicy", "Q/ET require CPU capture or established instance/timing history; do not substitute Q=IN, host elapsed time, or assumed zeros");
        element.semantics.put("returnValue", "VOID; Q and ET are instance/output effects, not a function return");
        return true;
    }
}
