package djera.analyzer.program.elements.instructions;

import djera.analyzer.program.elements.Element;
import djera.analyzer.program.elements.PinDefinition;
import djera.analyzer.program.elements.Port;
import djera.analyzer.program.elements.TickResult;

/** Imported from the saved LAD manual: ProgKOP2MenUS/10867183243/145634104971.htm. */
public final class ResolveSymbolsElement extends Element {
    public ResolveSymbolsElement() {
        super("ResolveSymbols",
                "ResolveSymbols: Resolve several symbols (S7-1500)",
                "ProgKOP2MenUS/10867183243/145634104971.htm",
                new PinDefinition("execute", PinDefinition.Direction.INPUT, "BOOL", "I, Q, M, D, L", "With a rising signal edge, execution of the instruction is started."),
                new PinDefinition("firstIndex", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, C", "Index of the first tag name to be resolved."),
                new PinDefinition("lastIndex", PinDefinition.Direction.INPUT, "DINT", "I, Q, M, D, L, C", "Index of the last tag name to be resolved."),
                new PinDefinition("done", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Done = 1 Execution of the instruction is complete."),
                new PinDefinition("busy", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "Busy = 1 The instruction is currently being executed."),
                new PinDefinition("error", PinDefinition.Direction.OUTPUT, "BOOL", "I, Q, M, D, L", "ERROR = 1 Error occurred during processing. The error message is output at the STATUS parameter."),
                new PinDefinition("status", PinDefinition.Direction.OUTPUT, "INT", "I, Q, M, D, L", "Block status / error number (see \"STATUS parameter\")"),
                new PinDefinition("nameList", PinDefinition.Direction.IN_OUT, "Array of WSTRING", "D", "List of tag names to be resolved."),
                new PinDefinition("referenceList", PinDefinition.Direction.IN_OUT, "Array of ResolvedSymbol", "D", "List of references"));
    }

    @Override
    public boolean isImplemented() { return false; }

    @Override
    public TickResult tick() {
        return unsupported("Instruction definition imported; ResolveSymbols execution is not implemented");
    }
}
