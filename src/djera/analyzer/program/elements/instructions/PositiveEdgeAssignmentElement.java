package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/10152263307.htm. */
public final class PositiveEdgeAssignmentElement extends Element {
    public PositiveEdgeAssignmentElement() {
        super("--(P)--",
                "--(P)--: Set operand on positive signal edge (S7-1200, S7-1500)",
                "ProgKOP2MenUS/10867183243/10152263307.htm",
                new PinDefinition("<Operand1>", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Operand which is set by a positive edge."),
                new PinDefinition("<Operand2>", PinDefinition.Direction.IN_OUT, "BOOL", "I, Q, M, D, L", "Edge memory bit"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; --(P)-- execution is not implemented");
    }
}
