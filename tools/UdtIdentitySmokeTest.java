import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.models.DBValue;
import djera.analyzer.models.DataBlock;
import djera.analyzer.models.ProgramNode;
import djera.session.manager.ProgramCallContext;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;

/** Captured metadata proves equivalence through SubPartIndex, never name or size. */
public final class UdtIdentitySmokeTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static ArrayList<JsonNode> documents(JsonNode fixture) {
        ArrayList<JsonNode> result = new ArrayList<>();
        fixture.path("documents").forEach(result::add);
        return result;
    }

    private static DBValue setPos(ArrayList<DBValue> values) {
        return values.get(0).children.get(0);
    }

    private static DBValue parse(JsonNode fixture) {
        return setPos(SessionManager.parseFromJson(documents(fixture), 43, 0x8a0e002bL, new HashMap<>()));
    }

    public static void main(String[] args) throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(Files.readString(
            Path.of("electron/tests/fixtures/fb17-set-pos-udt-identity.json")));
        HashMap<String, DBValue> flat = new HashMap<>();
        ArrayList<DBValue> values = SessionManager.parseFromJson(documents(fixture), 43, 0x8a0e002bL, flat);
        DBValue value = setPos(values);
        check("0x9100001A".equals(value.rid), "Preserve the distinct raw storage RID");
        check(Long.valueOf(0x9100000aL).equals(value.typeDefinitionRid), "Follow subpart 24 to the UDT definition RID");
        check("8A0E002B-002E".equals(value.memAddress) && flat.get(value.memAddress) == value,
            "DB43 set_pos retains its exact readable identity in flatList");
        check(value.readable && value.retained && value.children.size() == 3, "Readable retained UDT layout");
        check(value.children.get(0).type == DBValue.DBValueType.REAL
            && value.children.get(1).type == DBValue.DBValueType.REAL
            && value.children.get(2).type == DBValue.DBValueType.INT, "Thickness, Width and Type remain intact");
        for (DBValue section : values) section.applyOptimizedLayout(true, 43);
        check("ODB43.DBU27936".equals(value.offset), "Optimized offset is unchanged");

        ProgramNode program = ProgramNodeParser.parse(documents(fixture), "FB2 - XCUT", 17, 0x8a140011L);
        program.blockType = "FB";
        for (String ref : Arrays.asList("628", "636")) {
            ProgramNode.Symbol symbol = program.symbols.get(ref);
            check("-1862270966".equals(symbol.typeRid), "Preserve raw instruction RID");
            check(value.typeDefinitionRid.equals(symbol.typeDefinitionRid), "Local and global accesses use the same definition ID");
        }

        Session session = new Session(); session.ip = "10.12.21.10";
        DataBlock block = new DataBlock(43, "XC", values, 0x8a0e002bL); block.optimized = true;
        session.updateDbList(new ArrayList<>(Arrays.asList(block))); session.updateHashMap(flat);
        ProgramNode caller = new ProgramNode(); caller.relationId = 1; caller.blockType = "OB"; caller.blockNumber = 1;
        ProgramNode.Network network = new ProgramNode.Network(); network.refId = "2"; caller.networks.add(network);
        ProgramNode.Element call = new ProgramNode.Element(); call.id = "21"; call.kind = ProgramNode.ElementKind.CALL;
        call.calleeBlockType = "FB"; call.calleeBlockNumber = 17; call.calleeBlockRid = program.blockRid;
        call.instanceDbNumber = 43; network.elements.put(call.id, call);
        session.programNodes.add(caller); session.programNodes.add(program);
        JsonArray path = JsonParser.parseString("[{\"programRelationId\":1,\"networkRefId\":\"2\",\"elementId\":\"21\"}]").getAsJsonArray();
        JsonObject bound = ProgramCallContext.open(session, path).getAsJsonObject("program")
            .getAsJsonObject("symbols").getAsJsonObject("628");
        check(bound.get("memAddress").getAsString().equals(value.memAddress), "Caller context binds the exact DB43 member");
        check(bound.get("typeDefinitionRid").getAsLong() == 0x9100000aL
            && bound.get("typeRid").getAsString().equals("-1862270966"), "Context export preserves canonical and original identities");
        check(program.symbols.get("628").memAddress == null, "Binding does not mutate the definition template");
        // Exercise the machineData serialization path, including the flatList value.
        JsonObject exported = new Gson().toJsonTree(session.getMachineData()).getAsJsonObject();
        check(exported.getAsJsonObject("flatList").getAsJsonObject(value.memAddress)
            .get("typeDefinitionRid").getAsLong() == 0x9100000aL, "Machine data exports the explicit definition link");

        String schema = session.schemaHash;
        value.typeDefinitionRid = 0x9100002aL;
        session.updateDbList(new ArrayList<>(session.dbList));
        check(!schema.equals(session.schemaHash), "Definition identity changes invalidate the schema cache");

        JsonNode other = fixture.deepCopy();
        ObjectNode part = (ObjectNode)other.path("documents").path(0).path("BlockInterface")
            .path("Part").path("SubParts").path("Part").path(24);
        part.put("@BlockRID", "0x9100002A");
        check(parse(other).typeDefinitionRid == 0x9100002aL, "Same name and layout do not equate different definitions");
        part.put("@BlockRID", "-1862270966");
        check(parse(other).typeDefinitionRid == 0x9100000aL, "Signed definition RID is normalized");
        part.remove("@BlockRID");
        check(parse(other).typeDefinitionRid == null, "No inferred definition when explicit evidence is missing");
        part.put("@BlockRID", "0x9100000A"); part.put("@Kind", "Structure");
        check(parse(other).typeDefinitionRid == null, "An inline structure is not an explicit UDT definition");

        JsonNode arrayFixture = fixture.deepCopy();
        ObjectNode member = (ObjectNode)arrayFixture.path("documents").path(0).path("BlockInterface")
            .path("Part").path("SubParts").path("Part").path(3).path("Payload").path("Member").path("Member").path(0);
        member.put("@Type", "Array[0..1] of \"wood_type\"");
        DBValue array = parse(arrayFixture);
        check(array.type == DBValue.DBValueType.ARRAY && array.children.size() == 2, "UDT arrays still parse");
        for (DBValue element : array.children)
            check(array.typeDefinitionRid.equals(element.typeDefinitionRid), "Array elements retain explicit UDT identity");
        for (String invalid : Arrays.asList("", "nonsense", "0x02000008", "0x9300000A", "0x19100000A"))
            check(DBValue.udtDefinitionRid(invalid) == null, "Reject non-UDT IDs: " + invalid);
        System.out.println("Captured FB17/DB43 UDT definition identity, context export and unrelated-type regressions passed");
    }
}
