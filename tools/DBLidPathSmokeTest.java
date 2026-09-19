package ledinek.iba;

import java.util.*;
import java.io.ByteArrayOutputStream;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import ledinek.iba.models.DBValue;
import ledinek.session.manager.SessionManager;

public class DBLidPathSmokeTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        ObjectNode leaf = member("Ready", "1");
        ObjectNode nested = part(leaf);
        ObjectNode status = member("Status", "2"); status.put("@SubPartIndex", "0");
        ObjectNode motor = part(status); motor.set("SubParts", MAPPER.createObjectNode().set("0", nested));
        ObjectNode first = member("Motor", "23"); first.put("@SubPartIndex", "0");
        ObjectNode second = member("OtherMotor", "24"); second.put("@SubPartIndex", "0");
        ObjectNode array = member("Motors", "25"); array.put("@SubPartIndex", "0");
        array.put("@Type", "Array[-1..0] of Motor");
        ObjectNode primitive = member("Samples", "26"); primitive.put("@Type", "Array[5..6] of Int");
        ObjectNode missing = member("Missing", ""); missing.put("@SubPartIndex", "0");
        ObjectNode root = part(first, second, array, primitive, missing);
        root.set("SubParts", MAPPER.createObjectNode().set("0", motor));
        ArrayList<JsonNode> nodes = new ArrayList<>();
        nodes.add(MAPPER.createObjectNode().set("BlockInterface", MAPPER.createObjectNode().set("Part", root)));
        ArrayList<DBValue> values = SessionManager.parseFromJson(nodes, 3, 0x8a0e0003L, null);
        DBValue ready = values.get(0).children.get(0).children.get(0);
        path(ready, 23, 2, 1);
        path(values.get(1).children.get(0).children.get(0), 24, 2, 1);
        path(values.get(2).children.get(0).children.get(0).children.get(0), 25, 0, 1, 2, 1);
        path(values.get(2).children.get(1).children.get(0).children.get(0), 25, 1, 1, 2, 1);
        path(values.get(3).children.get(0), 26, 0);
        path(values.get(3).children.get(1), 26, 1);
        path(values.get(4).children.get(0).children.get(0));
        if (values.get(3).children.get(0).relationId != 0x8a0e0003L) throw new AssertionError();
        S7CommPlusPacket.ItemAddress address = new S7CommPlusPacket.ItemAddress(
                ready.relationId, S7CommPlusPacket.AccessSubArea.DB_VALUE_ACTUAL, ready.lid);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream(); address.encode(encoded);
        byte[] expected = {0, (byte) 0x88, (byte) 0xd0, (byte) 0xb8, (byte) 0x80, 3, 4, (byte) 0x93, 0x76, 23, 2, 1};
        if (!Arrays.equals(expected, encoded.toByteArray())) throw new AssertionError(Arrays.toString(encoded.toByteArray()));
        Set<String> keys = new HashSet<>();
        keys.add(DBValue.addressKey(3, new long[] {23, 2, 1}));
        keys.add(DBValue.addressKey(3, new long[] {23, 2, 2}));
        keys.add(DBValue.addressKey(3, new long[] {24, 2, 1}));
        keys.add(DBValue.addressKey(4, new long[] {23, 2, 1}));
        if (keys.size() != 4) throw new AssertionError("Address collision");
        DBValue decoded = MAPPER.readValue(MAPPER.writeValueAsString(ready), DBValue.class);
        path(decoded, 23, 2, 1);
        ready.lid[0] = 99;
        if (address.lids[0] != 23 || values.get(0).lid[0] != 23) throw new AssertionError("Shared path");
        System.out.println("DB LID path smoke test passed");
    }
    private static ObjectNode member(String name, String lid) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("@Name", name); node.put("@LID", lid); node.put("@RID", "0x02000005");
        return node;
    }
    private static ObjectNode part(ObjectNode... members) {
        ArrayNode array = MAPPER.createArrayNode(); for (ObjectNode node : members) array.add(node);
        return MAPPER.createObjectNode().set("Payload", MAPPER.createObjectNode().set("Root",
                MAPPER.createObjectNode().set("Member", array)));
    }
    private static void path(DBValue value, long... expected) {
        if (!Arrays.equals(value.lid, expected)) throw new AssertionError(Arrays.toString(value.lid));
    }
}
