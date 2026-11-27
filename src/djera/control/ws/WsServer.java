package djera.control.ws;

import djera.control.http.ApiServlet;
import djera.analyzer.drive.LenzeSnapshot;
import djera.analyzer.drive.FuSnapshotArchive;
import djera.control.models.WebStatusMap;
import java.net.InetSocketAddress;
import org.eclipse.jetty.servlet.ServletHolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.zip.GZIPOutputStream;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import djera.analyzer.models.AnalyzerFrontendRequest;
import djera.analyzer.models.PeekItemRequest;
import djera.analyzer.models.AnalyzerUpdateValueRequest;
import djera.control.models.WebStatusSnapshot;
import djera.control.models.WebsocketEnvelope;
import djera.session.manager.SessionManager;

import javax.websocket.CloseReason;
import javax.websocket.Endpoint;
import javax.websocket.EndpointConfig;
import javax.websocket.MessageHandler;
import javax.websocket.Session;
import javax.websocket.server.ServerContainer;
import javax.websocket.server.ServerEndpointConfig;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.websocket.jsr356.server.deploy.WebSocketServerContainerInitializer;

/** Inbound text WebSocket server, independent of the outbound WsComm client. */
public final class WsServer implements Runnable, AutoCloseable {
    private final Server server;
    private volatile SessionManager sessionManager;
    private final ScheduledExecutorService stateBroadcaster =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "WebSocket current-state broadcaster");
                thread.setDaemon(true);
                return thread;
            });
    private final Set<Session> clients = ConcurrentHashMap.newKeySet();
    private final FuSnapshotArchive fuArchive = new FuSnapshotArchive(java.nio.file.Paths.get(
            System.getProperty("iba.fuSnapshotDirectory", "fu-snapshots")));
    private final java.util.concurrent.ThreadPoolExecutor driveSnapshots = new java.util.concurrent.ThreadPoolExecutor(
            0, 2, 30, TimeUnit.SECONDS, new java.util.concurrent.SynchronousQueue<>(), task -> {
                Thread thread = new Thread(task, "FU one-shot snapshot"); thread.setDaemon(true); return thread;
            });
    private final Gson gson = new Gson();
    private final ConcurrentHashMap<String, BiConsumer<Session, IncomingMessage>> handlers = new ConcurrentHashMap<>();
    private volatile BiConsumer<Session, String> messageHandler = this::dispatchMessage;
	private volatile WebStatusSnapshot latestSnapshot = new WebStatusSnapshot(new WebStatusMap());
	
    public static final class IncomingMessage {
        public String identifier;
        public String clientUUID;
        public String type;
        public String ip;
        public JsonElement data;
    }

    public static final class DataRequest {
        public String type;
        public String ip;
    }

    public WsServer(int port) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("ws-port must be between 1 and 65535");
        registerHandler("pong", (session, message) -> { });
        registerHandler("iba-fu-parameters", (session, message) -> {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("identifier", "fu-parameters");
            try {
                String profile = message.data.getAsJsonObject().get("profile").getAsString();
                envelope.put("profile", profile); envelope.put("data", LenzeSnapshot.parameters(profile));
            } catch (RuntimeException error) { envelope.put("error", error.getMessage()); }
            send(session, gson.toJson(envelope));
        });
        registerHandler("iba-fu-snapshot", (session, message) -> {
            LenzeSnapshot.Request request = null;
            try {
                request = gson.fromJson(message.data, LenzeSnapshot.Request.class);
                if (request == null) throw new IllegalArgumentException("FU snapshot request is required");
                request.validate();
                final LenzeSnapshot.Request capture = request;
                driveSnapshots.execute(() -> {
                    try {
                        Map<String, Object> result = LenzeSnapshot.read(capture);
                        try { fuArchive.save(result); }
                        catch (IOException error) { result.put("archiveError", "Snapshot could not be saved: " + error.getMessage()); }
                        broadcastFuResult(result);
                    }
                    catch (RuntimeException error) { broadcastFuError(capture, error.getMessage()); }
                });
            } catch (java.util.concurrent.RejectedExecutionException busy) {
                broadcastFuError(request, "FU snapshot workers are busy; retry after the current read completes");
            } catch (RuntimeException error) { broadcastFuError(request, error.getMessage()); }
        });
        registerHandler("iba-fu-list", (session, message) -> {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("identifier", "fu-snapshot-list");
            try { envelope.put("data", fuArchive.list()); }
            catch (IOException | RuntimeException error) { envelope.put("error", "Cannot read FU archive: " + error.getMessage()); }
            send(session, gson.toJson(envelope));
        });
        registerHandler("iba-fu-open", (session, message) -> {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("identifier", "fu-snapshot-open");
            try { envelope.put("data", fuArchive.read(message.data.getAsJsonObject().get("snapshotId").getAsString())); }
            catch (IOException | RuntimeException error) { envelope.put("error", "Cannot open FU snapshot: " + error.getMessage()); }
            send(session, gson.toJson(envelope));
        });
        registerHandler("iba-connect", (session, message) -> {
            System.out.println("iba-connect clientUUID: " + message.clientUUID);
            broadcastCurrentState();
        });
        registerHandler("iba-subscribe", (session, message) -> {
            JsonElement sessionUUID = message.data != null && message.data.isJsonObject()
                    ? message.data.getAsJsonObject().get("sessionUUID") : null;
            if (sessionUUID == null || !sessionUUID.isJsonPrimitive()
                    || !sessionUUID.getAsJsonPrimitive().isString()
                    || sessionUUID.getAsString().trim().isEmpty()) {
                throw new IllegalArgumentException("iba-subscribe requires data.sessionUUID as a non-empty string");
            }
            session.getUserProperties().put("clientUUID", message.clientUUID);
            session.getUserProperties().put("sessionUUID", sessionUUID.getAsString());
            System.out.println("iba-subscribe clientUUID: " + message.clientUUID + ", sessionUUID: " + sessionUUID.getAsString());
        });
        server = new Server(new InetSocketAddress("0.0.0.0", port));
        server.setStopTimeout(5000);
        ServletContextHandler context = new ServletContextHandler(ServletContextHandler.SESSIONS);
        context.setContextPath("/");
        ServletHolder api = new ServletHolder(new ApiServlet(() -> sessionManager));
        api.setAsyncSupported(true);
        context.addServlet(api, "/api/*");
        server.setHandler(context);
        try {
            ServerContainer container = WebSocketServerContainerInitializer.configureContext(context);
            container.setDefaultMaxTextMessageBufferSize(16384 * 1024);
            container.addEndpoint(ServerEndpointConfig.Builder.create(ClientEndpoint.class, "/ws")
                .configurator(new ServerEndpointConfig.Configurator() {
                    @Override
                    public <T> T getEndpointInstance(Class<T> endpointClass) {
                        return endpointClass.cast(new ClientEndpoint(WsServer.this));
                    }
                }).build());
        } catch (Exception e) {
            throw new IllegalStateException("Cannot configure WebSocket server", e);
        }
    }

    /** Called on Jetty threads. Configure before starting the server. */
    public void setMessageHandler(BiConsumer<Session, String> handler) {
        messageHandler = Objects.requireNonNull(handler, "handler");
    }

    public void registerHandler(String identifier, BiConsumer<Session, IncomingMessage> handler) {
        if (identifier == null || identifier.trim().isEmpty()) throw new IllegalArgumentException("identifier is required");
        handlers.put(identifier, Objects.requireNonNull(handler, "handler"));
    }

    public void setSchemaSupplier(IntSupplier schemaSupplier) {
        Objects.requireNonNull(schemaSupplier, "schemaSupplier");
        registerHandler("iba-connect", (session, message) -> {
            JsonElement clientSchema = message.data != null && message.data.isJsonObject()
                    ? message.data.getAsJsonObject().get("currentSchema") : null;
            if (clientSchema == null || !clientSchema.isJsonPrimitive()
                    || !clientSchema.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException("iba-connect requires data.currentSchema as a 32-bit integer");
            }
            int receivedSchema = clientSchema.getAsBigDecimal().intValueExact();
            int currentSchema = schemaSupplier.getAsInt();
            boolean matches = currentSchema == receivedSchema;
            session.getUserProperties().put("clientUUID", message.clientUUID);
            session.getUserProperties().put("currentSchema", receivedSchema);
            session.getUserProperties().put("schemaMatches", matches);
            System.out.println("iba-connect clientUUID: " + message.clientUUID + ", schemaMatches: " + matches);
        });
    }

    /** Register the existing PLC commands against this Line's session manager. */
    public void setSessionManager(SessionManager manager) {
        Objects.requireNonNull(manager, "manager");
        this.sessionManager = manager;
        setSchemaSupplier(manager::getCurrentSchema);
        registerHandler("record-session", (session, message) -> {
            AnalyzerFrontendRequest request = deserializeData(message, AnalyzerFrontendRequest.class);
            if (request == null || request.ip == null || request.ip.trim().isEmpty())
                throw new IllegalArgumentException("record-session requires data.ip");
            manager.toggleRecording(request.ip.trim());
            broadcastCurrentState();
        });
        registerHandler("delete-session", (session, message) -> {
            AnalyzerFrontendRequest request = deserializeData(message, AnalyzerFrontendRequest.class);
            if (request == null || request.ip == null || request.ip.trim().isEmpty())
                throw new IllegalArgumentException("delete-session requires data.ip");
            manager.deleteSession(request.ip.trim());
            broadcastCurrentState();
        });
        registerHandler("peek-item", (session, message) -> {
            PeekItemRequest request = deserializeData(message, PeekItemRequest.class);
            manager.handlePeekItem(request);
        });
        registerHandler("iba-address-book", (session, message) ->
                manager.readAdressBook(deserializeData(message, AnalyzerFrontendRequest.class)));
        registerHandler("iba-update-value", (session, message) -> {
            try {
                AnalyzerUpdateValueRequest request = deserializeData(message, AnalyzerUpdateValueRequest.class);
                request.validate();
                request.parsedValue = request.parseValue();
                manager.handleIbaUpdateValue(request);
            } catch (Exception e) {
                recordSessionException(message, e);
                System.err.println("iba-update-value failed: " + e.getMessage());
            }
        });
        registerHandler("iba-observe-upload", (session, message) -> {
            AnalyzerFrontendRequest request = deserializeData(message, AnalyzerFrontendRequest.class);
            if (request.group == null) throw new IllegalArgumentException("Observe upload requires a group");
            manager.uploadObservingValues(request.ip, request.group.getValues());
        });
        registerHandler("iba-refresh-session", (session, message) ->
                manager.refreshSession(deserializeData(message, AnalyzerFrontendRequest.class)));
        registerHandler("request-data", (client, message) -> {
            DataRequest request = new DataRequest();
            request.type = message.type;
            request.ip = message.ip;
            if (request.ip == null || request.ip.trim().isEmpty()) {
                throw new IllegalArgumentException("request-data requires ip");
            }
            if ("recordings".equals(request.type)) {
                JsonObject response = new JsonObject();
                response.addProperty("identifier", "request-data");
                response.addProperty("type", "request-data");
                response.addProperty("dataType", "recordings");
                response.addProperty("ip", request.ip);
                response.addProperty("clientUUID", message.clientUUID);
                response.add("data", gson.toJsonTree(manager.getRecordedSessions(request.ip)));
                send(client, gson.toJson(response));
                return;
            }
            if (!"session".equals(request.type) && !"observing".equals(request.type) && !"programs".equals(request.type)) {
                throw new IllegalArgumentException("request-data type must be session, observing, programs or recordings");
            }
            djera.session.manager.Session requestedSession = manager.getSession(request.ip);
            if (requestedSession == null) {
                throw new IllegalArgumentException("Unknown PLC session: " + request.ip);
            }
            requestedSession.refresh(false);
            Object snapshot = "programs".equals(request.type)
                    ? requestedSession.programNodes
                    : requestedSession.createWebStatusSnapshot();
            JsonObject response = new JsonObject();
            response.addProperty("identifier", "request-data");
            response.addProperty("type", "request-data");
            response.addProperty("dataType", request.type);
            response.addProperty("ip", request.ip);
            response.addProperty("clientUUID", message.clientUUID);
            if ("programs".equals(request.type)) {
                response.addProperty("addressBookReady", requestedSession.isAddressBookReady());
                response.add("data", gson.toJsonTree(snapshot));
            } else if ("session".equals(request.type)) {
                response.addProperty("encoding", "gzip-base64");
                response.addProperty("data", gzipBase64Snapshot(snapshot));
            } else {
                response.add("data", gson.toJsonTree(((Map<?, ?>) snapshot).get("observingList")));
            }
            send(client, gson.toJson(response));
        });
    }

    /** Encode UTF-8 JSON; clients decode Base64, gunzip, then parse the JSON. */
    static String gzipBase64(String json) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot compress session payload", e);
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    static String gzipBase64Snapshot(Object snapshot) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(bytes), StandardCharsets.UTF_8)) {
            new Gson().toJson(snapshot, writer);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot compress session payload", e);
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private <T> T deserializeData(IncomingMessage message, Class<T> type) {
        WebsocketEnvelope envelope = new WebsocketEnvelope();
        envelope.data = message.data == null ? null : message.data.toString();
        return envelope.deserializeData(gson, type);
    }

    private void dispatchMessage(Session session, String text) {
        IncomingMessage message = null;
        try {
            message = gson.fromJson(text, IncomingMessage.class);
            if (message == null || message.identifier == null || message.identifier.trim().isEmpty()
                    || (!"pong".equals(message.identifier)
                        && (message.clientUUID == null || message.clientUUID.trim().isEmpty()))) {
                System.err.println("WebSocket message requires identifier and clientUUID");
                return;
            }
            BiConsumer<Session, IncomingMessage> handler = handlers.get(message.identifier);
            if (handler != null) {
                handler.accept(session, message);
                if ("iba-connect".equals(message.identifier)) {
                    JsonElement encoding = message.data != null && message.data.isJsonObject()
                            ? message.data.getAsJsonObject().get("actualValuesEncoding") : null;
                    boolean protobuf = encoding != null && encoding.isJsonPrimitive()
                            && encoding.getAsJsonPrimitive().isString()
                            && (ActualValuesEncoder.ENCODING.equals(encoding.getAsString())
                                || ActualValuesEncoder.LEGACY_ENCODING.equals(encoding.getAsString()));
                    session.getUserProperties().put("actualValuesProtobuf", protobuf);
                    session.getUserProperties().put("actualValuesCompact", protobuf
                            && ActualValuesEncoder.ENCODING.equals(encoding.getAsString()));
                }
            } else System.out.println("unknown handler for identifier " + message.identifier);
        } catch (RuntimeException e) {
            recordSessionException(message, e);
            System.err.println("WebSocket message handling failed: " + e.getMessage());
        }
    }

    private void recordSessionException(IncomingMessage message, Exception error) {
        SessionManager manager = sessionManager;
        if (!(error instanceof IllegalArgumentException) || message == null || manager == null) return;
        String ip = message.ip;
        if (!"request-data".equals(message.identifier)) {
            try {
                AnalyzerFrontendRequest request = deserializeData(message, AnalyzerFrontendRequest.class);
                ip = request == null ? null : request.ip;
            } catch (RuntimeException ignored) {
                return;
            }
        }
        if (ip == null || ip.trim().isEmpty()) return;
        djera.session.manager.Session plcSession = manager.getSession(ip.trim());
        if (plcSession != null) plcSession.lastException = error.toString();
    }

    public int getClientCount() { return clients.size(); }
    public boolean isRunning() { return server.isStarted(); }

    public void send(Session client, String message) {
        if (client.isOpen()) client.getAsyncRemote().sendText(message, result -> {
            if (!result.isOK()) System.err.println("WebSocket send failed: " + result.getException());
        });
    }

    private void sendActualValues(Session client, byte[] message) {
        if (client.isOpen()) client.getAsyncRemote().sendBinary(ByteBuffer.wrap(message), result -> {
            if (!result.isOK()) System.err.println("WebSocket send failed: " + result.getException());
        });
    }

    public void broadcast(String message) {
        for (Session client : clients) {
            try { send(client, message); }
            catch (RuntimeException e) { System.err.println("WebSocket send failed: " + e.getMessage()); }
        }
    }

    private void broadcastFuResult(Map<String, Object> result) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("identifier", "fu-snapshot"); envelope.put("data", result);
        broadcast(gson.toJson(envelope));
    }

    private void broadcastFuError(LenzeSnapshot.Request request, String error) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (request != null) {
            result.put("requestId", request.requestId); result.put("ip", request.ip); result.put("profile", request.profile);
        }
        result.put("ok", false); result.put("error", error); result.put("completedAt", System.currentTimeMillis());
        broadcastFuResult(result);
    }

    private void broadcastPing() {
        broadcast("{\"identifier\":\"ping\"}");
    }

    private void broadcastCurrentState() {
        try {
            SessionManager manager = sessionManager;
            if (manager == null || clients.isEmpty()) return;
            Map<String, Object> state = manager.getCurrentState();
            for (Session client : clients) {
                if (!client.isOpen()) continue;
                Map<String, Object> message = new LinkedHashMap<>();
                message.put("identifier", "current-state");
                message.put("data", currentStateForClient(state, client.getUserProperties()));
                send(client, gson.toJson(message));
            }
        } catch (RuntimeException e) {
            System.err.println("current-state broadcast failed: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> currentStateForClient(Map<String, Object> state, Map<String, Object> properties) {
        Map<String, Object> inspections = (Map<String, Object>) properties.computeIfAbsent(
            "sentPackedInspections", key -> new LinkedHashMap<String, Object>());
        synchronized (inspections) {
            Map<String, Object> sessions = (Map<String, Object>) state.get("sessions");
            inspections.keySet().retainAll(sessions.keySet());
            Map<String, Object> filtered = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : sessions.entrySet()) {
                Map<String, Object> session = new LinkedHashMap<>((Map<String, Object>) entry.getValue());
                Object inspection = session.get("packedInspection");
                // Inspections are immutable and replaced on each capture. Send new captures once per client.
                if (inspection == null || inspection == inspections.get(entry.getKey())) session.remove("packedInspection");
                if (inspection != null) inspections.put(entry.getKey(), inspection);
                else inspections.remove(entry.getKey());
                filtered.put(entry.getKey(), session);
            }
            Map<String, Object> result = new LinkedHashMap<>(state);
            result.put("sessions", filtered);
            return result;
        }
    }

    private void broadcastActualValues() {
        try {
            SessionManager manager = sessionManager;
            if (manager == null || clients.isEmpty()) return;
            manager.getActualValues().forEach((ip, values) -> {
                djera.session.manager.Session plc = manager.getSession(ip);
                if (plc == null) return;
                Object revision = Arrays.asList(plc, plc.getActualValuesRevision());
                String json = null;
                byte[] protobuf = null;
                byte[] legacyProtobuf = null;
                for (Session client : clients) {
                    try {
                        if (!client.isOpen()) continue;
                        String revisionKey = "sentActualValues:" + ip;
                        if (revision.equals(client.getUserProperties().get(revisionKey))) continue;
                        if (Boolean.TRUE.equals(client.getUserProperties().get("actualValuesProtobuf"))) {
                            if (Boolean.TRUE.equals(client.getUserProperties().get("actualValuesCompact"))) {
                                if (protobuf == null) protobuf = ActualValuesEncoder.encode(ip, values, true);
                                sendActualValues(client, protobuf);
                            } else {
                                if (legacyProtobuf == null) legacyProtobuf = ActualValuesEncoder.encode(ip, values, false);
                                sendActualValues(client, legacyProtobuf);
                            }
                        } else {
                            if (json == null) {
                                Map<String, Object> payload = new LinkedHashMap<>();
                                payload.put("ip", ip);
                                payload.put("actualValues", values);
                                Map<String, Object> message = new LinkedHashMap<>();
                                message.put("identifier", "actual-values");
                                message.put("data", payload);
                                json = gson.toJson(message);
                            }
                            send(client, json);
                        }
                        client.getUserProperties().put(revisionKey, revision);
                    } catch (RuntimeException e) {
                        System.err.println("actual-values send failed: " + e.getMessage());
                    }
                }
            });
        } catch (RuntimeException e) {
            System.err.println("actual-values broadcast failed: " + e.getMessage());
        }
    }

    @Override
    public void run() {
        try {
            server.start();
            stateBroadcaster.scheduleAtFixedRate(this::broadcastCurrentState, 1, 1, TimeUnit.SECONDS);
            stateBroadcaster.scheduleAtFixedRate(this::broadcastPing, 60, 60, TimeUnit.SECONDS);
            stateBroadcaster.scheduleAtFixedRate(this::broadcastActualValues, 10, 10, TimeUnit.MILLISECONDS);
            System.out.println("WebSocket server listening at " + server.getURI() + "ws");
            server.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            throw new IllegalStateException("WebSocket server failed", e);
        } finally {
            close();
        }
    }

    @Override
    public void close() {
        driveSnapshots.shutdownNow();
        stateBroadcaster.shutdownNow();
        try { server.stop(); }
        catch (Exception e) { System.err.println("WebSocket server stop failed: " + e); }
    }

    public static final class ClientEndpoint extends Endpoint {
        private final WsServer owner;
        ClientEndpoint(WsServer owner) { this.owner = owner; }

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            session.getAsyncRemote().setSendTimeout(5000);
            owner.clients.add(session);
            session.addMessageHandler(new MessageHandler.Whole<String>() {
                @Override
                public void onMessage(String message) {
                    owner.messageHandler.accept(session, message);
                }
            });
        }

        @Override
        public void onClose(Session session, CloseReason reason) { owner.clients.remove(session); }

        @Override
        public void onError(Session session, Throwable error) {
            System.err.println("WebSocket client error: " + error);
            error.printStackTrace(System.err);
        }
    }

	public void setWsMap(WebStatusSnapshot webStatusSnapshot) {
		this.latestSnapshot = webStatusSnapshot;
	}
}
