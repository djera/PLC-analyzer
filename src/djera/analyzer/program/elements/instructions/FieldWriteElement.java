package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/19250882955.htm. */
public final class FieldWriteElement extends Element {
    public FieldWriteElement() {
        super("FieldWrite",
                "FieldWrite: Write field (S7-1500)",
                "ProgKOP2MenUS/10867183243/19250882955.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("INDEX", PinDefinition.Direction.INPUT, "DINT", "DINT", "I, Q, M, D, L, P, or constant", "Index of the field component that is being written with the content of VALUE."),
                new PinDefinition("VALUE", PinDefinition.Direction.INPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, CHAR, WCHAR", "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, LTOD, CHAR, WCHAR", "I, Q, M, D, L, P, or constant", "Operand whose content is copied."),
                new PinDefinition("MEMBER", PinDefinition.Direction.OUTPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, CHAR and WCHAR as components of an ARRAY tag", "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, LTOD, CHAR and WCHAR as components of an ARRAY tag", "D, L", "First component of the field to which the content of VALUE is written."));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; FieldWrite execution is not implemented");
    }
}
