package djera.control.http;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Collections;
import java.util.UUID;
import java.util.function.Supplier;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import djera.session.manager.SessionManager;

public final class ApiServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private final Supplier<SessionManager> managerSupplier;
    private final Gson gson = new GsonBuilder().serializeNulls().create();

    public ApiServlet(Supplier<SessionManager> managerSupplier) {
        this.managerSupplier = managerSupplier;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Access-Control-Allow-Origin", "*");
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

    private void error(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.getWriter().write(gson.toJson(Collections.singletonMap("error", message)));
    }
}
