import java.util.*;
import ledinek.session.manager.Session;
import ledinek.iba.models.*;

public class SessionSchemaHashSmokeTest {
    public static void main(String[] args) {
        Session session = new Session();
        String empty = session.schemaHash;
        ArrayList<DataBlock> definitions = definitions();
        session.updateDbList(definitions);
        String initial = session.schemaHash;
        if (initial.equals(empty) || initial.length() != 64) throw new AssertionError();
        Session other = new Session(); other.updateDbList(definitions());
        same(initial, other.schemaHash);
        DBValue child = definitions.get(0).values.get(0).children.get(0);
        child.actualValue = "888"; child.lastUpdateTime = 1234;
        session.connected = true; session.name = "renamed session";
        session.updateDbList(definitions);
        same(initial, session.schemaHash);
        child.lid[1] = 10;
        session.updateDbList(definitions);
        different(initial, session.schemaHash);
        String pathChanged = session.schemaHash;
        child.type = DBValue.DBValueType.REAL;
        session.updateDbList(definitions);
        different(pathChanged, session.schemaHash);
        String typeChanged = session.schemaHash;
        child.offset = "DB67.DBD172";
        session.updateDbList(definitions);
        different(typeChanged, session.schemaHash);
        String offsetChanged = session.schemaHash;
        child.readable = !child.readable;
        session.updateDbList(definitions);
        different(offsetChanged, session.schemaHash);
        @SuppressWarnings("unchecked") Map<String,Object> snapshot = (Map<String,Object>) session.createWebStatusSnapshot();
        same(session.schemaHash, (String) snapshot.get("schemaHash"));
        session.updateDbList(new ArrayList<DataBlock>());
        same(empty, session.schemaHash);
        same(initial, other.schemaHash); // Sessions do not share hash state.
        System.out.println("Session schema hash smoke test passed");
    }
    private static ArrayList<DataBlock> definitions() {
        DBValue parent = new DBValue(); parent.name = "Motor"; parent.type = DBValue.DBValueType.STRUCT;
        parent.lid = new long[] {12};
        DBValue child = new DBValue(); child.name = "package_ID"; child.type = DBValue.DBValueType.DINT;
        child.lid = new long[] {12,9}; child.offset = "DB67.DBD168"; child.relationId = 0x8a0e0043L;
        parent.children.add(child);
        return new ArrayList<DataBlock>(Arrays.asList(new DataBlock(67, "DB", new ArrayList<DBValue>(Arrays.asList(parent)), 0x8a0e0043L)));
    }
    private static void same(String a, String b) { if (!a.equals(b)) throw new AssertionError("Unexpected hash change"); }
    private static void different(String a, String b) { if (a.equals(b)) throw new AssertionError("Schema change missed"); }
}
