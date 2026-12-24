package djera.analyzer;

import djera.analyzer.models.DBValue;
import djera.session.manager.Session;
import java.io.DataInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.TimeUnit;

/** Exercise the real acquisition loop with a deterministic socket-read/state-handoff stub. */
public final class PollingLoopTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    private static void completed(PLCS7PlusConn.ConnectionState sent, PLCS7PlusConn.ConnectionState received) throws Exception {
        AtomicReference<PLCS7PlusConn> connectionRef = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicInteger polls = new AtomicInteger(), reads = new AtomicInteger(), unnecessaryReads = new AtomicInteger();
        AtomicLong responseAt = new AtomicLong(), dispatchedAt = new AtomicLong();
        Session session = new Session() {
            @Override public synchronized ArrayList<DBValue> beginSignalRead() {
                check(responseAt.get() != 0, "Never dispatch another command while a response is still pending");
                dispatchedAt.set(System.nanoTime()); polls.incrementAndGet();
                connectionRef.get().close();
                return null;
            }
        };
        PLCS7PlusConn connection = new PLCS7PlusConn(session, "loop-test", "127.0.0.1", (short)1);
        connectionRef.set(connection);
        connection.connected = true;
        connection.actionState = PLCS7PlusConn.Action.DATA_ACQUISITION;
        connection.connectionState = sent;
        InputStream input = new InputStream() {
            @Override public int read() { throw new AssertionError("Expected buffered read"); }
            @Override public int read(byte[] bytes, int offset, int count) throws SocketTimeoutException {
                reads.incrementAndGet();
                if (responseAt.get() == 0) {
                    if (reads.get() <= 2) {
                        check(polls.get() == 0 && connection.connectionState == sent, "Pending reads cannot overlap");
                        throw new SocketTimeoutException("Response still in flight");
                    }
                    // processV3() publishes this completion state after decoding the received packet.
                    connection.connectionState = received;
                    responseAt.set(System.nanoTime());
                    return 0;
                }
                unnecessaryReads.incrementAndGet();
                try { Thread.sleep(10); } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                throw new SocketTimeoutException("No response can arrive until the next command is dispatched");
            }
        };
        Field stream = PLCS7PlusConn.class.getDeclaredField("inStream"); stream.setAccessible(true);
        stream.set(connection, new DataInputStream(input));
        Thread worker = new Thread(() -> {
            try { connection.run(); } catch (Throwable problem) { failure.set(problem); }
        }, "poll-loop-test");
        worker.setDaemon(true);
        worker.start();
        worker.join(3000);
        if (worker.isAlive()) { connection.close(); worker.interrupt(); worker.join(1000); }
        check(!worker.isAlive(), "Acquisition test terminates");
        if (failure.get() != null) throw new AssertionError("Acquisition loop failed", failure.get());
        long idleNanos = dispatchedAt.get() - responseAt.get();
        System.out.printf("%s: completion -> next command %.3f ms; unnecessary socket reads: %d%n",
            received, idleNanos / 1e6, unnecessaryReads.get());
        check(polls.get() == 1, "Completion dispatches the next command exactly once");
        check(idleNanos >= TimeUnit.MILLISECONDS.toNanos(PLCS7PlusConn.POLL_IDLE_TIME_MS),
            "Next request waits for the configured idle period even when the ordinary loop delay is shorter");
        check(reads.get() == 3 && unnecessaryReads.get() == 0, "No extra idle socket read between completion and next dispatch");
    }

    public static void main(String[] args) throws Exception {
        check(PLCS7PlusConn.POLL_IDLE_TIME_MS == 3, "Requested acquisition idle interval is 3 ms");
        completed(PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT, PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_RECEIVED);
        completed(PLCS7PlusConn.ConnectionState.V3_SET_MULTIVARIABLE_SENT, PLCS7PlusConn.ConnectionState.V3_SET_MULTIVARIABLE_RECEIVED);
        completed(PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SIGNAL_SENT, PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_RECEIVED);
        completed(PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_PEEK_SENT, PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_RECEIVED);
        System.out.println("Polling loop dispatch, in-flight isolation and read/write completion tests passed");
    }
}
