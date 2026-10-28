package djera.analyzer.program.elements;

public final class UnsupportedElement extends Element {
    public UnsupportedElement(String instruction) {
        super(instruction, "Unknown program instruction", "");
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("No imported definition for " + instruction);
    }
}
