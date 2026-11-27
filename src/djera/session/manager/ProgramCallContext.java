package djera.session.manager;

import java.util.*;
import com.google.gson.*;
import djera.analyzer.models.*;
import djera.analyzer.models.ProgramNode.*;

/** Resolve a call path against collector-owned DB trees without changing templates. */
public final class ProgramCallContext {
    private static final Gson GSON = new Gson();
    private ProgramCallContext() { }

    private static final class Frame {
        ProgramNode program;
        DataBlock block;
        DBValue root;
        String name;
        Frame(ProgramNode program) { this.program = program; }
    }

    public static JsonObject open(Session session, JsonArray callPath) {
        if (callPath == null || callPath.size() == 0 || callPath.size() > 32)
            throw new IllegalArgumentException("callPath must contain 1 to 32 calls");
        synchronized (session) {
            Frame frame = null;
            for (JsonElement step : callPath) {
                if (!step.isJsonObject()) throw new IllegalArgumentException("Invalid call path entry");
                JsonObject entry = step.getAsJsonObject();
                long relation = entry.get("programRelationId").getAsLong();
                if (frame == null) frame = new Frame(uniqueProgram(session.programNodes, relation));
                else if (frame.program.relationId != relation) throw new IllegalArgumentException("Call path does not follow its caller");
                String ref = entry.get("networkRefId").getAsString();
                Network network = null;
                for (Network candidate : frame.program.networks) if (ref.equals(candidate.refId)) {
                    if (network != null) throw new IllegalArgumentException("Ambiguous network");
                    network = candidate;
                }
                Element call = network == null ? null : network.elements.get(entry.get("elementId").getAsString());
                if (call == null || call.kind != ElementKind.CALL) throw new IllegalArgumentException("Call not found in the requested network");
                ProgramNode target = callee(session.programNodes, call);
                Frame next = new Frame(GSON.fromJson(GSON.toJson(target), ProgramNode.class));
                Symbol instance = frame.program.symbols.get(call.instanceSymbolRefId);
                if (instance != null && !instance.interfacePath.isEmpty()
                        && ("Local".equals(instance.scope) || "MultiInstanceAccess".equals(instance.accessKind)
                            || instance.declaredName != null && instance.declaredName.startsWith("#"))) {
                    if (frame.root == null) throw new IllegalArgumentException("Open this multi-instance through its caller to select its data instance");
                    next.root = member(frame.root.children, instance.interfacePath);
                    next.block = frame.block;
                    next.name = qualify(frame.name, instance.interfacePath);
                } else if (call.instanceDbNumber != null) {
                    for (DataBlock block : session.dbList) if (block.dbNumber == call.instanceDbNumber) {
                        if (next.block != null) throw new IllegalArgumentException("Ambiguous instance DB");
                        next.block = block;
                    }
                    if (next.block == null) throw new IllegalArgumentException("Instance DB" + call.instanceDbNumber + " is not in the address book");
                    next.root = new DBValue(); next.root.children = next.block.values;
                    next.name = "\"" + next.block.name + "\"";
                }
                if ("FB".equals(target.blockType) && next.root == null)
                    throw new IllegalArgumentException("The FB instance member could not be resolved in its caller");
                bind(next, frame, network, call, session);
                frame = next;
            }
            JsonObject context = new JsonObject();
            context.add("callPath", callPath.deepCopy());
            if (frame.block != null) context.addProperty("instanceDbNumber", frame.block.dbNumber);
            context.addProperty("instanceName", frame.name);
            JsonArray issues = new JsonArray();
            for (Symbol symbol : frame.program.symbols.values()) if ("Unresolved".equals(symbol.bindingStatus))
                issues.add("No readable instance binding for " + symbol.declaredName);
            context.add("issues", issues);
            JsonObject program = GSON.toJsonTree(frame.program).getAsJsonObject();
            program.add("instanceContext", context);
            JsonObject result = new JsonObject(); result.add("program", program); result.add("context", context);
            return result;
        }
    }

    private static ProgramNode uniqueProgram(List<ProgramNode> programs, long relation) {
        ProgramNode result = null;
        for (ProgramNode program : programs) if (program.relationId == relation) {
            if (result != null) throw new IllegalArgumentException("Ambiguous program relation");
            result = program;
        }
        if (result == null) throw new IllegalArgumentException("Program definition is not available; refresh the address book");
        return result;
    }

    private static ProgramNode callee(List<ProgramNode> programs, Element call) {
        ProgramNode result = null;
        for (ProgramNode program : programs) {
            if (call.calleeRelationId != null && program.relationId != call.calleeRelationId) continue;
            if (call.calleeBlockRid != null && !call.calleeBlockRid.equals(program.blockRid)) continue;
            if (call.calleeBlockNumber == null || program.blockNumber != call.calleeBlockNumber) continue;
            if (call.calleeBlockType != null && !call.calleeBlockType.equals(program.blockType)) continue;
            if (result != null) throw new IllegalArgumentException("Ambiguous called block");
            result = program;
        }
        if (result == null) throw new IllegalArgumentException("Called block definition is not available; refresh the address book");
        return result;
    }

    private static String unquote(String name) {
        return name != null && name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")
            ? name.substring(1, name.length() - 1) : name;
    }

    private static DBValue member(List<DBValue> values, List<String> path) {
        DBValue current = null;
        for (String part : path) {
            List<DBValue> matches = new ArrayList<>();
            find(values, unquote(part), matches, Collections.newSetFromMap(new IdentityHashMap<DBValue, Boolean>()));
            if (matches.size() != 1) return null;
            current = matches.get(0); values = current.children;
        }
        return current;
    }

    private static void find(List<DBValue> values, String name, List<DBValue> matches, Set<DBValue> visited) {
        if (values == null) return;
        for (DBValue value : values) if (value != null && visited.add(value)) {
            if (value.isInterfaceSection()) {
                if (!Arrays.asList("Temp", "Return", "Constant").contains(value.name)) find(value.children, name, matches, visited);
            } else if (Objects.equals(unquote(value.name), name)) matches.add(value);
        }
    }

    private static String qualify(String root, List<String> path) {
        String result = root == null ? "" : root;
        for (String part : path) result += part.startsWith("[") ? part : "." + part;
        return result;
    }

    private static void bind(Frame target, Frame caller, Network callerNetwork, Element call, Session session) {
        for (Symbol symbol : new ArrayList<>(target.program.symbols.values())) {
            if ("Constant".equals(symbol.scope)) continue;
            // GlobalAccess also carries an AccessObject path, but it belongs to
            // its named DB and must retain the address-book binding.
            if (!"Local".equals(symbol.scope) && !"InterfaceAccess".equals(symbol.accessKind)
                    && !"MultiInstanceAccess".equals(symbol.accessKind)) continue;
            List<String> path = symbol.interfacePath;
            if (path.isEmpty() && symbol.name != null && symbol.name.matches("#[A-Za-z_][A-Za-z0-9_-]*"))
                path = Collections.singletonList(symbol.name.substring(1));
            if (path.isEmpty()) continue;
            String section = target.program.interfaceSections.get(path.get(0));
            if ("Temp".equals(section) || "Return".equals(section)) continue;
            symbol.declaredName = symbol.name;
            DBValue value = target.root == null ? null : member(target.root.children, path);
            String direction = target.program.parameterDirections.get(path.get(0));
            Symbol argument = caller.program.symbols.get(call.operandRefs.get(path.get(0)));
            // Hardware identifier types may have no readable DBValue encoding.
            // An explicitly wired input constant still has an exact value.
            if (value != null && !value.readable && path.size() == 1 && "INPUT".equals(direction)
                    && argument != null && "Constant".equals(argument.scope)) {
                bindConstant(symbol, argument);
                continue;
            }
            if (value != null) {
                apply(symbol, value, target.block.dbNumber, qualify(target.name, path));
                continue;
            }
            // FC parameters have no instance storage: follow an exact direct
            // binding, including constants, instead of using their FB-relative offset.
            if (direction != null && argument != null) {
                if (path.size() == 1 && "Constant".equals(argument.scope)) {
                    bindConstant(symbol, argument);
                    continue;
                }
                DBValue root = session.findSignal(argument.memAddress);
                value = path.size() == 1 ? root : root == null ? null : member(root.children, path.subList(1, path.size()));
                if (value != null) {
                    apply(symbol, value, argument.dbNumber, qualify(argument.name, path.subList(1, path.size())));
                    continue;
                }
                if (path.size() == 1 && argument.memAddress != null) {
                    symbol.scope = "Global"; symbol.name = argument.name; symbol.memAddress = argument.memAddress;
                    symbol.address = argument.address; symbol.dbNumber = argument.dbNumber; symbol.bindingStatus = "Argument";
                    continue;
                }
            }
            if (target.root == null && path.size() == 1 && "INPUT".equals(direction)
                    && CallInputProjection.bind(target.program, caller.program, callerNetwork, call, symbol, path.get(0))) continue;
            symbol.memAddress = null; symbol.address = ""; symbol.bindingStatus = "Unresolved";
        }
        target.program.networks.sort(Comparator.comparingInt(network -> network.position));
        for (Network network : target.program.networks) {
            for (Element element : network.elements.values()) {
                Symbol instance = target.program.symbols.get(element.instanceSymbolRefId);
                if (instance != null && "Instance".equals(instance.bindingStatus)) {
                    element.instanceDbNumber = instance.dbNumber;
                    element.instanceName = instance.name;
                    if ("TON".equals(element.instruction) || "TOF".equals(element.instruction))
                        element.timerMemAddress = instance.memAddress;
                }
            }
            network.signalNames.clear();
            Set<String> references = new LinkedHashSet<>();
            for (Element element : network.elements.values()) {
                references.addAll(element.operandRefs.values());
                if (element.instanceSymbolRefId != null) references.add(element.instanceSymbolRefId);
            }
            for (Operand operand : network.operands.values()) references.add(operand.symbolRefId);
            for (String ref : references) {
                Symbol symbol = target.program.symbols.get(ref);
                if (symbol == null) continue;
                if (symbol.name != null) network.signalNames.add(symbol.name);
                if (symbol.declaredName != null) network.signalNames.add(symbol.declaredName);
                if (symbol.address != null) network.signalNames.add(symbol.address);
            }
        }
    }

    private static void bindConstant(Symbol symbol, Symbol argument) {
        symbol.scope = "Constant"; symbol.constantValue = argument.constantValue != null ? argument.constantValue : argument.name;
        symbol.memAddress = null; symbol.address = ""; symbol.bindingStatus = "Constant";
    }

    private static void apply(Symbol symbol, DBValue value, Integer db, String name) {
        DBValue.DBValueType expected = DBValue.DBValueType.fromRid(symbol.typeRid);
        if (expected != DBValue.DBValueType.UNKNOWN && expected != value.type) {
            symbol.memAddress = null; symbol.address = ""; symbol.bindingStatus = "Unresolved";
            return;
        }
        symbol.scope = "Global"; symbol.name = name; symbol.dbNumber = db;
        symbol.memAddress = value.readable && !value.missingLid ? value.memAddress : null;
        symbol.address = value.offset == null || value.offset.isEmpty() ? "" : value.offset.startsWith("%") ? value.offset : "%" + value.offset;
        symbol.type = value.type == null ? symbol.type : value.type.name();
        symbol.bindingStatus = symbol.memAddress == null && value.type != DBValue.DBValueType.STRUCT
                && value.type != DBValue.DBValueType.ARRAY ? "Unresolved" : "Instance";
    }
}
