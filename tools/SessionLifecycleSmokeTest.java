package ledinek.session.manager;

public final class SessionLifecycleSmokeTest {
    public static void main(String[] args) {
        SessionManager manager = new SessionManager(null);
        Session previous = manager.openSession("test-1", "127.0.0.1", (short) 5);

        if (manager.getSession("127.0.0.1") != previous) {
            throw new AssertionError("Session was not registered");
        }

        Session session = manager.openSession("test-2", "127.0.0.1", (short) 5);
        if (session == previous || manager.getSession("127.0.0.1") != session) {
            throw new AssertionError("Session was not replaced");
        }
        if (previous.isRunning() || previous.running || previous.connected) {
            throw new AssertionError("Previous session did not stop cleanly");
        }

        manager.closeSession("127.0.0.1");

        if (session.isRunning() || session.running || session.connected) {
            throw new AssertionError("Session did not stop cleanly");
        }

        manager.removeSession("127.0.0.1");
        if (manager.getSession("127.0.0.1") != null) {
            throw new AssertionError("Session was not removed");
        }

        System.out.println("Session lifecycle smoke test passed");
    }
}
