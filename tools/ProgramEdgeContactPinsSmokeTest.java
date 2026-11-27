package djera.analyzer.models;

import java.nio.file.*;
import java.util.*;
import java.lang.reflect.Method;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.google.gson.Gson;
import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.models.ProgramNode.*;

/** Edge contacts must retain rung power and separate signal/edge-memory operands. */
public final class ProgramEdgeContactPinsSmokeTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private static ObjectNode pin(String id, String name) {
        ObjectNode p = JSON.createObjectNode(); p.put("@UId", id); p.put("@PinName", name); return p;
    }
    private static void wire(ArrayNode wires, String id, String from, String fromPin, String to, String toPin) {
        ObjectNode w = wires.addObject(); w.put("@UId", id);
        ArrayNode pins = w.putArray("PCon");
        if (from == null) w.put("Powerrail", ""); else pins.add(pin(from, fromPin));
        pins.add(pin(to, toPin));
    }
    private static void fixture(String gate, String input, boolean series) {
        ObjectNode doc = JSON.createObjectNode();
        ObjectNode net = doc.putObject("Network"); net.put("@Lang", "LAD_CLASSIC"); net.put("@NetPos", "1");
        ObjectNode diagram = net.putObject("FlgNet"), parts = diagram.putObject("Parts");
        ArrayNode elements = parts.putArray("Part");
        if (series) elements.addObject().put("@Gate", "Contact").put("@UId", "before");
        elements.addObject().put("@Gate", gate).put("@UId", "edge");
        elements.addObject().put("@Gate", "SCoil").put("@UId", "coil");
        ArrayNode operands = parts.putArray("ORef");
        ArrayNode symbols = doc.putObject("IdentContainer").putArray("Ident");
        for (String id : Arrays.asList("signal", "memory")) {
            ObjectNode a = operands.addObject(); a.put("@UId", id); a.put("@RefId", id);
            symbols.addObject().put("@RefId", id).put("@Name", id).put("@Scope", "Local");
        }
        ArrayNode wires = diagram.putObject("Wires").putArray("Wire");
        if (series) wire(wires, "rail", null, "out", "before", "in");
        wire(wires, "input", series ? "before" : null, "out", "edge", input);
        wire(wires, "output", "edge", "out", "coil", "in");
        for (String id : Arrays.asList("signal", "memory")) {
            ObjectNode w = wires.addObject(); w.put("@UId", id);
            w.set("PCon", pin("edge", id.equals("signal") ? "operand" : "bit"));
            w.putObject("OCon").put("@UId", id);
        }
        ProgramNode p = ProgramNodeParser.parse(Collections.singletonList(doc), "edge test", 73, 73);
        for (int pass = 0; pass < 2; pass++) {
            ProgramNodeParser.resolveCalls(Collections.singletonList(p));
            Network n = p.networks.get(0); Element edge = n.elements.get("edge");
            check(edge.incoming.size() == 1 && edge.incoming.get(0).toPin.equals("in"), "edge power input: " + gate + "/" + input + " " + new Gson().toJson(edge));
            check(edge.operandRefs.containsKey("<Operand1>") && edge.operandRefs.containsKey("<Operand2>"), "preserve both operands");
            check("signal".equals(edge.operandRefs.get("<Operand1>")) && "memory".equals(edge.operandRefs.get("<Operand2>")), "signal and edge memory not swapped");
            check(n.executionOrder.equals(series ? Arrays.asList("$power", "before", "edge", "coil") : Arrays.asList("$power", "edge", "coil")), "complete ordered chain");
            check(n.issues.stream().noneMatch(x -> x.startsWith("Execution order incomplete")), "no order warning");
        }
    }
    private static void exported(String file) throws Exception {
        ProgramNode p = new Gson().fromJson(Files.readString(Paths.get(file)), ProgramNode.class);
        // Reapply the production pin configuration to saved export, then reconnect its original wires.
        Method configure = ProgramNodeParser.class.getDeclaredMethod("configurePins", Element.class);
        configure.setAccessible(true);
        for (Network n : p.networks) {
            n.issues.removeIf(x -> x.startsWith("Execution order incomplete"));
            for (Element e : n.elements.values()) configure.invoke(null, e);
        }
        ProgramNodeParser.resolveCalls(Collections.singletonList(p));
        for (int pos : Arrays.asList(5, 6)) {
            Network n = p.networks.stream().filter(x -> x.position == pos).findFirst().get();
            check(n.executionOrder.size() == n.elements.size(), "FC73 network " + pos + " complete");
            check(new HashSet<>(n.executionOrder).size() == n.elements.size(), "unique order");
            check(n.issues.stream().noneMatch(x -> x.startsWith("Execution order incomplete")), "FC73 order warning");
            check(n.executionOrder.contains(pos == 5 ? "22" : "29"), "previously missing writer included");
            System.out.println("FC73 network " + pos + ": " + n.executionOrder.size() + "/" + n.elements.size() + " ordered; " + n.executionOrder);
        }
    }
    public static void main(String[] args) throws Exception {
        for (String gate : Arrays.asList("PContact", "NContact"))
            for (String pin : Arrays.asList("pre", "PRE", "in"))
                for (boolean series : Arrays.asList(false, true)) fixture(gate, pin, series);
        if (args.length > 0) exported(args[0]);
        System.out.println("12 edge-contact pin fixtures passed, including repeat connection resolution.");
    }
}
