package djera.analyzer.program;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import djera.analyzer.program.elements.instructions.SMoveElement;

import com.google.gson.*;

/** Portable rendering methods are also emitted as JavaScript by generate-ladder.mjs. */
public final class LadderRenderer {
    private LadderRenderer() { }

    private static JsonObject object() { return new JsonObject(); }
    private static JsonObject copy(JsonObject value) { return value.deepCopy(); }
    private static JsonObject object(JsonElement value) { return value != null && value.isJsonObject() ? value.getAsJsonObject() : object(); }
    private static JsonArray array() { return new JsonArray(); }
    private static JsonObject child(JsonObject value, String key) { return object(value.get(key)); }
    private static JsonArray list(JsonObject value, String key) { JsonElement v = value.get(key); return v != null && v.isJsonArray() ? v.getAsJsonArray() : array(); }
    private static String text(JsonObject value, String key) { JsonElement v = value.get(key); return v == null || v.isJsonNull() ? "" : v.getAsString(); }
    private static double number(JsonObject value, String key) { JsonElement v = value.get(key); return v == null || v.isJsonNull() ? 0 : v.getAsDouble(); }
    private static boolean flag(JsonObject value, String key) { JsonElement v = value.get(key); return v != null && !v.isJsonNull() && v.getAsBoolean(); }
    private static boolean has(JsonObject value, String key) { return value.has(key) && !value.get(key).isJsonNull(); }
    private static String[] keys(JsonObject value) {
        List<String> result = new ArrayList<>(value.keySet());
        result.sort((a, b) -> {
            long ai = propertyIndex(a), bi = propertyIndex(b);
            return ai < 0 ? bi < 0 ? 0 : 1 : bi < 0 ? -1 : Long.compare(ai, bi);
        });
        return result.toArray(new String[0]);
    }
    private static long propertyIndex(String value) {
        try { long n = Long.parseLong(value); return n >= 0 && n < 4294967295L && Long.toString(n).equals(value) ? n : -1; }
        catch (NumberFormatException e) { return -1; }
    }
    private static int length(JsonArray value) { return value.size(); }
    private static String string(JsonElement value) { return value.getAsString(); }
    private static boolean contains(JsonArray value, String item) { for (JsonElement v : value) if (item.equals(v.getAsString())) return true; return false; }
    private static void add(JsonArray value, String item) { value.add(item); }
    private static void add(JsonArray value, JsonElement item) { value.add(item); }
    private static void put(JsonObject value, String key, String item) { value.addProperty(key, item); }
    private static void put(JsonObject value, String key, double item) { value.addProperty(key, item); }
    private static void put(JsonObject value, String key, boolean item) { value.addProperty(key, item); }
    private static void put(JsonObject value, String key, JsonElement item) { value.add(key, item); }
    private static boolean eq(String a, String b) { return a.equals(b); }
    private static String normalized(String value) { return value.trim().toLowerCase(Locale.ROOT); }
    private static String numeric(double value) { return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }
    private static String escape(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;"); }
    private static int stringLength(String value) { return value.length(); }
    private static String slice(String value, int from, int to) { return value.substring(from, Math.min(to, value.length())); }
    private static int lastDot(String value) { return value.lastIndexOf('.', 30); }
    private static String pinName(String value) { return normalized(value).replace("<", "").replace(">", "").replace("/", ""); }
    private static String[] parts(String value, String delimiter) { return value.split(Pattern.quote(delimiter), -1); }
    private static String join(JsonArray values, String delimiter) { List<String> result = new ArrayList<>(); for (JsonElement value : values) result.add(value.getAsString()); return String.join(delimiter, result); }
    private static double measure(String value, double size) { return Math.ceil(value.length() * size * 0.6); }
    private static String comparison(String value) { return value.matches("(?i)^CMP\\s+.+") ? value.replaceFirst("(?i)^CMP\\s+", "") : ""; }
    private static String visible(String value) { return value.replaceAll(" \\[[^\\]]+\\](?= · |$)", ""); }
    private static String head(String value) { return parts(value, " · ")[0]; }
    private static String[] byX(JsonArray ids, JsonObject positions) { List<String> result = new ArrayList<>(); for (JsonElement id : ids) if (positions.has(id.getAsString())) result.add(id.getAsString()); result.sort(Comparator.comparingDouble(id -> number(child(positions, id), "x"))); return result.toArray(new String[0]); }
    private static double floating(String value, boolean real) {
        String raw = value.trim().replaceFirst("(?i)^(REAL|LREAL)#", "");
        if (!raw.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")) return Double.NaN;
        try { double result = Double.parseDouble(raw); if (real) result = (float) result; return Double.isFinite(result) ? result : Double.NaN; }
        catch (NumberFormatException e) { return Double.NaN; }
    }
    private static boolean finite(double value) { return Double.isFinite(value); }
    private static int position(JsonObject state) { return (int) number(state, "position"); }
    private static String character(String text, int offset) { return offset >= text.length() ? "" : text.substring(offset, offset + 1); }
    private static boolean digit(String value) { return value.matches("[0-9]"); }
    private static boolean letter(String value) { return value.matches("[A-Za-z_]"); }
    private static double fail(String message) { throw new IllegalArgumentException(message); }
    private static String errorMessage(RuntimeException error) { return error.getMessage() == null ? "Invalid calculation" : error.getMessage(); }
    private static double roundValue(double value, boolean real) { return real ? (double) (float) value : value; }
    private static String roundedInteger(double value) { return new BigDecimal(Math.rint(value)).toBigIntegerExact().toString(); }
    private static String scaleDecimal(double value) { return numeric(value); }
    private static BigInteger bitString(String value, int width) {
        String raw = value.trim().replace("_", "").toUpperCase(Locale.ROOT).replaceFirst("^(BOOL|BYTE|WORD|DWORD|LWORD|B|W|DW|LW)#", "");
        if ("TRUE".equals(raw)) raw = "1"; else if ("FALSE".equals(raw)) raw = "0";
        int radix = 10;
        if (raw.startsWith("16#")) { radix = 16; raw = raw.substring(3); }
        else if (raw.startsWith("8#")) { radix = 8; raw = raw.substring(2); }
        else if (raw.startsWith("2#")) { radix = 2; raw = raw.substring(2); }
        else if (raw.startsWith("0X")) { radix = 16; raw = raw.substring(2); }
        if (raw.isEmpty() || !raw.matches(radix == 16 ? "[0-9A-F]+" : radix == 8 ? "[0-7]+" : radix == 2 ? "[01]+" : "[0-9]+")) throw new IllegalArgumentException("Invalid bit-string operand");
        BigInteger result = new BigInteger(raw, radix);
        if (result.bitLength() > width) throw new IllegalArgumentException("Operand outside selected type range");
        return result;
    }
    private static String orBits(String first, String second, double width) { return bitString(first, (int) width).or(bitString(second, (int) width)).toString(); }
    private static JsonArray orderedNetworks(JsonObject program) {
        List<JsonElement> networks = new ArrayList<>();
        for (JsonElement entry : list(program, "networks")) networks.add(entry);
        networks.sort(Comparator.comparingDouble(entry -> number(object(entry), "position")));
        JsonArray result = array(); for (JsonElement entry : networks) result.add(entry); return result;
    }
    private static String integerOperation(String operation, JsonArray values, String type) {
        String name = normalized(type);
        int width = name.equals("sint") || name.equals("usint") ? 8 : name.equals("int") || name.equals("uint") ? 16
            : name.equals("dint") || name.equals("udint") ? 32 : name.equals("lint") || name.equals("ulint") ? 64 : 0;
        if (width == 0) throw new IllegalArgumentException("Unsupported integer type: " + type);
        boolean unsigned = name.startsWith("u");
        BigInteger minimum = unsigned ? BigInteger.ZERO : BigInteger.ONE.shiftLeft(width - 1).negate();
        BigInteger maximum = BigInteger.ONE.shiftLeft(unsigned ? width : width - 1).subtract(BigInteger.ONE);
        List<BigInteger> operands = new ArrayList<>();
        for (JsonElement value : values) {
            String raw = value.getAsString().trim().replaceFirst("(?i)^(SINT|USINT|INT|UINT|DINT|UDINT|LINT|ULINT)#", "");
            if (!raw.matches("[+-]?[0-9]+")) throw new IllegalArgumentException("Integer operand unavailable");
            BigInteger parsed = new BigInteger(raw);
            if (parsed.compareTo(minimum) < 0 || parsed.compareTo(maximum) > 0) throw new IllegalArgumentException("Integer operand outside " + type + " range");
            operands.add(parsed);
        }
        BigInteger result = operands.get(0);
        if (operation.equals("INC")) result = result.add(BigInteger.ONE);
        else if (operation.equals("DEC")) result = result.subtract(BigInteger.ONE);
        else if (operation.equals("ABS")) result = result.abs();
        else for (int index = 1; index < operands.size(); index++) {
            BigInteger next = operands.get(index);
            if (operation.equals("ADD")) result = result.add(next);
            else if (operation.equals("SUB")) result = result.subtract(next);
            else if (operation.equals("MUL")) result = result.multiply(next);
            else if (operation.equals("DIV")) {
                if (next.signum() == 0) throw new IllegalArgumentException("Division by zero");
                result = result.divide(next);
            }
        }
        if (result.compareTo(minimum) < 0 || result.compareTo(maximum) > 0) throw new IllegalArgumentException("Integer result outside " + type + " range");
        return result.toString();
    }
    private static String integerComparison(String first, String second, String operator, String type) {
        JsonArray values = array(); values.add(first); BigInteger left = new BigInteger(integerOperation("ADD", values, type));
        values = array(); values.add(second); BigInteger right = new BigInteger(integerOperation("ADD", values, type));
        int compared = left.compareTo(right);
        boolean result = operator.equals("==") ? compared == 0 : operator.equals("<>") ? compared != 0
            : operator.equals(">") ? compared > 0 : operator.equals(">=") ? compared >= 0 : operator.equals("<=") ? compared <= 0 : compared < 0;
        return result ? "ON" : "OFF";
    }
    private static boolean localToken(String value, String name) {
        return Pattern.compile(Pattern.quote(name) + "(?![A-Za-z0-9_])").matcher(value).find();
    }
    private static String replaceLocalToken(String value, String name, String replacement) {
        return value.replaceAll(Pattern.quote(name) + "(?![A-Za-z0-9_])", Matcher.quoteReplacement(replacement));
    }

    private static int stringCapacity(String type) { return SMoveElement.capacity(type); }

    private static String shiftRight(String value, String positions, String type) {
        String name = normalized(type);
        int width = name.equals("byte") || name.equals("sint") || name.equals("usint") ? 8
            : name.equals("word") || name.equals("int") || name.equals("uint") ? 16
            : name.equals("dword") || name.equals("dint") || name.equals("udint") ? 32
            : name.equals("lword") || name.equals("lint") || name.equals("ulint") ? 64 : 0;
        if (width == 0) throw new IllegalArgumentException("Unsupported SHR type: " + type);
        String raw = positions.trim().replace("_", "").replaceFirst("(?i)^(USINT|UINT|UDINT|ULINT)#", "");
        if (!raw.matches("[+]?[0-9]+")) throw new IllegalArgumentException("SHR requires a nonnegative shift count");
        BigInteger count = new BigInteger(raw);
        if (count.bitLength() > 64) throw new IllegalArgumentException("SHR count outside ULINT range");
        int distance = count.min(BigInteger.valueOf(width)).intValue();
        BigInteger input;
        if (name.equals("byte") || name.equals("word") || name.equals("dword") || name.equals("lword")) input = bitString(value, width);
        else { JsonArray operands = array(); operands.add(value); input = new BigInteger(integerOperation("ADD", operands, name)); }
        return input.shiftRight(distance).toString();
    }

    // @js-begin
    public static boolean assignmentInstruction(String instruction) {
        return eq(instruction, "SHR") || eq(instruction, "S_MOVE") || eq(instruction, "MOVE") || eq(instruction, "ADD") || eq(instruction, "SUB") || eq(instruction, "MUL")
            || eq(instruction, "DIV") || eq(instruction, "ABS") || eq(instruction, "FLOOR") || eq(instruction, "INC") || eq(instruction, "DEC")
            || eq(instruction, "LIMIT") || eq(instruction, "SCALE_X");
    }

    public static double scaleNumber(String value, boolean real) {
        double result = floating(value, real);
        if (!finite(result)) fail("SCALE_X input/result is not finite");
        if (result != 0 && Math.abs(result) < (real ? 1.1754943508222875e-38 : 2.2250738585072014e-308)) fail("SCALE_X number outside normalized floating-point range");
        return result;
    }

    public static JsonObject calculateScale(JsonObject values, String sourceType, String destinationType) {
        JsonObject result = object(); String source = normalized(sourceType); String destination = normalized(destinationType);
        try {
            for (String pin : parts("min|value|max", "|"))
                if (!has(values, pin) || eq(text(values, pin), "") || eq(normalized(text(values, pin)), "unknown")) fail("SCALE_X input is unavailable: " + pin);
            if (!eq(source, "real") && !eq(source, "lreal")) fail("SCALE_X source type is unavailable or unsupported");
            if (eq(destination, "")) fail("SCALE_X destination type is unavailable");
            boolean integer = !eq(destination, "real") && !eq(destination, "lreal");
            String lower = text(values, "min"); String upper = text(values, "max");
            if (integer) {
                if (eq(integerComparison(lower, upper, ">=", destination), "ON")) fail("SCALE_X MIN must be less than MAX (range error)");
                JsonArray bounds = array(); add(bounds, lower); lower = integerOperation("ADD", bounds, destination);
                bounds = array(); add(bounds, upper); upper = integerOperation("ADD", bounds, destination);
            }
            double mn = scaleNumber(lower, eq(destination, "real")); double mx = scaleNumber(upper, eq(destination, "real"));
            if (!integer && mn >= mx) fail("SCALE_X MIN must be less than MAX (range error)");
            double input = scaleNumber(text(values, "value"), eq(source, "real"));
            boolean real = eq(source, "real") && !eq(destination, "lreal");
            mn = roundValue(mn, real); mx = roundValue(mx, real);
            double span = roundValue(mx - mn, real);
            double product = roundValue(input * span, real);
            double scaled = roundValue(product + mn, real);
            if (!finite(span) || !finite(product) || !finite(scaled)) fail("SCALE_X result is not finite");
            if (integer) {
                JsonArray output = array(); add(output, roundedInteger(scaled));
                put(result, "value", integerOperation("ADD", output, destination));
            } else put(result, "value", scaleDecimal(scaleNumber(numeric(roundValue(scaled, eq(destination, "real"))), eq(destination, "real"))));
            put(result, "status", "OK"); put(result, "reason", "");
        } catch (RuntimeException error) {
            String reason = errorMessage(error);
            put(result, "status", reason.contains("unavailable") || reason.contains("unsupported") || reason.contains("Unsupported") ? "UNKNOWN" : "ERROR");
            put(result, "value", "UNKNOWN"); put(result, "reason", reason);
        }
        put(result, "outputType", destination); put(result, "sourceType", source);
        return result;
    }

    public static String scaleSourceType(JsonObject program, JsonObject element) {
        String type = text(child(element, "templateValues"), "SrcType");
        if (!eq(type, "")) return type;
        for (String pin : keys(child(element, "operandRefs"))) if (eq(pinName(canonicalPin(element, pin)), "value")) {
            type = text(child(element, "pinTypes"), canonicalPin(element, pin));
            if (!eq(type, "")) return type;
            return text(child(child(program, "symbols"), text(child(element, "operandRefs"), pin)), "type");
        }
        return "";
    }

    public static String valueState(String value) {
        String raw = normalized(value);
        return eq(raw, "true") || eq(raw, "1") ? "ON" : eq(raw, "false") || eq(raw, "0") ? "OFF" : "UNKNOWN";
    }

    public static JsonObject calculateAssignment(String instruction, JsonObject values, String type) {
        JsonObject result = object(); String name = normalized(type);
        try {
            JsonArray operands = array();
            if (eq(instruction, "SHR")) {
                if (!has(values, "in") || !has(values, "n") || eq(text(values, "in"), "UNKNOWN") || eq(text(values, "n"), "UNKNOWN")) fail("SHR input is unavailable");
                add(operands, text(values, "in")); add(operands, text(values, "n"));
            } else if (eq(instruction, "S_MOVE") || eq(instruction, "MOVE") || eq(instruction, "ABS") || eq(instruction, "FLOOR")) {
                if (!has(values, "in") || eq(text(values, "in"), "UNKNOWN")) fail("Input is unavailable");
                add(operands, text(values, "in"));
            } else if (eq(instruction, "INC") || eq(instruction, "DEC")) {
                String pin = has(values, "inout") ? "inout" : "operand";
                if (!has(values, pin) || eq(text(values, pin), "UNKNOWN")) fail("Previous operand is unavailable");
                add(operands, text(values, pin));
            } else if (eq(instruction, "LIMIT")) {
                for (String pin : parts("mn|in|mx", "|")) {
                    if (!has(values, pin) || eq(text(values, pin), "UNKNOWN")) fail("LIMIT input is unavailable");
                    add(operands, text(values, pin));
                }
            } else {
                for (int index = 1; index <= 1024; index++) {
                    String pin = "in" + numeric(index);
                    if (!has(values, pin)) break;
                    if (eq(text(values, pin), "UNKNOWN")) fail("Input is unavailable");
                    add(operands, text(values, pin));
                }
                if (length(operands) < 2) fail("Two numeric inputs are required");
            }
            if (eq(instruction, "SHR")) put(result, "value", shiftRight(string(operands.get(0)), string(operands.get(1)), type));
            else if (eq(instruction, "S_MOVE")) {
                String value = string(operands.get(0));
                put(result, "value", slice(value, 0, stringCapacity(type)));
            } else if (eq(instruction, "MOVE")) {
                String value = string(operands.get(0));
                if (eq(name, "bool")) {
                    if (eq(valueState(value), "UNKNOWN")) fail("Boolean input is unavailable");
                    value = eq(valueState(value), "ON") ? "true" : "false";
                }
                put(result, "value", value);
            } else if (eq(instruction, "FLOOR")) {
                double value = floating(string(operands.get(0)), false);
                if (!finite(value) || Math.floor(value) < -2147483648.0 || Math.floor(value) > 2147483647.0) fail("FLOOR result is outside DINT range");
                put(result, "value", numeric(Math.floor(value))); name = "dint";
            } else if (eq(instruction, "LIMIT")) {
                String lower = string(operands.get(0)); String value = string(operands.get(1)); String upper = string(operands.get(2));
                if (eq(name, "real") || eq(name, "lreal")) {
                    boolean real = eq(name, "real");
                    double mn = floating(lower, real); double inputValue = floating(value, real); double mx = floating(upper, real);
                    if (!finite(mn) || !finite(inputValue) || !finite(mx)) fail("Numeric input is unavailable");
                    if (mn > mx) fail("MN exceeds MX");
                    put(result, "value", numeric(roundValue(Math.max(mn, Math.min(inputValue, mx)), real)));
                } else {
                    if (eq(integerComparison(lower, upper, ">", name), "ON")) fail("MN exceeds MX");
                    if (eq(integerComparison(value, lower, "<", name), "ON")) value = lower;
                    else if (eq(integerComparison(value, upper, ">", name), "ON")) value = upper;
                    JsonArray selected = array(); add(selected, value);
                    put(result, "value", integerOperation("ADD", selected, name));
                }
            } else if (eq(name, "real") || eq(name, "lreal")) {
                boolean real = eq(name, "real");
                double value = floating(string(operands.get(0)), real);
                if (!finite(value)) fail("Numeric input is unavailable");
                if (eq(instruction, "ABS")) value = Math.abs(value);
                else if (eq(instruction, "INC") || eq(instruction, "DEC")) fail("INC/DEC requires an integer type");
                else for (int index = 1; index < length(operands); index++) {
                    double next = floating(string(operands.get(index)), real);
                    if (!finite(next)) fail("Numeric input is unavailable");
                    value = eq(instruction, "ADD") ? value + next : eq(instruction, "SUB") ? value - next : eq(instruction, "MUL") ? value * next : value / next;
                    value = roundValue(value, real);
                }
                if (!finite(value)) fail("Numeric result is not finite");
                put(result, "value", numeric(value));
            } else put(result, "value", integerOperation(instruction, operands, name));
            put(result, "status", "OK"); put(result, "reason", ""); put(result, "outputType", name);
        } catch (RuntimeException error) {
            String reason = errorMessage(error);
            put(result, "status", reason.contains("range") || reason.contains("shift count") || reason.contains("zero") || reason.contains("not finite") || reason.contains("MN exceeds MX") ? "ERROR" : "UNKNOWN");
            put(result, "value", "UNKNOWN"); put(result, "reason", reason);
        }
        return result;
    }

    public static String assignmentType(JsonObject program, JsonObject element) {
        if (eq(text(element, "instruction"), "S_MOVE")) {
            for (String pin : keys(child(element, "operandRefs"))) if (writesOperand(element, pin)) {
                JsonObject symbol = child(child(program, "symbols"), text(child(element, "operandRefs"), pin));
                String type = text(symbol, "type"); if (eq(type, "")) type = "STRING";
                if (has(symbol, "stringMaxLength")) return "STRING[" + numeric(number(symbol, "stringMaxLength")) + "]";
                return type;
            }
            return "STRING";
        }
        for (String key : parts(eq(text(element, "instruction"), "SCALE_X") ? "DestType" : "DestType|SrcType|Type", "|")) if (!eq(text(child(element, "templateValues"), key), "")) return text(child(element, "templateValues"), key);
        for (String pin : keys(child(element, "operandRefs"))) {
            if (!writesOperand(element, pin)) continue;
            String type = text(child(element, "pinTypes"), canonicalPin(element, pin));
            if (!eq(type, "")) return type;
            type = text(child(child(program, "symbols"), text(child(element, "operandRefs"), pin)), "type");
            if (!eq(type, "")) return type;
        }
        return "";
    }

    public static String operandDirection(JsonObject element, String pin) {
        String name = canonicalPin(element, pin);
        for (String candidate : keys(child(element, "pinDirections"))) if (eq(pinName(candidate), pinName(name))) return text(child(element, "pinDirections"), candidate);
        if (pinName(pin).startsWith("out")) for (String candidate : keys(child(element, "pinDirections")))
            if (eq(pinName(candidate), "out1")) return text(child(element, "pinDirections"), candidate);
        return "";
    }

    public static JsonArray indexedLocalRefs(JsonObject program, String ref) {
        JsonArray result = array(); String source = text(child(child(program, "symbols"), ref), "name");
        if (localKey(program, ref).startsWith("local:")) return result;
        JsonObject seen = object();
        for (String candidate : keys(child(program, "symbols"))) {
            String key = localKey(program, candidate); String name = text(child(child(program, "symbols"), candidate), "name");
            if (key.startsWith("local:") && !eq(name, "") && !has(seen, key) && localToken(source, name)) {
                add(result, candidate); put(seen, key, true);
            }
        }
        return result;
    }

    public static JsonArray operandReadKeys(JsonObject program, JsonObject element, String pin) {
        JsonArray result = array(); String ref = text(child(element, "operandRefs"), pin);
        boolean retaining = (!eq(coilMode(element), "") && eq(pin, "operand")) || assignmentInstruction(text(element, "instruction"));
        if (!writesOperand(element, pin) || retaining || eq(operandDirection(element, pin), "IN_OUT")) add(result, localKey(program, ref));
        for (JsonElement entry : indexedLocalRefs(program, ref)) {
            String key = localKey(program, string(entry)); if (!contains(result, key)) add(result, key);
        }
        return result;
    }

    public static JsonObject initialLocalMemory(JsonObject program, double capturedAt) {
        JsonObject memory = object();
        for (String ref : keys(child(program, "symbols"))) {
            String key = localKey(program, ref); if (!key.startsWith("local:") || has(memory, key)) continue;
            if (eq(text(child(child(program, "symbols"), ref), "scope"), "STL_STATE")
                    || eq(text(child(child(program, "symbols"), ref), "scope"), "SCL_STATE")
                    || eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "CPU_CAPTURE_ONLY")
                    || eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "CALLER_LOCAL")
                    || eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "PROJECTED_CALL_INPUT")) {
                JsonObject unknown = object(); put(unknown, "value", "UNKNOWN"); put(unknown, "state", "UNKNOWN");
                put(unknown, "assumed", false); put(unknown, "source", eq(text(child(child(program, "symbols"), ref), "scope"), "STL_STATE")
                    ? "No established STL accumulator/status value" : "No established input value; resolve its writer or capture from CPU");
                put(memory, key, unknown); continue;
            }
            boolean bool = eq(normalized(text(child(child(program, "symbols"), ref), "type")), "bool");
            for (JsonElement entry : list(program, "networks")) for (String id : keys(child(object(entry), "elements"))) {
                JsonObject element = child(child(object(entry), "elements"), id);
                for (String pin : keys(child(element, "operandRefs"))) if (eq(localKey(program, text(child(element, "operandRefs"), pin)), key)
                    && (eq(text(element, "kind"), "CONTACT") || eq(text(element, "kind"), "COIL") || eq(normalized(text(child(element, "pinTypes"), pin)), "bool"))) bool = true;
            }
            JsonObject stored = object(); put(stored, "state", "OFF");
            String localType = normalized(text(child(child(program, "symbols"), ref), "type"));
            if (localType.startsWith("string") || localType.startsWith("wstring")) { put(stored, "value", ""); put(stored, "state", "UNKNOWN"); }
            else if (bool) put(stored, "value", false); else put(stored, "value", "0");
            put(stored, "assumed", true); put(stored, "source", "Assumed local initialization (FALSE/0)");
            put(stored, "sourceElementId", ""); put(stored, "sourceNetworkRefId", ""); put(stored, "lastUpdateTime", capturedAt);
            put(memory, key, stored);
        }
        put(memory, "$localWrites", array());
        return memory;
    }
    public static JsonObject calculateOr(JsonObject inputs, String type, double count) {
        JsonObject result = object();
        try {
            String name = normalized(type);
            double width = eq(name, "bool") ? 1 : eq(name, "byte") ? 8 : eq(name, "word") ? 16 : eq(name, "dword") ? 32 : eq(name, "lword") ? 64 : 0;
            if (width == 0) fail("OR requires BOOL, BYTE, WORD, DWORD or LWORD");
            if (count < 2 || count > 1024 || count != Math.floor(count)) fail("Invalid OR cardinality");
            JsonObject values = object(); for (String pin : keys(inputs)) put(values, normalized(pin), inputs.get(pin));
            String value = "0";
            for (int index = 1; index <= count; index++) {
                String pin = "in" + numeric(index);
                if (!has(values, pin)) fail("Unknown or missing input: " + pin);
                value = orBits(value, text(values, pin), width);
            }
            if (width == 1) put(result, "value", eq(value, "1")); else put(result, "value", value);
            put(result, "outputType", width == 1 ? "BOOL" : width == 8 ? "BYTE" : width == 16 ? "WORD" : width == 32 ? "DWORD" : "LWORD");
            put(result, "status", "OK"); put(result, "reason", "");
        } catch (RuntimeException error) {
            put(result, "value", "UNKNOWN"); put(result, "status", "UNKNOWN"); put(result, "reason", errorMessage(error));
        }
        return result;
    }
    public static void skipSpaces(JsonObject state) {
        String expression = text(state, "expression");
        while (position(state) < stringLength(expression) && eq(normalized(character(expression, position(state))), "")) put(state, "position", position(state) + 1);
    }

    public static String nextCharacter(JsonObject state) { skipSpaces(state); return character(text(state, "expression"), position(state)); }

    public static double checkedValue(double value, JsonObject state) {
        double result = roundValue(value, flag(state, "real"));
        return finite(result) ? result : fail("Calculation produced a non-finite value");
    }

    public static double expression(JsonObject state) {
        double value = term(state);
        while (eq(nextCharacter(state), "+") || eq(nextCharacter(state), "-")) {
            String operator = nextCharacter(state); put(state, "position", position(state) + 1);
            double right = term(state); value = checkedValue(eq(operator, "+") ? value + right : value - right, state);
        }
        return value;
    }

    public static double term(JsonObject state) {
        double value = unary(state);
        while (eq(nextCharacter(state), "*") || eq(nextCharacter(state), "/")) {
            String operator = nextCharacter(state); put(state, "position", position(state) + 1);
            double right = unary(state);
            if (eq(operator, "/") && right == 0) return fail("Division by zero");
            value = checkedValue(eq(operator, "*") ? value * right : value / right, state);
        }
        return value;
    }

    public static double unary(JsonObject state) {
        if (number(state, "depth") >= 64) return fail("Equation nesting is too deep");
        put(state, "depth", number(state, "depth") + 1);
        String token = nextCharacter(state); double result = 0;
        if (eq(token, "+") || eq(token, "-")) {
            put(state, "position", position(state) + 1); result = unary(state); if (eq(token, "-")) result = -result;
        } else result = primary(state);
        put(state, "depth", number(state, "depth") - 1);
        return checkedValue(result, state);
    }

    public static double primary(JsonObject state) {
        String token = nextCharacter(state); String source = text(state, "expression");
        if (eq(token, "(")) {
            put(state, "position", position(state) + 1); double value = expression(state);
            if (!eq(nextCharacter(state), ")")) return fail("Missing closing parenthesis");
            put(state, "position", position(state) + 1); return value;
        }
        if (digit(token) || eq(token, ".")) {
            int start = position(state);
            while (digit(character(source, position(state))) || eq(character(source, position(state)), ".")) put(state, "position", position(state) + 1);
            if (eq(normalized(character(source, position(state))), "e")) {
                put(state, "position", position(state) + 1);
                if (eq(character(source, position(state)), "+") || eq(character(source, position(state)), "-")) put(state, "position", position(state) + 1);
                while (digit(character(source, position(state)))) put(state, "position", position(state) + 1);
            }
            double value = floating(slice(source, start, position(state)), flag(state, "real"));
            return finite(value) ? value : fail("Invalid numeric literal");
        }
        if (letter(token)) {
            int start = position(state);
            while (letter(character(source, position(state))) || digit(character(source, position(state)))) put(state, "position", position(state) + 1);
            String name = normalized(slice(source, start, position(state)));
            if (eq(name, "sqrt") || eq(name, "abs")) {
                if (!eq(nextCharacter(state), "(")) return fail("Function requires parentheses");
                put(state, "position", position(state) + 1); double value = expression(state);
                if (!eq(nextCharacter(state), ")")) return fail("Missing function closing parenthesis");
                put(state, "position", position(state) + 1);
                return checkedValue(eq(name, "sqrt") ? Math.sqrt(value) : Math.abs(value), state);
            }
            if (!has(child(state, "values"), name)) return fail("Unknown or missing input: " + name);
            double value = floating(text(child(state, "values"), name), flag(state, "real"));
            return finite(value) ? value : fail("Input is not a finite number: " + name);
        }
        return fail("Unexpected token in equation");
    }

    public static JsonObject calculateEquation(String equation, JsonObject inputs, String type) {
        JsonObject result = object();
        try {
            if (stringLength(equation) == 0 || stringLength(equation) > 4096) fail("Equation is empty or too long");
            if (!eq(normalized(type), "real") && !eq(normalized(type), "lreal")) fail("CALCULATE requires REAL or LREAL");
            JsonObject state = object(); JsonObject values = object();
            for (String name : keys(inputs)) put(values, normalized(name), inputs.get(name));
            put(state, "values", values); put(state, "expression", equation); put(state, "position", 0); put(state, "depth", 0);
            put(state, "real", eq(normalized(type), "real"));
            double value = expression(state);
            if (!eq(nextCharacter(state), "")) fail("Unexpected text after equation");
            put(result, "value", checkedValue(value, state)); put(result, "reason", ""); put(result, "status", "OK");
        } catch (RuntimeException error) {
            put(result, "value", "UNKNOWN"); put(result, "reason", errorMessage(error)); put(result, "status", "UNKNOWN");
        }
        return result;
    }

    public static String coilMode(JsonObject element) {
        if (eq(text(element, "gate"), "SCoil") || eq(text(element, "instruction"), "---( S )---")) return "S";
        if (eq(text(element, "gate"), "RCoil") || eq(text(element, "instruction"), "---( R )---")) return "R";
        return "";
    }

    public static JsonObject dataInputs(JsonObject program, JsonObject element, JsonObject samples, JsonObject memory, JsonObject nodes) {
        JsonObject values = object();
        for (String pin : keys(child(element, "operandRefs"))) {
            if (writesOperand(element, pin) && !eq(operandDirection(element, pin), "IN_OUT")) continue;
            String ref = text(child(element, "operandRefs"), pin); String identity = localKey(program, ref);
            JsonObject symbol = child(child(program, "symbols"), ref); String name = pinName(canonicalPin(element, pin));
            if (eq(text(symbol, "scope"), "Constant")) put(values, name, constantText(symbol));
            else {
                JsonObject stored = has(memory, identity) && length(indexedLocalRefs(program, ref)) == 0 ? child(memory, identity) : child(samples, ref);
                if (has(stored, "value")) put(values, name, stored.get("value"));
                else if (has(memory, identity)) put(values, name, "UNKNOWN");
            }
        }
        for (JsonElement entry : list(element, "incoming")) {
            JsonObject edge = object(entry); JsonObject outputs = child(child(nodes, text(edge, "fromElementId")), "dataOutputs");
            for (String pin : keys(outputs)) if (eq(pinName(pin), pinName(text(edge, "fromPin")))) put(values, pinName(canonicalPin(element, text(edge, "toPin"))), outputs.get(pin));
        }
        return values;
    }

    public static String floatingComparison(JsonObject program, JsonObject element, JsonObject samples, JsonObject values) {
        String leftRef = ""; String rightRef = "";
        for (String pin : keys(child(element, "operandRefs"))) {
            String name = pinName(pin);
            if (eq(name, "operand1") || eq(name, "in1")) leftRef = text(child(element, "operandRefs"), pin);
            if (eq(name, "operand2") || eq(name, "in2")) rightRef = text(child(element, "operandRefs"), pin);
        }
        JsonObject left = child(child(program, "symbols"), leftRef); JsonObject right = child(child(program, "symbols"), rightRef);
        String type = normalized(text(child(element, "templateValues"), "SrcType"));
        if (eq(type, "")) type = normalized(text(child(element, "templateValues"), "Type"));
        if (eq(type, "")) type = normalized(text(left, "type"));
        String a = eq(text(left, "scope"), "Constant") ? constantText(left) : text(child(samples, leftRef), "value");
        String b = eq(text(right, "scope"), "Constant") ? constantText(right) : text(child(samples, rightRef), "value");
        if (has(values, "operand1")) a = text(values, "operand1"); else if (has(values, "in1")) a = text(values, "in1");
        if (has(values, "operand2")) b = text(values, "operand2"); else if (has(values, "in2")) b = text(values, "in2");
        String op = comparison(text(element, "instruction"));
        if (eq(type, "bool")) {
            if (eq(valueState(a), "UNKNOWN") || eq(valueState(b), "UNKNOWN")) return "UNKNOWN";
            return eq(op, "==") ? eq(valueState(a), valueState(b)) ? "ON" : "OFF" : eq(op, "<>") ? !eq(valueState(a), valueState(b)) ? "ON" : "OFF" : "UNKNOWN";
        }
        if (!eq(type, "real") && !eq(type, "lreal")) {
            try { return integerComparison(a, b, op, eq(type, "") ? "lint" : type); }
            catch (RuntimeException error) { return "UNKNOWN"; }
        }
        double first = floating(a, eq(type, "real")); double second = floating(b, eq(type, "real"));
        if (!finite(first) || !finite(second)) return "UNKNOWN";
        return (eq(op, "==") ? first == second : eq(op, "<>") ? first != second : eq(op, ">") ? first > second : eq(op, ">=") ? first >= second : eq(op, "<=") ? first <= second : first < second) ? "ON" : "OFF";
    }

    public static String localKey(JsonObject program, String refId) {
        JsonObject symbol = child(child(program, "symbols"), refId);
        if (eq(text(symbol, "bindingStatus"), "Unresolved")) return "symbol:" + refId;
        if (!eq(text(symbol, "contextKey"), "")) return "local:" + text(symbol, "contextKey");
        String name = text(symbol, "name");
        String address = text(symbol, "memAddress");
        String member = text(symbol, "timerMember");
        return name.startsWith("#") || eq(text(symbol, "scope"), "Local") || eq(text(symbol, "scope"), "STL_STATE") || eq(text(symbol, "scope"), "SCL_STATE") ? "local:" + name : !eq(address, "") ? "address:" + address + (eq(member, "") ? "" : ":timer:" + member) : "symbol:" + refId;
    }

    public static boolean writesOperand(JsonObject element, String pin) {
        String direction = operandDirection(element, pin);
        return (eq(text(element, "kind"), "COIL") && eq(pin, "operand")) || eq(direction, "OUTPUT") || eq(direction, "IN_OUT") || eq(direction, "RETURN");
    }

    public static String precedingWriter(JsonObject program, JsonObject network, String consumer, String key) {
        String writer = "";
        for (JsonElement entry : list(network, "executionOrder")) {
            String id = string(entry);
            if (eq(id, consumer)) return writer;
            JsonObject element = child(child(network, "elements"), id);
            for (String pin : keys(child(element, "operandRefs"))) {
                if (writesOperand(element, pin) && eq(localKey(program, text(child(element, "operandRefs"), pin)), key)) writer = id;
            }
        }
        return "";
    }

    public static void requireElement(String id, JsonObject program, JsonObject network, JsonObject required) {
        if (has(required, id)) return;
        put(required, id, true);
        JsonObject element = child(child(network, "elements"), id);
        for (JsonElement entry : list(element, "incoming")) requireElement(text(object(entry), "fromElementId"), program, network, required);
        JsonObject timerSymbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
        String timerRoot = text(timerSymbol, "timerMemAddress");
        if (eq(text(element, "kind"), "CONTACT") && !eq(timerRoot, "")) {
            for (String candidateId : keys(child(network, "elements"))) {
                JsonObject candidate = child(child(network, "elements"), candidateId);
                if (packedTimer(candidate) && eq(text(candidate, "timerMemAddress"), timerRoot))
                    requireElement(candidateId, program, network, required);
            }
        }
        for (String pin : keys(child(element, "operandRefs"))) {
          for (JsonElement keyEntry : operandReadKeys(program, element, pin)) {
            String key = string(keyEntry);
            if (eq(key, "")) continue;
            for (JsonElement entry : list(network, "executionOrder")) {
                String writer = string(entry); if (eq(writer, id)) break;
                JsonObject candidate = child(child(network, "elements"), writer);
                for (String outputPin : keys(child(candidate, "operandRefs")))
                    if (writesOperand(candidate, outputPin) && eq(localKey(program, text(child(candidate, "operandRefs"), outputPin)), key)) requireElement(writer, program, network, required);
            }
          }
        }
    }

    public static JsonObject requiredElements(JsonObject program, JsonObject network, JsonArray writerIds) {
        JsonObject required = object();
        for (JsonElement entry : writerIds) requireElement(string(entry), program, network, required);
        return required;
    }

    public static void planNetwork(JsonObject program, JsonObject network, JsonArray writerIds, JsonArray plan, JsonObject planned) {
        String networkId = text(network, "refId");
        if (!has(planned, networkId)) {
            JsonObject step = object(); put(step, "networkRefId", networkId); put(step, "writerIds", array());
            put(planned, networkId, step); add(plan, step);
        }
        JsonArray ids = list(child(planned, networkId), "writerIds"); JsonArray added = array();
        for (JsonElement writer : writerIds) if (!contains(ids, string(writer))) { add(ids, writer); add(added, writer); }
        if (length(added) == 0) return;
        JsonObject required = requiredElements(program, network, added);
        for (String id : keys(required)) {
            JsonObject element = child(child(network, "elements"), id);
            JsonObject timerSymbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            String timerRoot = text(timerSymbol, "timerMemAddress");
            if (eq(text(element, "kind"), "CONTACT") && !eq(timerRoot, "")) {
                for (JsonElement candidateEntry : list(program, "networks")) {
                    JsonObject candidate = object(candidateEntry);
                    if (eq(text(candidate, "refId"), networkId)) continue;
                    JsonArray timers = array();
                    for (String candidateId : keys(child(candidate, "elements"))) {
                        JsonObject producer = child(child(candidate, "elements"), candidateId);
                        if (packedTimer(producer) && eq(text(producer, "timerMemAddress"), timerRoot)) add(timers, candidateId);
                    }
                    if (length(timers) > 0) planNetwork(program, candidate, timers, plan, planned);
                }
            }
            for (String pin : keys(child(element, "operandRefs"))) {
              for (JsonElement keyEntry : operandReadKeys(program, element, pin)) {
                String key = string(keyEntry);
                if (!key.startsWith("local:")) continue;
                for (JsonElement candidateEntry : list(program, "networks")) {
                    JsonObject candidate = object(candidateEntry);
                    if (number(candidate, "position") >= number(network, "position")) continue;
                    JsonArray earlierIds = array();
                    for (JsonElement order : list(candidate, "executionOrder")) {
                        String candidateId = string(order); JsonObject candidateElement = child(child(candidate, "elements"), candidateId);
                        for (String outputPin : keys(child(candidateElement, "operandRefs"))) {
                            if (writesOperand(candidateElement, outputPin) && eq(localKey(program, text(child(candidateElement, "operandRefs"), outputPin)), key)
                                && !contains(earlierIds, candidateId)) add(earlierIds, candidateId);
                        }
                    }
                    if (length(earlierIds) > 0) planNetwork(program, candidate, earlierIds, plan, planned);
                }
              }
            }
        }
    }

    public static JsonArray explorationPlan(JsonObject program, JsonObject network, JsonArray writerIds) {
        JsonArray plan = array(); planNetwork(program, network, writerIds, plan, object()); return plan;
    }

    public static String invert(String state) {
        return eq(state, "ON") ? "OFF" : eq(state, "OFF") ? "ON" : "UNKNOWN";
    }

    public static String any(JsonArray states) {
        if (contains(states, "ON")) return "ON";
        return length(states) == 0 || contains(states, "UNKNOWN") ? "UNKNOWN" : "OFF";
    }

    public static String all(JsonArray states) {
        if (contains(states, "OFF")) return "OFF";
        return length(states) == 0 || contains(states, "UNKNOWN") ? "UNKNOWN" : "ON";
    }

    public static double rank(String id, JsonObject elements, JsonObject members, JsonObject ranks, JsonObject visiting, JsonArray issues) {
        if (has(ranks, id)) return number(ranks, id);
        if (flag(visiting, id)) {
            if (!contains(issues, "A connection cycle needs a dedicated layout.")) add(issues, "A connection cycle needs a dedicated layout.");
            return 0;
        }
        put(visiting, id, true);
        double result = 0;
        for (JsonElement entry : list(child(elements, id), "incoming")) {
            JsonObject edge = object(entry);
            String parent = text(edge, "fromElementId");
            if (has(members, parent)) result = Math.max(result, rank(parent, elements, members, ranks, visiting, issues));
        }
        put(visiting, id, false);
        put(ranks, id, result + 1);
        return result + 1;
    }

    public static void place(String id, double row, JsonObject elements, JsonObject members, JsonObject rows, JsonObject state) {
        if (has(rows, id)) return;
        put(rows, id, row);
        put(state, "maxRow", Math.max(number(state, "maxRow"), row));
        JsonObject parents = object();
        boolean first = true;
        for (JsonElement entry : list(child(elements, id), "incoming")) {
            String parent = text(object(entry), "fromElementId");
            if (!has(members, parent) || has(parents, parent)) continue;
            put(parents, parent, true);
            place(parent, first ? row : number(state, "maxRow") + 1, elements, members, rows, state);
            first = false;
        }
    }

    public static JsonObject layoutNetwork(JsonObject network) {
        return layoutSized(network, object());
    }

    public static JsonObject layoutSized(JsonObject network, JsonObject sizes) {
        JsonObject elements = child(network, "elements");
        JsonObject positions = object();
        JsonArray issues = array();
        double baseY = 100;
        for (JsonElement entry : list(network, "rungs")) {
            JsonArray ids = list(object(entry), "elementIds");
            JsonObject members = object();
            JsonObject ranks = object();
            JsonObject visiting = object();
            JsonObject rows = object();
            JsonObject state = object();
            JsonArray terminals = array();
            for (JsonElement item : ids) put(members, string(item), true);
            double lastColumn = 0;
            for (JsonElement item : ids) lastColumn = Math.max(lastColumn, rank(string(item), elements, members, ranks, visiting, issues));
            JsonObject columns = object(); JsonObject columnX = object();
            for (JsonElement item : ids) {
                String id = string(item); String column = numeric(number(ranks, id));
                if (!has(columns, column)) put(columns, column, object());
                JsonObject size = child(sizes, id); JsonObject extents = child(columns, column);
                put(extents, "left", Math.max(number(extents, "left"), has(size, "leftExtent") ? number(size, "leftExtent") : has(size, "width") ? number(size, "width") / 2 : 70));
                put(extents, "right", Math.max(number(extents, "right"), has(size, "rightExtent") ? number(size, "rightExtent") : has(size, "width") ? number(size, "width") / 2 : 70));
            }
            double nextLeft = 64;
            for (int column = 1; column <= lastColumn; column++) {
                JsonObject extent = child(columns, numeric(column));
                double x = nextLeft + number(extent, "left"); put(columnX, numeric(column), x);
                nextLeft = x + number(extent, "right") + 20;
            }
            for (JsonElement item : ids) {
                String id = string(item);
                boolean terminal = true;
                for (JsonElement edge : list(child(elements, id), "outgoing")) {
                    if (has(members, text(object(edge), "toElementId"))) terminal = false;
                }
                if (terminal) add(terminals, id);
            }
            boolean first = true;
            for (JsonElement item : terminals) {
                place(string(item), first ? 0 : number(state, "maxRow") + 1, elements, members, rows, state);
                first = false;
            }
            JsonObject heights = object(); JsonObject offsets = object(); put(offsets, "0", 0);
            for (JsonElement item : ids) {
                String id = string(item);
                if (!has(rows, id)) place(id, number(state, "maxRow") + 1, elements, members, rows, state);
                String row = numeric(number(rows, id));
                put(heights, row, 100);
            }
            for (int row = 1; row <= number(state, "maxRow"); row++) {
                double offset = number(offsets, numeric(row - 1)) + 100;
                for (JsonElement lowerEntry : ids) for (JsonElement upperEntry : ids) {
                    String lower = string(lowerEntry); String upper = string(upperEntry);
                    if (number(rows, lower) != row || number(rows, upper) >= row || number(ranks, lower) != number(ranks, upper)) continue;
                    JsonObject upperSize = child(sizes, upper); JsonObject lowerSize = child(sizes, lower);
                    offset = Math.max(offset, number(offsets, numeric(number(rows, upper))) + (has(upperSize, "height") ? number(upperSize, "height") : 30) + (has(lowerSize, "topExtent") ? number(lowerSize, "topExtent") : 60) + 10);
                }
                put(offsets, numeric(row), offset);
            }
            for (JsonElement item : ids) {
                String id = string(item);
                if (!has(rows, id)) place(id, number(state, "maxRow") + 1, elements, members, rows, state);
                JsonObject point = object();
                boolean terminal = contains(terminals, id);
                put(point, "x", number(columnX, numeric(number(ranks, id))));
                put(point, "y", baseY + number(offsets, numeric(number(rows, id))));
                put(point, "terminal", terminal);
                put(positions, id, point);
            }
            double rungBottom = baseY;
            for (JsonElement item : ids) {
                String id = string(item);
                rungBottom = Math.max(rungBottom, number(child(positions, id), "y") + (has(child(sizes, id), "height") ? number(child(sizes, id), "height") : 35));
            }
            baseY = rungBottom + 100;
        }
        double width = 820;
        double height = 185;
        for (String id : keys(positions)) {
            JsonObject size = child(sizes, id);
            width = Math.max(width, number(child(positions, id), "x") + (has(size, "rightExtent") ? number(size, "rightExtent") : has(size, "width") ? number(size, "width") / 2 : 70) + 30);
            height = Math.max(height, number(child(positions, id), "y") + (has(size, "height") ? number(size, "height") : 35) + 30);
        }
        JsonObject result = object();
        put(result, "positions", positions); put(result, "width", width); put(result, "height", height); put(result, "issues", issues);
        return result;
    }

    public static String constantText(JsonObject symbol) {
        return has(symbol, "constantValue") ? text(symbol, "constantValue") : text(symbol, "name");
    }

    public static JsonObject sample(String refId, JsonObject program, JsonObject readings, boolean connected, double capturedAt, JsonObject samples) {
        if (has(samples, refId)) return child(samples, refId);
        JsonObject symbol = child(child(program, "symbols"), refId);
        String address = text(symbol, "memAddress");
        JsonObject reading = child(readings, address);
        String timerMember = text(symbol, "timerMember");
        if (!eq(timerMember, "")) {
            // The root actualValue is a packed payload, never a scalar member value.
            reading = copy(reading);
            JsonObject values = child(reading, "timerValues");
            put(reading, "actualValue", values.get(timerMember));
        }
        boolean constant = eq(text(symbol, "scope"), "Constant");
        boolean fresh = has(readings, address) && has(reading, "actualValue");
        String raw = constant ? normalized(constantText(symbol)) : fresh ? normalized(text(reading, "actualValue")) : "";
        String state = eq(raw, "true") || eq(raw, "1") ? "ON" : eq(raw, "false") || eq(raw, "0") ? "OFF" : "UNKNOWN";
        String reason = !eq(state, "UNKNOWN") ? "" : !connected ? "Disconnected" : eq(address, "") ? "No matching readable address" : !has(readings, address) ? "Not observed" : !fresh ? "No known value" : "Not a Boolean reading";
        JsonObject result = object();
        put(result, "refId", refId); put(result, "name", eq(text(symbol, "name"), "") ? refId : text(symbol, "name"));
        put(result, "address", text(symbol, "address")); put(result, "state", state); put(result, "reason", reason);
        put(result, "memAddress", address); put(result, "available", !eq(state, "UNKNOWN"));
        put(result, "lastUpdateTime", reading.get("lastUpdateTime")); put(result, "value", reading.get("actualValue"));
        put(result, "source", constant ? "Constant" : fresh ? "Actual values" : "Unavailable");
        if (!eq(timerMember, "")) {
            put(result, "timerMember", timerMember); put(result, "timerMemAddress", address);
            put(result, "source", fresh ? "Packed IEC_TIMER member" : "Unavailable packed IEC_TIMER member");
        }
        if (constant) put(result, "value", constantText(symbol));
        String literal = normalized(text(symbol, "name"));
        if (eq(address, "") && eq(text(symbol, "address"), "") && (eq(literal, "1") || eq(literal, "0"))) {
            boolean value = eq(literal, "1");
            put(result, "state", value ? "ON" : "OFF"); put(result, "reason", "");
            put(result, "value", value);
            put(result, "source", "Constant");
            put(result, "available", true);
        }
        put(samples, refId, result);
        return result;
    }

    public static boolean negativeContact(JsonObject element) {
        return eq(text(element, "instruction"), "--|N|--") || eq(text(element, "gate"), "NContact");
    }

    public static boolean s5Timer(JsonObject element) {
        String instruction = text(element, "instruction"); String gate = text(element, "gate");
        return eq(instruction, "SP") || eq(gate, "Sp") || eq(instruction, "---( SP )")
            || eq(instruction, "SD") || eq(instruction, "SF") || eq(gate, "Sd") || eq(gate, "Sf")
            || eq(instruction, "---( SD )") || eq(instruction, "---( SF )");
    }

    public static boolean packedTimer(JsonObject element) {
        return eq(text(element, "instruction"), "TON") || eq(text(element, "instruction"), "TOF");
    }

    public static boolean timerDiagnosticsEnabled() { return false; }

    public static JsonObject timerReading(JsonObject element, JsonObject readings) {
        JsonObject result = object(); String address = text(element, "timerMemAddress");
        JsonObject reading = child(readings, address); JsonObject values = copy(child(reading, "timerValues"));
        put(result, "memAddress", address); put(result, "values", values);
        put(result, "lastUpdateTime", reading.get("lastUpdateTime"));
        String q = normalized(text(values, "Q"));
        String output = eq(q, "true") || eq(q, "1") ? "ON" : eq(q, "false") || eq(q, "0") ? "OFF" : "UNKNOWN";
        put(result, "output", output); put(result, "state", output);
        put(result, "status", eq(output, "UNKNOWN") ? "UNKNOWN" : "OK");
        put(result, "reason", eq(output, "UNKNOWN") ? "Captured timer Q is unavailable" : "Q from captured packed IEC_TIMER decoding");
        put(result, "source", "Packed IEC_TIMER");
        return result;
    }

    public static JsonObject memorySample(String ref, JsonObject program, JsonObject readings, boolean connected, double capturedAt, JsonObject samples, JsonObject memory) {
        JsonObject value = copy(sample(ref, program, readings, connected, capturedAt, samples));
        if (eq(text(child(child(program, "symbols"), ref), "runtimeValuePolicy"), "CPU_CAPTURE_ONLY")) {
            String address = text(child(child(program, "symbols"), ref), "memAddress");
            JsonObject reading = child(readings, address);
            boolean captured = has(reading, "actualValue") && !eq(normalized(text(reading, "actualValue")), "unknown");
            put(value, "assumed", false); put(value, "available", captured);
            if (!captured) { put(value, "value", "UNKNOWN"); put(value, "state", "UNKNOWN"); }
            put(value, "source", captured ? "CPU-captured external I/O value" : "Unavailable external I/O value");
            put(value, "reason", captured ? "" : "No established input value; resolve its writer or capture from CPU");
            put(samples, ref, value); return value;
        }
        String resolvedName = text(child(child(program, "symbols"), ref), "name");
        JsonObject indices = object(); boolean indexed = false;
        for (JsonElement entry : indexedLocalRefs(program, ref)) {
            indexed = true; String indexRef = string(entry); String name = text(child(child(program, "symbols"), indexRef), "name");
            JsonObject stored = child(memory, localKey(program, indexRef)); put(indices, name, stored.get("value"));
            if (has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN")) resolvedName = replaceLocalToken(resolvedName, name, text(stored, "value"));
        }
        if (indexed) {
            put(value, "value", "UNKNOWN"); put(value, "state", "UNKNOWN"); put(value, "available", false);
            put(value, "resolvedName", resolvedName); put(value, "indexValues", indices);
            JsonObject reading = child(readings, resolvedName);
            if (has(reading, "actualValue")) {
                put(value, "value", reading.get("actualValue")); put(value, "state", valueState(text(reading, "actualValue")));
                put(value, "available", true); put(value, "reason", ""); put(value, "source", "Resolved indexed reading");
            }
            put(samples, ref, value);
        }
        String key = localKey(program, ref);
        if (indexed || !has(memory, key)) return value;
        JsonObject stored = child(memory, key);
        put(value, "value", stored.get("value")); put(value, "state", text(stored, "state"));
        put(value, "available", has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN"));
        put(value, "reason", flag(value, "available") ? "" : "Earlier assignment is unknown");
        put(value, "source", flag(stored, "assumed") ? "Assumed local initialization (FALSE/0)" : "Calculated assignment");
        put(value, "assumed", flag(stored, "assumed"));
        put(value, "sourceElementId", text(stored, "sourceElementId")); put(value, "writerId", text(stored, "sourceElementId"));
        put(value, "sourceNetworkRefId", text(stored, "sourceNetworkRefId")); put(value, "lastUpdateTime", capturedAt);
        put(samples, ref, value);
        return value;
    }

    public static String outputPower(JsonObject node, String pin) {
        if (eq(pinName(pin), "q") && has(child(node, "timer"), "Q")) return text(child(node, "timer"), "Q");
        for (String name : keys(child(node, "powerOutputs")))
            if (eq(pinName(name), pinName(pin))) return text(child(node, "powerOutputs"), name);
        return has(node, "output") ? text(node, "output") : "UNKNOWN";
    }

    public static String evaluate(String id, JsonObject program, JsonObject network, JsonObject readings, boolean connected, double capturedAt, JsonObject nodes, JsonObject samples, JsonObject visiting, JsonArray issues, JsonObject memory, boolean ordered) {
        if (has(nodes, id)) return text(child(nodes, id), "output");
        if (flag(visiting, id)) { add(issues, "Connection cycle at element " + id + "; its state is unknown."); return "UNKNOWN"; }
        JsonObject elements = child(network, "elements");
        if (!has(elements, id)) { add(issues, "Missing element " + id); return "UNKNOWN"; }
        JsonObject element = child(elements, id);
        String kind = text(element, "kind");
        put(visiting, id, true);
        JsonObject pinStates = object();
        for (JsonElement entry : list(element, "incoming")) {
            JsonObject edge = object(entry);
            String pin = text(edge, "toPin");
            if ((eq(kind, "FUNCTION") || eq(kind, "CALL")) && !powerPin(element, pin, false)) continue;
            if (!has(pinStates, pin)) put(pinStates, pin, array());
            String parent = text(edge, "fromElementId");
            JsonObject source = child(elements, parent);
            boolean dataWire = (eq(text(source, "kind"), "FUNCTION") || eq(text(source, "kind"), "CALL")) && !powerPin(source, text(edge, "fromPin"), true);
            if (ordered) {
                if (!has(nodes, parent)) add(issues, "Upstream element " + parent + " was not evaluated before " + id);
                add(list(pinStates, pin), !dataWire && has(nodes, parent) ? outputPower(child(nodes, parent), text(edge, "fromPin")) : "UNKNOWN");
            } else {
                if (!dataWire) evaluate(parent, program, network, readings, connected, capturedAt, nodes, samples, visiting, issues, memory, false);
                add(list(pinStates, pin), dataWire ? "UNKNOWN" : outputPower(child(nodes, parent), text(edge, "fromPin")));
            }
        }
        JsonArray inputs = array();
        for (String pin : keys(pinStates)) {
            String state = any(list(pinStates, pin));
            add(inputs, contains(list(element, "negatedPins"), pin) ? invert(state) : state);
        }
        if (eq(kind, "OR") && length(inputs) < number(child(element, "templateValues"), "Card")) add(inputs, "UNKNOWN");
        String input = any(inputs);
        JsonObject localInputs = object();
        JsonObject indexInputs = object();
        for (String pin : keys(child(element, "operandRefs"))) {
            String ref = text(child(element, "operandRefs"), pin);
            for (JsonElement entry : indexedLocalRefs(program, ref)) {
                String indexRef = string(entry); put(indexInputs, indexRef, copy(memorySample(indexRef, program, readings, connected, capturedAt, samples, memory)));
            }
            if (writesOperand(element, pin) && !eq(operandDirection(element, pin), "IN_OUT")) continue;
            JsonObject value = memorySample(ref, program, readings, connected, capturedAt, samples, memory);
            if (localKey(program, ref).startsWith("local:")) put(localInputs, pin, copy(value));
        }
        String refId = text(child(element, "operandRefs"), "operand");
        JsonObject operand = object();
        if (!eq(refId, "")) operand = copy(localKey(program, refId).startsWith("local:")
            ? memorySample(refId, program, readings, connected, capturedAt, samples, memory) : sample(refId, program, readings, connected, capturedAt, samples));
        String key = localKey(program, refId);
        if (eq(kind, "CONTACT") && eq(text(child(child(program, "symbols"), refId), "timerMember"), "") && has(memory, key)) {
            JsonObject stored = child(memory, key);
            put(operand, "state", text(stored, "state")); put(operand, "value", stored.get("value"));
            put(operand, "reason", eq(text(stored, "state"), "UNKNOWN") ? "Earlier assignment is unknown" : ""); put(operand, "sourceElementId", text(stored, "sourceElementId"));
            put(operand, "source", flag(stored, "assumed") ? "Assumed local initialization (FALSE/0)" : "Calculated from assignment " + text(stored, "sourceElementId"));
            put(operand, "sourceNetworkRefId", text(stored, "sourceNetworkRefId"));
            put(operand, "writerId", text(stored, "sourceElementId")); put(operand, "available", has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN"));
            put(operand, "lastUpdateTime", capturedAt);
        }
        for (String pin : keys(child(element, "operandRefs"))) sample(text(child(element, "operandRefs"), pin), program, readings, connected, capturedAt, samples);
        JsonObject dataValues = dataInputs(program, element, samples, memory, nodes);
        if (eq(kind, "FUNCTION") || eq(kind, "CALL")) {
            for (String pin : keys(child(element, "operandRefs"))) if (powerPin(element, pin, false) && has(dataValues, pinName(canonicalPin(element, pin))))
                add(inputs, valueState(text(dataValues, pinName(canonicalPin(element, pin)))));
            input = any(inputs);
        }
        if (eq(kind, "FUNCTION") || eq(kind, "CALL")) for (String pin : keys(child(element, "operandRefs"))) {
            if (powerPin(element, pin, false) || (writesOperand(element, pin) && !eq(operandDirection(element, pin), "IN_OUT"))) continue;
            String ref = text(child(element, "operandRefs"), pin); String name = pinName(canonicalPin(element, pin));
            JsonObject value = child(samples, ref);
            if (has(dataValues, name) && !eq(text(dataValues, name), "UNKNOWN") && !eq(normalized(text(dataValues, name)), "")) {
                put(value, "value", dataValues.get(name)); put(value, "available", true); put(value, "reason", "");
            }
        }
        boolean negated = contains(list(element, "negatedPins"), "operand");
        String condition = "UNKNOWN";
        String output = "UNKNOWN";
        String expected = "UNKNOWN";
        boolean defaultedToFalse = false;
        JsonObject calculation = object();
        if (packedTimer(element)) {
            calculation = timerReading(element, readings);
            output = text(calculation, "output");
            condition = output;
            put(samples, "$timer:" + id, copy(calculation));
            if (eq(output, "UNKNOWN") || timerDiagnosticsEnabled()) add(issues, text(element, "instruction") + " " + id + ": " + text(calculation, "reason"));
        }
        else if (s5Timer(element)) {
            boolean offDelay = eq(text(element, "instruction"), "SF") || eq(text(element, "gate"), "Sf")
                || eq(text(element, "instruction"), "---( SF )");
            String start = "UNKNOWN"; String reset = "OFF";
            for (String pin : keys(pinStates)) {
                String canonical = pinName(canonicalPin(element, pin));
                if (eq(canonical, "in")) start = any(list(pinStates, pin));
                if (eq(canonical, "r")) reset = any(list(pinStates, pin));
            }
            if (has(dataValues, "in")) start = valueState(text(dataValues, "in"));
            if (has(dataValues, "r")) reset = valueState(text(dataValues, "r"));
            input = start;
            String q = "UNKNOWN";
            for (String pin : keys(child(element, "operandRefs"))) {
                String canonical = pinName(canonicalPin(element, pin));
                if (!eq(canonical, "operand2") && !eq(canonical, "timer")) continue;
                String ref = text(child(element, "operandRefs"), pin);
                String raw = normalized(text(child(samples, ref), "value"));
                if (eq(raw, "true") || eq(raw, "false")) q = eq(raw, "true") ? "ON" : "OFF";
            }
            if (!offDelay && eq(input, "OFF")) q = "OFF";
            if (offDelay && eq(input, "ON")) q = "ON";
            if (eq(reset, "ON")) q = "OFF";
            else if (eq(reset, "UNKNOWN") && !eq(q, "OFF")) q = "UNKNOWN";
            output = input; condition = q;
            put(calculation, "reset", reset);
            put(calculation, "status", eq(q, "UNKNOWN") ? "UNKNOWN" : "OBSERVED");
            put(calculation, "output", q); put(calculation, "Q", q);
            put(calculation, "reason", "S5 timer start preserves rung power; Q requires a Boolean timer-status reading or timing history.");
            if (eq(q, "UNKNOWN")) add(issues, text(element, "instruction") + " " + id + ": " + text(calculation, "reason"));
        }
        else if (negativeContact(element)) {
            String signal = has(dataValues, "operand1") ? valueState(text(dataValues, "operand1"))
                : has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            String previous = "UNKNOWN";
            for (String pin : keys(child(element, "operandRefs"))) {
                if (!eq(pinName(canonicalPin(element, pin)), "operand1") && !eq(pin, "operand")) continue;
                String ref = text(child(element, "operandRefs"), pin);
                String address = text(child(child(program, "symbols"), ref), "memAddress");
                JsonObject reading = child(readings, address);
                if (has(reading, "previousValue")) previous = valueState(text(reading, "previousValue"));
            }
            condition = eq(signal, "ON") || eq(previous, "OFF") ? "OFF"
                : eq(signal, "OFF") && eq(previous, "ON") ? "ON" : "UNKNOWN";
            JsonArray states = array(); add(states, input); add(states, condition); output = all(states);
            put(calculation, "status", eq(condition, "UNKNOWN") ? "UNKNOWN" : "OK");
            put(calculation, "reason", "Falling-edge contact requires the previous PLC scan; sampled edge memory is not a previous-scan observation.");
            if (eq(condition, "UNKNOWN") && !eq(input, "OFF")) add(issues, "NContact " + id + ": " + text(calculation, "reason"));
        }
        else if (eq(kind, "POWER_RAIL")) output = "ON";
        else if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) {
            output = has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            condition = output;
        }
        else if (eq(kind, "NOT")) output = invert(input);
        else if (eq(text(element, "instruction"), "--|P|--") || eq(text(element, "gate"), "PContact")) { output = input; condition = "ON"; }
        else if (eq(kind, "CONTACT")) {
            condition = has(operand, "state") ? text(operand, "state") : "UNKNOWN";
            if (negated) condition = invert(condition);
            JsonArray states = array(); add(states, input); add(states, condition); output = eq(input, "UNKNOWN") || eq(condition, "UNKNOWN") ? "UNKNOWN" : all(states);
        } else if (eq(kind, "COIL")) {
            output = input; expected = negated ? invert(input) : input;
            String mode = coilMode(element);
            if (!eq(mode, "")) {
                String previous = has(memory, key) ? text(child(memory, key), "state") : has(operand, "state") ? text(operand, "state") : "UNKNOWN";
                String written = eq(mode, "S") ? "ON" : "OFF";
                expected = eq(input, "ON") ? written : eq(input, "OFF") ? previous : eq(previous, written) ? written : "UNKNOWN";
            }
        }
        else if (!eq(comparison(text(element, "instruction")), "")) {
            condition = floatingComparison(program, element, samples, dataValues);
            JsonArray states = array(); add(states, input); add(states, condition); output = all(states);
            if (eq(condition, "UNKNOWN")) add(issues, "Comparison " + id + " requires known compatible operands");
        }
        else if (eq(kind, "OR")) output = any(inputs);
        else if (assignmentInstruction(text(element, "instruction"))) {
            if (!eq(input, "OFF") && (!eq(text(element, "instruction"), "SCALE_X") || eq(input, "ON")))
                calculation = eq(text(element, "instruction"), "SCALE_X") ? calculateScale(dataValues, scaleSourceType(program, element), assignmentType(program, element))
                    : calculateAssignment(text(element, "instruction"), dataValues, assignmentType(program, element));
            else { put(calculation, "status", "UNKNOWN"); put(calculation, "value", "UNKNOWN"); put(calculation, "reason", "Assignment is disabled or its enable is unknown"); }
            put(calculation, "inputs", copy(dataValues));
            output = eq(input, "OFF") ? "OFF" : eq(input, "UNKNOWN") ? "UNKNOWN" : eq(text(calculation, "status"), "OK") ? "ON" : eq(text(calculation, "status"), "ERROR") ? "OFF" : "UNKNOWN";
            if (eq(input, "ON") && !eq(text(calculation, "status"), "OK")) add(issues, text(element, "instruction") + " " + id + ": " + text(calculation, "reason"));
        }
        else if (eq(text(element, "instruction"), "CALCULATE") || eq(text(element, "instruction"), "OR")) {
            JsonObject values = dataValues;
            String operation = text(element, "instruction"); String type = text(child(element, "templateValues"), "SrcType");
            if (eq(type, "")) type = text(child(element, "templateValues"), "Type");
            if (eq(input, "ON")) calculation = eq(operation, "OR") ? calculateOr(values, type, has(child(element, "templateValues"), "Card") ? number(child(element, "templateValues"), "Card") : 2) : calculateEquation(text(element, "equation"), values, type);
            else {
                put(calculation, "value", "UNKNOWN"); put(calculation, "status", "UNKNOWN");
                put(calculation, "reason", operation + (eq(input, "OFF") ? " is disabled" : " enable input is unknown"));
            }
            put(calculation, "inputs", values); put(calculation, "equation", text(element, "equation"));
            output = eq(input, "OFF") ? "OFF" : eq(input, "UNKNOWN") ? "UNKNOWN" : eq(text(calculation, "status"), "OK") ? "ON" : "OFF";
            if (!eq(text(calculation, "status"), "OK")) add(issues, operation + " " + id + ": " + text(calculation, "reason"));
        }
        else if ((eq(kind, "FUNCTION") || eq(kind, "CALL")) && powerPin(element, "EN", false) && powerPin(element, "ENO", true)) output = any(inputs);
        else add(issues, "Unsupported element " + id + ": " + text(element, "gate"));
        JsonObject powerOutputs = object(); String enableInput = "";
        if ((eq(kind, "FUNCTION") || eq(kind, "CALL")) && powerPin(element, "EN", false) && powerPin(element, "ENO", true)) {
            JsonArray enableStates = array();
            for (String pin : keys(pinStates)) if (eq(pinName(canonicalPin(element, pin)), "en")) {
                String state = any(list(pinStates, pin));
                add(enableStates, contains(list(element, "negatedPins"), pin) ? invert(state) : state);
            }
            if (has(dataValues, "en")) add(enableStates, valueState(text(dataValues, "en")));
            enableInput = any(enableStates);
            String enableOutput = eq(text(element, "instruction"), "SCALE_X") ? output : enableInput;
            put(powerOutputs, "ENO", enableOutput);
            // Enable power is independent of calculations. Explicit outputs
            // such as timer/latch Q retain their own instruction behavior.
            boolean otherOutput = packedTimer(element) || eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS");
            for (JsonElement pin : list(element, "powerOutputs")) if (!eq(pinName(string(pin)), "eno")) otherOutput = true;
            if (!otherOutput) output = enableOutput;
        }
        if (contains(list(element, "negatedPins"), "out")) output = invert(output);
        JsonArray writeHistory = array();
        for (String pin : keys(child(element, "operandRefs"))) {
            if (negativeContact(element) || s5Timer(element) || eq(text(element, "instruction"), "--|P|--") || eq(text(element, "gate"), "PContact")) break;
            if (!writesOperand(element, pin)) continue;
            String writtenKey = localKey(program, text(child(element, "operandRefs"), pin));
            if (eq(writtenKey, "") || length(indexedLocalRefs(program, text(child(element, "operandRefs"), pin))) > 0) continue;
            JsonObject previous = has(memory, writtenKey) ? copy(child(memory, writtenKey)) : object();
            boolean conditionalWrite = (eq(kind, "FUNCTION") || eq(kind, "CALL")) && !packedTimer(element)
                && !eq(text(element, "instruction"), "SR") && !eq(text(element, "instruction"), "RS");
            if (conditionalWrite && (eq(input, "OFF") || eq(text(calculation, "status"), "ERROR"))) continue;
            JsonObject stored = object();
            String state = eq(kind, "COIL") ? expected : "UNKNOWN";
            if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) state = output;
            put(stored, "state", state); put(stored, "sourceElementId", id);
            put(stored, "sourceNetworkRefId", text(network, "refId"));
            if (packedTimer(element)) {
                String timerPin = eq(pinName(canonicalPin(element, pin)), "q") ? "Q" : eq(pinName(canonicalPin(element, pin)), "et") ? "ET" : "";
                if (!eq(timerPin, "") && has(child(calculation, "values"), timerPin)) {
                    JsonObject timerValues = child(calculation, "values");
                    put(stored, "value", timerValues.get(timerPin));
                    if (eq(timerPin, "Q")) put(stored, "state", output);
                }
            }
            if (!eq(state, "UNKNOWN")) put(stored, "value", eq(state, "ON"));
            if (eq(text(calculation, "status"), "OK") && (assignmentInstruction(text(element, "instruction"))
                    || eq(pinName(pin), "out"))) {
                put(stored, "value", calculation.get("value"));
                put(stored, "state", valueState(text(calculation, "value")));
            }
            if (conditionalWrite && eq(input, "UNKNOWN")) {
                if (has(previous, "value") && has(stored, "value") && eq(text(previous, "value"), text(stored, "value"))) stored = copy(previous);
                else { put(stored, "value", "UNKNOWN"); put(stored, "state", "UNKNOWN"); put(stored, "conditional", true); }
            }
            put(memory, writtenKey, stored);
            if (writtenKey.startsWith("local:")) {
                JsonObject write = object(); put(write, "name", text(child(child(program, "symbols"), text(child(element, "operandRefs"), pin)), "name"));
                put(write, "elementId", id); put(write, "networkRefId", text(network, "refId")); put(write, "networkPosition", number(network, "position"));
                put(write, "instruction", text(element, "instruction")); put(write, "pin", pin); put(write, "enabled", input);
                put(write, "before", previous.get("value")); put(write, "after", stored.get("value"));
                add(writeHistory, write); if (has(memory, "$localWrites")) add(list(memory, "$localWrites"), write);
            }
            state = text(stored, "state");
                if (eq(pin, "operand") && eq(text(child(child(program, "symbols"), refId), "memAddress"), "")) {
                put(operand, "state", state); put(operand, "value", stored.get("value"));
                put(operand, "reason", "Computed local write"); put(operand, "lastUpdateTime", capturedAt);
                put(operand, "sourceElementId", "");
                put(operand, "available", has(stored, "value") && !eq(text(stored, "value"), "UNKNOWN"));
            }
        }
        JsonObject node = object();
        put(node, "id", id); put(node, "kind", kind); put(node, "gate", text(element, "gate"));
        put(node, "input", input); put(node, "condition", condition); put(node, "output", output);
        if (!eq(enableInput, "")) { put(node, "enableInput", enableInput); put(node, "powerOutputs", powerOutputs); }
        put(node, "inputStates", pinStates);
        put(node, "localInputs", localInputs); put(node, "indexInputs", indexInputs); put(node, "localWrites", writeHistory);
        if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) {
            JsonObject latchOutputs = object();
            if (eq(output, "UNKNOWN")) put(latchOutputs, "Q", "UNKNOWN");
            else put(latchOutputs, "Q", eq(output, "ON"));
            put(node, "dataOutputs", latchOutputs);
        }
        put(node, "expectedValue", expected); put(node, "negated", negated);
        put(node, "defaultedToFalse", defaultedToFalse);
        if (eq(kind, "FUNCTION") || eq(kind, "CALL")) put(node, "dataInputs", dataValues);
        if (s5Timer(element) || negativeContact(element)) put(node, "calculation", calculation);
        if (s5Timer(element)) {
            put(node, "timer", calculation); JsonObject timerOutputs = object();
            String q = text(calculation, "Q");
            if (eq(q, "UNKNOWN")) put(timerOutputs, "Q", "UNKNOWN"); else put(timerOutputs, "Q", eq(q, "ON"));
            put(timerOutputs, "BI", "UNKNOWN"); put(timerOutputs, "BCD", "UNKNOWN");
            put(node, "dataOutputs", timerOutputs);
        }
        if (packedTimer(element)) {
            put(node, "timer", calculation); put(node, "calculation", calculation);
            JsonObject timerOutputs = object(); JsonObject timerValues = child(calculation, "values");
            put(timerOutputs, "Q", has(timerValues, "Q") ? text(timerValues, "Q") : "UNKNOWN");
            put(timerOutputs, "ET", has(timerValues, "ET") ? text(timerValues, "ET") : "UNKNOWN");
            put(node, "dataOutputs", timerOutputs);
        }
        if (assignmentInstruction(text(element, "instruction")) || eq(text(element, "instruction"), "CALCULATE") || eq(text(element, "instruction"), "OR")) {
            put(node, "calculation", calculation); JsonObject dataOutputs = object();
            if (assignmentInstruction(text(element, "instruction"))) {
                for (String pin : keys(child(element, "pinDirections"))) if ((eq(operandDirection(element, pin), "OUTPUT") || eq(operandDirection(element, pin), "RETURN")) && !powerPin(element, pin, true)) put(dataOutputs, pin, calculation.get("value"));
                for (String pin : keys(child(element, "operandRefs"))) if (writesOperand(element, pin) && !powerPin(element, pin, true)) put(dataOutputs, pin, calculation.get("value"));
            } else put(dataOutputs, "OUT", calculation.get("value"));
            put(node, "dataOutputs", dataOutputs);
        }
        JsonArray comparisonOperands = array();
        if (!eq(comparison(eq(text(element, "instruction"), "") ? text(element, "gate") : text(element, "instruction")), "")) {
            for (String pin : keys(child(element, "operandRefs"))) {
                String name = pinName(pin);
                if (!eq(name, "operand1") && !eq(name, "operand2") && !eq(name, "in1") && !eq(name, "in2")) continue;
                String ref = text(child(element, "operandRefs"), pin);
                JsonObject value = copy(sample(ref, program, readings, connected, capturedAt, samples));
                if (has(dataValues, name)) put(value, "value", dataValues.get(name));
                put(value, "pin", pin); put(value, "available", has(value, "value"));
                if (has(value, "value")) put(value, "reason", "");
                add(comparisonOperands, value); put(samples, ref, copy(value));
            }
        }
        put(node, "comparisonOperands", comparisonOperands);
        if (!eq(refId, "")) put(node, "operand", operand);
        if (!eq(refId, "") && !eq(key, "")) put(samples, refId, copy(operand));
        put(nodes, id, node); put(visiting, id, false);
        return output;
    }

    public static void traceOff(String id, JsonObject network, JsonObject nodes, JsonObject visited, JsonArray blockers) {
        if (has(visited, id) || !has(nodes, id) || !eq(text(child(nodes, id), "output"), "OFF")) return;
        put(visited, id, true);
        JsonObject node = child(nodes, id);
        String source = text(child(node, "operand"), "sourceElementId");
        // A local coil dependency continues the trace; it is not another root blocker.
        if (eq(text(node, "kind"), "CONTACT") && eq(text(node, "condition"), "OFF") && eq(source, "")) add(blockers, id);
        if (!eq(source, "") && eq(text(child(node, "operand"), "sourceNetworkRefId"), text(network, "refId"))) traceOff(source, network, nodes, visited, blockers);
        for (JsonElement edge : list(child(child(network, "elements"), id), "incoming")) traceOff(text(object(edge), "fromElementId"), network, nodes, visited, blockers);
    }

    public static JsonObject captureSnapshot(JsonObject program, JsonObject network, JsonArray writerIds, JsonObject readings, boolean connected, double capturedAt) {
        JsonObject memory = initialLocalMemory(program, capturedAt); JsonObject result = object(); JsonObject allSamples = object();
        JsonArray plan = explorationPlan(program, network, writerIds);
        for (JsonElement networkEntry : orderedNetworks(program)) {
            JsonObject candidate = object(networkEntry);
            for (JsonElement stepEntry : plan) {
                JsonObject step = object(stepEntry);
                if (eq(text(candidate, "refId"), text(step, "networkRefId"))) {
                    result = captureNetworkSnapshot(program, candidate, list(step, "writerIds"), readings, connected, capturedAt, memory);
                    JsonObject capturedSamples = child(result, "samples");
                    for (String ref : keys(capturedSamples)) put(allSamples, ref, capturedSamples.get(ref));
                }
            }
        }
        if (!has(result, "nodes")) result = captureNetworkSnapshot(program, network, writerIds, readings, connected, capturedAt, memory);
        JsonObject capturedSamples = child(result, "samples");
        for (String ref : keys(capturedSamples)) put(allSamples, ref, capturedSamples.get(ref));
        put(result, "samples", allSamples);
        return result;
    }

    public static JsonObject captureNetworkSnapshot(JsonObject program, JsonObject network, JsonArray writerIds, JsonObject readings, boolean connected, double capturedAt, JsonObject memory) {
        if (eq(text(network, "executionModel"), "CONTROL_FLOW")) {
            JsonObject result = object(); JsonArray issues = array();
            add(issues, "Indexed STL/SCL requires control-flow and expression/state evaluation; no output values are inferred by the linear LAD evaluator.");
            for (String ref : keys(child(program, "symbols"))) {
                String key = localKey(program, ref);
                if (!key.startsWith("local:")) continue;
                JsonObject unknown = object(); put(unknown, "value", "UNKNOWN"); put(unknown, "state", "UNKNOWN");
                put(unknown, "assumed", false); put(unknown, "source", "STL/SCL execution not evaluated"); put(memory, key, unknown);
            }
            put(result, "capturedAt", capturedAt); put(result, "nodes", object()); put(result, "samples", object());
            put(result, "localValues", object()); put(result, "localWrites", array()); put(result, "executionOrder", array());
            put(result, "writerIds", writerIds); put(result, "issues", issues); put(result, "simulated", false);
            put(result, "evaluationStatus", "requires_control_flow_evaluation");
            put(result, "networkRefId", text(network, "refId")); return result;
        }

        JsonObject nodes = object(); JsonObject samples = object(); JsonArray issues = array();
        JsonArray blockers = array(); JsonObject explained = object(); JsonArray connections = array();
        JsonArray dependencies = array();
        JsonObject required = requiredElements(program, network, writerIds);
        JsonArray executionOrder = array();
        boolean ordered = length(list(network, "executionOrder")) > 0;
        if (ordered) {
            for (JsonElement entry : list(network, "executionOrder")) {
                String id = string(entry);
                if (has(required, id)) {
                    evaluate(id, program, network, readings, connected, capturedAt, nodes, samples, object(), issues, memory, true);
                    add(executionOrder, id);
                }
            }
        } else add(issues, "Execution order unavailable; local write dependencies cannot be resolved.");
        String coilId = "";
        for (JsonElement entry : writerIds) {
            String id = string(entry);
            if (eq(coilId, "")) coilId = id;
            if (!ordered) evaluate(id, program, network, readings, connected, capturedAt, nodes, samples, object(), issues, memory, false);
            else if (!has(nodes, id)) add(issues, "Writer " + id + " is missing from execution order");
            if (eq(text(child(nodes, id), "expectedValue"), "OFF")) traceOff(id, network, nodes, explained, blockers);
        }
        for (String id : keys(nodes)) {
            String writer = text(child(child(nodes, id), "operand"), "sourceElementId");
            if (!eq(writer, "")) {
                JsonObject dependency = object(); put(dependency, "reader", id); put(dependency, "writer", writer);
                put(dependency, "writerNetworkRefId", text(child(child(nodes, id), "operand"), "sourceNetworkRefId")); add(dependencies, dependency);
            }
            for (String pin : keys(child(child(nodes, id), "localInputs"))) {
                JsonObject value = child(child(child(nodes, id), "localInputs"), pin);
                String source = text(value, "sourceElementId");
                if (eq(source, "") || (eq(pin, "operand") && eq(source, writer))) continue;
                JsonObject dependency = object(); put(dependency, "reader", id); put(dependency, "pin", pin); put(dependency, "writer", source);
                put(dependency, "writerNetworkRefId", text(value, "sourceNetworkRefId")); add(dependencies, dependency);
            }
            for (JsonElement entry : list(child(child(network, "elements"), id), "incoming")) {
                if (has(nodes, text(object(entry), "fromElementId"))) add(connections, entry);
            }
        }
        JsonObject result = object();
        put(result, "capturedAt", capturedAt); put(result, "programName", text(program, "name"));
        put(result, "relationId", program.get("relationId")); put(result, "networkRefId", text(network, "refId"));
        put(result, "coilId", coilId); put(result, "writerIds", writerIds); put(result, "nodes", nodes); put(result, "samples", samples);
        put(result, "executionOrder", executionOrder);
        put(result, "signalDependencies", dependencies); put(result, "simulated", false);
        JsonObject localValues = object();
        for (String key : keys(memory)) if (key.startsWith("local:")) put(localValues, slice(key, 6, stringLength(key)), child(memory, key));
        put(result, "localValues", localValues); put(result, "localWrites", list(memory, "$localWrites"));
        put(result, "localInitialization", "Assumed FALSE/0 at block entry");
        put(result, "blockingContactIds", blockers); put(result, "issues", issues); put(result, "connections", connections);
        return result;
    }

    public static String color(String id, JsonObject snapshot) {
        if (eq(id, "$power")) return "#32e600";
        if (!has(snapshot, "nodes")) return stateColor("UNKNOWN");
        JsonObject nodes = child(snapshot, "nodes");
        if (!has(nodes, id)) return stateColor("UNKNOWN");
        String state = text(child(nodes, id), "output");
        return wireColor(state);
    }

    public static String stateColor(String state) { return eq(state, "ON") ? "#32e600" : eq(state, "OFF") ? "#2455ff" : "#cbd0d8"; }

    public static String wireColor(String state) { return eq(state, "OFF") ? "#2455ff" : stateColor(state); }

    public static String wireStyle(String stroke) { return " stroke=\"" + stroke + "\" stroke-linecap=\"round\"" + (eq(stroke, "#2455ff") || eq(stroke, "#cbd0d8") ? " stroke-dasharray=\"3 4\"" : ""); }

    public static JsonArray wrapSignal(String value) {
        JsonArray lines = array(); String line = ""; int offset = 0;
        for (String part : parts(value, ".")) {
            String segment = part;
            if (offset + stringLength(part) < stringLength(value)) segment += ".";
            offset += stringLength(part) + 1;
            if (!eq(line, "") && stringLength(line) + stringLength(segment) > 25) { add(lines, line); line = ""; }
            line += segment;
        }
        if (!eq(line, "")) add(lines, line);
        return lines;
    }

    public static String canonicalPin(JsonObject element, String name) {
        for (String alias : keys(child(element, "pinAliases"))) if (eq(pinName(alias), pinName(name))) return text(child(element, "pinAliases"), alias);
        String inout = ""; int count = 0;
        for (String pin : keys(child(element, "pinDirections"))) if (eq(text(child(element, "pinDirections"), pin), "IN_OUT")) { inout = pin; count++; }
        return eq(pinName(name), "operand") && count == 1 ? inout : name;
    }

    public static boolean powerPin(JsonObject element, String pin, boolean output) {
        if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) {
            if (output && eq(pinName(pin), "q")) return true;
            if (!output && (eq(pinName(pin), "s") || eq(pinName(pin), "s1") || eq(pinName(pin), "r") || eq(pinName(pin), "r1"))) return true;
        }
        String field = output ? "powerOutputs" : "powerInputs";
        if (!has(element, field)) return eq(pinName(pin), output ? "eno" : "en");
        for (JsonElement entry : list(element, field)) if (eq(pinName(string(entry)), pinName(pin))) return true;
        return false;
    }

    public static void addPin(JsonObject pins, JsonObject element, String name, String direction, String connection) {
        name = canonicalPin(element, name); String key = pinName(name);
        if (!has(pins, key)) {
            JsonObject pin = object(); put(pin, "name", name); put(pin, "direction", direction);
            put(pin, "power", powerPin(element, name, false) || powerPin(element, name, true)); put(pin, "connections", array()); put(pins, key, pin);
        }
        JsonObject pin = child(pins, key);
        if (eq(text(pin, "direction"), "") && !eq(direction, "")) put(pin, "direction", direction);
        if (!eq(connection, "") && !contains(list(pin, "connections"), connection)) add(list(pin, "connections"), connection);
    }

    public static String symbolText(JsonObject program, String ref) {
        JsonObject symbol = child(child(program, "symbols"), ref);
        String label = eq(text(symbol, "name"), "") ? ref : text(symbol, "name");
        if (!eq(text(symbol, "memAddress"), "")) label += " [" + text(symbol, "memAddress") + "]";
        if (!eq(text(symbol, "type"), "")) label += " · " + text(symbol, "type");
        if (!eq(text(symbol, "address"), "")) label += " · " + text(symbol, "address");
        return label;
    }

    public static String instructionTitle(JsonObject element) {
        String title = eq(text(element, "instruction"), "") ? text(element, "gate") : text(element, "instruction");
        if (eq(text(element, "kind"), "CALL") && !eq(title, "") && !title.startsWith("\"")) title = "\"" + title + "\"";
        return title;
    }

    public static JsonArray instanceLabelLines(JsonObject element) {
        JsonArray lines = array();
        if (has(element, "instanceDbNumber")) add(lines, "%DB" + numeric(number(element, "instanceDbNumber")));
        String name = text(element, "instanceName");
        if (eq(text(element, "kind"), "CALL") && !eq(name, "") && !name.startsWith("\"") && !name.startsWith("#")) name = "\"" + name + "\"";
        for (int offset = 0; offset < stringLength(name); offset += 26) add(lines, slice(name, offset, offset + 26));
        return lines;
    }

    public static JsonObject instructionGeometry(JsonObject program, JsonObject network, String id) {
        JsonObject element = child(child(network, "elements"), id); JsonObject pins = object();
        if (flag(child(child(program, "symbols"), text(element, "calleeSymbolRefId")), "failSafe") && powerPin(element, "EN", false))
            addPin(pins, element, "EN", "INPUT", "");
        for (String name : keys(child(element, "pinDirections"))) addPin(pins, element, name, text(child(element, "pinDirections"), name), "");
        for (String name : keys(child(element, "operandRefs"))) {
            String ref = text(child(element, "operandRefs"), name);
            addPin(pins, element, name, text(child(element, "pinDirections"), canonicalPin(element, name)), symbolText(program, ref));
            if (flag(child(child(program, "symbols"), ref), "failSafe"))
                put(child(pins, pinName(canonicalPin(element, name))), "failSafe", true);
        }
        for (JsonElement entry : list(element, "incoming")) {
            JsonObject edge = object(entry); String from = text(edge, "fromElementId"); JsonObject source = child(child(network, "elements"), from);
            addPin(pins, element, text(edge, "toPin"), "INPUT", eq(from, "$power") ? "Power rail" : (eq(text(source, "instruction"), "") ? text(source, "gate") : text(source, "instruction")) + " #" + from + "." + text(edge, "fromPin"));
        }
        for (JsonElement entry : list(element, "outgoing")) {
            JsonObject edge = object(entry); String to = text(edge, "toElementId"); JsonObject target = child(child(network, "elements"), to);
            addPin(pins, element, text(edge, "fromPin"), "OUTPUT", (eq(text(target, "instruction"), "") ? text(target, "gate") : text(target, "instruction")) + " #" + to + "." + text(edge, "toPin"));
        }
        for (JsonElement entry : list(network, "wires")) {
            JsonObject wire = object(entry);
            for (JsonElement ownEntry : list(wire, "pins")) {
                JsonObject own = object(ownEntry);
                if (!eq(text(own, "kind"), "ELEMENT") || !eq(text(own, "nodeId"), id)) continue;
                String name = text(own, "name"); addPin(pins, element, name, "", flag(wire, "powerRail") ? "Power rail" : "");
                for (JsonElement otherEntry : list(wire, "pins")) {
                    JsonObject other = object(otherEntry);
                    if (eq(text(other, "kind"), "OPERAND")) addPin(pins, element, name, "", symbolText(program, text(child(child(network, "operands"), text(other, "nodeId")), "symbolRefId")));
                    else if (eq(text(other, "kind"), "OPEN")) addPin(pins, element, name, "", "Open connection");
                    else if (!eq(text(other, "nodeId"), id)) {
                        JsonObject peer = child(child(network, "elements"), text(other, "nodeId"));
                        addPin(pins, element, name, "", (eq(text(peer, "instruction"), "") ? text(peer, "gate") : text(peer, "instruction")) + " #" + text(other, "nodeId") + "." + text(other, "name"));
                    }
                }
            }
        }
        JsonArray left = array(); JsonArray right = array(); JsonArray types = array();
        JsonArray groups = array(); add(groups, "INPUT"); add(groups, "OUTPUT"); add(groups, "RETURN"); add(groups, "IN_OUT"); add(groups, "");
        for (int priority = 0; priority < 2; priority++) for (JsonElement group : groups) for (String key : keys(pins)) {
            JsonObject pin = child(pins, key); if (!eq(text(pin, "direction"), string(group))) continue;
            String name = pinName(text(pin, "name"));
            boolean timerFlow = s5Timer(element) && (eq(name, "in") || eq(name, "out") || eq(name, "q"));
            if ((priority == 0) != timerFlow) continue;
            JsonArray labels = array();
            for (JsonElement connection : list(pin, "connections")) add(labels, head(visible(string(connection))));
            String label = length(labels) == 0 ? "Not connected" : join(labels, "; "); JsonArray lines = wrapSignal(label);
            double cardWidth = 18; for (JsonElement line : lines) cardWidth = Math.max(cardWidth, measure(string(line), 10) + 10);
            put(pin, "labelLines", lines); put(pin, "cardWidth", cardWidth); put(pin, "cardHeight", Math.max(20, length(lines) * 12 + 8));
            put(pin, "rowHeight", flag(pin, "power") ? 28 : number(pin, "cardHeight") + 8);
            if (eq(string(group), "OUTPUT") || eq(string(group), "RETURN")) add(right, pin); else add(left, pin);
        }
        for (String key : keys(child(element, "templateValues"))) {
            if (normalized(key).contains("type") && !contains(types, text(child(element, "templateValues"), key))) add(types, text(child(element, "templateValues"), key));
        }
        String title = instructionTitle(element);
        double leftLabel = 0; double rightLabel = 0;
        for (JsonElement pin : left) leftLabel = Math.max(leftLabel, measure(text(object(pin), "name"), 10));
        for (JsonElement pin : right) rightLabel = Math.max(rightLabel, measure(text(object(pin), "name"), 10));
        double half = Math.ceil(Math.max(Math.max(144, leftLabel + rightLabel + 30), Math.max(measure(title, 11) + 24, measure(join(types, " / "), 10) + 24)) / 2);
        if (!eq(text(element, "equation"), "")) half = Math.max(half, Math.ceil((measure(text(element, "equation"), 10) + 24) / 2));
        double leftY = 0; double rightY = 0; double leftExtent = half; double rightExtent = half;
        for (JsonElement entry : left) { JsonObject pin = object(entry); put(pin, "y", leftY); leftY += number(pin, "rowHeight"); if (!flag(pin, "power")) leftExtent = Math.max(leftExtent, half + number(pin, "cardWidth") + 20); }
        for (JsonElement entry : right) { JsonObject pin = object(entry); put(pin, "y", rightY); rightY += number(pin, "rowHeight"); if (!flag(pin, "power")) rightExtent = Math.max(rightExtent, half + number(pin, "cardWidth") + 20); }
        JsonObject result = object();
        put(result, "left", left); put(result, "right", right); put(result, "types", types); put(result, "halfWidth", half);
        put(result, "top", length(types) > 0 ? -42 : -28); put(result, "bottom", Math.max(Math.max(leftY, rightY), 28) - 14);
        if (eq(text(element, "kind"), "CALL") && has(element, "calleeBlockNumber")) put(result, "top", number(result, "top") - 14);
        if (!eq(text(element, "equation"), "")) put(result, "top", number(result, "top") - 16);
        JsonArray instanceLabels = instanceLabelLines(element);
        double instanceLines = length(instanceLabels);
        for (JsonElement line : instanceLabels) {
            leftExtent = Math.max(leftExtent, measure(string(line), 10) / 2 + 6);
            rightExtent = Math.max(rightExtent, measure(string(line), 10) / 2 + 6);
        }
        JsonArray operandLabelLines = array();
        if (eq(title, "SR") || eq(title, "RS")) {
            JsonObject operandSymbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            if (!eq(text(operandSymbol, "address"), "")) add(operandLabelLines, text(operandSymbol, "address"));
            for (JsonElement line : wrapSignal(text(operandSymbol, "name"))) if (!eq(string(line), "")) add(operandLabelLines, line);
            for (JsonElement line : operandLabelLines) {
                leftExtent = Math.max(leftExtent, measure(string(line), 10) / 2 + 6);
                rightExtent = Math.max(rightExtent, measure(string(line), 10) / 2 + 6);
            }
        }
        put(result, "operandLabelLines", operandLabelLines);
        instanceLines += length(operandLabelLines);
        put(result, "topExtent", Math.max(65, -number(result, "top") + 18 + Math.max(0, instanceLines - 1) * 12));
        String cmp = comparison(title);
        if (!eq(cmp, "")) {
            double extent = 0; half = Math.max(18, Math.max(Math.ceil(measure(join(types, " / "), 10) / 2) + 5, Math.ceil(measure(cmp, 11) / 2) + 5));
            for (int index = 1; index <= 2; index++) {
                JsonArray lines = array(); JsonObject pin = child(pins, "operand" + numeric(index));
                if (!has(pin, "name")) pin = child(pins, "in" + numeric(index));
                for (JsonElement connection : list(pin, "connections")) {
                    String address = ""; int field = 0;
                    for (String part : parts(visible(string(connection)), " · ")) { if (field >= 2) address += (eq(address, "") ? "" : " · ") + part; field++; }
                    if (!eq(address, "")) add(lines, address);
                    for (JsonElement line : wrapSignal(head(visible(string(connection))))) add(lines, line);
                }
                if (length(lines) == 0) add(lines, "Not connected");
                for (JsonElement line : lines) extent = Math.max(extent, measure(string(line), 10) / 2 + 6);
                put(result, "operand" + numeric(index) + "Lines", lines);
                put(result, "operand" + numeric(index) + "FailSafe", flag(pin, "failSafe"));
            }
            extent = Math.max(extent, half + 18); leftExtent = extent; rightExtent = extent;
            put(result, "comparison", cmp); put(result, "halfWidth", half); put(result, "top", -16);
            put(result, "bottom", 25 + length(list(result, "operand2Lines")) * 12); put(result, "topExtent", 25 + length(list(result, "operand1Lines")) * 12);
        }
        if (packedTimer(element) && timerDiagnosticsEnabled()) { leftExtent = Math.max(leftExtent, 110); rightExtent = Math.max(rightExtent, 110); }
        put(result, "leftExtent", leftExtent); put(result, "rightExtent", rightExtent); put(result, "width", leftExtent + rightExtent);
        put(result, "height", number(result, "bottom") + (packedTimer(element) && timerDiagnosticsEnabled() ? 30 : 0));
        return result;
    }

    public static JsonObject pinPoint(JsonObject block, String name, boolean output) {
        JsonObject result = object(); double x = (output ? 1 : -1) * number(block, "halfWidth"); double y = 0;
        if (eq(pinName(name), "operand")) {
            int count = 0; String inout = "";
            for (JsonElement entry : list(block, "left")) if (eq(text(object(entry), "direction"), "IN_OUT")) { count++; inout = text(object(entry), "name"); }
            if (count == 1) name = inout;
        }
        if (has(block, "comparison")) {
            if (eq(pinName(name), "operand1") || eq(pinName(name), "operand2")) { x = 0; y = eq(pinName(name), "operand1") ? -16 : 16; }
        } else {
            for (JsonElement entry : list(block, "left")) if (eq(pinName(text(object(entry), "name")), pinName(name))) { x = -number(block, "halfWidth"); y = number(object(entry), "y"); }
            for (JsonElement entry : list(block, "right")) if (eq(pinName(text(object(entry), "name")), pinName(name))) { x = number(block, "halfWidth"); y = number(object(entry), "y"); }
        }
        put(result, "x", x); put(result, "y", y); return result;
    }

    public static boolean railAnchored(JsonObject element) {
        for (JsonElement entry : list(element, "incoming")) if (eq(text(object(entry), "fromElementId"), "$power") && eq(pinName(text(object(entry), "toPin")), "en")) return true;
        return false;
    }

    public static void incomingChain(String id, JsonObject elements, JsonObject positions, JsonObject chain) {
        if (eq(id, "$power") || !has(positions, id) || has(chain, id) || railAnchored(child(elements, id))) return;
        put(chain, id, true);
        for (JsonElement entry : list(child(elements, id), "incoming")) incomingChain(text(object(entry), "fromElementId"), elements, positions, chain);
    }

    public static JsonObject scene(JsonObject program, JsonObject network) {
        JsonObject blocks = object(); JsonObject elements = child(network, "elements");
        for (String id : keys(elements)) if (eq(text(child(elements, id), "kind"), "FUNCTION") || eq(text(child(elements, id), "kind"), "CALL")) put(blocks, id, instructionGeometry(program, network, id));
        JsonObject layout = layoutSized(network, blocks); JsonObject positions = child(layout, "positions"); double nextTop = 65;
        for (JsonElement entry : list(network, "rungs")) {
            JsonArray ids = list(object(entry), "elementIds"); double top = nextTop;
            boolean first = true;
            for (String id : byX(ids, positions)) { double extent = has(child(blocks, id), "topExtent") ? number(child(blocks, id), "topExtent") : 65; double value = number(child(positions, id), "y") - extent; top = first ? value : Math.min(top, value); first = false; }
            double shift = Math.max(0, nextTop - top);
            for (String id : byX(ids, positions)) put(child(positions, id), "y", number(child(positions, id), "y") + shift);
            for (String id : byX(ids, positions)) {
                JsonObject block = child(blocks, id); JsonObject position = child(positions, id);
                if (has(blocks, id) && !has(block, "comparison")) {
                    double nextY = 0;
                    for (JsonElement pinEntry : list(block, "left")) {
                        JsonObject pin = object(pinEntry); double sourceY = number(pin, "y"); boolean found = false;
                        double below = number(pin, "rowHeight");
                        for (JsonElement edgeEntry : list(child(elements, id), "incoming")) {
                            JsonObject edge = object(edgeEntry); String source = text(edge, "fromElementId");
                            if (!eq(pinName(text(edge, "toPin")), pinName(text(pin, "name"))) || !has(positions, source)) continue;
                            double value = number(child(positions, source), "y") + (has(blocks, source) ? number(pinPoint(child(blocks, source), text(edge, "fromPin"), true), "y") : 0) - number(position, "y");
                            if (railAnchored(child(elements, id))) {
                                JsonObject chain = object(); incomingChain(source, elements, positions, chain);
                                if (has(chain, source)) {
                                    double above = 0;
                                    double outputY = number(position, "y") + value;
                                    for (String ancestor : keys(chain)) {
                                        JsonObject size = child(blocks, ancestor);
                                        double relativeY = number(child(positions, ancestor), "y") - outputY;
                                        above = Math.max(above, (has(size, "topExtent") ? number(size, "topExtent") : 60) - relativeY);
                                        below = Math.max(below, relativeY + (has(size, "bottom") ? number(size, "bottom") : 35) + 10);
                                    }
                                    double destination = Math.max(sourceY, nextY + above);
                                    double delta = destination - value;
                                    for (String ancestor : keys(chain)) put(child(positions, ancestor), "y", number(child(positions, ancestor), "y") + delta);
                                    value = destination;
                                }
                            }
                            sourceY = found ? Math.max(sourceY, value) : value; found = true;
                        }
                        double y = Math.max(nextY, sourceY); put(pin, "y", y); nextY = y + below;
                    }
                    put(block, "bottom", Math.max(number(block, "bottom"), nextY - 14));
                }
            }
            double finalTop = nextTop; boolean firstPosition = true;
            for (String id : byX(ids, positions)) {
                JsonObject block = child(blocks, id);
                double value = number(child(positions, id), "y") - (has(block, "topExtent") ? number(block, "topExtent") : 60);
                finalTop = firstPosition ? value : Math.min(finalTop, value); firstPosition = false;
            }
            double compactShift = nextTop - finalTop;
            for (String id : byX(ids, positions)) {
                JsonObject position = child(positions, id); JsonObject block = child(blocks, id);
                put(position, "y", number(position, "y") + compactShift);
                nextTop = Math.max(nextTop, number(position, "y") + (has(blocks, id) ? number(block, "bottom") : 35) + 35);
            }
        }
        put(layout, "height", Math.max(185, nextTop));
        JsonObject result = object(); put(result, "layout", layout); put(result, "blocks", blocks); return result;
    }

    public static String relationBlockType(double relationId) {
        double family = Math.floor(relationId / 65536) % 65536;
        if (family == 0x8a12) return "FB";
        if (family == 0x8a13) return "FC";
        if (family == 0x8a32) return "OB";
        return "";
    }

    public static String programBlockType(JsonObject program) {
        String type = text(program, "blockType");
        if (eq(type, "FB") || eq(type, "FC") || eq(type, "OB")) return type;
        type = relationBlockType(number(program, "relationId"));
        return eq(type, "") ? "BLOCK" : type;
    }

    public static String callBlockType(JsonObject program, JsonObject element) {
        String type = text(element, "calleeBlockType");
        if (eq(type, "")) type = text(child(child(program, "symbols"), text(element, "calleeSymbolRefId")), "calleeBlockType");
        if (eq(type, "")) type = text(child(child(program, "symbols"), text(element, "interfaceSymbolRefId")), "calleeBlockType");
        if (eq(type, "")) type = relationBlockType(number(element, "calleeRelationId"));
        return eq(type, "FB") || eq(type, "OB") ? type : "FC";
    }

    public static String svgText(double x, double y, String anchor, String fill, double size, String value) {
        return "<text x=\"" + numeric(x) + "\" y=\"" + numeric(y) + "\" text-anchor=\"" + anchor + "\" fill=\"" + fill + "\" font-size=\"" + numeric(size) + "\">" + escape(value) + "</text>";
    }

    public static String svgLabel(double x, double y, String anchor, String fill, double size, String value, boolean failSafe) {
        String background = "";
        if (failSafe && !eq(value, "")) {
            double width = measure(value, size);
            double left = x - (eq(anchor, "middle") ? width / 2 : eq(anchor, "end") ? width : 0) - 3;
            background = "<rect class=\"fail-safe-label\" data-fail-safe=\"true\" x=\"" + numeric(left) + "\" y=\"" + numeric(y - size) + "\" width=\"" + numeric(width + 6) + "\" height=\"" + numeric(size + 3) + "\" fill=\"#ffff40\" pointer-events=\"none\"/>";
        }
        return background + svgText(x, y, anchor, fill, size, value);
    }

    public static String drawInstruction(JsonObject program, JsonObject element, JsonObject block, String stroke, String inputStroke, JsonObject calculation, JsonObject node) {
        double half = number(block, "halfWidth"); double top = number(block, "top"); double bottom = number(block, "bottom");
        String svg = "<g font-family=\"Arial\">";
        if (has(block, "comparison")) {
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"-16\" width=\"" + numeric(half * 2) + "\" height=\"32\" fill=\"white\"/>";
            svg += "<path d=\"M " + numeric(-half) + " -16 V 16 M " + numeric(half) + " -16 V 16\" stroke=\"#15212b\"/>";
            svg += "<line x1=\"" + numeric(-half - 18) + "\" x2=\"" + numeric(-half) + "\"" + wireStyle(inputStroke) + "/><line x1=\"" + numeric(half) + "\" x2=\"" + numeric(half + 18) + "\"" + wireStyle(stroke) + "/>";
            svg += svgText(0, -3, "middle", "#15212b", 11, text(block, "comparison")) + svgText(0, 11, "middle", "#15212b", 10, join(list(block, "types"), " / "));
            for (int side = 1; side <= 2; side++) {
                JsonArray lines = list(block, "operand" + numeric(side) + "Lines"); int index = 0;
                for (JsonElement line : lines) { String value = string(line); svg += svgLabel(0, side == 1 ? -23 - (length(lines) - index - 1) * 12 : 28 + index * 12, "middle", value.startsWith("%") ? "#1599aa" : "#155b8c", 10, value, !value.startsWith("%") && flag(block, "operand" + numeric(side) + "FailSafe")); index++; }
            }
        } else {
            JsonArray instances = instanceLabelLines(element);
            int instanceLines = length(instances);
            boolean instanceSafe = flag(child(child(program, "symbols"), text(element, "instanceSymbolRefId")), "failSafe");
            boolean operandSafe = flag(child(child(program, "symbols"), text(child(element, "operandRefs"), "operand")), "failSafe");
            for (JsonElement line : list(block, "operandLabelLines")) add(instances, line);
            int index = 0; for (JsonElement line : instances) { svg += svgLabel(0, top - 8 - (length(instances) - index - 1) * 12, "middle", string(line).startsWith("%") ? "#1599aa" : eq(text(element, "kind"), "CALL") ? "#15212b" : "#155b8c", 10, string(line), !string(line).startsWith("%") && (index < instanceLines ? instanceSafe : operandSafe)); index++; }
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(bottom - top) + "\" fill=\"#e1e1e9\" stroke=\"#b9bcc8\"/>";
            svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(-14 - top) + "\" fill=\"#c8cad7\"/>";
            double titleOffset = 0;
            if (eq(text(element, "kind"), "CALL") && has(element, "calleeBlockNumber")) {
                svg += svgText(0, top + 12, "middle", "#1599aa", 10, "%" + callBlockType(program, element) + numeric(number(element, "calleeBlockNumber")));
                titleOffset = 14;
            }
            boolean blockSafe = flag(child(child(program, "symbols"), text(element, "calleeSymbolRefId")), "failSafe");
            if (blockSafe) svg += "<rect class=\"fail-safe-block-name\" data-fail-safe=\"true\" x=\"" + numeric(-half) + "\" y=\"" + numeric(top + titleOffset) + "\" width=\"" + numeric(half * 2) + "\" height=\"16\" fill=\"#ffff40\" pointer-events=\"none\"/>";
            svg += svgText(0, top + 12 + titleOffset, "middle", "#15212b", 11, instructionTitle(element));
            if (length(list(block, "types")) > 0) svg += svgText(0, top + 26 + titleOffset, "middle", "#205c70", 10, join(list(block, "types"), " / "));
            if (!eq(text(element, "equation"), "")) svg += svgText(0, -19, "middle", "#15212b", 10, text(element, "equation"));
            for (int side = -1; side <= 1; side += 2) for (JsonElement entry : list(block, side < 0 ? "left" : "right")) {
                JsonObject pin = object(entry); double x = side * half; double y = number(pin, "y");
                String pinStroke = flag(pin, "power") ? side < 0 ? inputStroke : stroke : "#e49a16";
                if (flag(pin, "power") && side > 0) pinStroke = wireColor(outputPower(node, text(pin, "name")));
                if (flag(pin, "power") && side < 0 && eq(pinName(text(pin, "name")), "en") && has(node, "enableInput")) pinStroke = wireColor(text(node, "enableInput"));
                if (side < 0 && s5Timer(element) && eq(pinName(text(pin, "name")), "r")) pinStroke = wireColor(text(calculation, "reset"));
                if (side < 0 && flag(pin, "power") && (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS"))) {
                    pinStroke = wireColor("UNKNOWN");
                    for (String inputPin : keys(child(node, "inputStates"))) if (eq(pinName(inputPin), pinName(text(pin, "name")))) pinStroke = wireColor(any(list(child(node, "inputStates"), inputPin)));
                }
                if (flag(element, "disableENO") && eq(pinName(text(pin, "name")), "eno")) pinStroke = "#8993a3";
                svg += "<g transform=\"translate(0," + numeric(y) + ")\"><title>" + escape(text(pin, "name") + ": " + join(list(pin, "connections"), "; ")) + "</title>";
                svg += "<line x1=\"" + numeric(x) + "\" x2=\"" + numeric(x + side * 18) + "\" stroke-width=\"1.5\"" + wireStyle(pinStroke) + "/>";
                String label = eq(text(pin, "direction"), "IN_OUT") ? "↔ " + text(pin, "name") : text(pin, "name");
                if (s5Timer(element)) {
                    String name = pinName(text(pin, "name"));
                    label = eq(name, "in") ? "S" : eq(name, "operand1") ? "TV" : eq(name, "operand2") ? "TIMER"
                        : eq(name, "bi") ? "RT" : eq(name, "bcd") ? "RTBCD" : text(pin, "name");
                }
                if (eq(normalized(label), "box input") || eq(normalized(label), "box output")) label = "";
                svg += svgText(x - side * 5, 4, side < 0 ? "start" : "end", flag(pin, "power") ? pinStroke : "#15212b", 10, label);
                if (!flag(pin, "power")) {
                    svg += "<rect x=\"" + numeric(side < 0 ? x - 20 - number(pin, "cardWidth") : x + 20) + "\" y=\"-10\" width=\"" + numeric(number(pin, "cardWidth")) + "\" height=\"" + numeric(number(pin, "cardHeight")) + "\" rx=\"2\" fill=\"#f8fafc\" stroke=\"#dce2e9\"/>";
                    int lineIndex = 0;
                    for (JsonElement line : list(pin, "labelLines")) { svg += svgLabel(x + side * 24, 4 + lineIndex * 12, side < 0 ? "end" : "start", "#155b8c", 10, string(line), flag(pin, "failSafe")); lineIndex++; }
                }
                svg += "</g>";
            }
        }
        if (eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS")) svg += "<rect x=\"" + numeric(-half) + "\" y=\"" + numeric(top) + "\" width=\"" + numeric(half * 2) + "\" height=\"" + numeric(bottom - top) + "\" fill=\"none\" stroke-width=\"2\"" + wireStyle(stroke) + "/>";
        if (eq(text(element, "instruction"), "CALCULATE") || eq(text(element, "instruction"), "OR")) svg += svgText(0, bottom + 16, "middle", "#155b8c", 11, "OUT: " + (eq(text(calculation, "status"), "OK") ? eq(text(element, "instruction"), "OR") ? text(calculation, "value") : numeric(number(calculation, "value")) : "UNKNOWN"));
        if (packedTimer(element) && timerDiagnosticsEnabled()) {
            JsonObject values = child(calculation, "values");
            svg += "<title>Packed timer: IN=" + escape(text(values, "IN")) + " PT=" + escape(text(values, "PT")) + "ms Q=" + escape(text(values, "Q")) + " ET=" + escape(text(values, "ET")) + "ms</title>";
            svg += svgText(0, bottom + 14, "middle", "#946611", 9, eq(text(calculation, "status"), "OK") ? "IN=" + text(values, "IN") + " Q=" + text(values, "Q") : "Timer: UNKNOWN");
            if (eq(text(calculation, "status"), "OK")) svg += svgText(0, bottom + 26, "middle", "#946611", 9, "ET/PT=" + text(values, "ET") + "/" + text(values, "PT") + " ms");
        }
        return svg + "</g>";
    }

    public static double halfWidth(JsonObject element) { return eq(text(element, "kind"), "OR") ? 0 : eq(text(element, "kind"), "CONTACT") || eq(text(element, "kind"), "COIL") || eq(text(element, "kind"), "NOT") ? 70 : 18; }

    public static void addWireSegment(JsonArray segments, String axis, double fixed, double start, double end, String state) {
        if (start == end) return;
        JsonObject segment = object(); put(segment, "axis", axis); put(segment, "fixed", fixed);
        put(segment, "start", Math.min(start, end)); put(segment, "end", Math.max(start, end)); put(segment, "state", state);
        add(segments, segment);
    }

    public static JsonArray mergeWireSegments(JsonArray segments) {
        JsonObject groups = object();
        for (JsonElement entry : segments) {
            JsonObject segment = object(entry); String key = text(segment, "axis") + ":" + numeric(number(segment, "fixed"));
            if (!has(groups, key)) put(groups, key, array());
            add(list(groups, key), segment);
        }
        JsonArray result = array();
        for (String key : keys(groups)) {
            JsonArray group = list(groups, key); JsonObject first = object(group.get(0));
            double cursor = number(first, "start"); double stop = number(first, "end");
            for (JsonElement entry : group) { cursor = Math.min(cursor, number(object(entry), "start")); stop = Math.max(stop, number(object(entry), "end")); }
            JsonObject run = object();
            while (cursor < stop) {
                double next = stop;
                for (JsonElement entry : group) {
                    JsonObject segment = object(entry);
                    if (number(segment, "start") > cursor) next = Math.min(next, number(segment, "start"));
                    if (number(segment, "end") > cursor) next = Math.min(next, number(segment, "end"));
                }
                JsonArray states = array();
                for (JsonElement entry : group) {
                    JsonObject segment = object(entry);
                    if (number(segment, "start") <= cursor && number(segment, "end") >= next) add(states, text(segment, "state"));
                }
                if (length(states) == 0) run = object();
                else {
                    String state = any(states);
                    if (has(run, "state") && eq(text(run, "state"), state) && number(run, "end") == cursor) put(run, "end", next);
                    else {
                        run = object(); put(run, "axis", text(first, "axis")); put(run, "fixed", number(first, "fixed"));
                        put(run, "start", cursor); put(run, "end", next); put(run, "state", state); add(result, run);
                    }
                }
                cursor = next;
            }
        }
        return result;
    }

    public static String renderSvg(JsonObject program, JsonObject network, JsonObject snapshot) {
        if (eq(text(network, "language"), "SCL") || eq(text(network, "language"), "STL")) {
            String source = text(network, eq(text(network, "language"), "STL") ? "stlText" : "sclText");
            JsonArray lines = array(); for (String line : parts(source, "\n")) add(lines, line);
            double width = 820;
            for (JsonElement line : lines) width = Math.max(width, measure(string(line), 12) + 60);
            String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + numeric(width) + "\" height=\"" + numeric(Math.max(60, length(lines) * 18 + 30)) + "\"><rect width=\"100%\" height=\"100%\" fill=\"white\"/><g font-family=\"monospace\" xml:space=\"preserve\">";
            int index = 0;
            for (JsonElement line : lines) { svg += svgText(16, 24 + index * 18, "start", "#15212b", 12, string(line)); index++; }
            return svg + "</g></svg>";
        }
        JsonObject drawing = scene(program, network); JsonObject layout = child(drawing, "layout"); JsonObject blocks = child(drawing, "blocks");
        JsonObject positions = child(layout, "positions"); JsonObject elements = child(network, "elements");
        double width = number(layout, "width"); double height = number(layout, "height");
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + numeric(width) + " " + numeric(height) + "\" role=\"img\" aria-label=\"Ladder network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "\" style=\"display:block;width:100%;min-width:" + numeric(width) + "px;font-family:Arial,sans-serif\">";
        svg += "<rect width=\"" + numeric(width) + "\" height=\"" + numeric(height) + "\" fill=\"white\"/><text x=\"18\" y=\"22\" fill=\"#15212b\" font-size=\"13\" font-weight=\"bold\">" + escape(text(program, "name")) + " · Network " + numeric(number(network, "position")) + ": " + escape(text(network, "title")) + "</text>";
        svg += "<line x1=\"44\" x2=\"44\" y1=\"65\" y2=\"" + numeric(height - 25) + "\" stroke=\"" + color("$power", snapshot) + "\" stroke-width=\"2\"/>";
        JsonArray wireSegments = array();
        for (String id : keys(elements)) {
            for (JsonElement entry : list(child(elements, id), "outgoing")) {
                JsonObject edge = object(entry);
                String from = text(edge, "fromElementId"); String to = text(edge, "toElementId");
                if (!has(positions, to) || (!has(positions, from) && !eq(from, "$power"))) continue;
                JsonObject source = child(positions, from); JsonObject target = child(positions, to);
                JsonObject sourcePin = pinPoint(child(blocks, from), text(edge, "fromPin"), true); JsonObject targetPin = pinPoint(child(blocks, to), text(edge, "toPin"), false);
                double x1 = has(positions, from) ? number(source, "x") + (has(blocks, from) ? number(sourcePin, "x") : halfWidth(child(elements, from))) : 44;
                double y2 = number(target, "y") + number(targetPin, "y");
                double y1 = has(positions, from) ? number(source, "y") + number(sourcePin, "y") : y2;
                double x2 = number(target, "x") + (has(blocks, to) ? number(targetPin, "x") : -halfWidth(child(elements, to)));
                double bend = eq(text(child(elements, to), "kind"), "OR") ? x2 : x1 + Math.min(48, (x2 - x1) / 2);
                String state = eq(from, "$power") ? "ON" : outputPower(child(child(snapshot, "nodes"), from), text(edge, "fromPin"));
                if (y1 == y2) addWireSegment(wireSegments, "H", y1, x1, x2, state);
                else {
                    addWireSegment(wireSegments, "H", y1, x1, bend, state);
                    addWireSegment(wireSegments, "V", bend, y1, y2, state);
                    addWireSegment(wireSegments, "H", y2, bend, x2, state);
                }
            }
        }
        for (JsonElement entry : mergeWireSegments(wireSegments)) {
            JsonObject segment = object(entry); boolean horizontal = eq(text(segment, "axis"), "H");
            String path = "M " + numeric(horizontal ? number(segment, "start") : number(segment, "fixed")) + " " + numeric(horizontal ? number(segment, "fixed") : number(segment, "start"))
                + (horizontal ? " H " : " V ") + numeric(number(segment, "end"));
            svg += "<path class=\"ladder-wire-segment\" d=\"" + path + "\" fill=\"none\"" + wireStyle(wireColor(text(segment, "state"))) + " stroke-width=\"2\"/>";
        }
        for (String id : keys(positions)) {
            JsonObject point = child(positions, id); JsonObject element = child(elements, id);
            JsonObject symbol = child(child(program, "symbols"), text(child(element, "operandRefs"), "operand"));
            String kind = text(element, "kind"); boolean coil = eq(kind, "COIL");
            boolean latch = eq(text(element, "instruction"), "SR") || eq(text(element, "instruction"), "RS");
            if (eq(kind, "OR")) continue;
            boolean negated = contains(list(element, "negatedPins"), "operand");
            String label = text(symbol, "name"); if (eq(label, "")) label = eq(kind, "OR") ? "" : text(element, "gate");
            String stroke = color(id, snapshot); JsonObject node = child(child(snapshot, "nodes"), id);
            String sourceNetwork = text(child(node, "operand"), "sourceNetworkRefId");
            String sourceElement = text(child(node, "operand"), "sourceElementId");
            boolean externalWriter = !eq(sourceNetwork, "") && !eq(sourceNetwork, text(network, "refId")) && !eq(sourceElement, "");
            boolean blockCall = eq(kind, "CALL");
            boolean timerContact = eq(kind, "CONTACT") && (eq(normalized(text(symbol, "type")), "timer")
                || (!eq(text(symbol, "timerMemAddress"), "") && !eq(text(symbol, "timerMember"), "")));
            boolean pContact = negativeContact(element) || eq(text(element, "instruction"), "--|P|--") || eq(text(element, "gate"), "PContact");
            String displayState = has(node, "operand") ? text(child(node, "operand"), "state") : "UNKNOWN";
            if (coil) displayState = has(node, "expectedValue") ? text(node, "expectedValue") : "UNKNOWN";
            if (eq(kind, "CONTACT") && !pContact && negated) displayState = invert(displayState);
            String symbolStroke = eq(kind, "CONTACT") ? wireColor(displayState) : stateColor(displayState);
            if (pContact) symbolStroke = wireColor(text(node, "output"));
            svg += "<g data-element-id=\"" + escape(id) + "\" transform=\"translate(" + numeric(number(point, "x")) + "," + numeric(number(point, "y")) + ")\"";
            if (externalWriter) svg += " data-writer-network=\"" + escape(sourceNetwork) + "\" data-writer-element=\"" + escape(sourceElement) + "\"";
            if (blockCall) svg += " data-program-call=\"" + escape(id) + "\"";
            if (timerContact) svg += " data-timer-contact=\"true\"";
            if (coil || latch || externalWriter || blockCall || timerContact || s5Timer(element) || packedTimer(element)) svg += " role=\"button\" tabindex=\"0\" aria-label=\"" + (blockCall ? "Open " + callBlockType(program, element) + numeric(number(element, "calleeBlockNumber")) : "Explain " + escape(label)) + "\" style=\"cursor:pointer\"";
            svg += "><title>" + escape(text(symbol, "address") + " " + label) + "</title>";
            if (coil) svg += "<rect x=\"-30\" y=\"-65\" width=\"60\" height=\"85\" fill=\"transparent\"/>";
            if (contains(list(snapshot, "blockingContactIds"), id)) svg += "<rect x=\"-30\" y=\"-18\" width=\"60\" height=\"36\" rx=\"5\" fill=\"#edf0f3\" stroke=\"#2455ff\"/>";
            if (contains(list(snapshot, "writerIds"), id) || eq(text(snapshot, "coilId"), id)) svg += "<rect x=\"-29\" y=\"-19\" width=\"58\" height=\"38\" rx=\"5\" fill=\"#eef3ff\" stroke=\"#497bcc\"/>";
            if (externalWriter) {
                String sourcePosition = sourceNetwork;
                String sourceBlock = programBlockType(program) + numeric(number(program, "blockNumber"));
                for (JsonElement networkEntry : list(program, "networks")) if (eq(text(object(networkEntry), "refId"), sourceNetwork)) {
                    sourcePosition = numeric(number(object(networkEntry), "position"));
                    JsonObject projection = child(object(networkEntry), "inputProjection");
                    if (!eq(text(projection, "parameter"), "")) {
                        sourcePosition = numeric(number(projection, "callerNetworkPosition"));
                        sourceBlock = text(projection, "callerBlockType") + numeric(number(projection, "callerBlockNumber"));
                    }
                }
                svg += "<rect x=\"-29\" y=\"-19\" width=\"58\" height=\"38\" rx=\"5\" fill=\"#eef3ff\" stroke=\"#497bcc\"/><g transform=\"translate(20,-14)\"><title>Written in network " + escape(sourcePosition) + "; open source element " + escape(sourceElement) + "</title><path d=\"M -6 1 V -5 H 0 M -3 4 V -2 H 3 M 0 7 V 1 H 6\" fill=\"none\" stroke=\"#497bcc\" stroke-width=\"1.5\"/></g>";
                svg += svgText(34, -16, "start", "#497bcc", 10, sourceBlock + " · Network " + sourcePosition);
            }
            if (eq(kind, "CONTACT") || coil) {
                svg += "<line x1=\"-70\" x2=\"-18\"" + wireStyle(wireColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"18\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
                String path = coil ? "M -7 -12 Q -18 0 -7 12 M 7 -12 Q 18 0 7 12" : pContact ? "M -12 -11 V 11 M 12 -11 V 11" : "M -6 -11 V 11 M 6 -11 V 11";
                String leads = coil || pContact ? "M -18 0 H -12 M 12 0 H 18" : "M -18 0 H -6 M 6 0 H 18";
                svg += "<g stroke=\"" + symbolStroke + "\" stroke-width=\"2\" fill=\"none\"><path d=\"" + leads + "\"" + wireStyle(symbolStroke) + "/><path d=\"" + path + "\"" + wireStyle(symbolStroke) + "/>";
                if (negated) svg += "<path d=\"M -10 12 L 10 -12\"" + wireStyle(symbolStroke) + "/>";
                if (coil && !eq(coilMode(element), "")) svg += "<text x=\"0\" y=\"4\" text-anchor=\"middle\" font-size=\"11\" font-weight=\"normal\" stroke=\"none\" fill=\"" + symbolStroke + "\">" + coilMode(element) + "</text>";
                if (pContact) svg += "<text x=\"0\" y=\"4\" text-anchor=\"middle\" font-size=\"11\" font-weight=\"normal\" stroke=\"none\" fill=\"" + symbolStroke + "\">" + (negativeContact(element) ? "N" : "P") + "</text>";
                svg += "</g>";
            } else if (eq(kind, "OR")) svg += "<line x1=\"-70\" x2=\"0\"" + wireStyle(wireColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"0\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/><circle r=\"3\" fill=\"" + stroke + "\"/>";
            else if (eq(kind, "NOT")) {
                svg += "<line x1=\"-70\" x2=\"-18\"" + wireStyle(wireColor(text(node, "input"))) + " stroke-width=\"2\"/><line x1=\"18\" x2=\"70\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
                svg += "<path d=\"M -18 -11 V 11 M 18 -11 V 11\" stroke=\"#15212b\" stroke-width=\"2\"/>" + svgText(0, 4, "middle", "#15212b", 10, "NOT");
            }
            else if (has(blocks, id)) svg += drawInstruction(program, element, child(blocks, id), stroke, wireColor(text(node, "input")), child(node, "calculation"), node);
            else svg += "<rect x=\"-18\" y=\"-14\" width=\"36\" height=\"28\" fill=\"#fff3d4\" stroke=\"#b67b17\"/><text text-anchor=\"middle\" y=\"4\" fill=\"#80500b\" font-size=\"11\">?</text>";
            if (!eq(kind, "OR") && !eq(kind, "NOT") && !has(blocks, id)) {
                svg += "<g font-size=\"12\" text-anchor=\"middle\" fill=\"#007e9b\"><text y=\"-52\">" + escape(text(symbol, "address")) + "</text>";
                int split = stringLength(label) < 28 ? stringLength(label) : lastDot(label) > 0 ? lastDot(label) + 1 : 27;
                svg += svgLabel(0, -36, "middle", "#007e9b", 12, slice(label, 0, split), flag(symbol, "failSafe"));
                if (split < stringLength(label)) svg += svgLabel(0, -22, "middle", "#007e9b", 12, slice(label, split, stringLength(label)), flag(symbol, "failSafe"));
                svg += "</g>";
            }
            if (has(node, "operand") || coil) {
                svg += "<text y=\"30\" text-anchor=\"middle\" fill=\"#5b6778\" font-size=\"10\">Value: " + escape(displayState);
                svg += "</text>";
            }
            if (flag(point, "terminal")) svg += "<line x1=\"" + numeric(has(blocks, id) ? number(child(blocks, id), "halfWidth") : halfWidth(element)) + "\" x2=\"" + numeric(has(blocks, id) ? number(child(blocks, id), "halfWidth") + 28 : width - 30 - number(point, "x")) + "\"" + wireStyle(stroke) + " stroke-width=\"2\"/>";
            svg += "</g>";
        }
        return svg + "</svg>";
    }
    // @js-end
}
