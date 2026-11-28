package djera.session.manager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.Connection;
import djera.analyzer.models.ProgramNode.Element;
import djera.analyzer.models.ProgramNode.ElementKind;
import djera.analyzer.models.ProgramNode.InputProjection;
import djera.analyzer.models.ProgramNode.Network;
import djera.analyzer.models.ProgramNode.Rung;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.program.LadderRenderer;

/** Call-scoped view networks: preserve the caller rung, write only a private FC input symbol. */
final class CallInputProjection {
    private static final Gson GSON = new Gson();
    private CallInputProjection() { }

    static boolean bind(ProgramNode target, ProgramNode caller, Network network, Element call, Symbol parameter, String formal) {
        List<Connection> inputs = new ArrayList<>();
        JsonArray roots = new JsonArray();
        for (Connection edge : call.incoming) if (formal.equalsIgnoreCase(edge.toPin)) {
            inputs.add(edge); roots.add(edge.fromElementId);
        }
        if (inputs.isEmpty() || !"Bool".equalsIgnoreCase(parameter.type)) return false;
        String prefix = "$call-input:" + caller.relationId + ":" + network.refId + ":" + call.id + ":" + formal + ":";
        JsonObject source = GSON.toJsonTree(caller).getAsJsonObject();
        JsonArray plan = LadderRenderer.explorationPlan(source, GSON.toJsonTree(network).getAsJsonObject(), roots);
        Map<String, String> refs = new HashMap<>();
        List<Network> projections = new ArrayList<>();
        for (Network original : caller.networks) for (JsonElement item : plan) {
            JsonObject step = item.getAsJsonObject();
            if (!original.refId.equals(step.get("networkRefId").getAsString())) continue;
            JsonObject required = LadderRenderer.requiredElements(source, GSON.toJsonTree(original).getAsJsonObject(), step.getAsJsonArray("writerIds"));
            Network copy = GSON.fromJson(GSON.toJson(original), Network.class);
            copy.elements.keySet().retainAll(required.keySet());
            copy.executionOrder.removeIf(id -> !copy.elements.containsKey(id));
            copy.wires.clear(); copy.operands.clear();
            for (Rung rung : copy.rungs) rung.elementIds.removeIf(id -> !copy.elements.containsKey(id));
            copy.rungs.removeIf(rung -> rung.elementIds.isEmpty());
            Set<String> needed = new LinkedHashSet<>();
            for (Element element : copy.elements.values()) {
                element.incoming.removeIf(edge -> !copy.elements.containsKey(edge.fromElementId));
                element.outgoing.removeIf(edge -> !copy.elements.containsKey(edge.toElementId));
                needed.addAll(element.operandRefs.values());
                if (element.structuredAccess != null) {
                    needed.add(element.structuredAccess.rootSymbolRefId);
                    for (ProgramNode.AccessSelector selector : element.structuredAccess.selectors)
                        if (selector.symbolRef != null) needed.add(selector.symbolRef);
                }
                if (element.parameterAccesses != null) for (ProgramNode.StructuredAccess access : element.parameterAccesses.values()) {
                    needed.add(access.rootSymbolRefId);
                    for (ProgramNode.AccessSelector selector : access.selectors)
                        if (selector.symbolRef != null) needed.add(selector.symbolRef);
                }
                for (ProgramNode.CallBinding binding : element.callBindings) if (binding.actualSymbolRefId != null) needed.add(binding.actualSymbolRefId);
                for (ProgramNode.MemoryAccess access : element.resolvedMemoryAccesses) {
                    needed.addAll(access.memberRefs); needed.addAll(access.sourceMemberRefs);
                }
                if (element.ioEffect != null) {
                    needed.add(element.ioEffect.addressSymbolRefId); needed.add(element.ioEffect.recordSymbolRefId);
                    needed.add(element.ioEffect.statusSymbolRefId); needed.addAll(element.ioEffect.recordMemberRefs);
                    needed.addAll(element.ioEffect.unknownRegisterRefs);
                }
                if (element.executionCondition != null && element.executionCondition.symbolRef != null) needed.add(element.executionCondition.symbolRef);
                if (element.instanceSymbolRefId != null) needed.add(element.instanceSymbolRefId);
                if (element.calleeSymbolRefId != null) needed.add(element.calleeSymbolRefId);
                if (element.interfaceSymbolRefId != null) needed.add(element.interfaceSymbolRefId);
            }
            for (String ref : needed) if (caller.symbols.containsKey(ref) && !refs.containsKey(ref)) {
                Symbol imported = GSON.fromJson(GSON.toJson(caller.symbols.get(ref)), Symbol.class);
                String mapped = prefix + ref; refs.put(ref, mapped); imported.refId = mapped;
                if ((imported.name != null && imported.name.startsWith("#")) || "Local".equals(imported.scope) || "STL_STATE".equals(imported.scope) || "SCL_STATE".equals(imported.scope)) {
                    imported.contextKey = prefix + "local:" + caller.symbols.get(ref).name;
                    if (imported.runtimeValuePolicy == null) imported.runtimeValuePolicy = "CALLER_LOCAL";
                }
                target.symbols.put(mapped, imported);
            }
            for (Element element : copy.elements.values()) {
                element.operandRefs.replaceAll((pin, ref) -> refs.getOrDefault(ref, ref));
                if (element.structuredAccess != null) {
                    element.structuredAccess.rootSymbolRefId = refs.getOrDefault(element.structuredAccess.rootSymbolRefId, element.structuredAccess.rootSymbolRefId);
                    for (ProgramNode.AccessSelector selector : element.structuredAccess.selectors)
                        selector.symbolRef = refs.getOrDefault(selector.symbolRef, selector.symbolRef);
                }
                if (element.parameterAccesses != null) for (ProgramNode.StructuredAccess access : element.parameterAccesses.values()) {
                    access.rootSymbolRefId = refs.getOrDefault(access.rootSymbolRefId, access.rootSymbolRefId);
                    for (ProgramNode.AccessSelector selector : access.selectors)
                        selector.symbolRef = refs.getOrDefault(selector.symbolRef, selector.symbolRef);
                }
                if (element.clockEffect != null) {
                    ProgramNode.ClockEffect effect = element.clockEffect;
                    effect.dataSymbolRefId = refs.getOrDefault(effect.dataSymbolRefId, effect.dataSymbolRefId);
                    effect.statusSymbolRefId = refs.getOrDefault(effect.statusSymbolRefId, effect.statusSymbolRefId);
                    if (effect.effectCondition != null) effect.effectCondition.symbolRef = refs.getOrDefault(effect.effectCondition.symbolRef, effect.effectCondition.symbolRef);
                }
                if (element.timerEffect != null) {
                    ProgramNode.TimerEffect effect = element.timerEffect;
                    effect.instanceSymbolRefId = refs.getOrDefault(effect.instanceSymbolRefId, effect.instanceSymbolRefId);
                    effect.inputSymbolRefId = refs.getOrDefault(effect.inputSymbolRefId, effect.inputSymbolRefId);
                    effect.presetSymbolRefId = refs.getOrDefault(effect.presetSymbolRefId, effect.presetSymbolRefId);
                    effect.qMemberRefs.replaceAll(ref -> refs.getOrDefault(ref, ref));
                    effect.elapsedMemberRefs.replaceAll(ref -> refs.getOrDefault(ref, ref));
                }
                if (element.indirectMemoryEffect != null) {
                    ProgramNode.IndirectMemoryEffect effect = element.indirectMemoryEffect;
                    effect.areaSymbolRefId = refs.getOrDefault(effect.areaSymbolRefId, effect.areaSymbolRefId);
                    effect.dbNumberSymbolRefId = refs.getOrDefault(effect.dbNumberSymbolRefId, effect.dbNumberSymbolRefId);
                    effect.byteOffsetSymbolRefId = refs.getOrDefault(effect.byteOffsetSymbolRefId, effect.byteOffsetSymbolRefId);
                    effect.bitOffsetSymbolRefId = refs.getOrDefault(effect.bitOffsetSymbolRefId, effect.bitOffsetSymbolRefId);
                    effect.valueSymbolRefId = refs.getOrDefault(effect.valueSymbolRefId, effect.valueSymbolRefId);
                    effect.resultSymbolRefId = refs.getOrDefault(effect.resultSymbolRefId, effect.resultSymbolRefId);
                    effect.enoSymbolRefId = refs.getOrDefault(effect.enoSymbolRefId, effect.enoSymbolRefId);
                    if (effect.effectCondition != null) effect.effectCondition.symbolRef = refs.getOrDefault(effect.effectCondition.symbolRef, effect.effectCondition.symbolRef);
                }
                if (element.blockCopyEffect != null) {
                    ProgramNode.BlockCopyEffect copyEffect = element.blockCopyEffect;
                    copyEffect.sourceSymbolRefId = refs.getOrDefault(copyEffect.sourceSymbolRefId, copyEffect.sourceSymbolRefId);
                    copyEffect.destinationSymbolRefId = refs.getOrDefault(copyEffect.destinationSymbolRefId, copyEffect.destinationSymbolRefId);
                    copyEffect.countSymbolRefId = refs.getOrDefault(copyEffect.countSymbolRefId, copyEffect.countSymbolRefId);
                    copyEffect.sourceIndexSymbolRefId = refs.getOrDefault(copyEffect.sourceIndexSymbolRefId, copyEffect.sourceIndexSymbolRefId);
                    copyEffect.destinationIndexSymbolRefId = refs.getOrDefault(copyEffect.destinationIndexSymbolRefId, copyEffect.destinationIndexSymbolRefId);
                    copyEffect.statusSymbolRefId = refs.getOrDefault(copyEffect.statusSymbolRefId, copyEffect.statusSymbolRefId);
                    if (copyEffect.writeCondition != null) copyEffect.writeCondition.symbolRef = refs.getOrDefault(copyEffect.writeCondition.symbolRef, copyEffect.writeCondition.symbolRef);
                }
                for (ProgramNode.CallBinding binding : element.callBindings)
                    binding.actualSymbolRefId = refs.getOrDefault(binding.actualSymbolRefId, binding.actualSymbolRefId);
                for (ProgramNode.MemoryAccess access : element.resolvedMemoryAccesses) {
                    access.memberRefs.replaceAll(ref -> refs.getOrDefault(ref, ref));
                    access.sourceMemberRefs.replaceAll(ref -> refs.getOrDefault(ref, ref));
                }
                if (element.ioEffect != null) {
                    ProgramNode.IoEffect io = element.ioEffect;
                    io.addressSymbolRefId = refs.getOrDefault(io.addressSymbolRefId, io.addressSymbolRefId);
                    io.recordSymbolRefId = refs.getOrDefault(io.recordSymbolRefId, io.recordSymbolRefId);
                    io.statusSymbolRefId = refs.getOrDefault(io.statusSymbolRefId, io.statusSymbolRefId);
                    io.recordMemberRefs.replaceAll(ref -> refs.getOrDefault(ref, ref));
                    io.unknownRegisterRefs.replaceAll(ref -> refs.getOrDefault(ref, ref));
                    if (io.successCondition != null) io.successCondition.symbolRef = refs.getOrDefault(io.successCondition.symbolRef, io.successCondition.symbolRef);
                }
                for (ProgramNode.SourceStatement statement : element.sourceStatements)
                    statement.operandRef = refs.getOrDefault(statement.operandRef, statement.operandRef);
                element.instanceSymbolRefId = refs.getOrDefault(element.instanceSymbolRefId, element.instanceSymbolRefId);
                element.calleeSymbolRefId = refs.getOrDefault(element.calleeSymbolRefId, element.calleeSymbolRefId);
                element.interfaceSymbolRefId = refs.getOrDefault(element.interfaceSymbolRefId, element.interfaceSymbolRefId);
                if (element.executionCondition != null) element.executionCondition.symbolRef = refs.getOrDefault(element.executionCondition.symbolRef, element.executionCondition.symbolRef);
            }
            for (ProgramNode.ControlFlowEdge edge : copy.controlFlowEdges) if (edge.condition != null)
                edge.condition.symbolRef = refs.getOrDefault(edge.condition.symbolRef, edge.condition.symbolRef);
            InputProjection projection = new InputProjection(); projection.parameter = formal;
            projection.callerProgramRelationId = caller.relationId; projection.callerBlockType = caller.blockType;
            projection.callerBlockNumber = caller.blockNumber; projection.callerNetworkRefId = original.refId;
            projection.callerNetworkPosition = original.position; projection.callerElementId = call.id;
            copy.inputProjection = projection; copy.refId = prefix + original.refId;
            copy.title = "#" + formal + " - caller " + caller.blockType + caller.blockNumber + " network " + original.position;
            if (original == network) {
                String coilId = prefix + "value";
                Element coil = new Element(); coil.id = coilId; coil.kind = ElementKind.COIL; coil.gate = "Coil";
                coil.operandRefs.put("operand", parameter.refId); coil.pinDirections.put("operand", "OUTPUT");
                coil.powerInputs.add("in"); coil.powerOutputs.add("out");
                // A negated formal input is an inversion of the complete incoming rung.
                boolean negated = call.negatedPins.stream().anyMatch(pin -> formal.equalsIgnoreCase(pin));
                String sink = coilId;
                if (negated) {
                    Element invert = new Element(); invert.id = prefix + "invert"; invert.kind = ElementKind.NOT; invert.gate = "Not";
                    invert.powerInputs.add("in"); invert.powerOutputs.add("out");
                    copy.elements.put(invert.id, invert); copy.executionOrder.add(invert.id); sink = invert.id;
                    Connection edge = new Connection(prefix + "inversion", invert.id, "out", coilId, "in");
                    invert.outgoing.add(edge); coil.incoming.add(edge);
                }
                copy.elements.put(coilId, coil);
                for (Connection input : inputs) {
                    Connection edge = new Connection(prefix + input.wireId, input.fromElementId, input.fromPin, sink, "in");
                    copy.elements.get(input.fromElementId).outgoing.add(edge); copy.elements.get(sink).incoming.add(edge);
                }
                copy.executionOrder.add(coilId);
                copy.rungs.clear();
                Rung rung = new Rung(); rung.elementIds.addAll(copy.elements.keySet());
                copy.rungs.add(rung);
            }
            projections.add(copy);
        }
        if (projections.isEmpty()) return false;
        projections.sort((a, b) -> Integer.compare(a.inputProjection.callerNetworkPosition, b.inputProjection.callerNetworkPosition));
        int position = -10000 + (int) target.networks.stream().filter(candidate -> candidate.inputProjection != null).count();
        for (Network projection : projections) { projection.position = position++; target.networks.add(projection); }
        parameter.memAddress = null; parameter.address = ""; parameter.bindingStatus = "Projected caller input";
        parameter.runtimeValuePolicy = "PROJECTED_CALL_INPUT";
        return true;
    }
}
