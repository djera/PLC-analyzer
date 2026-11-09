import java.net.URI;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.websocket.*;
import ledinek.control.ws.WsServer;

public class WsServerSmokeTest {
    public static void main(String[] args) throws Exception {
        WsServer server = new WsServer(18089);
        server.setSessionManager(new ledinek.session.manager.SessionManager(null));
        CountDownLatch states = new CountDownLatch(2);
        server.registerHandler("test", (session, message) ->
            server.send(session, "reply:" + message.clientUUID + ":" + message.data.getAsString()));
        Thread thread = new Thread(server);
        thread.start();
        Session client = null;
        WebSocketContainer container = ContainerProvider.getWebSocketContainer();
        CountDownLatch received = new CountDownLatch(2);
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!server.isRunning() && thread.isAlive() && System.nanoTime() < deadline) Thread.sleep(20);
            if (!server.isRunning()) throw new AssertionError("Server failed to start");
            client = container.connectToServer(new Endpoint() {
                public void onOpen(Session session, EndpointConfig config) {
                    session.addMessageHandler(new MessageHandler.Whole<String>() {
                        public void onMessage(String text) {
                            if (text.contains("\"identifier\":\"current-state\"")) {
                                JsonObject state = new JsonParser().parse(text)
                                        .getAsJsonObject().getAsJsonObject("data");
                                if (state.has("sessionManagerhash") && state.get("sessions").isJsonObject()) states.countDown();
                            }
                            if (text.equals("reply:client-1:hello") || text.equals("broadcast")) received.countDown();
                        }
                    });
                }
            }, ClientEndpointConfig.Builder.create().build(), URI.create("ws://localhost:18089/ws"));
            client.getBasicRemote().sendText("{\"identifier\":\"iba-connect\",\"clientUUID\":\"client-1\",\"data\":{}}");
            client.getBasicRemote().sendText("invalid-json");
            client.getBasicRemote().sendText("{\"identifier\":\"test\",\"clientUUID\":\"client-1\",\"data\":\"hello\"}");
            server.broadcast("broadcast");
            if (!received.await(5, TimeUnit.SECONDS)) throw new AssertionError("Messages not delivered");
            if (!states.await(5, TimeUnit.SECONDS)) throw new AssertionError("Periodic state not delivered");
            if (server.getClientCount() != 1) throw new AssertionError("Client not tracked");
        } finally {
            if (client != null) client.close();
            ((org.eclipse.jetty.util.component.LifeCycle) container).stop();
            server.close();
            thread.join(10000);
        }
        if (thread.isAlive()) throw new AssertionError("Server did not stop");
        System.out.println("WebSocket server smoke test passed");
    }
}
