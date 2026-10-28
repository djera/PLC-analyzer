package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10522374155.htm. */
public final class NotEqualElement extends Element {
    public NotEqualElement() {
        super("CMP <>",
                "CMP <>: Not equal (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10522374155.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "Bit strings, integers, floating-point numbers, character strings, timers, date and time, ARRAY of <data type> with fixed and variable ARRAY limits, STRUCT, VARIANT, ANY, PLC data type", "I, Q, M, D, L, P, or constant", "First comparison value"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.INPUT, "Bit strings, integers, floating-point numbers, character strings, timers, date and time, ARRAY of <data type> with fixed and variable ARRAY limits, STRUCT, VARIANT, ANY, PLC data type", "I, Q, M, D, L, P, or constant", "Second value to compare"),
                new PinDefinition("in", PinDefinition.Direction.INPUT, "BOOL", "Ladder incoming RLO (graph pin)"),
                new PinDefinition("out", PinDefinition.Direction.OUTPUT, "BOOL", "Ladder outgoing RLO (graph pin)"));
    }

    @Override
    public boolean isImplemented() { return true; }

    @Override
    public TickResult tick() {
        return execute(() -> {
            write("out", bool("in") & (compareNumbers("<Operand1>", "<Operand2>") != 0));
        });
    }
}
