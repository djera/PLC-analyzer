package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/38316252299.htm. */
public final class CoilScElement extends Element {
    public CoilScElement() {
        super("---( SC )",
                "---( SC ): Set counter value (S7-1500)",
                "ProgKOP2MenUS/10867183243/38316252299.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.INPUT, "WORD", "I, Q, M, D, L or constant", "Value with which the counter is preset in the BCD format. (C#0 to C#999)"),
                new PinDefinition("<Operand2>", PinDefinition.Direction.IN_OUT, "COUNTER", "C", "Counter that is preset.", "Declaration: InOut/Input"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ---( SC ) execution is not implemented");
    }
}
