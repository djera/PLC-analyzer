package djera.control;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;

import djera.analyzer.helpers.ProgramCrossReference;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;

/**
 * Relays PLC logic traces between this line's own PLC sessions and the support-chat gateway
 * (chat.xlam.app) - entirely inside iba2, no separate backend process needed.
 *
 * Polls GET {gateway-url}/projects/{gateway-project}/pending-traces on a timer - the same pull
 * model the gateway's own frontend already uses for /messages, so this relay never needs a
 * reachable address of its own, and runs unchanged wherever iba2 runs (a laptop during testing,
 * the real on-site machine later). For anything pending, computes the trace locally via
 * ProgramCrossReference against the already-connected, continuously-refreshed PLC session (no
 * re-discovery, no second process), and POSTs the result to .../trace-context.
 *
 * Configure in application.properties:
 *   gateway-url      = https://chat.xlam.app/assistant
 *   gateway-token     = <a SERVICE_CLIENTS token from the gateway's own .env>
 *   gateway-project   = rigidply
 *   gateway-poll-seconds = 5   (optional, default 5)
 * Any of gateway-url/gateway-token/gateway-project missing disables the relay - it's optional.
 */
public final class ChatGatewayRelay implements Runnable {
    private final SessionManager sessionManager;
    private final String baseUrl;
    private final String token;
    private final String project;
    private final long pollMillis;
    private final Gson gson = new Gson();

    private ChatGatewayRelay(SessionManager sessionManager, String baseUrl, String token, String project, long pollMillis) {
        this.sessionManager = sessionManager;
        this.baseUrl = baseUrl;
        this.token = token;
        this.project = project;
        this.pollMillis = pollMillis;
    }

    /** null if the relay isn't configured - gateway-url/gateway-token/gateway-project all required. */
    public static ChatGatewayRelay fromProperties(SessionManager sessionManager, Properties properties) {
        String url = trimmed(properties, "gateway-url");
        String token = trimmed(properties, "gateway-token");
        String project = trimmed(properties, "gateway-project");
        if (url == null || token == null || project == null) return null;
        long pollSeconds;
        try {
            pollSeconds = Long.parseLong(properties.getProperty("gateway-poll-seconds", "5").trim());
        } catch (NumberFormatException e) {
            pollSeconds = 5;
        }
        return new ChatGatewayRelay(sessionManager, url, token, project, pollSeconds * 1000);
    }

    private static String trimmed(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null) return null;
        value = value.trim();
        return value.isEmpty() ? null : value;
    }

    @Override
    public void run() {
        System.out.println("Chat gateway relay started: " + baseUrl + " (project " + project + ")");
        try (CloseableHttpClient client = HttpClients.createDefault()) {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    pollOnce(client);
                } catch (Exception e) {
                    System.err.println("Chat gateway relay poll failed: " + e.getMessage());
                }
                Thread.sleep(pollMillis);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            System.err.println("Chat gateway relay stopped: " + e.getMessage());
        }
    }

    private void pollOnce(CloseableHttpClient client) throws IOException {
        HttpGet get = new HttpGet(baseUrl + "/projects/" + project + "/pending-traces");
        get.setHeader("Authorization", "Bearer " + token);
        JsonObject body;
        try (CloseableHttpResponse response = client.execute(get)) {
            String raw = EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            if (response.getStatusLine().getStatusCode() != 200) {
                System.err.println("Chat gateway relay: pending-traces failed: " + response.getStatusLine() + " " + raw);
                return;
            }
            body = JsonParser.parseString(raw).getAsJsonObject();
        }
        JsonArray pending = body.has("pending") ? body.getAsJsonArray("pending") : null;
        if (pending == null) return;
        for (JsonElement element : pending) {
            try {
                handleOne(client, element.getAsJsonObject());
            } catch (Exception e) {
                System.err.println("Chat gateway relay: tracing one signal failed: " + e.getMessage());
            }
        }
    }

    private void handleOne(CloseableHttpClient client, JsonObject item) throws IOException {
        String sessionId = item.get("session_id").getAsString();
        long messageId = item.get("message_id").getAsLong();
        JsonObject plcSignal = item.getAsJsonObject("plc_signal");
        String ip = plcSignal.get("ip").getAsString();
        Session session = sessionManager.getSession(ip);
        if (session == null) {
            java.util.List<String> openIps = new java.util.ArrayList<>();
            for (Session open : sessionManager.snapshotSessions()) openIps.add(open.ip);
            System.out.println("Chat gateway relay: no local session keyed exactly \"" + ip
                    + "\" - retrying next poll. Open session IPs: " + openIps);
            return;
        }
        session.refresh(false);
        int db = plcSignal.get("db").getAsInt();
        long offset = plcSignal.get("offset").getAsLong();
        Integer bit = (plcSignal.has("bit") && !plcSignal.get("bit").isJsonNull())
                ? Integer.valueOf(plcSignal.get("bit").getAsInt()) : null;
        String trace = ProgramCrossReference.describeSignalReferences(session.programNodes,
                new ProgramCrossReference.Target(db, offset, bit));

        JsonObject payload = new JsonObject();
        payload.addProperty("text", trace);
        payload.addProperty("source_message_id", messageId);
        HttpPost post = new HttpPost(baseUrl + "/sessions/" + sessionId + "/trace-context");
        post.setHeader("Authorization", "Bearer " + token);
        post.setEntity(new StringEntity(gson.toJson(payload), ContentType.APPLICATION_JSON));
        try (CloseableHttpResponse response = client.execute(post)) {
            EntityUtils.consume(response.getEntity());
            if (response.getStatusLine().getStatusCode() >= 300) {
                System.err.println("Chat gateway relay: trace-context post failed for " + sessionId
                        + ": " + response.getStatusLine());
            }
        }
    }
}