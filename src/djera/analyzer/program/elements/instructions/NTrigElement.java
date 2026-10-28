package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10867192459.htm. */
public final class NTrigElement extends Element {
    public NTrigElement() {
        super("N_TRIG",
                "N_TRIG: Scan RLO for negative signal edge (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10867192459.htm",
                new PinDefinition("CLK", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L or constant", "Current RLO"),
                new PinDefinition("<Operand>", PinDefinition.Direction.IN_OUT, "BOOL", "M, D", "Edge memory bit in which the RLO of the previous query is saved."),
                new PinDefinition("Q", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Result of edge evaluation"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; N_TRIG execution is not implemented");
    }
}
