package djera.analyzer.program;

import java.util.Objects;
import java.util.Locale;
import java.util.Set;

import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.CallBinding;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.ElementKind;
import djera.analyzer.models.ProgramNode.IoEffect;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.models.ProgramNode.ValueCondition;

/** Export the effects of verified Siemens system instructions; never execute physical I/O. */
final class StlIoEffects {
    private StlIoEffects() { }

    static void apply(ProgramNode program, Element element, Symbol callee) {
        if (callee == null || !"Instruction".equals(callee.accessKind) || !Boolean.FALSE.equals(callee.instructionNeedsInstance)
                || element.instanceSymbolRefId != null && !element.instanceSymbolRefId.isEmpty()) return;
        boolean read = "DPRD_DAT".equals(callee.name)
            && "d2b19017-7bc9-43f7-bab2-14ed7059d049".equalsIgnoreCase(callee.instructionLibraryId);
        boolean write = "DPWR_DAT".equals(callee.name)
            && "c7f22460-8a72-4310-97ec-156d03d451d1".equalsIgnoreCase(callee.instructionLibraryId);
        if (!read && !write || element.callBindings.size() != 3) return;
        Set<String> names = Set.of("LADDR", "RECORD", "RET_VAL");
        for (CallBinding binding : element.callBindings) {
            if (!names.contains(binding.formalName) || !"exact-symbol-reference".equals(binding.resolutionStatus)) return;
            String direction = binding.formalName.equals("RET_VAL") ? "RETURN"
                : binding.formalName.equals("RECORD") && read ? "OUTPUT" : "INPUT";
            String type = binding.formalName.equals("LADDR") ? "HW_IO" : binding.formalName.equals("RET_VAL") ? "INT" : "VARIANT";
            if (!direction.equals(binding.direction) || !type.equalsIgnoreCase(binding.declaredType)) return;
        }
        Symbol address = program.symbols.get(element.operandRefs.get("LADDR"));
        Symbol record = program.symbols.get(element.operandRefs.get("RECORD"));
        Symbol status = program.symbols.get(element.operandRefs.get("RET_VAL"));
        if (address == null || record == null || status == null || !"INT".equalsIgnoreCase(status.type)
                || !("HW_IO".equalsIgnoreCase(address.type) || "HW_ANY".equalsIgnoreCase(address.type))
                || "Constant".equals(status.scope) || read && "Constant".equals(record.scope)
                || record.type == null || Set.of("VARIANT", "ANY", "POINTER", "UNDEF").contains(record.type.toUpperCase(Locale.ROOT))) return;

        IoEffect effect = new IoEffect();
        effect.operation = read ? "READ_CONSISTENT_IO" : "WRITE_CONSISTENT_IO";
        effect.addressSymbolRefId = address.refId; effect.recordSymbolRefId = record.refId; effect.statusSymbolRefId = status.refId;
        effect.recordDirection = read ? "OUTPUT" : "INPUT";
        ValueCondition success = new ValueCondition(); success.symbolRef = status.refId; success.operator = "=="; success.value = "0";
        effect.successCondition = success;
        effect.failureBehavior = read ? "No established new RECORD value on error; preserve uncertainty unless CPU-captured"
            : "External transfer success unknown until status is CPU-captured; RECORD is read-only";
        record.runtimeValuePolicy = "CPU_CAPTURE_ONLY";
        status.runtimeValuePolicy = "CPU_CAPTURE_ONLY";
        for (Symbol member : program.symbols.values()) if (descendant(record, member)) {
            effect.recordMemberRefs.add(member.refId);
            StlNormalizer.pin(element, "$RECORD_MEMBER:" + member.refId, member.refId, member.type, effect.recordDirection);
            member.runtimeValuePolicy = "CPU_CAPTURE_ONLY";
        }
        String[] registers = {"ACCU1", "ACCU2", "RLO", "BR", "STATUS", "DB_REGISTER", "DI_REGISTER"};
        for (String register : registers) {
            String type = register.startsWith("ACCU") ? "DWORD" : register.endsWith("REGISTER") ? "UINT" : register.equals("STATUS") ? "STL_STATUS" : "BOOL";
            String ref = StlNormalizer.state(program.symbols, register, type);
            effect.unknownRegisterRefs.add(ref); StlNormalizer.pin(element, "$" + register, ref, type, "IN_OUT");
        }
        element.ioEffect = effect; element.instruction = callee.name; element.kind = ElementKind.FUNCTION;
        element.calleeBlockType = "SFC"; element.calleeBlockNumber = read ? 14 : 15;
        element.resolutionStatus = "normalized"; element.unresolvedReason = null; element.effectsUnknown = false;
        element.semantics.put("effectBoundary", "external synchronous I/O; module identity comes from call-scoped LADDR");
        element.semantics.put("runtimeValues", "CPU_CAPTURE_ONLY; RECORD/RET_VAL never inferred from successful normalization");
        element.semantics.put("recordWriteGuard", read ? "RECORD is newly supplied only when RET_VAL==0; RET_VAL itself is not guarded" : "RECORD is an input, never a local write");
        element.semantics.put("registerEffects", "unknownRegisterRefs must be invalidated; unrelated memory is not clobbered");
    }

    private static boolean descendant(Symbol root, Symbol member) {
        if (member == root || member.refId == null || member.type == null || root.interfacePath.isEmpty()
                || !Objects.equals(root.scope, member.scope) || !Objects.equals(root.dbNumber, member.dbNumber)
                || !Objects.equals(root.accessKind, member.accessKind) || member.interfacePath.size() <= root.interfacePath.size()) return false;
        return member.interfacePath.subList(0, root.interfacePath.size()).equals(root.interfacePath);
    }
}
