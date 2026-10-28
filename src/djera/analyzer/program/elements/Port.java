package djera.analyzer.program.elements;

public final class Port {
    public final PinDefinition definition;
    public Object value = Element.Unknown.VALUE;
    public String type;
    public String memAddress;
    public String symbolRefId;

    public Port(PinDefinition definition) {
        this.definition = definition;
        if (!definition.documentation.isEmpty()
                && "BOOL".equalsIgnoreCase(definition.documentation.get(0))) type = "BOOL";
    }
}
