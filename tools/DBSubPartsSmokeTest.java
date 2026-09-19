import java.io.File;
import java.util.ArrayList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ledinek.iba.models.DBValue;
import ledinek.iba.models.DBValue.DBValueType;
import ledinek.session.manager.SessionManager;

public class DBSubPartsSmokeTest {
    public static void main(String[] args) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode sample = mapper.readTree(new File(args[0]));
        ArrayList<JsonNode> nodes = new ArrayList<>();
        nodes.add(sample);
        ArrayList<DBValue> values = SessionManager.parseFromJson(nodes, 3);
        check(values.size() == 9);
        DBValue struct = values.get(8);
        check(struct.name.equals("Blabla") && struct.type == DBValueType.STRUCT);
		String expectedStructName = partAttribute(
				sample.path("BlockInterface").path("Part").path("SubParts").path("Part"), "Block");
		check(struct.structName.equals(expectedStructName));
        check(struct.children.size() == 3);
        check(struct.children.get(0).name.equals("int1") && struct.children.get(0).type == DBValueType.BOOL);
        check(struct.children.get(1).name.equals("int2") && struct.children.get(1).type == DBValueType.BOOL);
        check(struct.children.get(2).name.equals("int3") && struct.children.get(2).type == DBValueType.INT);
        check(struct.children.get(0).offset.equals("DB3.DBX6.0"));
        check(struct.children.get(1).offset.equals("DB3.DBX6.1"));
        check(struct.children.get(2).offset.equals("DB3.DBW8"));
        check(DBValue.assignOffsets(values, 3) == 10);

        // Turn the first child into a struct with a local, array-based subpart reference.
        ObjectNode part = (ObjectNode) sample.path("BlockInterface").path("Part").path("SubParts").path("Part");
        ObjectNode child = (ObjectNode) part.path("Payload").path("Root").path("Member").get(0);
        child.put("@SubPartIndex", "1");
        part.set("SubParts", mapper.readTree("{\"Part\":[{}, {\"@Block\":\"NestedType\",\"Payload\":{\"Root\":{\"Member\":{\"@Name\":\"nested\",\"@RID\":\"0x02000005\"}}}}]}"));
        values = SessionManager.parseFromJson(nodes, 3);
        DBValue nested = values.get(8).children.get(0);
        check(nested.type == DBValueType.STRUCT && nested.children.size() == 1);
		check(nested.structName.equals("NestedType"));
        check(nested.children.get(0).name.equals("nested"));
        check(nested.children.get(0).type == DBValueType.INT);
        child.put("@SubPartIndex", "99");
        check(SessionManager.parseFromJson(nodes, 3).get(8).children.get(0).children.isEmpty());
        System.out.println("DB subparts smoke test passed");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

	private static String partAttribute(JsonNode part, String name) {
		JsonNode attribute = part.get("@" + name);
		if (attribute == null) attribute = part.path(name);
		return attribute.asText("");
	}
}
