import java.io.*;
import java.net.*;
import java.lang.reflect.Field;
import ledinek.iba.PLCS7PlusConn;

public class RemoteCloseSmokeTest {
    public static void main(String[] args) throws Exception {
        // Inject a loopback transport; reconnect targets an invalid numeric address,
        // so this test cannot send a request to a real PLC.
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             Socket client = new Socket(InetAddress.getLoopbackAddress(), server.getLocalPort());
             Socket cpu = server.accept()) {
            client.setSoTimeout(10);
            ledinek.session.manager.Session owner = new ledinek.session.manager.Session("test", "256.256.256.256", (short) 1);
            PLCS7PlusConn conn = new PLCS7PlusConn(owner, "test", "256.256.256.256", (short) 1);
            set(conn, "tcpSocket", client);
            set(conn, "inStream", new DataInputStream(client.getInputStream()));
            set(conn, "outStream", new DataOutputStream(client.getOutputStream()));
            conn.connected = true;
            conn.connectionState = PLCS7PlusConn.ConnectionState.V3_GET_MULTIVARIABLE_SENT;
            Thread worker = new Thread(conn);
            worker.start();
            try {
                Thread.sleep(100);
                if (!conn.connected || !worker.isAlive()) throw new AssertionError("Idle timeout disconnected");
                cpu.shutdownOutput(); // Orderly FIN, with no pending application bytes.
                long deadline = System.currentTimeMillis() + 3000;
                while (conn.connected && System.currentTimeMillis() < deadline) Thread.sleep(10);
                if (conn.connected || conn.connectionState != PLCS7PlusConn.ConnectionState.NO_CONNECTION)
                    throw new AssertionError("Remote FIN was not detected");
                if (!worker.isAlive()) throw new AssertionError("Worker stopped instead of reconnecting");
            } finally {
                conn.close(); worker.interrupt(); worker.join(2000);
            }
            if (worker.isAlive()) throw new AssertionError("Explicit close did not stop worker");
        }
        System.out.println("Remote close smoke test passed");
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true); field.set(target, value);
    }
}
