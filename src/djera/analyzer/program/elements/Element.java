package djera.analyzer.program.elements;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One simulated instruction instance; tick never sends writes to a PLC. */
public abstract class Element {
    public enum Unknown { VALUE }
    public final String instruction;
    public final String title;
    public final String sourceId;
    public final Map<String, Port> inputs = new LinkedHashMap<>();
    public final Map<String, Port> outputs = new LinkedHashMap<>();
    public final Map<String, Port> inOut = new LinkedHashMap<>();
    public final Map<String, Object> temp = new LinkedHashMap<>();
    public final Map<String, Object> constants = new LinkedHashMap<>();
    public final Map<String, String> operandReferences = new LinkedHashMap<>();
    public final Map<String, String> operandAddresses = new LinkedHashMap<>();
    public Object returnValue = Unknown.VALUE;
    protected final Map<String, Object> state = new LinkedHashMap<>();
    private final List<PinDefinition> definitions = new ArrayList<>();
    private String dataType;

    protected Element(String instruction, String title, String sourceId, PinDefinition... pins) {
        this.instruction = instruction;
        this.title = title;
        this.sourceId = sourceId;
        for (PinDefinition pin : pins) define(pin);
    }

    public abstract TickResult tick();
    public abstract boolean isImplemented();

    public final List<PinDefinition> pins() { return Collections.unmodifiableList(definitions); }

    public final void setDataType(String type) {
        dataType = type == null ? null : type.trim().toUpperCase(Locale.ROOT);
    }

    public final void setInput(String name, Object value) { input(name).value = value; }
    public final Object getOutput(String name) { return output(name).value; }

    public final Port define(PinDefinition definition) {
        Port existing = inputs.get(definition.name);
        if (existing == null) existing = outputs.get(definition.name);
        if (existing != null) throw new IllegalArgumentException("Duplicate pin " + definition.name);
        definitions.add(definition);
        Port port = new Port(definition);
        switch (definition.direction) {
            case INPUT: inputs.put(definition.name, port); break;
            case OUTPUT: case RETURN: outputs.put(definition.name, port); break;
            case IN_OUT:
                inputs.put(definition.name, port);
                outputs.put(definition.name, port);
                inOut.put(definition.name, port);
                break;
            default: throw new IllegalArgumentException("Unknown pin direction");
        }
        return port;
    }

    public final void reset() {
        state.clear();
        temp.clear();
        returnValue = Unknown.VALUE;
        outputs.values().forEach(port -> port.value = Unknown.VALUE);
    }

    protected final Port input(String name) {
        Port port = inputs.get(name);
        if (port == null) throw new IllegalArgumentException("Unknown input " + name);
        return port;
    }

    protected final Port output(String name) {
        Port port = outputs.get(name);
        if (port == null) throw new IllegalArgumentException("Unknown output " + name);
        return port;
    }

    protected final Object read(String name) {
        Object value = constants.containsKey(name) ? constants.get(name) : input(name).value;
        if (value == null || value == Unknown.VALUE) throw new MissingInput(name);
        return value;
    }

    protected final boolean bool(String name) {
        Object value = read(name);
        if (!(value instanceof Boolean)) throw new IllegalArgumentException(name + " requires Boolean");
        return (Boolean) value;
    }

    protected final void write(String name, Object value) {
        output(name).value = value;
        returnValue = value;
    }

    protected final String type(String name) {
        Port port = inputs.containsKey(name) ? inputs.get(name) : output(name);
        String type = port.type == null ? dataType : port.type;
        if (type == null || type.isEmpty()) throw new UnsupportedOperationException("Select a concrete PLC type for " + name);
        return type.toUpperCase(Locale.ROOT);
    }

    protected final BigInteger integer(String name) {
        String type = type(name);
        if (!PlcNumbers.isInteger(type)) throw new UnsupportedOperationException("Integer type required for " + name);
        Object value = read(name);
        BigInteger number;
        if (value instanceof BigInteger) number = (BigInteger) value;
        else if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
            number = BigInteger.valueOf(((Number) value).longValue());
        else throw new IllegalArgumentException(name + " requires an integral value");
        PlcNumbers.checkRange(number, type);
        return number;
    }

    protected final double floating(String name) {
        String type = type(name);
        if (!"REAL".equals(type) && !"LREAL".equals(type))
            throw new UnsupportedOperationException("Floating-point type required for " + name);
        Object value = read(name);
        if (!(value instanceof Number)) throw new IllegalArgumentException(name + " requires Number");
        double result = ((Number) value).doubleValue();
        if ("REAL".equals(type)) result = (float) result;
        if (!Double.isFinite(result)) throw new IllegalArgumentException("Non-finite input " + name);
        return result;
    }

    protected final void writeInteger(String name, BigInteger value) {
        PlcNumbers.checkRange(value, type(name));
        write(name, value);
    }

    protected final void writeFloating(String name, double value) {
        String type = type(name);
        if ("REAL".equals(type)) {
            float rounded = (float) value;
            if (!Float.isFinite(rounded)) throw new ArithmeticException("REAL result outside finite range");
            write(name, rounded);
        } else if ("LREAL".equals(type)) {
            if (!Double.isFinite(value)) throw new ArithmeticException("LREAL result outside finite range");
            write(name, value);
        } else throw new UnsupportedOperationException("Floating-point output type required");
    }

    protected final List<String> numberedInputs() {
        List<String> names = new ArrayList<>();
        for (String name : inputs.keySet()) if (name.matches("IN[0-9]+")) names.add(name);
        names.sort((a, b) -> Integer.compare(Integer.parseInt(a.substring(2)), Integer.parseInt(b.substring(2))));
        if (names.size() < 2) throw new IllegalArgumentException("At least two numbered inputs required");
        return names;
    }

    protected final boolean integerOperation(String output, String... arguments) {
        String selected = type(output);
        for (String argument : arguments) {
            if (!selected.equals(type(argument)))
                throw new UnsupportedOperationException("Mixed input/output types require an explicit conversion");
        }
        if (PlcNumbers.isInteger(selected)) return true;
        if ("REAL".equals(selected) || "LREAL".equals(selected)) return false;
        throw new UnsupportedOperationException("Unsupported numeric type " + selected);
    }

    protected final int compareNumbers(String first, String second) {
        if (integerOperation(first, second)) return integer(first).compareTo(integer(second));
        double a = floating(first), b = floating(second);
        return a < b ? -1 : a > b ? 1 : 0;
    }

    protected final TickResult execute(Runnable logic) {
        temp.clear();
        returnValue = Unknown.VALUE;
        try {
            if (inputs.containsKey("EN") && !bool("EN")) {
                if (outputs.containsKey("ENO")) output("ENO").value = false;
                return result(TickResult.Status.DISABLED, "EN is false; output storage retained");
            }
            logic.run();
            if (outputs.containsKey("ENO")) output("ENO").value = true;
            if (outputs.containsKey("RET_VAL")) returnValue = output("RET_VAL").value;
            return result(TickResult.Status.OK, "");
        } catch (MissingInput e) {
            invalidate();
            return result(TickResult.Status.UNKNOWN_INPUT, e.getMessage());
        } catch (UnsupportedOperationException e) {
            invalidate();
            return result(TickResult.Status.UNSUPPORTED, e.getMessage());
        } catch (IllegalArgumentException | ArithmeticException e) {
            invalidate();
            if (outputs.containsKey("ENO")) output("ENO").value = false;
            return result(TickResult.Status.INVALID_INPUT, e.getMessage());
        }
    }

    protected final TickResult unsupported(String reason) {
        return execute(() -> { throw new UnsupportedOperationException(reason); });
    }

    private void invalidate() {
        outputs.values().forEach(port -> port.value = Unknown.VALUE);
        returnValue = Unknown.VALUE;
    }

    private TickResult result(TickResult.Status status, String message) {
        return new TickResult(status, message, returnValue, outputs);
    }

    private static final class MissingInput extends RuntimeException {
        private static final long serialVersionUID = 1L;
        MissingInput(String pin) { super("No known value for " + pin); }
    }
}
