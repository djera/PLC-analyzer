package djera.control.ws;

import com.google.gson.Gson;
import java.util.LinkedHashMap;
import java.util.Map;
import djera.analyzer.models.DBValue;
import djera.session.manager.Session;

public class IdleBandwidthSmokeTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        Map<String, Object> inspection = new LinkedHashMap<>();
        inspection.put("payloadHex", "00 ".repeat(50000));
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("packedInspection", inspection);
        session.put("connected", true);
        Map<String, Object> sessions = new LinkedHashMap<>();
        sessions.put("10.0.0.1", session);
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("sessions", sessions);
        Map<String, Object> client = new LinkedHashMap<>();
        Gson gson = new Gson();
        String first = gson.toJson(WsServer.currentStateForClient(state, client));
        String second = gson.toJson(WsServer.currentStateForClient(state, client));
        if (first.length() < 150000 || second.length() > 200) throw new AssertionError("Inspection repeated");
        if (!session.containsKey("packedInspection")) throw new AssertionError("Source mutated");
        if (!gson.toJson(WsServer.currentStateForClient(state, new LinkedHashMap<>())).equals(first))
            throw new AssertionError("New client missed inspection");
        session.put("packedInspection", new LinkedHashMap<>(inspection));
        if (gson.toJson(WsServer.currentStateForClient(state, client)).length() < 150000)
            throw new AssertionError("New capture omitted");
        Session plc = new Session();
        DBValue value = new DBValue(); value.memAddress = "test"; value.actualValue = "1";
        long before = plc.getActualValuesRevision();
        plc.updateObservingValue(value);
        if (plc.getActualValuesRevision() != before + 1) throw new AssertionError("Missing reading revision");
        plc.updateObservingValue(value);
        if (plc.getActualValuesRevision() != before + 2) throw new AssertionError("Fresh same-value reading omitted");
        System.out.println("Idle bandwidth checks passed: repeated state " + first.length() + " -> " + second.length() + " bytes");
    }
}
