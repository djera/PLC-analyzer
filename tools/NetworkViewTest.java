import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Paths;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import djera.analyzer.models.HardwareConfiguration;
import djera.analyzer.models.S7CommPlusPacket;
import djera.analyzer.models.S7CommPlusPacket.S7Object;
import djera.analyzer.models.S7CommPlusPacket.Attribute;
import djera.analyzer.models.S7CommPlusPacket.StringValue;
import djera.analyzer.models.S7CommPlusPacket.UIntValue;
import djera.control.http.ApiServlet;
import djera.session.manager.Session;
import djera.session.manager.SessionManager;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

public class NetworkViewTest {
    private static S7Object object(long id, long type, String name, int hw) {
        return new S7Object(id, type, 0, 0).add(new Attribute(233, new StringValue(name)))
            .add(new Attribute(2266, new UIntValue(hw)));
    }
    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && args[0].equals("dump")) {
            S7CommPlusPacket packet = S7CommPlusPacket.parseTcpPayload(Files.readAllBytes(Paths.get(args[1])), error -> { throw error; });
            Map<String, Object> data = HardwareConfiguration.network(packet);
            data.put("ip", args.length > 2 ? args[2] : "10.10.11.10");
            System.out.print(new Gson().toJson(data));
            return;
        }
        S7Object root = object(2, 2496, "HWConfiguration", 0);
        S7Object cpu = object(32, 2131, "Test PLC", 32);
        S7Object x1 = object(64, 2285, "PROFINET X1", 64), x2 = object(72, 2285, "PROFINET X2", 72);
        S7Object system = object(0x88e10101L, 2400, "PROFINET IO-System", 257);
        root.addChild(cpu).addChild(system).addChild(object(200, 2395, "Unassigned drive", 200));
        cpu.addChild(x1).addChild(x2).addChild(object(65, 2386, "X1 P1", 65))
            .addChild(object(66, 2386, "X1 P2", 66)).addChild(object(73, 2386, "X2 P1", 73));
        x1.relations.put(2270L, Arrays.asList(65L, 66L));
        x1.relations.put(2381L, Arrays.asList(system.getRelationId(), 99999L));
        x1.relations.put(4590L, Arrays.asList(0x89440001L));
        x2.relations.put(2270L, Arrays.asList(73L));
        root.addChild(object(0x89440001L, 4585, "PN/IE_1", 0));
        S7Object device = object(100, 2395, "Drive <one>", 100);
        device.addChild(object(101, 2394, "Port 1", 101));
        system.addChild(device); system.relations.put(2270L, Arrays.asList(100L, 99999L));
        S7CommPlusPacket packet = new S7CommPlusPacket(null, null, 0, 0, 0, 0, null, 0, root, new byte[0]);
        packet.rootObject = root;
        Map<String, Object> network = HardwareConfiguration.network(packet);
        JsonObject json = new Gson().toJsonTree(network).getAsJsonObject();
        JsonObject plc = json.getAsJsonArray("controllers").get(0).getAsJsonObject();
        check(plc.getAsJsonArray("interfaces").size() == 2, "both PLC interfaces retained");
        JsonObject first = plc.getAsJsonArray("interfaces").get(0).getAsJsonObject();
        check(first.getAsJsonArray("ports").size() == 2, "P1 and P2 assigned by explicit relation");
        check(first.getAsJsonArray("networks").get(0).getAsJsonObject().get("name").getAsString().equals("PN/IE_1"), "Ethernet network resolved");
        check(first.getAsJsonArray("ioSystems").get(0).getAsJsonObject().getAsJsonArray("devices").size() == 1, "system members deduplicated");
        check(first.getAsJsonArray("ioSystems").get(0).getAsJsonObject().getAsJsonArray("devices").get(0).getAsJsonObject().getAsJsonArray("ports").size() == 1,
            "device port submodules are retained");
        check(plc.getAsJsonArray("interfaces").get(1).getAsJsonObject().getAsJsonArray("ioSystems").size() == 0, "no invented X2 assignment");
        check(json.getAsJsonArray("unassignedDevices").size() == 1, "unassigned devices remain separate");
        check(!new Gson().toJson(network).contains("encodedPayloadHex"), "no raw packet in map");
        check(Boolean.FALSE.equals(HardwareConfiguration.network(null).get("available")), "missing data is explicit");
        Session session = new Session(); session.ip = "test-plc";
        session.rootObject = new S7CommPlusPacket(null, null, 0, 0, 0, 0, null, 0, null, new byte[0]);
        session.rootObject.saveDeviceData(packet, new byte[0], true);
        SessionManager manager = new SessionManager(null); manager.sessions.put(session.ip, session);
        ApiServlet api = new ApiServlet(() -> manager);
        check(get(api, "test-plc", 200).getAsJsonArray("controllers").size() == 1, "API derives map from restored hardware");
        get(api, null, 400); get(api, "missing", 404);
        check(!new Gson().toJson(manager.getCurrentState()).contains("ioSystems"), "network map never added to periodic state");
        System.out.print(new Gson().toJson(session.getNetworkData()));
    }
    private static JsonObject get(ApiServlet api, String ip, int expected) throws Exception {
        StringWriter body = new StringWriter(); int[] status = {200};
        HttpServletRequest request = (HttpServletRequest)Proxy.newProxyInstance(NetworkViewTest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class}, (proxy, method, args) -> {
            if (method.getName().equals("getPathInfo")) return "/network";
            if (method.getName().equals("getParameter")) return ip;
            return null;
        });
        HttpServletResponse response = (HttpServletResponse)Proxy.newProxyInstance(NetworkViewTest.class.getClassLoader(), new Class<?>[]{HttpServletResponse.class}, (proxy, method, args) -> {
            if (method.getName().equals("getWriter")) return new PrintWriter(body);
            if (method.getName().equals("setStatus")) status[0] = (Integer)args[0];
            return null;
        });
        Method get = ApiServlet.class.getDeclaredMethod("doGet", HttpServletRequest.class, HttpServletResponse.class);
        get.setAccessible(true); get.invoke(api, request, response);
        check(status[0] == expected, "HTTP status " + expected);
        return JsonParser.parseString(body.toString()).getAsJsonObject();
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
