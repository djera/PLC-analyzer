import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Method;
import com.fasterxml.jackson.databind.JsonNode;
import ledinek.iba.models.DBValue;
import ledinek.session.manager.SessionManager;

public class EnclosingSubPartSmokeTest {
    public static void main(String[] args) throws Exception {
        String xml = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        xml = xml.substring(xml.indexOf("<?xml"), xml.lastIndexOf("</BlockInterface>") + "</BlockInterface>".length());
        Method decoder = Class.forName("ledinek.iba.zlib.Zlib").getDeclaredMethod("tryParseXml", byte[].class);
        decoder.setAccessible(true);
        JsonNode node = (JsonNode) decoder.invoke(null, (Object) xml.getBytes(StandardCharsets.UTF_8));
        ArrayList<JsonNode> nodes = new ArrayList<>();
        nodes.add(node);
        HashMap<String, DBValue> lookup = new HashMap<>();
        ArrayList<DBValue> values = SessionManager.parseFromJson(nodes, 99, 0x8a0e0063L, lookup);
        DBValue current = find(values, "CURRENT");
        DBValue order = find(current.children, "Order");
        if (order.children.size() != 6) throw new AssertionError("Order fields missing");
        DBValue id = find(order.children, "ID");
        if (!Arrays.equals(id.lid, new long[] {108, 10, 16})) throw new AssertionError("Wrong LID path");
        if (lookup.get(id.memAddress) != id) throw new AssertionError("Lookup missing");
        if (find(values, "M3").children.size() != 2 || current.children.size() != 3) throw new AssertionError();
        System.out.println("Enclosing subpart sample passed: CURRENT.Order has six fields");
    }
    private static DBValue find(List<DBValue> values, String name) {
        return values.stream().filter(value -> value.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError(name));
    }
}
