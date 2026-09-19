import ledinek.session.manager.Session;
import ledinek.session.manager.SessionManager;

public class ManagerSchemaSmokeTest {
    public static void main(String[] args) {
        SessionManager manager = new SessionManager(null);
        int empty = manager.getCurrentSchema();
        check(empty == manager.getCurrentSchema());
        check(empty != new SessionManager(null).getCurrentSchema());
        Session session = new Session("test", "127.0.0.1", (short) 1);
        manager.sessions.put("one", session);
        int one = manager.getCurrentSchema();
        String emptyObserving = session.observingHash;
        java.util.ArrayList<ledinek.iba.models.DBValue> observed = new java.util.ArrayList<>();
        ledinek.iba.models.DBValue member = new ledinek.iba.models.DBValue();
        member.name = "test";
        observed.add(member);
        session.updateObservingValues(observed);
        check(!emptyObserving.equals(session.observingHash));
        check(one == manager.getCurrentSchema());
        check(((java.util.Map<?, ?>) manager.getCurrentState().get("observing")).get("one").equals(session.observingHash));
        session.updateObservingValues(new java.util.ArrayList<ledinek.iba.models.DBValue>());
        check(emptyObserving.equals(session.observingHash));
        check(one != empty);
        manager.sessions.put("two", session);
        check(empty == manager.getCurrentSchema()); // Equal hashes cancel under XOR.
        manager.sessions.clear();
        check(empty == manager.getCurrentSchema());
        System.out.println("Manager schema smoke test passed");
    }
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
}
