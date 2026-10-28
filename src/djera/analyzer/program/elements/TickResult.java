package djera.analyzer.program.elements;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TickResult {
    public enum Status { OK, DISABLED, UNKNOWN_INPUT, INVALID_INPUT, UNSUPPORTED }
    public final Status status;
    public final String message;
    public final Object returnValue;
    public final Map<String, Object> outputs;

    TickResult(Status status, String message, Object returnValue, Map<String, Port> ports) {
        this.status = status;
        this.message = message;
        this.returnValue = returnValue;
        Map<String, Object> captured = new LinkedHashMap<>();
        ports.forEach((name, port) -> captured.put(name, port.value));
        this.outputs = Collections.unmodifiableMap(captured);
    }
}
