package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/19250271883.htm. */
public final class FieldReadElement extends Element {
    public FieldReadElement() {
        super("FieldRead",
                "FieldRead: Read field (S7-1500)",
                "ProgKOP2MenUS/10867183243/19250271883.htm",
                new PinDefinition("EN", PinDefinition.Direction.INPUT, "BOOL", "BOOL", "I, Q, M, D, L or constant", "Enable input"),
                new PinDefinition("ENO", PinDefinition.Direction.OUTPUT, "BOOL", "BOOL", "I, Q, M, D, L", "Enable output"),
                new PinDefinition("INDEX", PinDefinition.Direction.INPUT, "DINT", "DINT", "I, Q, M, D, L, P, or constant", "Index of field component whose content is read out"),
                new PinDefinition("MEMBER", PinDefinition.Direction.INPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, CHAR and WCHAR as components of an ARRAY tag", "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, LTOD, CHAR and WCHAR as components of an ARRAY tag", "D, L", "First component of the field from which reading occurs."),
                new PinDefinition("VALUE", PinDefinition.Direction.OUTPUT, "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, CHAR, WCHAR", "Binary numbers, integers, floating-point numbers, timers, DATE, TOD, LTOD CHAR, WCHAR", "I, Q, M, D, L, P", "Operand to which the content of the field component is transferred"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; FieldRead execution is not implemented");
    }
}
