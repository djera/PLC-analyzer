package djera.control.http;

//import djera.analyzer.models.TraceSignalsRequest;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Collections;
import java.util.UUID;
import java.util.function.Supplier;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import djera.analyzer.helpers.ProgramCrossReference;
import djera.analyzer.models.DataBlock;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;

public final class ApiServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private final Supplier<SessionManager> managerSupplier;
    private final Gson gson = new GsonBuilder().serializeNulls().create();
    private final Gson dbGson = new GsonBuilder().setPrettyPrinting().create();

    public ApiServlet(Supplier<SessionManager> managerSupplier) {
        this.managerSupplier = managerSupplier;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        prepareJsonResponse(response);
        if (!"/getSessionList".equals(request.getPathInfo()) && !"/getSignalList".equals(request.getPathInfo())
                && !"/getSignalData".equals(request.getPathInfo()) && !"/trace".equals(request.getPathInfo())) {
            error(response, HttpServletResponse.SC_NOT_FOUND, "Unknown API endpoint");
            return;
        }
        SessionManager manager = managerSupplier.get();
        if (manager == null) {
            error(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Session manager is not ready");
            return;
        }
        if ("/trace".equals(request.getPathInfo())) {
            handleTrace(request, response, manager);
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

    /** GET /api/trace?ip=&db=&offset=&bit= - traces a signal (DB/offset/bit) through Call chains
     * into the ladder logic that uses it, as readable text. Reuses the same already-connected,
     * continuously-refreshed PLC session the WebSocket API uses - callable server-to-server
     * (e.g. from the support-chat backend) without a browser in the loop. */
    private void handleTrace(HttpServletRequest request, HttpServletResponse response, SessionManager manager)
            throws IOException {
        String ip = request.getParameter("ip");
        String dbParam = request.getParameter("db");
        String offsetParam = request.getParameter("offset");
        String bitParam = request.getParameter("bit");
        if (ip == null || ip.trim().isEmpty() || dbParam == null || offsetParam == null) {
            error(response, HttpServletResponse.SC_BAD_REQUEST, "ip, db and offset are required");
            return;
        }
        int db;
        long offset;
        Integer bit = null;
        try {
            db = Integer.parseInt(dbParam.trim());
            offset = Long.parseLong(offsetParam.trim());
            if (bitParam != null && !bitParam.trim().isEmpty()) bit = Integer.parseInt(bitParam.trim());
        } catch (NumberFormatException e) {
            error(response, HttpServletResponse.SC_BAD_REQUEST, "db, offset and bit must be integers");
            return;
        }
        Session session = manager.getSession(ip.trim());
        if (session == null) {
            error(response, HttpServletResponse.SC_NOT_FOUND, "no session running for " + ip.trim());
            return;
        }
        session.refresh(false);
        ProgramCrossReference.Target target = new ProgramCrossReference.Target(db, offset, bit);
        String trace = ProgramCrossReference.describeSignalReferences(session.programNodes, target);
        JsonObject result = new JsonObject();
        result.addProperty("ip", ip.trim());
        result.addProperty("db", db);
        result.addProperty("offset", offset);
        if (bit != null) result.addProperty("bit", bit);
        result.addProperty("trace", trace);
        response.getWriter().write(gson.toJson(result));
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        prepareJsonResponse(response);
        if ("/traceSignal".equals(request.getPathInfo())) {
            JsonArray traces = new JsonArray();
            try {
                JsonObject payload = gson.fromJson(request.getReader(), JsonObject.class);
                if (payload == null || !payload.has("plc_signal") || !payload.get("plc_signal").isJsonArray()) {
                    throw new IllegalArgumentException();
                }
                for (JsonElement signal : payload.getAsJsonArray("plc_signal")) {
                    if (!signal.isJsonObject()) throw new IllegalArgumentException();
                    JsonObject entry = new JsonObject();
                    JsonObject source = signal.getAsJsonObject();
                    for (String field : new String[] { "ip", "db", "type", "offset", "bit" }) {
                        if (!source.has(field) || source.get(field).isJsonNull()) throw new IllegalArgumentException();
                        entry.add(field, source.get(field));
                    }
                    entry.addProperty("value", false);
                    entry.addProperty("status", "ok");
                    traces.add(entry);
                }
            } catch (JsonParseException | IllegalArgumentException e) {
                error(response, HttpServletResponse.SC_BAD_REQUEST, "Expected plc_signal array with ip, db, type, offset and bit in each object");
                return;
            }
            JsonObject result = new JsonObject();
            result.add("trace", traces);
            gson.toJson(result, response.getWriter());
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

    @Override
    protected void doOptions(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        if (!"/getDB".equals(request.getPathInfo()) && !"/traceSignals".equals(request.getPathInfo())
                && !"/traceSignal".equals(request.getPathInfo())) {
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
