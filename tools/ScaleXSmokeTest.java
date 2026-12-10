import java.nio.file.Files;
import java.nio.file.Path;
import com.google.gson.*;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.program.LadderRenderer;
import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.ProgramElementFactory;
import djera.analyzer.program.elements.TickResult;

public final class ScaleXSmokeTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static Element instance(String source, String destination) {
        ProgramNode.Element node = new ProgramNode.Element(); node.gate = "Scale";
        node.templateValues.put("SrcType", source); node.templateValues.put("DestType", destination);
        Element element = ProgramElementFactory.create(node); element.setInput("EN", true); return element;
    }
    public static void main(String[] args) throws Exception {
        JsonArray cases = JsonParser.parseString(Files.readString(Path.of("electron/tests/fixtures/scale-x-cases.json"))).getAsJsonArray();
        for (JsonElement entry : cases) {
            JsonObject example = entry.getAsJsonObject(), values = example.getAsJsonObject("values");
            String source = example.get("source").getAsString(), destination = example.get("type").getAsString();
            JsonObject calculated = LadderRenderer.calculateScale(values, source, destination);
            check(calculated.get("status").equals(example.get("status")), "Expected scale status: " + example + " -> " + calculated);
            if (example.has("expected")) check(calculated.get("value").equals(example.get("expected")), "Expected scale result: " + example + " -> " + calculated);
            Element runtime = instance(source, destination);
            for (String pin : new String[] {"MIN", "VALUE", "MAX"}) {
                JsonElement input = values.get(pin.toLowerCase(java.util.Locale.ROOT));
                if (input != null && !input.getAsString().equals("UNKNOWN")) runtime.setInput(pin, input.getAsString());
            }
            TickResult tick = runtime.tick();
            if (example.get("status").getAsString().equals("OK")) {
                check(tick.status == TickResult.Status.OK && Boolean.TRUE.equals(runtime.getOutput("ENO")), "Runtime succeeds: " + tick.message);
                Object out = runtime.getOutput("OUT");
                check(out instanceof Number && Double.compare(((Number)out).doubleValue(), calculated.get("value").getAsDouble()) == 0, "Runtime and portable calculation agree");
                if (!destination.equalsIgnoreCase("Real") && !destination.equalsIgnoreCase("LReal"))
                    check(out.toString().equals(calculated.get("value").getAsString()), "Integer output retains all bits");
            } else {
                check(tick.status != TickResult.Status.OK && runtime.getOutput("OUT") == Element.Unknown.VALUE, "Invalid or unavailable input cannot produce an established output");
                if (example.get("status").getAsString().equals("ERROR")) check(Boolean.FALSE.equals(runtime.getOutput("ENO")), "Invalid input lowers ENO");
            }
            example.add("result", calculated);
        }
        Element disabled = instance("Real", "Int");
        disabled.setInput("MIN", 10); disabled.setInput("VALUE", 0.5f); disabled.setInput("MAX", 30);
        check(disabled.tick().status == TickResult.Status.OK, "Initial runtime value");
        Object previous = disabled.getOutput("OUT"); disabled.setInput("EN", false); disabled.setInput("VALUE", Element.Unknown.VALUE);
        check(disabled.tick().status == TickResult.Status.DISABLED && disabled.getOutput("OUT").equals(previous)
            && Boolean.FALSE.equals(disabled.getOutput("ENO")), "Disabled SCALE_X retains output and lowers ENO");
        disabled.setInput("EN", Element.Unknown.VALUE);
        check(disabled.tick().status == TickResult.Status.UNKNOWN_INPUT && disabled.getOutput("OUT") == Element.Unknown.VALUE, "Unknown enable remains unknown");
        Element mixed = instance("Real", "Int"); mixed.inputs.get("MIN").type = "Real";
        check(mixed.tick().status == TickResult.Status.UNSUPPORTED, "Mixed MIN/MAX/OUT types are not silently converted");
        System.out.print(new Gson().toJson(cases));
    }
}
