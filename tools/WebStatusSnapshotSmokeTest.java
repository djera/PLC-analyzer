import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import ledinek.control.models.*;
import ledinek.control.serialization.*;
import ledinek.control.ws.WsComm;
import ledinek.iba.models.DBValue;
import ledinek.iba.models.DataBlock;
import ledinek.session.manager.Session;
import ledinek.session.manager.SessionManager;

public final class WebStatusSnapshotSmokeTest {
    public static class Source implements WebStatusUpdater {
        @WSMAnnotation public Object item;
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Gson gson = new GsonBuilder().serializeNulls().create();
        Source source = new Source();
        source.item = "old";
        WebStatusMap builder = new WebStatusMap();
        source.updateWebStatusMap(builder);
        source.item = "new";
        source.updateWebStatusMap(builder);
        check(builder.map.get("item").equals("new"), "Annotated replacement was lost");

        Session session = new Session();
        session.ip = "10.9.250.88";
        session.name = session.ip;
        DBValue value = new DBValue();
        value.name = "signal";
        value.type = DBValue.DBValueType.BOOL;
        value.actualValue = "false";
        value.relationId = 2316173314L;
        ArrayList<DBValue> values = new ArrayList<>();
        values.add(value);
        session.dbList.add(new DataBlock(2, "DB", values, value.relationId));
        session.updateObservingValues(values);
        SessionManager manager = new SessionManager(null);
        manager.sessions.put(session.ip, session);
        builder = new WebStatusMap();
        manager.updateWebStatusMap(builder);
        WebStatusSnapshot first = new WebStatusSnapshot(builder);
        String original = gson.toJson(first);
        value.actualValue = "true";
        value.children.add(new DBValue());
        values.clear();
        session.dbList.clear();
        manager.sessions.clear();
        check(original.equals(gson.toJson(first)), "Published snapshot changed with live state");
        check(original.contains("2316173314"), "Long relation ID was lost");
        check(!original.contains("rootObject") && !original.contains("workerThread"), "Runtime state leaked");
        try { first.map.clear(); throw new AssertionError("Mutable outer map"); } catch (UnsupportedOperationException expected) {}
        Map<String, Object> capturedSessions = (Map<String, Object>) first.map.get("sessions");
        Map<String, Object> capturedSession = (Map<String, Object>) capturedSessions.get(session.ip);
        try { ((List<?>) capturedSession.get("dbList")).clear(); throw new AssertionError("Mutable nested list"); } catch (UnsupportedOperationException expected) {}
        PathExcludingJson pruned = new PathExcludingJson(gson, Arrays.asList("$['map']['sessions'][*]['observingList']"));
        check(!pruned.toJson(first).contains("observingList"), "Snapshot exclusions stopped working");

        WsComm comm = new WsComm("ws://localhost:1", new WebStatusMap(), new Object());
        Field latest = WsComm.class.getDeclaredField("latestSnapshot");
        latest.setAccessible(true);
        check(Modifier.isVolatile(latest.getModifiers()), "Snapshot publication must be volatile");
        Method serialize = WsComm.class.getDeclaredMethod("serializeMap", WebStatusSnapshot.class);
        serialize.setAccessible(true);
        check(!Modifier.isSynchronized(serialize.getModifiers()), "Serialization still holds the WsComm monitor");
        CountDownLatch published = new CountDownLatch(1);
        Thread publisher = new Thread(() -> { comm.setWsMap(first); published.countDown(); });
        synchronized (comm.wssync) {
            synchronized (comm) {
                publisher.start();
                check(published.await(2, TimeUnit.SECONDS), "Publication blocked on serialization locks");
            }
        }
        publisher.join();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread fast = new Thread(() -> {
            try {
                Source fastSource = new Source();
                for (int index = 0; index < 1000; index++) {
                    int[] mutable = new int[] {index, index};
                    fastSource.item = mutable;
                    WebStatusMap next = new WebStatusMap();
                    fastSource.updateWebStatusMap(next);
                    comm.setWsMap(new WebStatusSnapshot(next));
                    mutable[0] = -1;
                    mutable[1] = -2;
                }
            } catch (Throwable error) { failure.set(error); }
        });
        fast.start();
        for (int index = 0; index < 100; index++) {
            WebStatusSnapshot captured = (WebStatusSnapshot) latest.get(comm);
            String before = gson.toJson(captured);
            serialize.invoke(comm, captured);
            Thread.sleep(1);
            check(before.equals(gson.toJson(captured)), "Snapshot changed during slow serialization");
        }
        fast.join();
        if (failure.get() != null) throw new AssertionError(failure.get());
        List<?> last = (List<?>) ((WebStatusSnapshot) latest.get(comm)).map.get("item");
        check(last.get(0).equals(999) && last.get(1).equals(999), "Latest publication or nested copy failed");
        System.out.println("Snapshot checks passed: annotation replacement, detached nested data, immutable containers, exclusions, lock-free publication and concurrent slow serialization.");
    }
}
