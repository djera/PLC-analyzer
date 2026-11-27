package djera.analyzer.program;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.models.ProgramNode.MemoryAccess;
import djera.analyzer.models.ProgramNode.Network;
import djera.analyzer.models.ProgramNode.Symbol;
import djera.analyzer.models.DataBlock;
import djera.analyzer.models.DBValue;

/** Bounded address-only interpretation. PLC data remains opaque; unknown control flow aborts the analysis. */
public final class StlIndirectResolver {
    private static final int MAX_STEPS = 20_000;
    private static final int MAX_ACCESSES = 4096;
    private static final Pattern ADDRESS = Pattern.compile("DB(\\d+)\\.DB([XBWDU])(\\d+)(?:\\.(\\d+))?");

    private StlIndirectResolver() { }
    private static String attr(JsonNode node, String key) { return node.path("@" + key).asText(""); }
    private static JsonNode token(JsonNode statement) {
        JsonNode value = statement.path("Token"); return value.isArray() ? value.path(0) : value;
    }
    private static final class Value {
        final Long number;
        final MemoryAccess origin;
        Value(Long number, MemoryAccess origin) { this.number = number; this.origin = origin; }
    }
    private static Value known(long value) { return new Value(value, null); }
    private static long number(Value value) {
        if (value == null || value.number == null) throw new IllegalArgumentException("address or loop condition depends on unknown runtime data");
        return value.number;
    }
    private static Value load(Symbol symbol, String ref, Map<String, Value> locals) {
        if (symbol == null) throw new IllegalArgumentException("missing operand identity " + ref);
        if ("Constant".equalsIgnoreCase(symbol.scope)) {
            try { return known(Long.parseLong(symbol.constantValue)); }
            catch (RuntimeException error) { throw new IllegalArgumentException("unsupported address constant " + symbol.constantValue); }
        }
        return locals.get(ref); // No assumed local initialization.
    }
    private static boolean local(Symbol symbol) {
        return symbol != null && ("Local".equalsIgnoreCase(symbol.scope) || symbol.name != null && symbol.name.startsWith("#"));
    }
    private static String uid(JsonNode statement, int pc) {
        String id = attr(statement, "UId"); return id.isEmpty() ? "position-" + (pc + 1) : id;
    }

    static Map<String, List<MemoryAccess>> resolve(ProgramNode program, Network network, List<JsonNode> statements) {
        Map<String, List<MemoryAccess>> result = new LinkedHashMap<>();
        if (statements.stream().noneMatch(statement -> statement.path("Token").isArray())) return result;
        Map<String, Integer> labels = new HashMap<>();
        for (int pc = 0; pc < statements.size(); pc++) {
            String label = attr(statements.get(pc).path("Label").path("OpdAccess"), "RefId");
            if (!label.isEmpty() && labels.put(label, pc) != null) {
                network.issues.add("Indirect DB offset analysis: ambiguous label " + label); return result;
            }
        }
        Map<String, Value> locals = new HashMap<>();
        Value accu1 = null, accu2 = null;
        Integer db = null;
        Boolean rlo = null;
        int pc = 0, steps = 0, accesses = 0;
        try {
            while (pc < statements.size()) {
                if (++steps > MAX_STEPS) throw new IllegalArgumentException("execution bound exceeded");
                JsonNode statement = statements.get(pc);
                String opcode = attr(token(statement), "DispName");
                if (opcode.isEmpty() && !attr(token(statement), "Kw").isEmpty()) throw new IllegalArgumentException("unknown token opcode");
                String ref = attr(statement.path("OpdAccess"), "RefId");
                Symbol symbol = program.symbols.get(ref);
                if (statement.path("Token").isArray()) {
                    JsonNode tokens = statement.path("Token");
                    String area = attr(tokens.path(1), "DispName");
                    if (tokens.size() != 4 || !(opcode.equals("L") || opcode.equals("T"))
                            || !attr(tokens.path(2), "Kw").equals("[") || !attr(tokens.path(3), "Kw").equals("]")
                            || !(area.equals("DBB") || area.equals("DBW") || area.equals("DBD")))
                        throw new IllegalArgumentException("unsupported compound memory operand");
                    if (symbol == null || !"DWord".equalsIgnoreCase(symbol.type) || db == null)
                        throw new IllegalArgumentException("DB context or DWORD address operand is not established");
                    long bits = number(load(symbol, ref, locals));
                    if (bits < 0 || bits > 0x7ffffL || bits % 8 != 0)
                        throw new IllegalArgumentException("invalid, cross-area or unaligned DB pointer");
                    if (++accesses > MAX_ACCESSES) throw new IllegalArgumentException("memory access bound exceeded");
                    MemoryAccess access = new MemoryAccess();
                    String id = uid(statement, pc);
                    access.elementId = "stl:" + id; access.id = access.elementId + "@" + steps;
                    access.executionStep = steps; access.dbNumber = db; access.byteOffset = bits / 8;
                    access.widthBits = area.equals("DBB") ? 8 : area.equals("DBW") ? 16 : 32;
                    access.address = "DB" + db + "." + area + access.byteOffset;
                    access.direction = opcode.equals("L") ? "READ" : "WRITE";
                    access.bindingStatus = "Resolved physical DB range; readable member binding pending";
                    if (opcode.equals("L")) { accu2 = accu1; accu1 = new Value(null, access); }
                    else if (accu1 != null && accu1.origin != null) {
                        if (access.widthBits > accu1.origin.widthBits) throw new IllegalArgumentException("store wider than tracked source value");
                        access.sourceAccessId = accu1.origin.id; access.sourceDbNumber = accu1.origin.dbNumber;
                        access.sourceByteOffset = accu1.origin.byteOffset; access.sourceWidthBits = accu1.origin.widthBits;
                        access.valueBitOffset = 0; // T copies the low bits; it does not numerically convert the WORD.
                    } else if (accu1 != null && accu1.number != null) access.constantValue = accu1.number & (access.widthBits == 32 ? 0xffffffffL : (1L << access.widthBits) - 1);
                    else throw new IllegalArgumentException("stored value provenance is not established");
                    result.computeIfAbsent(id, ignored -> new ArrayList<>()).add(access);
                } else if (opcode.equals("L")) {
                    accu2 = accu1; accu1 = load(symbol, ref, locals);
                } else if (opcode.equals("T")) {
                    if (!local(symbol) || !("DWord".equalsIgnoreCase(symbol.type) || "DInt".equalsIgnoreCase(symbol.type)))
                        throw new IllegalArgumentException("unsupported local assignment in address analysis");
                    locals.put(ref, accu1);
                } else if (opcode.equals("+D")) accu1 = known((int) (number(accu2) + number(accu1)));
                else if (opcode.equals("<=D")) rlo = (int) number(accu2) <= (int) number(accu1);
                else if (opcode.equals("OPN")) {
                    if (symbol == null || !"DB".equals(symbol.calleeBlockType) || symbol.calleeBlockNumber == null)
                        throw new IllegalArgumentException("unresolved DB selection");
                    db = symbol.calleeBlockNumber;
                } else if (opcode.equals("JC") || opcode.equals("JCN") || opcode.equals("JU")) {
                    if (!opcode.equals("JU") && rlo == null) throw new IllegalArgumentException("unknown branch condition");
                    boolean taken = opcode.equals("JU") || opcode.equals("JC") == rlo;
                    if (!opcode.equals("JU")) rlo = true;
                    if (taken) {
                        Integer target = labels.get(ref);
                        if (target == null) throw new IllegalArgumentException("missing jump label");
                        pc = target; continue;
                    }
                } else if (opcode.equals("BE") || opcode.equals("BEU") || opcode.equals("$exit")) break;
                else if (!opcode.isEmpty() && !opcode.equals("NOP")) throw new IllegalArgumentException("unsupported address-analysis opcode " + opcode);
                pc++;
            }
            return result;
        } catch (IllegalArgumentException error) {
            network.issues.add("Indirect DB offset analysis: " + error.getMessage());
            return new LinkedHashMap<>(); // Transactional: never publish a prefix as a complete offset set.
        }
    }

    /** Bind only real readable catalogue members that overlap a resolved standard DB range. */
    public static void bindAddresses(ProgramNode program, Collection<DataBlock> blocks) {
        Set<Integer> requiredDbs = new HashSet<>();
        for (Network network : program.networks) for (ProgramNode.Element element : network.elements.values())
            for (MemoryAccess access : element.resolvedMemoryAccesses) {
                requiredDbs.add(access.dbNumber);
                if (access.sourceDbNumber != null) requiredDbs.add(access.sourceDbNumber);
            }
        if (requiredDbs.isEmpty()) return;
        Map<Integer, List<DBValue>> members = new HashMap<>();
        Map<Integer, DataBlock> catalog = new HashMap<>();
        Set<Integer> ambiguous = new HashSet<>();
        for (DataBlock block : blocks) {
            if (!requiredDbs.contains(block.dbNumber)) continue;
            if (catalog.put(block.dbNumber, block) != null) ambiguous.add(block.dbNumber);
            DBValue root = new DBValue(); root.children = block.values;
            members.put(block.dbNumber, DBValue.flattenChildren(root));
        }
        program.symbols.entrySet().removeIf(entry -> "ResolvedIndirectMember".equals(entry.getValue().accessKind));
        for (Network network : program.networks) for (ProgramNode.Element element : network.elements.values()) {
            List<String> oldPins = new ArrayList<>();
            for (String pin : element.operandRefs.keySet()) if (pin.startsWith("$MEM_")) oldPins.add(pin);
            for (String pin : oldPins) { element.operandRefs.remove(pin); element.pinTypes.remove(pin); element.pinDirections.remove(pin); }
            for (MemoryAccess access : element.resolvedMemoryAccesses) {
                access.memberRefs.clear(); access.sourceMemberRefs.clear();
                if (!ambiguous.contains(access.dbNumber))
                    bindRange(program, catalog.get(access.dbNumber), members.get(access.dbNumber), access.byteOffset * 8,
                        access.widthBits, access.memberRefs);
                if (access.sourceDbNumber != null && !ambiguous.contains(access.sourceDbNumber)) {
                    // For a WORD->BYTE T, low 8 bits occupy the second byte in standard big-endian DB storage.
                    long sourceBits = access.sourceByteOffset * 8 + access.sourceWidthBits - access.widthBits;
                    bindRange(program, catalog.get(access.sourceDbNumber), members.get(access.sourceDbNumber), sourceBits,
                        access.widthBits, access.sourceMemberRefs);
                }
                access.bindingStatus = access.memberRefs.isEmpty() ? "Resolved physical range; no readable standard DB member binding"
                    : "Bound readable catalogue members; overlapping/partial members retained";
                for (String ref : access.memberRefs) addPin(program, element, "$MEM_" + access.direction + ":" + access.id + ":" + ref,
                    ref, access.direction.equals("WRITE") ? "OUTPUT" : "INPUT");
                for (String ref : access.sourceMemberRefs) addPin(program, element, "$MEM_SOURCE:" + access.id + ":" + ref, ref, "INPUT");
            }
        }
    }

    private static void addPin(ProgramNode program, ProgramNode.Element element, String pin, String ref, String direction) {
        element.operandRefs.put(pin, ref); element.pinDirections.put(pin, direction);
        element.pinTypes.put(pin, program.symbols.get(ref).type);
    }

    private static void bindRange(ProgramNode program, DataBlock block, List<DBValue> members, long start, int width, List<String> refs) {
        if (block == null || members == null || Boolean.TRUE.equals(block.optimized)) return;
        for (DBValue member : members) {
            if (!member.readable || member.packedOnly || member.controllerArea || member.memAddress == null
                    || member.type == null || member.type == DBValue.DBValueType.STRUCT || Boolean.TRUE.equals(member.optimized)) continue;
            Matcher match = ADDRESS.matcher(member.offset == null ? "" : member.offset);
            if (!match.matches() || Integer.parseInt(match.group(1)) != block.dbNumber) continue;
            long memberStart = Long.parseLong(match.group(3)) * 8 + (match.group(4) == null ? 0 : Long.parseLong(match.group(4)));
            long memberWidth = member.type == DBValue.DBValueType.BOOL ? 1 : member.storageSizeInBytes() * 8L;
            if (memberWidth <= 0 || memberStart >= start + width || memberStart + memberWidth <= start) continue;
            String ref = "$stl-member:" + block.dbNumber + ":" + member.memAddress;
            if (!program.symbols.containsKey(ref)) {
                Symbol symbol = new Symbol(); symbol.refId = ref; symbol.scope = "Global";
                symbol.accessKind = "ResolvedIndirectMember"; symbol.type = member.type.name();
                symbol.name = block.name + "." + member.name; symbol.memAddress = member.memAddress;
                symbol.dbNumber = block.dbNumber; symbol.bitOffset = memberStart; symbol.byteOffset = memberStart / 8;
                symbol.bitNumber = (int) (memberStart % 8); symbol.address = member.offset;
                symbol.bindingStatus = "Readable catalogue member overlapping resolved indirect DB access";
                program.symbols.put(ref, symbol);
            }
            if (!refs.contains(ref)) refs.add(ref);
        }
    }
}
