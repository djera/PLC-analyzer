package djera.analyzer.program.elements;

import djera.analyzer.program.elements.instructions.CalculateElement;

import java.util.LinkedHashMap;
import java.util.Map;
import djera.analyzer.models.ProgramNode;
import djera.analyzer.program.elements.instructions.OrElement;
import djera.analyzer.program.elements.instructions.PowerRailElement;

/** Builds independent runtime instances. Scheduling and PLC memory writes are not performed here. */
public final class ProgramElementFactory {
    private ProgramElementFactory() { }

    public static Map<String, Element> create(ProgramNode program, ProgramNode.Network network) {
        Map<String, Element> result = new LinkedHashMap<>();
        for (ProgramNode.Element node : network.elements.values()) {
            Element element = create(node);
            for (Map.Entry<String, String> reference : node.operandRefs.entrySet()) {
                element.operandReferences.put(reference.getKey(), reference.getValue());
                ProgramNode.Symbol symbol = program.symbols.get(reference.getValue());
                if (symbol != null && symbol.memAddress != null)
                    element.operandAddresses.put(reference.getKey(), symbol.memAddress);
                Port port = findPort(element, reference.getKey());
                if (port == null) continue;
                port.symbolRefId = reference.getValue();
                if (symbol != null) {
                    port.memAddress = symbol.memAddress;
                    if (symbol.type != null && !symbol.type.isEmpty()) port.type = symbol.type;
                }
            }
            result.put(node.id, element);
        }
        return result;
    }

    public static Element create(ProgramNode.Element node) {
        String name = node.gate;
        if (node.kind == ProgramNode.ElementKind.POWER_RAIL) return new PowerRailElement();
        if ("Contact".equals(name))
            name = node.negatedPins.contains("operand") ? "---| / |---" : "---| |---";
        else if ("Coil".equals(name))
            name = node.negatedPins.contains("operand") ? "--( / )--" : "---( )---";
        else if ("O".equals(name)) {
            OrElement element = new OrElement();
            // Card includes disconnected inputs; leave their values unknown.
            String card = node.templateValues.get("Card");
            if (card != null) {
                int count = Integer.parseInt(card);
                if (count < 1 || count > 1024) throw new IllegalArgumentException("Invalid OR cardinality");
                for (int index = 1; index <= count; index++) element.addInput("in" + index);
            }
            for (ProgramNode.Connection edge : node.incoming)
                if (!element.inputs.containsKey(edge.toPin)) element.addInput(edge.toPin);
            return element;
        }
        Element element = ElementRegistry.create(name);
        if ("SCALE_X".equals(element.instruction)) {
            String source = node.templateValues.get("SrcType"), destination = node.templateValues.get("DestType");
            if (source != null) element.inputs.get("VALUE").type = source;
            if (destination != null) {
                element.inputs.get("MIN").type = destination;
                element.inputs.get("MAX").type = destination;
                element.outputs.get("OUT").type = destination;
            }
        }
        if (element instanceof CalculateElement) {
            ((CalculateElement) element).setEquation(node.equation);
            element.setDataType(node.templateValues.getOrDefault("SrcType", node.templateValues.getOrDefault("Type", "REAL")));
            int count = Integer.parseInt(node.templateValues.getOrDefault("Card", "2"));
            if (count < 2 || count > 1024) throw new IllegalArgumentException("Invalid CALCULATE cardinality");
            for (int index = 3; index <= count; index++)
                ((CalculateElement) element).addIn(index);
        }
        if (element instanceof OrElement) {
            element.setDataType(node.templateValues.getOrDefault("SrcType", node.templateValues.getOrDefault("Type", "WORD")));
            int count = Integer.parseInt(node.templateValues.getOrDefault("Card", "2"));
            if (count < 2 || count > 1024) throw new IllegalArgumentException("Invalid OR cardinality");
            for (int index = 3; index <= count; index++) ((OrElement) element).addIn(index);
        }
        // Preserve named graph flow pins without guessing directions for operand-only wires.
        for (ProgramNode.Connection edge : node.incoming)
            if (findPort(element, edge.toPin) == null)
                element.define(new PinDefinition(edge.toPin, PinDefinition.Direction.INPUT, "Program wire input"));
        for (ProgramNode.Connection edge : node.outgoing)
            if (findPort(element, edge.fromPin) == null)
                element.define(new PinDefinition(edge.fromPin, PinDefinition.Direction.OUTPUT, "Program wire output"));
        return element;
    }

    public static Port findPort(Element element, String name) {
        for (PinDefinition pin : element.pins()) {
            String normalized = pin.name.replace("<", "").replace(">", "").replace("/", "");
            if (pin.name.equalsIgnoreCase(name) || normalized.equalsIgnoreCase(name))
                return element.inputs.containsKey(pin.name) ? element.inputs.get(pin.name) : element.outputs.get(pin.name);
        }
        return null;
    }
}
