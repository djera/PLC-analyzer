import java.nio.file.*;
import java.lang.reflect.Method;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ledinek.iba.zlib.Zlib;
import ledinek.iba.models.DBValue;
import ledinek.session.manager.SessionManager;

public class InlineStructureSmokeTest {
    public static void main(String[] args) throws Exception {
        Method xmlParser = Zlib.class.getDeclaredMethod("tryParseXml", byte[].class);
        xmlParser.setAccessible(true);
        JsonNode json = (JsonNode) xmlParser.invoke(null, (Object) Files.readAllBytes(Paths.get(args[0])));
        if (json == null) throw new AssertionError("XML failed to decode");
        verify(json);
        // Existing Root layout must produce the same members and paths.
        JsonNode parts = json.path("BlockInterface").path("Part").path("SubParts").path("Part");
        for (int index : new int[] {1, 2}) {
            ObjectNode payload = (ObjectNode) parts.get(index).path("Payload");
            payload.set("Root", payload.remove("Member"));
        }
        verify(json);
        System.out.println("Inline structure smoke test passed");
    }
    private static void verify(JsonNode json) {
        HashMap<String, DBValue> flat = new HashMap<>();
        ArrayList<DBValue> root = SessionManager.parseFromJson(new ArrayList<>(Arrays.asList(json)), 11, 0x8a0e000bL, flat);
        if (root.size() != 17) throw new AssertionError("Wrong root count");
        DBValue current = root.get(8), planner = root.get(9);
        check(current, "CURRENT_DIM", 4);
        check(planner, "PLANNER_DIM", 3);
        String[] names = {"Thickness", "Width", "Lenght", "Material_ID"};
        long[] lids = {11, 12, 15, 14};
        for (int i = 0; i < names.length; i++) {
            DBValue child = current.children.get(i);
            if (!child.name.equals(names[i]) || !Arrays.equals(child.lid, new long[] {16, lids[i]})) throw new AssertionError("Wrong CURRENT_DIM child");
            if (flat.get(child.memAddress) != child) throw new AssertionError("Missing flat entry");
        }
        if (!Arrays.equals(planner.children.get(2).lid, new long[] {20,13})) throw new AssertionError("Wrong second part");
        if (current.children.get(3).type != DBValue.DBValueType.DINT) throw new AssertionError("Wrong DINT type");
    }
    private static void check(DBValue value, String name, int children) {
        if (!value.name.equals(name) || value.children.size() != children) throw new AssertionError(name + " has " + value.children.size() + " children");
    }
}
