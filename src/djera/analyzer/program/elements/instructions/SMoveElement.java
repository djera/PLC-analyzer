package djera.analyzer.program.elements.instructions;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.TickResult;

/** Siemens string copy with destination-capacity truncation. */
public final class SMoveElement extends Element {
    public SMoveElement() {
        super("S_MOVE", "S_MOVE: Move character string", "",
            new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL"),
            new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL"),
            new PinDefinition("IN", PinDefinition.Direction.INPUT, "STRING"),
            new PinDefinition("OUT", PinDefinition.Direction.OUTPUT, "STRING"));
    }
    public static int capacity(String type) {
        String name = type.trim().toUpperCase(Locale.ROOT);
        Matcher match = Pattern.compile("(W?STRING)(?:\\[([0-9]+)\\])?").matcher(name);
        if (!match.matches()) throw new IllegalArgumentException("S_MOVE requires STRING or WSTRING");
        int maximum = match.group(1).equals("WSTRING") ? 65534 : 254;
        int length = match.group(2) == null ? maximum : Integer.parseInt(match.group(2));
        if (length < 1 || length > maximum) throw new IllegalArgumentException("Invalid string capacity");
        return length;
    }
    @Override public boolean isImplemented() { return true; }
    @Override public TickResult tick() {
        return execute(() -> {
            Object input = read("IN");
            if (!(input instanceof String)) throw new IllegalArgumentException("S_MOVE requires a string input");
            String value = (String) input;
            write("OUT", value.substring(0, Math.min(value.length(), capacity(type("OUT")))));
        });
    }
}
