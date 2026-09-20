import java.util.*;
import com.fasterxml.jackson.databind.*;
import djera.analyzer.models.DBValue;
import djera.session.manager.SessionManager;

public class ReportedOffsetSmokeTest {
    public static void main(String[] args) throws Exception {
        String json = "{\"BlockInterface\":{\"Part\":{\"Payload\":{\"Root\":{"
            + "\"Member\":[{\"Name\":\"Flag\",\"RID\":\"0x02000001\",\"LID\":\"19\",\"StdO\":\"0\"},"
            + "{\"Name\":\"Real\",\"RID\":\"0x02000008\",\"LID\":\"13\",\"StdO\":\"16\"},"
            + "{\"Name\":\"Static\",\"Member\":{\"Name\":\"Nested\",\"RID\":\"0x02000001\",\"LID\":\"20\"},\"Offsets\":{\"o\":{\"@o\":\"0\"}}}],"
            + "\"Offsets\":{\"o\":[{\"o\":\"112\"},{\"o\":\"32\"}]}}}}}}";
        ArrayList<DBValue> values = SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(new ObjectMapper().readTree(json))), 2, 123, new HashMap<>());
        if (!"112".equals(values.get(0).reportedOffset) || !"32".equals(values.get(1).reportedOffset)
                || !"16".equals(values.get(1).stdO) || !"".equals(values.get(2).reportedOffset)
                || !"0".equals(values.get(2).children.get(0).reportedOffset)) throw new AssertionError("Offset mapping");
        DBValue root = new DBValue(); root.children = values;
        if (!"32".equals(DBValue.flattenChildren(root).get(1).reportedOffset)) throw new AssertionError("Flatten lost offset");
        System.out.println("Reported offsets: member order, singleton, nested, missing and flatten passed");
    }
}
