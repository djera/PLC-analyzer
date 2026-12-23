package djera.control.http;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

//import djera.analyzer.models.TraceSignalsRequest;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;
import java.sql.SQLException;
import java.util.Collections;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.Function;
import java.util.concurrent.Semaphore;
import djera.analyzer.drive.LenzeSnapshot;
import djera.analyzer.PingCheck;
import djera.analyzer.PlcIdentitySnapshot;
import djera.analyzer.OsvClient;
import djera.analyzer.ProfinetDiscovery;
import djera.analyzer.SewSmlpIdentity;
import djera.analyzer.SnmpIdentity;
import djera.analyzer.TerminalDiscovery;
import djera.analyzer.TerminalIdentity;
import djera.analyzer.TerminalInfoClient;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.GsonBuilder;
import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import djera.analyzer.models.DataBlock;
import djera.analyzer.models.DBValue;
import djera.session.manager.SignalExplorer;
import javax.servlet.AsyncContext;
import javax.servlet.AsyncEvent;
import javax.servlet.AsyncListener;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;

public final class ApiServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final long MACHINE_DATA_DISCOVERY_WAIT_MILLIS = 110_000L;
    private final Supplier<SessionManager> managerSupplier;
    private final Function<LenzeSnapshot.Request, Map<String, Object>> fuCapture;
    private final Semaphore fuReads = new Semaphore(2);
    private final Gson gson = new GsonBuilder().serializeNulls().create();
    private final Gson dbGson = new GsonBuilder().setPrettyPrinting().create();
    private final Gson machineGson = new GsonBuilder().serializeNulls().setPrettyPrinting()
        .addSerializationExclusionStrategy(new ExclusionStrategy() {
            @Override public boolean shouldSkipField(FieldAttributes field) {
                return field.getDeclaringClass() == DBValue.class && "children".equals(field.getName());
            }
            @Override public boolean shouldSkipClass(Class<?> type) { return false; }
        }).create();

    public ApiServlet(Supplier<SessionManager> managerSupplier) {
        this(managerSupplier, LenzeSnapshot::capture);
    }

    public ApiServlet(Supplier<SessionManager> managerSupplier,
            Function<LenzeSnapshot.Request, Map<String, Object>> fuCapture) {
        this.managerSupplier = managerSupplier;
        this.fuCapture = fuCapture;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        prepareJsonResponse(response);
        if ("/ladder-renderer".equals(request.getPathInfo())) {
            try (InputStream module = ApiServlet.class.getResourceAsStream("/djera/analyzer/program/ladder.generated.js")) {
                if (module == null) { error(response, 503, "Ladder renderer module is not bundled; run generate:ladder and rebuild the core"); return; }
                response.setContentType("application/javascript");
                Reader reader = new InputStreamReader(module, StandardCharsets.UTF_8);
                char[] buffer = new char[8192];
                int count;
                while ((count = reader.read(buffer)) != -1) response.getWriter().write(buffer, 0, count);
            }
            return;
        }
        if ("/fuParameters".equals(request.getPathInfo())) {
            try {
                Map<String, Object> envelope = new LinkedHashMap<>();
                String profile = request.getParameter("profile");
                envelope.put("identifier", "fu-parameters"); envelope.put("profile", profile);
                envelope.put("data", LenzeSnapshot.parameters(profile));
                gson.toJson(envelope, response.getWriter());
            } catch (IllegalArgumentException error) { error(response, 400, error.getMessage()); }
            return;
        }
        if ("/getMachineData".equals(request.getPathInfo())) {
            handleMachineData(request, response);
            return;
        }
        if ("/plcIdentity".equals(request.getPathInfo())) {
            String ip = request.getParameter("ip");
            if (ip == null || ip.trim().isEmpty()) { error(response, 400, "ip is required"); return; }
            String hardwareIdParam = request.getParameter("hardwareId");
            Integer hardwareId = null;
            if (hardwareIdParam != null && !hardwareIdParam.trim().isEmpty()) {
                try {
                    hardwareId = Integer.valueOf(hardwareIdParam.trim());
                } catch (NumberFormatException e) {
                    error(response, 400, "hardwareId must be an integer");
                    return;
                }
            }
            gson.toJson(PlcIdentitySnapshot.read(ip.trim(), hardwareId), response.getWriter());
            return;
        }
        if ("/profinetDiscover".equals(request.getPathInfo())) {
            String ip = request.getParameter("ip");
            String interfaceParam = request.getParameter("interface");
            String interfaceName;
            if (interfaceParam != null && !interfaceParam.trim().isEmpty()) {
                interfaceName = interfaceParam.trim();
            } else if (ip != null && !ip.trim().isEmpty()) {
                try {
                    interfaceName = ProfinetDiscovery.bridgeInterfaceFor(ip.trim());
                } catch (IllegalArgumentException e) {
                    error(response, 400, e.getMessage());
                    return;
                }
            } else {
                error(response, 400, "ip or interface is required");
                return;
            }
            String timeoutParam = request.getParameter("timeout");
            int timeoutSeconds = 5;
            if (timeoutParam != null && !timeoutParam.trim().isEmpty()) {
                try {
                    timeoutSeconds = Integer.parseInt(timeoutParam.trim());
                } catch (NumberFormatException e) {
                    error(response, 400, "timeout must be an integer");
                    return;
                }
            }
            gson.toJson(ProfinetDiscovery.discover(interfaceName, timeoutSeconds), response.getWriter());
            return;
        }
        if ("/snmpIdentity".equals(request.getPathInfo())) {
            String ip = request.getParameter("ip");
            if (ip == null || ip.trim().isEmpty()) { error(response, 400, "ip is required"); return; }
            String community = request.getParameter("community");
            gson.toJson(SnmpIdentity.readSysDescr(ip.trim(), community), response.getWriter());
            return;
        }
        if ("/pingCheck".equals(request.getPathInfo())) {
            String ip = request.getParameter("ip");
            if (ip == null || ip.trim().isEmpty()) { error(response, 400, "ip is required"); return; }
            gson.toJson(PingCheck.check(ip.trim(), 1), response.getWriter());
            return;
        }
        if ("/sewIdentity".equals(request.getPathInfo())) {
            String ip = request.getParameter("ip");
            if (ip == null || ip.trim().isEmpty()) { error(response, 400, "ip is required"); return; }
            gson.toJson(SewSmlpIdentity.read(ip.trim()), response.getWriter());
            return;
        }
        if ("/terminalSweep".equals(request.getPathInfo())) {
            gson.toJson(TerminalDiscovery.sweep(), response.getWriter());
            return;
        }
        if ("/terminalIdentity".equals(request.getPathInfo())) {
            String ip = request.getParameter("ip");
            if (ip == null || ip.trim().isEmpty()) { error(response, 400, "ip is required"); return; }
            gson.toJson(TerminalIdentity.read(ip.trim()), response.getWriter());
            return;
        }
        if ("/terminalDetails".equals(request.getPathInfo())) {
            String ip = request.getParameter("ip");
            String command = request.getParameter("command");
            String modeParam = request.getParameter("mode");
            String mode = modeParam == null ? TerminalInfoClient.MODE_DEFAULT : modeParam.trim();
            if (ip == null || ip.trim().isEmpty()) { error(response, 400, "ip is required"); return; }
            if (!mode.equals(TerminalInfoClient.MODE_DEFAULT) && !mode.equals(TerminalInfoClient.MODE_REFRESH) && !mode.equals(TerminalInfoClient.MODE_CHECK)) {
                error(response, 400, "mode must be refresh or check");
                return;
            }
            if ("os".equals(command)) {
                gson.toJson(TerminalInfoClient.readOs(ip.trim(), mode), response.getWriter());
            } else if ("packages".equals(command)) {
                gson.toJson(TerminalInfoClient.readPackages(ip.trim(), mode), response.getWriter());
            } else {
                error(response, 400, "command must be os or packages");
            }
            return;
        }
        if ("/network".equals(request.getPathInfo())) {
            SessionManager manager = managerSupplier.get();
            if (manager == null) { error(response, 503, "Session manager is not ready"); return; }
            String ip = request.getParameter("ip");
            if (ip == null || ip.trim().isEmpty()) { error(response, 400, "ip is required"); return; }
            Session session = manager.getSession(ip.trim());
            if (session == null) { error(response, 404, "Unknown PLC session"); return; }
            gson.toJson(session.getNetworkData(), response.getWriter());
            return;
        }
        if ("/dumpDeviceAttributes".equals(request.getPathInfo())) {
            SessionManager manager = managerSupplier.get();
            if (manager == null) { error(response, 503, "Session manager is not ready"); return; }
            String ip = request.getParameter("ip");
            String hardwareIdParam = request.getParameter("hardwareId");
            if (ip == null || ip.trim().isEmpty() || hardwareIdParam == null) { error(response, 400, "ip and hardwareId are required"); return; }
            Session session = manager.getSession(ip.trim());
            if (session == null) { error(response, 404, "Unknown PLC session"); return; }
            try {
                gson.toJson(session.dumpDeviceAttributes(Integer.parseInt(hardwareIdParam.trim())), response.getWriter());
            } catch (NumberFormatException e) {
                error(response, 400, "hardwareId must be an integer");
            }
            return;
        }
        if (!"/getSessionList".equals(request.getPathInfo()) && !"/getSignalList".equals(request.getPathInfo()) && !"/getSignalData".equals(request.getPathInfo())) {
            error(response, HttpServletResponse.SC_NOT_FOUND, "Unknown API endpoint");
            return;
        }
        SessionManager manager = managerSupplier.get();
        if (manager == null) {
            error(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Session manager is not ready");
            return;
        }
        if ("/getSignalList".equals(request.getPathInfo()) || "/getSignalData".equals(request.getPathInfo())) {
            String id = request.getParameter("recordingId");
            UUID recordingId;
            try {
                recordingId = UUID.fromString(id == null ? "" : id.trim());
                if (!recordingId.toString().equalsIgnoreCase(id.trim())) throw new IllegalArgumentException();
            } catch (IllegalArgumentException e) {
                error(response, HttpServletResponse.SC_BAD_REQUEST, "recordingId must be a UUID");
                return;
            }
            try {
                Object result;
                if ("/getSignalData".equals(request.getPathInfo())) {
                    long from = Long.parseLong(request.getParameter("from"));
                    long to = Long.parseLong(request.getParameter("to"));
                    String budget = request.getParameter("maxPoints");
                    int maxPoints = budget == null ? 2000 : Integer.parseInt(budget);
                    result = manager.getSignalData(recordingId, request.getParameter("memAddress"), from, to, maxPoints);
                } else {
                    result = "true".equals(request.getParameter("metadataOnly"))
                        ? manager.getSignalMetadata(recordingId) : manager.getSignalList(recordingId);
                }
                response.getWriter().write(gson.toJson(result));
            } catch (IllegalArgumentException e) {
                error(response, HttpServletResponse.SC_BAD_REQUEST, "Invalid recording range, signal or point budget");
            } catch (SQLException e) {
                error(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Recording storage is unavailable");
            }
            return;
        }
        String ip = request.getParameter("ip");
        if (ip != null) {
            ip = ip.trim();
            if (ip.isEmpty()) {
                error(response, HttpServletResponse.SC_BAD_REQUEST, "ip must not be empty");
                return;
            }
        }
        response.getWriter().write(gson.toJson(manager.getRecordedSessions(ip)));
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        prepareJsonResponse(response);
        if ("/fuSnapshot".equals(request.getPathInfo())) {
            handleFuSnapshot(request, response);
            return;
        }
        if ("/packageVulnerabilities".equals(request.getPathInfo())) {
            handlePackageVulnerabilities(request, response);
            return;
        }
        if ("/programCall".equals(request.getPathInfo())) {
            handleProgramCall(request, response);
            return;
        }
        if ("/multiSignalTrace".equals(request.getPathInfo())) {
            handleMultiSignalTrace(request, response);
            return;
        }
        if ("/traceSignal".equals(request.getPathInfo()) || "/exploreSignal".equals(request.getPathInfo())) {
            handleSignal(request, response, "/exploreSignal".equals(request.getPathInfo()));
            return;
        }
//        if ("/traceSignals".equals(request.getPathInfo())) {
//            SessionManager manager = managerSupplier.get();
//            if (manager == null) {
//                error(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Session manager is not ready");
//                return;
//            }
//            try {
//                TraceSignalsRequest payload = gson.fromJson(request.getReader(), TraceSignalsRequest.class);
//                manager.handleTraceSignals(payload);
//                response.setStatus(HttpServletResponse.SC_ACCEPTED);
//                response.getWriter().write("{\"accepted\":true}");
//            } catch (JsonParseException | IllegalArgumentException e) {
//                error(response, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
//            }
//            return;
//        }
        if (!"/getDB".equals(request.getPathInfo())) {
            error(response, HttpServletResponse.SC_NOT_FOUND, "Unknown API endpoint");
            return;
        }

        String ip;
        int dbNumber;
        try {
            JsonObject payload = gson.fromJson(request.getReader(), JsonObject.class);
            if (payload == null || !payload.has("ip") || !payload.get("ip").isJsonPrimitive()
                    || !payload.getAsJsonPrimitive("ip").isString()
                    || !payload.has("DB") || !payload.get("DB").isJsonPrimitive()
                    || !payload.getAsJsonPrimitive("DB").isNumber()) {
                throw new IllegalArgumentException();
            }
            ip = payload.get("ip").getAsString().trim();
            dbNumber = payload.get("DB").getAsBigDecimal().intValueExact();
            if (ip.isEmpty() || dbNumber < 0) throw new IllegalArgumentException();
        } catch (JsonParseException | IllegalArgumentException | ArithmeticException e) {
            error(response, HttpServletResponse.SC_BAD_REQUEST, "Expected JSON with non-empty ip and non-negative integer DB");
            return;
        }

        SessionManager manager = managerSupplier.get();
        if (manager == null) {
            error(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Session manager is not ready");
            return;
        }
        Session session = manager.getSession(ip);
        if (session == null) {
            error(response, HttpServletResponse.SC_NOT_FOUND, "no session running");
            return;
        }
        for (DataBlock block : session.dbList) {
            if (block.dbNumber != dbNumber) continue;
            JsonObject structure = dbGson.toJsonTree(block).getAsJsonObject();
            structure.remove("dbNumber");
            JsonObject result = new JsonObject();
            result.addProperty("plcIP", ip);
            result.addProperty("DBNumber", block.dbNumber);
            structure.entrySet().forEach(entry -> result.add(entry.getKey(), entry.getValue()));
            dbGson.toJson(result, response.getWriter());
            return;
        }
        error(response, HttpServletResponse.SC_NOT_FOUND, "no such DB present");
    }

    private void handleFuSnapshot(HttpServletRequest request, HttpServletResponse response) throws IOException {
        LenzeSnapshot.Request capture;
        try {
            capture = gson.fromJson(request.getReader(), LenzeSnapshot.Request.class);
            if (capture == null) throw new IllegalArgumentException("FU snapshot request is required");
            capture.validate();
        } catch (JsonParseException | IllegalArgumentException failure) {
            error(response, 400, failure.getMessage()); return;
        }
        if (!fuReads.tryAcquire()) {
            error(response, 503, "FU snapshot workers are busy; retry after the current read completes"); return;
        }
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("ip", capture.ip);
            envelope.put("profile", capture.profile);
            envelope.put("data", fuCapture.apply(capture));
            gson.toJson(envelope, response.getWriter());
        } finally { fuReads.release(); }
    }

    private void handlePackageVulnerabilities(HttpServletRequest request, HttpServletResponse response) throws IOException {
        try {
            JsonObject payload = gson.fromJson(request.getReader(), JsonObject.class);
            if (payload == null || !payload.has("packages") || !payload.get("packages").isJsonArray()) {
                throw new IllegalArgumentException("packages array is required");
            }
            String osVersion = payload.has("osVersion") && !payload.get("osVersion").isJsonNull() ? payload.get("osVersion").getAsString() : "24.04";
            List<Map<String, String>> packages = new ArrayList<>();
            for (JsonElement element : payload.getAsJsonArray("packages")) {
                JsonObject obj = element.getAsJsonObject();
                Map<String, String> pkg = new LinkedHashMap<>();
                pkg.put("name", obj.has("name") ? obj.get("name").getAsString() : "");
                pkg.put("version", obj.has("version") ? obj.get("version").getAsString() : "");
                pkg.put("source", obj.has("source") ? obj.get("source").getAsString() : "");
                packages.add(pkg);
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", true);
            body.put("results", OsvClient.checkPackages(packages, osVersion));
            gson.toJson(body, response.getWriter());
        } catch (JsonParseException | IllegalArgumentException | NullPointerException | UnsupportedOperationException e) {
            error(response, 400, "Expected a packages array: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }

    private boolean waitForAddressBook(Session session, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (!session.isAddressBookReady()) {
            if (System.currentTimeMillis() >= deadline) return false;
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    private void handleProgramCall(HttpServletRequest request, HttpServletResponse response) throws IOException {
        SessionManager manager = managerSupplier.get();
        if (manager == null) { error(response, 503, "Session manager is not ready"); return; }
        try {
            JsonObject payload = gson.fromJson(request.getReader(), JsonObject.class);
            if (payload == null || !payload.has("ip") || !payload.has("callPath"))
                throw new IllegalArgumentException("Expected ip and callPath");
            Session session = manager.getSession(payload.get("ip").getAsString().trim());
            if (session == null) { error(response, 404, "No session running for this PLC"); return; }
            JsonObject result = djera.session.manager.ProgramCallContext.open(session, payload.getAsJsonArray("callPath"));
            gson.toJson(result, response.getWriter());
        } catch (JsonParseException | IllegalArgumentException | IllegalStateException | NullPointerException e) {
            error(response, 400, e.getMessage() == null ? "Invalid program call path" : e.getMessage());
        }
    }

    private void handleMachineData(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String ip = request.getParameter("ip");
        String format = request.getParameter("format");
        if (format == null) format = "gzip";
        if (!"gzip".equals(format) && !"raw".equals(format)) {
            error(response, 400, "format must be raw or gzip"); return;
        }
        if (ip == null || ip.trim().isEmpty()) {
            error(response, 400, "ip must not be empty"); return;
        }
        SessionManager manager = managerSupplier.get();
        if (manager == null) { error(response, 503, "Session manager is not ready"); return; }
        String trimmedIp = ip.trim();
        Session session = manager.getSession(trimmedIp);
        if (session == null) {
            session = manager.openSession(trimmedIp, trimmedIp, (short) SessionManager.DEFAULT_IBA_THREAD_TICK, true);
            if (!waitForAddressBook(session, MACHINE_DATA_DISCOVERY_WAIT_MILLIS)) {
                error(response, 503, "PLC session opened for " + trimmedIp + "; address book discovery still running, retry shortly");
                return;
            }
        }
        if (!session.isAddressBookReady()) {
            error(response, 503, "Address book discovery or compilation is not ready for " + trimmedIp + "; retry shortly");
            return;
        }
        Object data = session.getMachineData();
        if ("raw".equals(format)) {
            machineGson.toJson(data, response.getWriter());
        } else {
            response.setHeader("Content-Encoding", "gzip");
            try (OutputStreamWriter writer = new OutputStreamWriter(
                    new GZIPOutputStream(response.getOutputStream()), StandardCharsets.UTF_8)) {
                machineGson.toJson(data, writer);
            }
        }
    }

    private void handleSignal(HttpServletRequest request, HttpServletResponse response, boolean explore) throws IOException {
        SessionManager manager = managerSupplier.get();
        if (manager == null) { error(response, 503, "Session manager is not ready"); return; }
        Session session;
        DBValue value;
        try {
            JsonObject payload = gson.fromJson(request.getReader(), JsonObject.class);
            if (payload == null) throw new IllegalArgumentException();
            JsonElement signal = payload.has("plc_signal") ? payload.get("plc_signal") : payload;
            if (signal.isJsonArray()) {
                if (signal.getAsJsonArray().size() != 1) throw new IllegalArgumentException();
                signal = signal.getAsJsonArray().get(0);
            }
            JsonObject source = signal.getAsJsonObject();
            String ip = source.get("ip").getAsString().trim();
            session = manager.getSession(ip);
            if (session == null) { error(response, 404, "Unknown PLC session"); return; }
            value = resolveSignal(session, source);
            if (value == null) { error(response, 404, "No matching readable signal"); return; }
        } catch (RuntimeException e) {
            error(response, 400, "Expected ip and memAddress, or ip, db, type, offset and bit for one plc_signal"); return;
        }
        CompletableFuture<Object> read;
        try { read = explore ? session.exploreSignal(value) : session.readSignal(value); }
        catch (IllegalArgumentException e) { error(response, 400, e.getMessage()); return; }
        catch (IllegalStateException e) { error(response, 503, e.getMessage()); return; }
        completeSignalRead(request, response, read, explore, null);
    }

    private static final java.util.logging.Logger POLL_LOG = java.util.logging.Logger.getLogger(ApiServlet.class.getName());

    private static final class PollingTiming {
        final String id;
        final long started = System.nanoTime();
        final HttpServletResponse response;
        final AtomicBoolean finished = new AtomicBoolean();
        CompletableFuture<Object> read;
        boolean async;
        long formatStarted;
        PollingTiming(HttpServletRequest request, HttpServletResponse response) {
            String supplied = request.getHeader("X-Request-ID");
            id = supplied != null && supplied.matches("[A-Za-z0-9._-]{1,80}") ? supplied : UUID.randomUUID().toString();
            this.response = response;
            response.setHeader("X-Request-ID", id);
            POLL_LOG.info("poll_start request_id=" + id);
        }
        void finish(String outcome) {
            if (!finished.compareAndSet(false, true)) return;
            Map<String, Object> fields = new LinkedHashMap<>();
            if (read instanceof Session.TimedSignalRead) fields.putAll(((Session.TimedSignalRead) read).timings());
            fields.put("server_ms", (System.nanoTime() - started) / 1e6);
            if (formatStarted != 0) fields.put("format_ms", (System.nanoTime() - formatStarted) / 1e6);
            fields.put("outcome", outcome);
            String json = new Gson().toJson(fields);
            response.setHeader("X-Poll-Timings", json);
            POLL_LOG.info("poll_end request_id=" + id + " timings=" + json);
        }
    }

    private void handleMultiSignalTrace(HttpServletRequest request, HttpServletResponse response) throws IOException {
        PollingTiming timing = new PollingTiming(request, response);
        try { handleMultiSignalTrace(request, response, timing); }
        finally { if (!timing.async) timing.finish("synchronous"); }
    }

    private void handleMultiSignalTrace(HttpServletRequest request, HttpServletResponse response, PollingTiming timing) throws IOException {
        SessionManager manager = managerSupplier.get();
        if (manager == null) { timing.finish("rejected"); error(response, 503, "Session manager is not ready"); return; }
        Session session;
        ArrayList<DBValue> values = new ArrayList<>();
        String namesOption = request.getParameter("names");
        boolean byName = "true".equalsIgnoreCase(namesOption);
        if (namesOption != null && !byName && !"false".equalsIgnoreCase(namesOption)) {
            timing.finish("rejected"); error(response, 400, "names must be true or false"); return;
        }
        Map<String, String> requestedNames = byName ? new LinkedHashMap<>() : null;
        JsonArray signalErrors = new JsonArray();
        try {
            JsonObject payload = gson.fromJson(request.getReader(), JsonObject.class);
            String ip = payload.get("ip").getAsString().trim();
            JsonArray addresses = payload.getAsJsonArray("memAddresses");
            if (ip.isEmpty() || addresses == null || addresses.size() == 0) throw new IllegalArgumentException();
            session = manager.getSession(ip);
            if (session == null) { timing.finish("rejected"); error(response, 404, "Unknown PLC session"); return; }
            Set<String> seen = new LinkedHashSet<>();
            Set<String> requested = new LinkedHashSet<>();
            for (JsonElement entry : addresses) {
                if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString() || entry.getAsString().trim().isEmpty()) {
                    signalError(signalErrors, entry, "Expected a non-empty signal address string"); continue;
                }
                String address = entry.getAsString().trim();
                if (!requested.add(address)) continue;
                DBValue value;
                try {
                    value = byName ? djera.session.manager.SignalNameResolver.resolve(session, address) : session.findSignal(address);
                    if (value == null) { signalError(signalErrors, entry, "Unknown signal: " + address); continue; }
                    Session.validateSignalRead(value, true);
                } catch (IllegalArgumentException error) { signalError(signalErrors, entry, error.getMessage()); continue; }
                if (byName) requestedNames.put(address, value.memAddress);
                if (!seen.add(value.memAddress)) continue;
                values.add(value);
            }
        } catch (RuntimeException e) {
            timing.finish("rejected"); error(response, 400, "Expected ip and a non-empty memAddresses array"); return;
        }
        if (values.isEmpty()) {
            writeSignalBatch(response, session.ip, new JsonObject(), requestedNames, signalErrors, timing); return;
        }
        CompletableFuture<Object> read;
        try { read = session.readSignals(values); }
        catch (IllegalArgumentException e) { timing.finish("rejected"); error(response, 400, e.getMessage()); return; }
        catch (IllegalStateException e) { timing.finish("rejected"); error(response, 503, e.getMessage()); return; }
        timing.read = read;
        timing.async = true;
        long batches = (values.size() + Session.MAX_SIGNAL_REQUESTS - 1L) / Session.MAX_SIGNAL_REQUESTS;
        completeSignalRead(request, response, read, false, session.ip, requestedNames, signalErrors, batches * 10000L, timing);
    }

    private void signalError(JsonArray errors, JsonElement signal, String message) {
        JsonObject entry = new JsonObject(); entry.add("signal", signal.deepCopy()); entry.addProperty("error", message); errors.add(entry);
    }

    private void writeSignalBatch(HttpServletResponse response, String ip, JsonObject readings,
            Map<String, String> requestedNames, JsonArray errors, PollingTiming timing) throws IOException {
        JsonObject body = new JsonObject(); body.addProperty("ip", ip);
        if (requestedNames != null) {
            JsonObject namedReadings = new JsonObject();
            for (Map.Entry<String, String> entry : requestedNames.entrySet())
                namedReadings.add(entry.getKey(), readings.get(entry.getValue()));
            readings = namedReadings;
        }
        for (Map.Entry<String, JsonElement> entry : readings.entrySet()) {
            if (entry.getValue() != null && entry.getValue().isJsonObject()) {
                JsonElement problem = entry.getValue().getAsJsonObject().get("error");
                if (problem != null && !problem.isJsonNull())
                    signalError(errors, new com.google.gson.JsonPrimitive(entry.getKey()), problem.getAsString());
            }
        }
        body.add("readings", readings); body.add("errors", errors);
        String encoded = gson.toJson(body);
        if (timing != null) timing.finish("completed");
        response.getWriter().write(encoded);
    }

    private void completeSignalRead(HttpServletRequest request, HttpServletResponse response,
            CompletableFuture<Object> read, boolean explore, String batchIp) {
        completeSignalRead(request, response, read, explore, batchIp, null, new JsonArray(), explore ? 20000L : 10000L);
    }

    private void completeSignalRead(HttpServletRequest request, HttpServletResponse response,
            CompletableFuture<Object> read, boolean explore, String batchIp, Map<String, String> requestedNames,
            JsonArray signalErrors, long timeoutMillis) {
        completeSignalRead(request, response, read, explore, batchIp, requestedNames, signalErrors, timeoutMillis, null);
    }

    private void completeSignalRead(HttpServletRequest request, HttpServletResponse response,
            CompletableFuture<Object> read, boolean explore, String batchIp, Map<String, String> requestedNames,
            JsonArray signalErrors, long timeoutMillis, PollingTiming timing) {
        AsyncContext async = request.startAsync();
        AtomicBoolean finished = new AtomicBoolean();
        async.setTimeout(timeoutMillis);
        async.addListener(new AsyncListener() {
            public void onTimeout(AsyncEvent event) throws IOException {
                if (finished.compareAndSet(false, true)) {
                    if (timing != null) timing.finish("timeout");
                    read.cancel(false);
                    try { error(response, 504, explore ? "PLC signal snapshot timed out" : "PLC signal read timed out"); } finally { async.complete(); }
                }
            }
            public void onError(AsyncEvent event) { if (timing != null) timing.finish("connection_error"); finished.set(true); read.cancel(false); }
            public void onComplete(AsyncEvent event) { read.cancel(false); }
            public void onStartAsync(AsyncEvent event) { }
        });
        read.whenComplete((result, failure) -> {
            if (!finished.compareAndSet(false, true)) return;
            async.start(() -> {
            try {
                if (failure != null) { if (timing != null) timing.finish("read_failed"); error(response, 503, "PLC signal read failed: " + failure.getMessage()); }
                else if (explore) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> snapshot = (Map<String, Object>) result;
                    gson.toJson(SignalExplorer.render(snapshot), response.getWriter());
                } else if (batchIp != null) {
                    if (timing != null) timing.formatStarted = System.nanoTime();
                    writeSignalBatch(response, batchIp, gson.toJsonTree(result).getAsJsonObject(), requestedNames, signalErrors, timing);
                } else {
                    JsonObject body = new JsonObject();
                    body.add("trace", gson.toJsonTree(result));
                    gson.toJson(body, response.getWriter());
                }
            } catch (IOException ignored) { }
            finally { if (timing != null) timing.finish("response_finished"); async.complete(); }
            });
        });
    }

    private DBValue resolveSignal(Session session, JsonObject source) {
        if (source.has("memAddress")) return session.findSignal(source.get("memAddress").getAsString());
        int db = source.get("db").getAsInt();
        int offset = source.get("offset").getAsInt();
        int bit = source.get("bit").getAsInt();
        DBValue.DBValueType type = DBValue.DBValueType.valueOf(source.get("type").getAsString().toUpperCase(Locale.ROOT));
        if (db < 0 || offset < 0 || bit < 0 || bit > 7) throw new IllegalArgumentException();
        DBValue match = null;
        for (DataBlock block : session.dbList) {
            if (block.dbNumber != db) continue;
            DBValue root = new DBValue(); root.children = block.values;
            for (DBValue member : DBValue.flattenChildren(root)) {
                if (member.type != type || !member.readable) continue;
                String address = "DB" + db + ".DB";
                boolean matches = !member.reportedOffset.isEmpty()
                    ? Long.parseLong(member.reportedOffset) == offset * 8L + bit
                    : type == DBValue.DBValueType.BOOL
                        ? member.offset.equals(address + "X" + offset + "." + bit)
                        : bit == 0 && member.offset.matches(Pattern.quote(address) + "[BWD]" + offset);
                if (!matches) continue;
                DBValue candidate = session.findSignal(member.memAddress);
                if (match != null && match != candidate) throw new IllegalArgumentException("Ambiguous signal");
                match = candidate;
            }
        }
        return match;
    }

    @Override
    protected void doOptions(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        if ("/getMachineData".equals(request.getPathInfo()) || "/ladder-renderer".equals(request.getPathInfo())) {
            prepareJsonResponse(response);
            response.setHeader("Allow", "GET, OPTIONS");
            response.setHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
            response.setHeader("Access-Control-Allow-Headers", "Content-Type");
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        if (!"/getDB".equals(request.getPathInfo()) && !"/traceSignals".equals(request.getPathInfo())
                && !"/traceSignal".equals(request.getPathInfo()) && !"/exploreSignal".equals(request.getPathInfo())
                && !"/programCall".equals(request.getPathInfo())
                && !"/multiSignalTrace".equals(request.getPathInfo())
                && !"/fuSnapshot".equals(request.getPathInfo())
                && !"/packageVulnerabilities".equals(request.getPathInfo())) {
            super.doOptions(request, response);
            return;
        }
        prepareJsonResponse(response);
        response.setHeader("Allow", "POST, OPTIONS");
        response.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
        response.setHeader("Access-Control-Allow-Headers", "Content-Type");
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }

    private void prepareJsonResponse(HttpServletResponse response) {
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Access-Control-Allow-Origin", "*");
    }

    private void error(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.getWriter().write(gson.toJson(Collections.singletonMap("error", message)));
    }
}
