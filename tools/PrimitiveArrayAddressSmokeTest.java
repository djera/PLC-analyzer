import java.util.*;
import com.fasterxml.jackson.databind.*;
import ledinek.iba.models.DBValue;
import ledinek.session.manager.SessionManager;

public class PrimitiveArrayAddressSmokeTest {
    public static void main(String[] args) throws Exception {
        for (int lower : new int[] {0, 5, -3}) {
            String json = "{\"BlockInterface\":{\"Part\":{\"Payload\":{\"Root\":{\"Member\":{"
                + "\"@Name\":\"arr\",\"@LID\":\"41\",\"@RID\":\"0x02010008\","
                + "\"@Type\":\"Array[" + lower + ".." + (lower + 2) + "] of Real\"}}}}}";
            ArrayList<JsonNode> nodes = new ArrayList<>();
            nodes.add(new ObjectMapper().readTree(json + "}"));
            HashMap<String, DBValue> lookup = new HashMap<>();
            DBValue array = SessionManager.parseFromJson(nodes, 3, 0x8a0e0003L, lookup).get(0);
            for (int i = 0; i < 3; i++) {
                DBValue element = array.children.get(i);
                if (!Arrays.equals(element.lid, new long[] {41, i})) throw new AssertionError("LID");
                if (!element.name.equals("[" + (lower + i) + "]")) throw new AssertionError("Index");
                String key = DBValue.addressKey(0x8a0e0003L, new long[] {41, i});
                if (!key.equals(element.memAddress) || lookup.get(key) != element) throw new AssertionError("Lookup");
            }
        }
        System.out.println("Primitive array address smoke test passed");
    }
}

