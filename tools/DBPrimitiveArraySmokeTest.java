import java.util.ArrayList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ledinek.iba.models.DBValue;
import ledinek.iba.models.DBValue.DBValueType;
import ledinek.session.manager.SessionManager;

public class DBPrimitiveArraySmokeTest {
    public static void main(String[] args) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ArrayList<JsonNode> nodes = new ArrayList<>();
        nodes.add(mapper.readTree("{\"BlockInterface\":{\"Part\":{\"Payload\":{\"Root\":{\"Member\":["
            + "{\"@Name\":\"arr\",\"@RID\":\"0x02010008\",\"@Type\":\"Array[0..10] of Real\"},"
            + "{\"@Name\":\"next\",\"@RID\":\"0x02000005\"}]}}}}}"));
        ArrayList<DBValue> values = SessionManager.parseFromJson(nodes, 3);
        DBValue array = values.get(0);
        check(array.type == DBValueType.ARRAY && array.children.size() == 11);
        for (int i = 0; i < 11; i++) {
            check(array.children.get(i).type == DBValueType.REAL);
            check(array.children.get(i).name.equals("[" + i + "]"));
            check(array.children.get(i).offset.equals("DB3.DBD" + (i * 4)));
        }
        check(values.get(1).offset.equals("DB3.DBW44"));
        com.fasterxml.jackson.databind.node.ObjectNode member = (com.fasterxml.jackson.databind.node.ObjectNode)
            nodes.get(0).path("BlockInterface").path("Part").path("Payload").path("Root").path("Member").get(0);
        member.put("@Type", "Array[-1..1] of UnrecognizedType");
        values = SessionManager.parseFromJson(nodes, 3);
        check(values.get(0).children.size() == 3);
        check(values.get(0).children.get(0).name.equals("[-1]"));
        for (DBValue child : values.get(0).children) check(child.type == DBValueType.UNKNOWN);
        check(values.get(1).offset.equals("DB3.DBW0"));
        System.out.println("DB primitive array smoke test passed");
    }
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}

