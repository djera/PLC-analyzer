import java.io.*;
import java.nio.file.*;
import java.util.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.gson.*;

import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.helpers.StructuredIoMetadata;
import djera.analyzer.models.*;
import djera.session.manager.*;

public final class StructuredIoSmokeTest {
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    @SuppressWarnings("unchecked")
    private static HashMap<String, DBValue> flat(Session session) {
        try {
            java.lang.reflect.Field field = Session.class.getDeclaredField("flatList");
            field.setAccessible(true);
            return (HashMap<String, DBValue>)field.get(session);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static ProgramNode program(JsonNode fixture) {
        ArrayList<JsonNode> documents = new ArrayList<>(); fixture.path("documents").forEach(documents::add);
        return ProgramNodeParser.parse(documents, "FB2 - XCUT", 17, 0x8a140011L);
    }

    private static Session session(JsonNode fixture) throws Exception {
        Session session = new Session(); session.ip = "10.12.21.10";
        ArrayList<DBValue> tags = new ArrayList<>(); HashMap<String, DBValue> flat = new HashMap<>();
        for (JsonNode parent : fixture.path("parents")) {
            // These are the known parent tag identities; no invented child LID or UDT layout.
            JsonNode source = new ObjectMapper().readTree("{\"IdentContainer\":{\"Ident\":{\"@Name\":\""
                + parent.path("name").asText() + "\",\"@LID\":\"" + parent.path("lid").asInt()
                + "\",\"SimpleType\":\"Block_UDT\",\"Access\":{\"SimpleAccess\":{\"@Range\":\"Input\","
                + "\"@ByteNumber\":\"" + parent.path("byteOffset").asInt() + "\",\"@BitNumber\":\"0\",\"@Width\":\"DWord\"}}}}}");
            tags.addAll(SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(source)), 0, 80, flat));
        }
        session.dbList.add(new DataBlock(0, "Input", tags, 80)); session.updateHashMap(flat);
        session.programNodes.add(program(fixture)); return session;
    }

    private static void export(Session session) {
        StructuredIoMetadata.export(session.programNodes, flat(session));
        for (ProgramNode program : session.programNodes)
            ProgramNodeParser.bindAddresses(program, flat(session).values(), session.dbList);
    }

    public static void main(String[] args) throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(Files.readString(Path.of("electron/tests/fixtures/fb17-structured-inputs.json")));
        Session session = session(fixture); export(session);
        String[] refs = {"899", "900", "901", "943", "947"};
        long[] bits = {16416, 16480, 16352, 16032, 16096};
        String[] parents = {"00000050-00A0", "00000050-00A0", "00000050-00A0", "00000050-009F", "00000050-009F"};
        for (int i = 0; i < refs.length; i++) {
            ProgramNode.Symbol symbol = session.programNodes.get(0).symbols.get(refs[i]);
            check("StructuredTagAccess".equals(symbol.accessKind), "Access kind recognized");
            check("DWord".equals(symbol.type) && "33554438".equals(symbol.typeRid), "Exact source type and RID");
            check(symbol.dbNumber == null && symbol.area.equals("Input"), "Physical input has no fabricated DB number");
            check(symbol.bitOffset == bits[i] && symbol.address.equals("%ID" + bits[i] / 8), "Exact absolute input layout");
            check(symbol.interfacePath.size() == 2, "Root and member path preserved");
            DBValue member = flat(session).get(symbol.definitionId);
            check(member != null && member.parentDefinitionId.equals(parents[i]), "Stable member definition connects to its parent");
            check(member.definitionId.equals("io:" + parents[i] + "/" + symbol.interfacePath.get(1)), "Definition ID is independent of refId or execution order");
            check(member.type == DBValue.DBValueType.DWORD && member.stdO.equals(Long.toString(bits[i]))
                && member.offset.equals(bits[i] / 8 + ".0"), "Exported leaf agrees with the instruction reference");
            check("EXACT_LAYOUT".equals(member.definitionStatus), "Member layout is exact even when its read identity is unavailable");
            check(member.memAddress == null && member.lid.length == 0 && member.missingLid && !member.readable
                && symbol.memAddress == null, "Never manufacture a child LID or read identity");
            try { Session.validateSignalRead(member, false); throw new AssertionError("Definition-only member accepted as a read"); }
            catch (IllegalArgumentException expected) { }
        }
        for (String id : new String[]{parents[0], parents[4]}) {
            DBValue parent = flat(session).get(id);
            check(parent.type == DBValue.DBValueType.STRUCT && parent.structName.startsWith("iolink"), "Explicit root UDT type");
            check(parent.typeDefinitionRid != null && parent.definitionStatus.equals("PARTIAL"), "Full UDT source is explicitly unavailable");
            check(parent.children.size() == parent.childDefinitionIds.size(), "Hierarchy is complete for the referenced members");
            check(parent.definitionIssue.contains("full structured I/O datatype definition is unavailable"), "Limitations exported with the parent");
            try { Session.validateSignalRead(parent, true); throw new AssertionError("Partial structure accepted as complete snapshot"); }
            catch (IllegalArgumentException expected) { }
        }
        String before = GSON.toJson(flat(session));
        export(session);
        check(before.equals(GSON.toJson(flat(session))), "Metadata rebuild is idempotent and does not duplicate members");
        // Same field exclusions as /machineData: child IDs still retain the hierarchy.
        Gson machineGson = new GsonBuilder().addSerializationExclusionStrategy(new ExclusionStrategy() {
            public boolean shouldSkipField(FieldAttributes f) { return f.getDeclaringClass() == DBValue.class && f.getName().equals("children"); }
            public boolean shouldSkipClass(Class<?> c) { return false; }
        }).create();
        JsonObject machine = machineGson.toJsonTree(session.getMachineData()).getAsJsonObject();
        JsonObject root = machine.getAsJsonObject("flatList").getAsJsonObject(parents[0]);
        check(!root.has("children") && root.getAsJsonArray("childDefinitionIds").size() == 3, "Flat machine export retains member hierarchy links");
        String childId = root.getAsJsonArray("childDefinitionIds").get(0).getAsString();
        check(machine.getAsJsonObject("flatList").has(childId), "Every hierarchy link resolves to an exported row");

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) { out.writeObject(session); }
        Session restored;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) { restored = (Session)in.readObject(); }
        check(flat(restored).containsKey(childId) && flat(restored).get(childId).memAddress == null, "Saved definitions restore without invented read IDs");
        java.lang.reflect.Method index = SessionManager.class.getDeclaredMethod("indexCompiledValues", List.class, Map.class);
        index.setAccessible(true);
        Map<String, DBValue> cachedIndex = new HashMap<>();
        index.invoke(null, restored.dbList.get(0).values, cachedIndex);
        check(cachedIndex.containsKey(childId), "Compiled-cache restoration keeps definition-only member rows");

        JsonNode missing = fixture.deepCopy();
        ObjectNode access = (ObjectNode)missing.path("documents").path(0).path("IdentContainer").path("Ident").path(0)
            .path("Access").path("StructuredTagAccess");
        access.remove("@AbsOffset"); access.remove("@Type"); access.remove("@RId");
        Session unknown = session(missing); export(unknown);
        ProgramNode.Symbol unresolved = unknown.programNodes.get(0).symbols.get("899");
        DBValue unknownMember = flat(unknown).get(unresolved.definitionId);
        check(unresolved.address.isEmpty() && unresolved.type.isEmpty() && unknownMember.type == DBValue.DBValueType.UNKNOWN
            && unknownMember.offset.isEmpty() && unknownMember.definitionStatus.equals("INCOMPLETE"), "No guessing offsets or types from nearby members");
        unknown.programNodes.add(program(fixture)); export(unknown);
        check(unknownMember.definitionStatus.equals("EXACT_LAYOUT") && unknownMember.offset.equals("2052.0"),
            "An explicit reference can supply missing metadata without inventing a conflict");

        Session nested = session(fixture);
        ProgramNode.Symbol nestedRef = nested.programNodes.get(0).symbols.get("899");
        nestedRef.interfacePath.add(1, "channel"); export(nested);
        DBValue nestedMember = flat(nested).get(nestedRef.definitionId);
        DBValue channel = flat(nested).get(nestedMember.parentDefinitionId);
        check(channel.name.equals("channel") && channel.parentDefinitionId.equals(parents[0])
            && channel.childDefinitionIds.contains(nestedMember.definitionId) && channel.stdO.isEmpty(),
            "Nested hierarchy retains intermediate nodes without inventing their layout");

        Session conflicting = session(fixture);
        ProgramNode other = program(fixture); other.symbols.get("899").bitOffset += 8;
        conflicting.programNodes.add(other); export(conflicting);
        DBValue conflict = flat(conflicting).get(conflicting.programNodes.get(0).symbols.get("899").definitionId);
        check(conflict.definitionStatus.equals("CONFLICT") && conflict.offset.isEmpty() && conflict.type == DBValue.DBValueType.UNKNOWN,
            "Disagreement is surfaced instead of picking one layout");
        check(conflicting.programNodes.get(0).symbols.get("899").bindingStatus.contains("Conflicting"), "Earlier references also see conflicts");

        Session ambiguous = session(fixture);
        DBValue duplicate = new DBValue(); duplicate.name = "B13D10_KF9"; duplicate.controllerArea = true; duplicate.relationId = 80;
        duplicate.lid = new long[]{999}; duplicate.memAddress = DBValue.addressKey(80, duplicate.lid); flat(ambiguous).put(duplicate.memAddress, duplicate);
        export(ambiguous);
        check(ambiguous.programNodes.get(0).symbols.get("899").definitionId == null, "Ambiguous parents do not create a false hierarchy");
        System.out.println("Structured I/O captured layouts, hierarchy, source limitations, conflicts and restoration passed");
    }
}
