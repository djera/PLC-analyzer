package djera.analyzer.program.elements;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class PinDefinition {
    public enum Direction { INPUT, OUTPUT, IN_OUT, RETURN }
    public final String name;
    public final Direction direction;
    // Original table columns preserve CPU-specific types, memory areas and descriptions.
    public final List<String> documentation;

    public PinDefinition(String name, Direction direction, String... documentation) {
        this.name = name;
        this.direction = direction;
        this.documentation = Collections.unmodifiableList(Arrays.asList(documentation.clone()));
    }
}
