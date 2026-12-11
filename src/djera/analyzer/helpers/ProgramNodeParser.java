package djera.analyzer.helpers;

import java.util.Locale;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

import djera.analyzer.models.DBValue;
import djera.analyzer.program.StlIndirectResolver;
import djera.analyzer.models.DataBlock;
import djera.analyzer.program.elements.ElementRegistry;
import djera.analyzer.program.StlNormalizer;
import djera.analyzer.program.SclNormalizer;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.UnsupportedElement;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.Connection;
import djera.analyzer.program.elements.Element;
import djera.analyzer.models.ProgramNode.ElementKind;
import djera.analyzer.models.ProgramNode.Network;
import djera.analyzer.models.ProgramNode.Operand;
import djera.analyzer.models.ProgramNode.Pin;
import djera.analyzer.models.ProgramNode.PinKind;
import djera.analyzer.models.ProgramNode.Rung;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.models.ProgramNode.Wire;

public final class ProgramNodeParser {
    private static final Pattern XML_ESCAPE = Pattern.compile("_x([0-9a-fA-F]{4})_");

    private ProgramNodeParser() { }

    public static ProgramNode parse(List<JsonNode> documents, String name, int blockNumber, long relationId) {
//        System.out.printf("------------ FC: %d (%s) ----------%n", blockNumber, name);
//        System.out.println("------------ FC SOURCE JSON BEGIN ----------");
//        for (JsonNode document : documents) System.out.println(document.toPrettyString());
//        System.out.println("------------ FC SOURCE JSON END ----------");
        ProgramNode program = new ProgramNode();
        program.name = name;
        program.blockNumber = blockNumber;
        program.relationId = relationId;
        program.blockType = djera.analyzer.models.S7CommPlusPacket.S7Object.programBlockType(relationId);
        Map<String, LinkedHashMap<String, String>> titles = new LinkedHashMap<>();
        for (JsonNode document : documents) {
            JsonNode block = document.path("BlockInterface").path("Part");
            if (block.has("@BlockRID")) program.blockRid = rid(attribute(block, "BlockRID"));
            readInterfaceSections(block, program);
            for (JsonNode ident : entries(document.path("IdentContainer").path("Ident"))) {
                Symbol symbol = parseSymbol(ident);
                program.symbols.put(symbol.refId, symbol);
            }
            for (JsonNode comment : entries(document.path("Comment"))) {
                LinkedHashMap<String, String> translations = titles.computeIfAbsent(
                        attribute(comment, "RefID"), key -> new LinkedHashMap<>());
                for (JsonNode entry : entries(comment.path("DictEntry")))
                    translations.put(attribute(entry, "Language"), text(entry));
            }
        }
        for (JsonNode document : documents) {
            for (JsonNode source : entries(document.path("Network"))) {
                Network network = parseNetwork(source, program);
                Map<String, String> translations = titles.get(network.refId);
                if (translations != null) {
                    network.titles.putAll(translations);
                    network.title = translations.getOrDefault("en-US",
                            translations.isEmpty() ? "" : translations.values().iterator().next());
                }
                program.networks.add(network);
            }
        }
        program.networks.sort(Comparator.comparingInt(network -> network.position));
        return program;
    }

    private static Long rid(String value) {
        if (value == null || value.isEmpty()) return null;
        try { return Long.decode(value) & 0xffffffffL; }
        catch (NumberFormatException e) { return null; }
    }

    private static String sectionDirection(String section) {
        switch (section) {
            case "Input": case "InputSection": return "INPUT";
            case "Output": case "OutputSection": return "OUTPUT";
            case "InOut": case "InOutSection": return "IN_OUT";
            case "Return": case "ReturnSection": return "RETURN";
            default: return null;
        }
    }

    private static void readSections(JsonNode node, ProgramNode program) {
        // Imported FB/UDT definitions describe their own interfaces, not ours.
        if ("BlockSource".equals(attribute(node, "Kind")) || "DataTypeSource".equals(attribute(node, "Kind"))) return;
        String direction = sectionDirection(attribute(node, "Kind"));
        if (direction != null) {
            for (JsonNode member : entries(node.path("Payload").path("Member").path("Member"))) {
                if ("0x02000000".equals(attribute(member, "RID"))) continue;
                String name = decodeName(attribute(member, "Name"));
                program.parameterDirections.put(name, direction);
                program.parameterTypes.put(name, attribute(member, "RID"));
            }
        }
        if (node.isContainerNode()) for (JsonNode child : node) readSections(child, program);
    }

    private static void readInterfaceSections(JsonNode block, ProgramNode program) {
        if (block.path("Payload").path("Root").path("Member").isMissingNode()) {
            readSections(block, program);
            return;
        }
        List<JsonNode> parts = entries(block.path("SubParts").path("Part"));
        for (JsonNode section : entries(block.path("Payload").path("Root").path("Member"))) {
            String name = attribute(section, "Name");
            if (!Arrays.asList("Input", "Output", "InOut", "Static", "Temp", "Return", "Constant").contains(name)) continue;
            JsonNode members = section.path("Member");
            int index = section.path("@SubPartIndex").asInt(-1);
            if (members.isMissingNode() && index >= 0 && index < parts.size())
                members = parts.get(index).path("Payload").path("Member").path("Member");
            for (JsonNode member : entries(members)) {
                String memberName = decodeName(attribute(member, "Name"));
                program.interfaceSections.put(memberName, name);
                String direction = sectionDirection(name);
                if (direction != null && !"0x02000000".equals(attribute(member, "RID"))) {
                    program.parameterDirections.put(memberName, direction);
                    program.parameterTypes.put(memberName, attribute(member, "RID"));
                }
            }
        }
    }

    public static void resolveCalls(List<ProgramNode> programs) {
        Map<Long, ProgramNode> byRid = new LinkedHashMap<>();
        Set<Long> ambiguous = new HashSet<>();
        for (ProgramNode program : programs) {
            long key = program.blockRid != null ? program.blockRid : program.relationId & 0xffffffffL;
            if (byRid.put(key, program) != null) ambiguous.add(key);
        }
        for (ProgramNode program : programs) for (Network network : program.networks) {
            for (ProgramNode.Element element : network.elements.values()) {
                if (element.kind != ElementKind.CALL) continue;
                ProgramNode callee = ambiguous.contains(element.calleeBlockRid) ? null : byRid.get(element.calleeBlockRid);
                if (callee == null) {
                    network.issues.add("Unresolved call " + element.id + ": symbol " + element.calleeSymbolRefId
                            + ", RID " + element.calleeBlockRid);
                    continue;
                }
                element.calleeResolved = true;
                element.calleeRelationId = callee.relationId;
                element.calleeBlockNumber = callee.blockNumber;
                if (callee.blockType != null && !callee.blockType.isEmpty()) element.calleeBlockType = callee.blockType;
                for (Map.Entry<String, String> pin : callee.parameterDirections.entrySet())
                    element.pinDirections.putIfAbsent(pin.getKey(), pin.getValue());
                for (Map.Entry<String, String> pin : callee.parameterTypes.entrySet())
                    element.pinTypes.putIfAbsent(pin.getKey(), pin.getValue());
                for (ProgramNode.CallBinding binding : element.callBindings) {
                    if (binding.direction == null) binding.direction = callee.parameterDirections.get(binding.formalName);
                    if (binding.declaredType == null) binding.declaredType = callee.parameterTypes.get(binding.formalName);
                    if (!"exact-symbol-reference".equals(binding.resolutionStatus)) continue;
                    if (binding.direction != null) element.pinDirections.put(binding.formalName, binding.direction);
                    if (binding.declaredType != null) element.pinTypes.put(binding.formalName, binding.declaredType);
                }
            }
            // Normalized code owns its operands, statement order and control-flow graph.
            // Only wire-based LAD networks can be reconstructed from network.wires.
            if ("STL".equals(network.language) || "SCL".equals(network.language)
                    || "CONTROL_FLOW".equals(network.executionModel)) {
                indexSignalNames(program, network);
                continue;
            }
            // Reconnect after missing call interfaces have been filled from the target blocks.
            for (ProgramNode.Element element : network.elements.values()) {
                element.incoming.clear(); element.outgoing.clear(); element.operandRefs.clear();
            }
            network.rungs.clear();
            network.issues.removeIf(issue -> issue.startsWith("Wire "));
            for (Wire wire : network.wires) {
                for (Pin pin : wire.pins) {
                    ProgramNode.Element element = network.elements.get(pin.nodeId);
                    if (pin.kind == PinKind.ELEMENT && element != null) pin.name = canonicalPin(element, pin.name);
                }
                connect(network, wire);
            }
            groupRungs(network);
            indexSignalNames(program, network);
            network.executionOrder.clear();
            Set<String> ordered = new LinkedHashSet<>();
            appendExecutionOrder(network, ProgramNode.POWER_RAIL_ID, ordered);
            if (ordered.size() != network.elements.size())
                network.issues.add("Execution order incomplete: cyclic or disconnected elements");
        }
    }

    private static void appendExecutionOrder(Network network, String id, Set<String> ordered) {
        ProgramNode.Element element = network.elements.get(id);
        if (element == null || ordered.contains(id)) return;
        for (Connection edge : element.incoming)
            if (!ordered.contains(edge.fromElementId)) return;
        ordered.add(id);
        network.executionOrder.add(id);
        // Connections retain raw wire/PCon order; finish each branch before its next sibling.
        for (Connection edge : element.outgoing) appendExecutionOrder(network, edge.toElementId, ordered);
    }

    private static void indexSignalNames(ProgramNode program, Network network) {
        Set<String> references = new LinkedHashSet<>();
        for (ProgramNode.Element element : network.elements.values()) {
            references.addAll(element.operandRefs.values());
            if (element.instanceSymbolRefId != null) references.add(element.instanceSymbolRefId);
        }
        // Include wired operands even when their instruction is not recognized yet.
        for (Wire wire : network.wires) for (Pin pin : wire.pins) {
            if (pin.kind != PinKind.OPERAND) continue;
            Operand operand = network.operands.get(pin.nodeId);
            if (operand != null) references.add(operand.symbolRefId);
        }
        Set<String> names = new LinkedHashSet<>();
        for (String reference : references) {
            Symbol symbol = program.symbols.get(reference);
            if (symbol == null || symbol.name == null || symbol.name.isEmpty()) continue;
            if ("Constant".equalsIgnoreCase(symbol.scope) || "Label".equalsIgnoreCase(symbol.scope)
                    || "Instruction".equalsIgnoreCase(symbol.scope) || "BlockInterfaceInfo".equalsIgnoreCase(symbol.scope)) continue;
            names.add(symbol.name);
        }
        for (ProgramNode.Element element : network.elements.values())
            if (element.instanceName != null && !element.instanceName.isEmpty()) names.add(element.instanceName);
        network.signalNames.clear();
        network.signalNames.addAll(names);
    }

    private static Symbol parseSymbol(JsonNode source) {
        Symbol symbol = new Symbol();
        symbol.refId = attribute(source, "RefId");
        symbol.name = decodeName(attribute(source, "Name"));
        symbol.scope = attribute(source, "Scope");
        symbol.failSafe = Boolean.parseBoolean(attribute(source, "FailSafe"));
        JsonNode access = source.path("Access");
        if (access.has("Constant")) {
            JsonNode constant = access.path("Constant");
            symbol.accessKind = "Constant";
            symbol.scope = "Constant";
            symbol.type = attribute(constant, "Type");
            symbol.typeRid = attribute(constant, "RId");
            symbol.constantValue = constant.has("@ValueString") ? attribute(constant, "ValueString") : null;
            return symbol;
        }
        if (access.has("Instruction")) {
            symbol.accessKind = "Instruction";
            JsonNode instruction = access.path("Instruction");
            symbol.instructionLibraryId = attribute(instruction, "LibraryObjId");
            String needsInstance = attribute(instruction, "NeedsInstance");
            if ("true".equalsIgnoreCase(needsInstance) || "false".equalsIgnoreCase(needsInstance))
                symbol.instructionNeedsInstance = Boolean.valueOf(needsInstance);
            for (JsonNode parameter : entries(instruction.path("Parameter"))) {
                String name = decodeName(attribute(parameter, "Name"));
                String direction = sectionDirection(attribute(parameter, "Section"));
                if (direction != null) {
                    symbol.parameterDirections.put(name, direction);
                    symbol.parameterTypes.put(name, attribute(parameter, "Type"));
                    symbol.parameterTemplates.put(name, attribute(parameter, "TemplateReference"));
                }
            }
            for (JsonNode usage : entries(instruction.path("InstructionUsages").path("InstructionUsage"))) {
                JsonNode location = usage.path("Location");
                LinkedHashMap<String, String> templates = new LinkedHashMap<>();
                for (JsonNode template : entries(usage.path("TemplateValue")))
                    templates.put(attribute(template, "Name"), template.has("@Value") ? attribute(template, "Value") : text(template));
                symbol.instructionTemplates.put(attribute(location, "NetId") + ":" + attribute(location, "UId"), templates);
            }
            return symbol;
        }
        if (access.has("BlockInterfaceInfo")) {
            symbol.accessKind = "BlockInterfaceInfo";
            JsonNode info = access.path("BlockInterfaceInfo");
            symbol.interfaceBlockRefId = attribute(info.path("Ident"), "RefId");
            for (JsonNode parameter : entries(info.path("Parameter"))) {
                String direction = sectionDirection(attribute(parameter, "Section"));
                String name = decodeName(attribute(parameter, "Name"));
                if (direction != null) {
                    symbol.parameterDirections.put(name, direction);
                    symbol.parameterTypes.put(name, attribute(parameter, "Type"));
                }
            }
            Symbol target = parseSymbol(info.path("Ident"));
            symbol.calleeBlockRid = target.calleeBlockRid;
            symbol.calleeBlockNumber = target.calleeBlockNumber;
            symbol.calleeBlockType = target.calleeBlockType;
            return symbol;
        }
        if (access.has("SimpleAccess")) symbol.accessKind = "SimpleAccess";
        else if (access.has("StructuredTagAccess")) symbol.accessKind = "StructuredTagAccess";
        else if (access.has("GlobalAccess")) symbol.accessKind = "GlobalAccess";
        else if (access.has("DepDBBlock")) symbol.accessKind = "DepDBBlock";
        else if (access.has("InterfaceAccess")) symbol.accessKind = "InterfaceAccess";
        else if (access.has("MultiInstanceAccess")) symbol.accessKind = "MultiInstanceAccess";
        else {
            String callAccessKind = null;
            Iterator<String> fieldNames = access.fieldNames();
            while (fieldNames.hasNext()) {
                String field = fieldNames.next();
                if (field.endsWith("Block") && access.path(field).has("@BlockNumber")) {
                    callAccessKind = field;
                    break;
                }
            }
            symbol.accessKind = callAccessKind != null ? callAccessKind : "Unknown";
        }
        JsonNode details = access.path(symbol.accessKind);
        for (JsonNode member : entries(details.path("AccessObject"))) {
            String memberName = decodeName(attribute(member, "Name"));
            if (!memberName.isEmpty()) symbol.interfacePath.add(memberName);
        }
        if ("StructuredTagAccess".equals(symbol.accessKind)) {
            symbol.structuredIoTypeName = attribute(details, "UDTName");
            List<JsonNode> members = entries(details.path("AccessObject"));
            if (!members.isEmpty()) {
                String[] descriptor = attribute(members.get(0), "TD").split(":", 3);
                if (descriptor.length == 3 && "Block_UDT".equals(descriptor[0]))
                    symbol.structuredIoTypeRid = DBValue.udtDefinitionRid(descriptor[1]);
            }
        }
        if (symbol.accessKind.endsWith("Block") && !"DepDBBlock".equals(symbol.accessKind)) {
            symbol.calleeBlockNumber = details.path("@BlockNumber").asInt();
            symbol.calleeBlockType = attribute(details, "BlockType");
            symbol.calleeBlockRid = rid(attribute(details, "RId"));
            return symbol;
        }
        symbol.type = attribute(details, "Type");
        symbol.typeRid = attribute(details, "RId");
        if ("Block_UDT".equals(symbol.type))
            symbol.typeDefinitionRid = DBValue.udtDefinitionRid(symbol.typeRid);
        symbol.area = attribute(details, "Range");
        if (details.has("@DbNumber")) symbol.dbNumber = details.path("@DbNumber").asInt();
        else if (details.has("@BlockNumber")) symbol.dbNumber = details.path("@BlockNumber").asInt();
        long bitOffset = details.path("@AbsOffset").asLong(-1);
        if (bitOffset >= 0) {
            symbol.bitOffset = bitOffset;
            symbol.byteOffset = bitOffset / 8;
            symbol.bitNumber = (int) (bitOffset % 8);
            if ("Bool".equalsIgnoreCase(symbol.type)) {
                String offset = symbol.byteOffset + "." + symbol.bitNumber;
                if ("SimpleAccess".equals(symbol.accessKind) || "StructuredTagAccess".equals(symbol.accessKind)) {
                    String prefix = "Memory".equals(symbol.area) ? "M" : "Input".equals(symbol.area) ? "I" : "Output".equals(symbol.area) ? "Q" : "";
                    if (!prefix.isEmpty()) symbol.address = "%" + prefix + offset;
                } else if ("GlobalAccess".equals(symbol.accessKind) && symbol.dbNumber != null) {
                    symbol.address = "%DB" + symbol.dbNumber + ".DBX" + offset;
                }
            }
        }
        DBValue.DBValueType numericType = scalarType(symbol.type);
        if (symbol.bitOffset != null && symbol.bitNumber == 0 && numericType != null && numericType != DBValue.DBValueType.BOOL) {
            String size = sizePrefix(numericType);
            if ("GlobalAccess".equals(symbol.accessKind) && symbol.dbNumber != null)
                symbol.address = "%DB" + symbol.dbNumber + ".DB" + size + symbol.byteOffset;
            else if ("SimpleAccess".equals(symbol.accessKind) || "StructuredTagAccess".equals(symbol.accessKind)) {
                String area = "Memory".equals(symbol.area) ? "M" : "Input".equals(symbol.area) ? "I" : "Output".equals(symbol.area) ? "Q" : "";
                if (!area.isEmpty()) symbol.address = "%" + area + size + symbol.byteOffset;
            }
        }
        return symbol;
    }

    private static void readSclBlocks(JsonNode node, Network network) {
        if (node.isArray()) {
            for (JsonNode entry : node) readSclBlocks(entry, network);
        } else if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if ("BC".equals(field.getKey())) {
                    ProgramNode.SclBlock block = new ProgramNode.SclBlock();
                    for (JsonNode entry : entries(field.getValue())) {
                        JsonNode foldSource = entry.path("Fold");
                        if (foldSource.isMissingNode()) continue;
                        ProgramNode.SclFold fold = new ProgramNode.SclFold();
                        for (JsonNode line : entries(foldSource.path("BCL")))
                            if (line.has("@TE")) fold.lines.add(decodeName(line.path("@TE").asText()));
                        block.folds.add(fold);
                    }
                    network.sclBlocks.add(block);
                } else if (!field.getKey().startsWith("@") && !"NL".equals(field.getKey())) readSclBlocks(field.getValue(), network);
            }
        }
    }

    private static void appendSclText(JsonNode node, StringBuilder result) {
        if (node.isArray()) {
            for (JsonNode entry : node) appendSclText(entry, result);
        } else if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String key = field.getKey(); JsonNode value = field.getValue();
                if ("@TE".equals(key)) result.append(decodeName(value.asText()));
                else if ("BC".equals(key)) {
                    for (JsonNode comment : entries(value)) {
                        JsonNode fold = comment.path("Fold");
                        result.append("(*");
                        for (JsonNode line : entries(fold.path("BCL"))) {
                            appendSclText(line, result); result.append('\n');
                        }
                        result.append("*)\n");
                    }
                } else if (!key.startsWith("@") && !"NL".equals(key)) appendSclText(value, result);
            }
        }
    }

    private static String stlOperand(JsonNode access, Map<String, Symbol> symbols) {
        String ref = attribute(access, "RefId");
        if (ref.isEmpty()) return "";
        Symbol symbol = symbols.get(ref);
        if (symbol == null) return "<unresolved ref " + ref + ">";
        String name = symbol.name == null ? "" : symbol.name;
        if (symbol.calleeBlockType != null && !symbol.calleeBlockType.isEmpty() && !name.startsWith("\"")) name = "\"" + name + "\"";
        return name;
    }

    private static String stlText(JsonNode statements, Map<String, Symbol> symbols) {
        StringBuilder text = new StringBuilder();
        for (JsonNode statement : entries(statements.path("Statement"))) {
            String label = stlOperand(statement.path("Label").path("OpdAccess"), symbols);
            String operation = attribute(statement.path("Token"), "DispName");
            String operand = stlOperand(statement.path("OpdAccess"), symbols);
            String immediate = decodeName(attribute(statement.path("UserToken"), "DispName"));
            String comment = decodeName(attribute(statement.path("LC"), "DispName"));
            if (label.isEmpty() && operation.isEmpty() && comment.isEmpty()) continue;
            text.append(label.isEmpty() ? "      " : label + ": ").append(operation);
            if (!operand.isEmpty()) text.append(' ').append(operand);
            if (!immediate.isEmpty()) text.append(' ').append(immediate);
            if (!comment.isEmpty()) text.append(" // ").append(comment);
            text.append('\n');
        }
        return text.toString();
    }

    private static Network parseNetwork(JsonNode source, ProgramNode program) {
        Map<String, Symbol> symbols = program.symbols;
        String programName = program.name; int blockNumber = program.blockNumber;
        Network network = new Network();
        network.refId = attribute(source, "RefID");
        network.position = source.path("@NetPos").asInt(Integer.MAX_VALUE);
        network.language = attribute(source, "Lang");
        if ("STL".equals(network.language)) {
            network.stlText = stlText(source.path("Statements"), symbols);
            ProgramNode.Element rail = new ProgramNode.Element();
            rail.id = ProgramNode.POWER_RAIL_ID; rail.gate = "Powerrail"; rail.kind = ElementKind.POWER_RAIL;
            network.elements.put(rail.id, rail);
            StlNormalizer.normalize(program, network, source.path("Statements"));
            indexSignalNames(program, network);
            return network;
        }
        if ("SCL".equals(network.language)) {
            readSclBlocks(source.path("SCLSource").path("RootStatements"), network);
            StringBuilder scl = new StringBuilder();
            appendSclText(source.path("SCLSource").path("RootStatements"), scl);
            network.sclText = scl.toString();
            ProgramNode.Element rail = new ProgramNode.Element();
            rail.id = ProgramNode.POWER_RAIL_ID;
            rail.gate = "Powerrail";
            rail.kind = ElementKind.POWER_RAIL;
            network.elements.put(rail.id, rail);
            SclNormalizer.normalize(program, network, source.path("SCLSource"));
            indexSignalNames(program, network);
            return network;
        }
//        System.out.printf("------------ RAW NETWORK BEGIN: FC=%d program=%s network=%d refId=%s ----------%n",
//                blockNumber, programName, network.position, network.refId);
//        System.out.println(source.toPrettyString());
//        System.out.printf("------------ RAW NETWORK END: FC=%d network=%d refId=%s ----------%n",
//                blockNumber, network.position, network.refId);
        JsonNode diagram = source.path("FlgNet");
        if (!"LAD_CLASSIC".equals(network.language) && !"F_LAD".equals(network.language))
            network.issues.add("Unsupported diagram language: " + network.language);

        ProgramNode.Element rail = new ProgramNode.Element();
        rail.id = ProgramNode.POWER_RAIL_ID;
        rail.gate = "Powerrail";
        rail.kind = ElementKind.POWER_RAIL;
        network.elements.put(rail.id, rail);
        for (JsonNode part : entries(diagram.path("Parts").path("Part"))) {
            ProgramNode.Element element = new ProgramNode.Element();
            element.id = attribute(part, "UId");
            element.gate = attribute(part, "Gate");
            switch (element.gate) {
                case "Contact": element.kind = ElementKind.CONTACT; break;
                case "Coil": element.kind = ElementKind.COIL; break;
                case "O": element.kind = ElementKind.OR; break;
                default:
                    Element instruction = ElementRegistry.create(element.gate);
                    if (instruction instanceof UnsupportedElement) {
                        element.kind = ElementKind.UNKNOWN;
                        network.issues.add("Unknown instruction " + element.id + ": " + element.gate);
                    } else {
                        element.kind = "RCoil".equals(element.gate) || "SCoil".equals(element.gate) ? ElementKind.COIL : "--|NOT|--".equals(instruction.instruction) ? ElementKind.NOT : ("--|P|--".equals(instruction.instruction) || "--|N|--".equals(instruction.instruction)) ? ElementKind.CONTACT : ElementKind.FUNCTION;
                        element.instruction = instruction.instruction;
                        element.instructionClass = instruction.getClass().getName();
                        element.logicImplemented = instruction.isImplemented();
                        for (PinDefinition pin : instruction.pins())
                            element.pinDirections.put(pin.name, pin.direction.name());
                    }
            }
            for (JsonNode pin : entries(part.path("Negated")))
                element.negatedPins.add(attribute(pin, "PinName"));
            for (JsonNode template : entries(part.path("TemplateValue")))
                element.templateValues.put(attribute(template, "Name"), template.has("@Value") ? attribute(template, "Value") : text(template));
            if ("CALCULATE".equals(element.instruction) || "OR".equals(element.instruction)) {
                element.equation = text(part.path("Equation"));
                element.equationValid = Boolean.parseBoolean(attribute(part.path("Equation"), "Valid"));
                element.disableENO = Boolean.parseBoolean(attribute(part, "DisableENO"));
                int count = Integer.parseInt(element.templateValues.getOrDefault("Card", "2"));
                if (count < 2 || count > 1024) throw new IllegalArgumentException("Invalid " + element.instruction + " cardinality");
                for (int index = 3; index <= count; index++) element.pinDirections.put("IN" + index, "INPUT");
            }
            configurePins(element);
            network.elements.put(element.id, element);
//            System.out.printf("Fetched program element: program=%s block=%d network=%d refId=%s element=%s gate=%s kind=%s instruction=%s class=%s templates=%s%n",
//                    programName, blockNumber, network.position, network.refId, element.id, element.gate,
//                    element.kind, element.instruction, element.instructionClass, element.templateValues);
            if (element.kind == ElementKind.UNKNOWN) {
                System.out.printf("UNKNOWN program element: program=%s block=%d network=%d element=%s gate=%s json=%s%n",
                        programName, blockNumber, network.position, element.id, element.gate, part.toString());
            }
        }
        for (JsonNode call : entries(diagram.path("Parts").path("CRef"))) {
            ProgramNode.Element element = new ProgramNode.Element();
            element.id = attribute(call, "UId");
            element.calleeSymbolRefId = attribute(call.path("CodeBlock"), "RefId");
            element.interfaceSymbolRefId = attribute(call, "RefId");
            Symbol info = symbols.get(element.interfaceSymbolRefId);
            if (element.calleeSymbolRefId.isEmpty() && info != null) element.calleeSymbolRefId = info.interfaceBlockRefId;
            Symbol callee = symbols.get(element.calleeSymbolRefId);
            if (callee == null) callee = info;
            if (callee != null) {
                element.calleeBlockRid = callee.calleeBlockRid;
                element.calleeBlockNumber = callee.calleeBlockNumber;
                element.calleeBlockType = callee.calleeBlockType;
            }
            element.gate = callee != null ? callee.name : "CALL";
            element.kind = ElementKind.CALL;
            element.pinDirections.put("en", "INPUT");
            element.pinDirections.put("eno", "OUTPUT");
            element.powerInputs.add("en");
            element.powerOutputs.add("eno");
            if (info != null) {
                element.pinDirections.putAll(info.parameterDirections);
                element.pinTypes.putAll(info.parameterTypes);
            }
            bindInstance(call, element, symbols, network);
            network.elements.put(element.id, element);
        }
        Set<String> wiredEnablePins = new HashSet<>();
        for (JsonNode wire : entries(diagram.path("Wires").path("Wire")))
            for (JsonNode pin : entries(wire.path("PCon"))) {
                String name = attribute(pin, "PinName").toUpperCase(Locale.ROOT);
                if ("EN".equals(name) || "ENO".equals(name))
                    wiredEnablePins.add(attribute(pin, "UId") + ":" + name);
            }
        for (JsonNode reference : entries(diagram.path("Parts").path("LRef"))) {
            ProgramNode.Element element = new ProgramNode.Element();
            element.id = attribute(reference, "UId");
            element.calleeSymbolRefId = attribute(reference, "RefId");
            Symbol symbol = symbols.get(element.calleeSymbolRefId);
            element.gate = symbol == null ? "LRef " + element.calleeSymbolRefId : symbol.name;
            element.kind = ElementKind.FUNCTION;
            Element instruction = ElementRegistry.create(element.gate);
            if (!(instruction instanceof UnsupportedElement)) {
                element.instruction = instruction.instruction;
                element.instructionClass = instruction.getClass().getName();
                element.logicImplemented = instruction.isImplemented();
                for (PinDefinition pin : instruction.pins()) element.pinDirections.put(pin.name, pin.direction.name());
            } else {
                element.instruction = element.gate;
                if (symbol == null || !symbol.failSafe)
                    network.issues.add("Unrecognized library instruction " + element.id + ": " + element.gate);
            }
            if (symbol != null) {
                element.pinDirections.putAll(symbol.parameterDirections);
                element.pinTypes.putAll(symbol.parameterTypes);
                Map<String, String> templates = symbol.instructionTemplates.get(network.refId + ":" + element.id);
                if (templates != null) element.templateValues.putAll(templates);
            } else network.issues.add("Unresolved library reference " + element.calleeSymbolRefId);
            for (JsonNode template : entries(reference.path("TemplateValue")))
                element.templateValues.put(attribute(template, "Name"), template.has("@Value") ? attribute(template, "Value") : text(template));
            if (symbol != null) for (Map.Entry<String, String> parameter : symbol.parameterTemplates.entrySet()) {
                String type = element.templateValues.get(parameter.getValue());
                if (type != null) element.pinTypes.put(parameter.getKey(), type);
            }
            for (String pin : new String[] { "EN", "ENO" }) {
                // Omitted attributes retain the instruction defaults. A wire
                // is authoritative even when a visibility flag is false.
                if (wiredEnablePins.contains(element.id + ":" + pin) || reference.path("@" + pin).asBoolean(false))
                    element.pinDirections.put(pin, "EN".equals(pin) ? "INPUT" : "OUTPUT");
                else if (reference.has("@" + pin)) element.pinDirections.remove(pin);
            }
            configurePins(element);
            if (element.pinDirections.containsKey("EN") && !element.powerInputs.contains("EN")) element.powerInputs.add("EN");
            if (element.pinDirections.containsKey("ENO") && !element.powerOutputs.contains("ENO")) element.powerOutputs.add("ENO");
            bindInstance(reference, element, symbols, network);
            network.elements.put(element.id, element);
        }
        for (JsonNode reference : entries(diagram.path("Parts").path("ORef"))) {
            Operand operand = new Operand();
            operand.id = attribute(reference, "UId");
            operand.symbolRefId = attribute(reference, "RefId");
            network.operands.put(operand.id, operand);
            if (!symbols.containsKey(operand.symbolRefId) && !"F_LAD".equals(network.language))
                network.issues.add("Unresolved symbol reference " + operand.symbolRefId);
        }
        for (JsonNode sourceWire : entries(diagram.path("Wires").path("Wire"))) {
            Wire wire = new Wire();
            wire.id = attribute(sourceWire, "UId");
            wire.powerRail = sourceWire.has("Powerrail");
            addPins(wire, sourceWire.path("PCon"), PinKind.ELEMENT);
            addPins(wire, sourceWire.path("OCon"), PinKind.OPERAND);
            addPins(wire, sourceWire.path("OpenCon"), PinKind.OPEN);
            for (Pin pin : wire.pins) {
                ProgramNode.Element element = network.elements.get(pin.nodeId);
                if (pin.kind == PinKind.ELEMENT && element != null) pin.name = canonicalPin(element, pin.name);
            }
            network.wires.add(wire);
            connect(network, wire);
        }
        groupRungs(network);
        return network;
    }

    private static void addPins(Wire wire, JsonNode source, PinKind kind) {
        for (JsonNode node : entries(source)) {
            Pin pin = new Pin();
            pin.kind = kind;
            pin.nodeId = attribute(node, "UId");
            pin.name = attribute(node, "PinName");
            wire.pins.add(pin);
        }
    }

    private static void configurePins(ProgramNode.Element element) {
        String instruction = element.instruction == null ? "" : element.instruction;
        if (element.kind == ElementKind.CONTACT || element.kind == ElementKind.COIL || element.kind == ElementKind.OR || element.kind == ElementKind.NOT) {
            element.powerInputs.add("in"); element.powerOutputs.add("out");
            // Both edge-contact polarities use pre for rung power in CPU wires.
            if ("--|P|--".equals(instruction) || "--|N|--".equals(instruction)) {
                element.pinAliases.put("operand", "<Operand1>");
                element.pinAliases.put("bit", "<Operand2>");
                element.pinAliases.put("pre", "in");
            }
            if ("RCoil".equals(element.gate) || "SCoil".equals(element.gate)) {
                element.pinAliases.put("<Operand>", "operand");
                element.pinDirections.put("operand", "OUTPUT");
            }
        } else if ("SD".equals(instruction) || "SF".equals(instruction) || "SP".equals(instruction)) {
            element.powerInputs.add("in");
            if (element.gate.startsWith("---(")) element.powerOutputs.add("out");
            else element.pinDirections.remove("out");
            element.pinAliases.put("operand", "<Operand2>");
            element.pinAliases.put("tv", "<Operand1>");
            element.pinAliases.put("s", "in");
            element.pinAliases.put("timer", "<Operand2>");
            element.pinAliases.put("r", "R");
            element.pinAliases.put("q", "Q");
            element.pinAliases.put("rt", "BI");
            element.pinAliases.put("rtbcd", "BCD");
            element.powerInputs.add("R"); element.powerOutputs.add("Q");
        } else if ("OUT_RANGE".equals(instruction) || "IN_RANGE".equals(instruction)) {
            element.pinAliases.put("pre", "Box input");
            element.pinAliases.put("in", "VAL");
            element.pinAliases.put("out", "Box output");
            element.powerInputs.add("Box input"); element.powerOutputs.add("Box output");
        } else if (instruction.startsWith("CMP ")) {
            element.pinAliases.put("pre", "in");
            element.pinAliases.put("in1", "<Operand1>");
            element.pinAliases.put("in2", "<Operand2>");
            element.powerInputs.add("in"); element.powerOutputs.add("out");
        } else if ("CALCULATE".equals(instruction) || "OR".equals(instruction)) {
            element.pinAliases.put("pre", "EN");
            element.powerInputs.add("EN");
            element.powerOutputs.add("ENO");
        } else if ("SR".equals(instruction) || "RS".equals(instruction)) {
            element.powerInputs.add("SR".equals(instruction) ? "S" : "S1");
            element.powerInputs.add("SR".equals(instruction) ? "R1" : "R");
            element.powerOutputs.add("Q");
        } else if ("TON".equals(instruction) || "TOF".equals(instruction) || "TP".equals(instruction) || "TONR".equals(instruction)) {
            element.powerInputs.add("IN"); element.powerOutputs.add("Q");
            if (element.pinDirections.containsKey("R")) element.powerInputs.add("R");
        } else if ("P_TRIG".equals(instruction) || "N_TRIG".equals(instruction)) {
            element.pinAliases.put("in", "CLK"); element.pinAliases.put("out", "Q");
            element.pinAliases.put("bit", "<Operand>");
            element.powerInputs.add("CLK"); element.powerOutputs.add("Q");
        } else {
            if (element.pinDirections.containsKey("EN")) element.powerInputs.add("EN");
            if (element.pinDirections.containsKey("ENO")) element.powerOutputs.add("ENO");
        }
    }

    private static String canonicalPin(ProgramNode.Element element, String name) {
        for (Map.Entry<String, String> alias : element.pinAliases.entrySet())
            if (alias.getKey().equalsIgnoreCase(name)) return alias.getValue();
        for (String pin : element.pinDirections.keySet())
            if (pin.equalsIgnoreCase(name)) return pin;
        return name;
    }

    private static DBValue.DBValueType scalarType(String name) {
        if (name == null) return null;
        try {
            DBValue.DBValueType type = DBValue.DBValueType.valueOf(name.toUpperCase(Locale.ROOT));
            switch (type) {
                case BOOL: case BYTE: case WORD: case DWORD:
                case INT: case DINT: case LINT: case USINT: case UINT: case UDINT: case ULINT:
                case REAL: case LREAL: case STRING: return type;
                default: return null;
            }
        } catch (IllegalArgumentException e) { return null; }
    }

    private static String sizePrefix(DBValue.DBValueType type) {
        if (type == DBValue.DBValueType.STRING) return "B";
        int size = type.getSizeInBytes();
        return size == 1 ? "B" : size == 2 ? "W" : size == 4 ? "D" : "U";
    }

    private static String pinDirection(ProgramNode.Element element, String name) {
        for (Map.Entry<String, String> pin : element.pinDirections.entrySet())
            if (pin.getKey().equalsIgnoreCase(name)) return pin.getValue();
        // Numbered MOVE outputs share the OUT1 declaration.
        if (name.matches("(?i)out[0-9]+")) return element.pinDirections.get("OUT1");
        return null;
    }
    private static boolean flowPin(String pin, String direction) {
        return pin.equals(direction) || pin.matches(direction + "[0-9]+");
    }

    private static void connect(Network network, Wire wire) {
        ArrayList<Pin> inputs = new ArrayList<>();
        ArrayList<Pin> outputs = new ArrayList<>();
        for (Pin pin : wire.pins) {
            if (pin.kind == PinKind.OPERAND) {
                Operand operand = network.operands.get(pin.nodeId);
                if (operand == null) {
                    network.issues.add("Wire " + wire.id + " references missing operand " + pin.nodeId);
                    continue;
                }
                for (Pin target : wire.pins) {
                    if (target.kind != PinKind.ELEMENT) continue;
                    ProgramNode.Element element = network.elements.get(target.nodeId);
                    if (element != null) element.operandRefs.put(target.name, operand.symbolRefId);
                }
            } else if (pin.kind == PinKind.ELEMENT) {
                if (!network.elements.containsKey(pin.nodeId)) {
                    network.issues.add("Wire " + wire.id + " references missing element " + pin.nodeId);
                } else if (flowPin(pin.name, "in") || "INPUT".equals(pinDirection(network.elements.get(pin.nodeId), pin.name))) inputs.add(pin);
                else if (flowPin(pin.name, "out") || "OUTPUT".equals(pinDirection(network.elements.get(pin.nodeId), pin.name))) outputs.add(pin);
            }
        }
        for (Pin input : inputs) {
            if (wire.powerRail)
                addConnection(network, new Connection(wire.id, ProgramNode.POWER_RAIL_ID, "out", input.nodeId, input.name));
            for (Pin output : outputs)
                addConnection(network, new Connection(wire.id, output.nodeId, output.name, input.nodeId, input.name));
        }
        if (!inputs.isEmpty() && outputs.isEmpty() && !wire.powerRail
                && wire.pins.stream().noneMatch(pin -> pin.kind == PinKind.OPERAND && network.operands.containsKey(pin.nodeId)))
            network.issues.add("Wire " + wire.id + " has an input without a recognized source");
    }

    private static void addConnection(Network network, Connection connection) {
        network.elements.get(connection.fromElementId).outgoing.add(connection);
        network.elements.get(connection.toElementId).incoming.add(connection);
    }

    private static void bindInstance(JsonNode reference, ProgramNode.Element element,
                                     Map<String, Symbol> symbols, Network network) {
        element.instanceSymbolRefId = attribute(reference.path("Instance"), "RefId");
        if (element.instanceSymbolRefId.isEmpty()) return;
        Symbol instance = symbols.get(element.instanceSymbolRefId);
        if (instance == null) {
            network.issues.add("Unresolved instance reference " + element.instanceSymbolRefId);
            return;
        }
        element.instanceName = instance.name;
        element.instanceDbNumber = instance.dbNumber != null ? instance.dbNumber
                : "DB".equals(instance.calleeBlockType) ? instance.calleeBlockNumber : null;
    }

    private static void groupRungs(Network network) {
        LinkedHashSet<String> starts = new LinkedHashSet<>();
        for (Connection connection : network.elements.get(ProgramNode.POWER_RAIL_ID).outgoing)
            starts.add(connection.toElementId);
        starts.addAll(network.elements.keySet());
        Set<String> visited = new HashSet<>();
        visited.add(ProgramNode.POWER_RAIL_ID);
        for (String start : starts) {
            if (visited.contains(start)) continue;
            Rung rung = new Rung();
            Set<String> component = new LinkedHashSet<>();
            Deque<String> pending = new ArrayDeque<>();
            pending.add(start);
            while (!pending.isEmpty()) {
                String id = pending.removeFirst();
                if (!visited.add(id)) continue;
                component.add(id);
                ProgramNode.Element element = network.elements.get(id);
                for (Connection edge : element.incoming) {
                    if (ProgramNode.POWER_RAIL_ID.equals(edge.fromElementId)) {
                        if (!rung.entryElementIds.contains(id)) rung.entryElementIds.add(id);
                    } else pending.addLast(edge.fromElementId);
                }
                for (Connection edge : element.outgoing) pending.addLast(edge.toElementId);
            }
            for (String id : network.elements.keySet())
                if (component.contains(id)) rung.elementIds.add(id);
            for (Wire wire : network.wires) {
                for (Pin pin : wire.pins) {
                    if (pin.kind == PinKind.ELEMENT && component.contains(pin.nodeId)) {
                        rung.wireIds.add(wire.id);
                        break;
                    }
                }
            }
            network.rungs.add(rung);
        }
    }

    public static void bindAddresses(ProgramNode program, Collection<DBValue> values, Collection<DataBlock> blocks) {
        Map<String, String> qualified = new LinkedHashMap<>();
        Map<String, String> optimizedAddresses = new LinkedHashMap<>();
        for (DBValue value : values) if (Boolean.TRUE.equals(value.optimized)) optimizedAddresses.put(value.memAddress, value.offset);
        Set<String> ambiguousNames = new HashSet<>(); Set<String> blockNames = new HashSet<>();
        for (DataBlock block : blocks) {
            String name = bindingName(block.name); blockNames.add(name);
            indexQualifiedMembers(block.values, name, qualified, ambiguousNames);
        }
        for (Network network : program.networks) for (ProgramNode.Element element : network.elements.values()) {
            if (!"TON".equals(element.instruction) && !"TOF".equals(element.instruction)) continue;
            element.logicImplemented = true;
            element.timerMemAddress = null;
            for (DataBlock block : blocks) {
                boolean matches = element.instanceDbNumber != null ? element.instanceDbNumber == block.dbNumber
                    : element.instanceName != null && element.instanceName.replace("\"", "").equals(block.name);
                if (!matches || !block.systemDb) continue;
                if (element.timerMemAddress != null) { element.timerMemAddress = null; break; }
                element.timerMemAddress = block.memAddress;
            }
        }
        Map<String, String> reportedAddresses = new LinkedHashMap<>();
        for (DataBlock block : blocks) {
            DBValue root = new DBValue();
            root.children = block.values;
            for (DBValue value : DBValue.flattenChildren(root)) {
                if (value.controllerArea || !value.readable || value.memAddress == null
                        || value.reportedOffset.isEmpty() || scalarType(value.type.name()) == null) continue;
                long bits = Long.parseLong(value.reportedOffset);
                String address;
                if (value.type == DBValue.DBValueType.BOOL) {
                    address = "DB" + block.dbNumber + ".DBX" + (bits / 8) + "." + (bits % 8);
                } else {
                    if (bits % 8 != 0) continue;
                    address = "DB" + block.dbNumber + ".DB" + sizePrefix(value.type) + (bits / 8);
                }
                reportedAddresses.put(value.memAddress, address);
            }
        }
        Map<String, String> addresses = new LinkedHashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (DBValue value : values) {
            if (!value.readable || scalarType(value.type == null ? null : value.type.name()) == null || value.memAddress == null) continue;
            String address = reportedAddresses.getOrDefault(value.memAddress, value.offset);
            if (value.controllerArea) {
                String prefix = value.relationId == 82 ? "M" : value.relationId == 80 ? "I"
                        : value.relationId == 81 ? "Q" : "";
                if (prefix.isEmpty()) continue;
                if (value.type != DBValue.DBValueType.BOOL) {
                    if (address == null || !address.matches("[0-9]+\\.0")) continue;
                    address = sizePrefix(value.type) + address.substring(0, address.indexOf('.'));
                }
                address = prefix + address;
            }
            if (address == null || address.isEmpty() || value.memAddress.isEmpty()) continue;
            address += "|" + value.type.name();
            String previous = addresses.put(address, value.memAddress);
            if (previous != null && !previous.equals(value.memAddress)) ambiguous.add(address);
        }
        for (Symbol symbol : program.symbols.values()) {
            if ("StructuredTagAccess".equals(symbol.accessKind) && symbol.definitionId != null) {
                symbol.memAddress = null;
                continue;
            }
            String qualifiedName = bindingName(symbol.name);
            DBValue.DBValueType symbolType = scalarType(symbol.type);
            String qualifiedKey = qualifiedName + "|" + (symbolType == null ? "" : symbolType.name());
            if (qualified.containsKey(qualifiedKey) || ambiguousNames.contains(qualifiedKey)) {
                symbol.memAddress = ambiguousNames.contains(qualifiedKey) ? null : qualified.get(qualifiedKey);
                if (optimizedAddresses.containsKey(symbol.memAddress)) symbol.address = optimizedAddresses.get(symbol.memAddress);
                continue;
            }
            // A known DB-qualified name must never silently bind to a different
            // declaration just because its two offset coordinate systems overlap.
            boolean knownBlock = false;
            for (String name : blockNames) if (qualifiedName.startsWith(name + ".")) knownBlock = true;
            if (knownBlock) { symbol.memAddress = null; continue; }
            String address = symbol.address.startsWith("%") ? symbol.address.substring(1) : symbol.address;
            DBValue.DBValueType type = scalarType(symbol.type);
            String key = address + "|" + (type == null ? "" : type.name());
            symbol.memAddress = address.isEmpty() || ambiguous.contains(key) ? null : addresses.get(key);
            if (optimizedAddresses.containsKey(symbol.memAddress)) symbol.address = optimizedAddresses.get(symbol.memAddress);
        }
        Map<String, Integer> stringLengths = new LinkedHashMap<>();
        for (DBValue value : values) if (value.stringMaxLength != null) stringLengths.put(value.memAddress, value.stringMaxLength);
        for (Symbol symbol : program.symbols.values()) symbol.stringMaxLength = stringLengths.get(symbol.memAddress);
        for (Symbol symbol : program.symbols.values()) {
            symbol.timerMemAddress = null; symbol.timerMember = null;
            String name = bindingName(symbol.name);
            for (DataBlock block : blocks) {
                if (!block.systemDb || block.memAddress == null || block.values.size() != 4
                        || block.values.stream().anyMatch(value -> !value.packedOnly
                            || !Arrays.asList("IN", "PT", "Q", "ET").contains(value.name))) continue;
                String prefix = bindingName(block.name) + ".";
                if (!name.startsWith(prefix) || symbol.dbNumber == null || symbol.dbNumber != block.dbNumber) continue;
                String member = name.substring(prefix.length());
                if (!Arrays.asList("IN", "PT", "Q", "ET").contains(member)) continue;
                String expectedType = member.equals("IN") || member.equals("Q") ? "Bool" : "Time";
                if (!expectedType.equalsIgnoreCase(symbol.type)) continue;
                symbol.memAddress = block.memAddress; symbol.timerMemAddress = block.memAddress;
                symbol.timerMember = member;
                symbol.bindingStatus = "Packed IEC_TIMER member; read the whole DB and select timerValues." + member;
                break;
            }
        }
        StlIndirectResolver.bindAddresses(program, blocks);
    }

    private static String bindingName(String name) {
        return name == null ? "" : name.replace("\"", "").trim();
    }

    private static void indexQualifiedMembers(List<DBValue> values, String parent,
            Map<String, String> qualified, Set<String> ambiguous) {
        if (values == null) return;
        for (DBValue value : values) {
            String path = value.isInterfaceSection() ? parent : parent + (value.name.startsWith("[") ? "" : ".") + bindingName(value.name);
            if (value.readable && value.memAddress != null && scalarType(value.type.name()) != null) {
                String key = path + "|" + value.type.name();
                String previous = qualified.put(key, value.memAddress);
                if (previous != null && !previous.equals(value.memAddress)) ambiguous.add(key);
            }
            indexQualifiedMembers(value.children, path, qualified, ambiguous);
        }
    }

    private static List<JsonNode> entries(JsonNode node) {
        if (node.isArray()) {
            ArrayList<JsonNode> values = new ArrayList<>();
            node.forEach(values::add);
            return values;
        }
        return node.isObject() ? Collections.singletonList(node) : Collections.emptyList();
    }

    private static String attribute(JsonNode node, String name) {
        return node.path("@" + name).asText("");
    }

    private static String text(JsonNode node) {
        return node.isObject() ? node.path("#text").asText("") : node.asText("");
    }

    private static String decodeName(String value) {
        Matcher matcher = XML_ESCAPE.matcher(value);
        StringBuffer result = new StringBuffer();
        while (matcher.find())
            matcher.appendReplacement(result, Matcher.quoteReplacement(
                    String.valueOf((char) Integer.parseInt(matcher.group(1), 16))));
        matcher.appendTail(result);
        return result.toString();
    }
}
