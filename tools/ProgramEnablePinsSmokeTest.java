package djera.analyzer.models;

import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.models.ProgramNode.*;

/** Library enable flags must not discard connections present in CPU wires. */
public final class ProgramEnablePinsSmokeTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    private static ObjectNode pin(String id, String name) {
        ObjectNode p=MAPPER.createObjectNode();p.put("@UId",id);p.put("@PinName",name);return p;
    }
    private static ProgramNode fixture(String en, String eno, boolean wired, String instruction) {
        ObjectNode document=MAPPER.createObjectNode();
        ObjectNode symbol=document.putObject("IdentContainer").putObject("Ident");
        symbol.put("@RefId","limit");symbol.put("@Name",instruction);symbol.put("@Scope","Instruction");symbol.putObject("Access").putObject("Instruction");
        ObjectNode net=document.putObject("Network");net.put("@Lang","LAD_CLASSIC");net.put("@NetPos","1");net.put("@RefID","n");
        ObjectNode diagram=net.putObject("FlgNet"),parts=diagram.putObject("Parts");
        ObjectNode ref=parts.putObject("LRef");ref.put("@RefId","limit");ref.put("@UId","98");
        if(en!=null)ref.put("@EN",en);if(eno!=null)ref.put("@ENO",eno);
        if(wired) {
            ObjectNode contact=parts.putObject("Part");contact.put("@Gate","Contact");contact.put("@UId","23");
            ArrayNode wires=diagram.putObject("Wires").putArray("Wire");
            ObjectNode input=wires.addObject();input.put("@UId","84");input.put("Powerrail","");input.set("PCon",pin("98","en"));
            ObjectNode output=wires.addObject();output.put("@UId","80");output.putArray("PCon").add(pin("98","eno")).add(pin("23","in"));
        }
        ProgramNode result=ProgramNodeParser.parse(Arrays.asList(document),"Enable test",3,0x8a120003L);
        ProgramNodeParser.resolveCalls(Arrays.asList(result));return result;
    }
    private static void linked(ProgramNode program) {
        Network n=program.networks.get(0);Element limit=n.elements.get("98");
        check(limit.powerInputs.contains("EN")&&limit.powerOutputs.contains("ENO"),"Wired enable pins participate in rung power");
        check(limit.incoming.stream().anyMatch(c->c.fromElementId.equals(ProgramNode.POWER_RAIL_ID)&&c.toPin.equals("EN")),"Rail connects to library EN");
        check(limit.outgoing.stream().anyMatch(c->c.toElementId.equals("23")&&c.fromPin.equals("ENO")),"Library ENO connects to contact");
        check(n.executionOrder.equals(Arrays.asList(ProgramNode.POWER_RAIL_ID,"98","23")),"Enable chain is present in execution order");
        check(n.issues.stream().noneMatch(i->i.startsWith("Wire ")||i.startsWith("Execution order incomplete")),"No lost-wire or ordering diagnostics");
    }
    public static void main(String[] args) throws Exception {
        Element defaults=fixture(null,null,false,"LIMIT").networks.get(0).elements.get("98");
        check(defaults.powerInputs.contains("EN")&&defaults.powerOutputs.contains("ENO"),"Omitted flags preserve instruction defaults even without wires");
        Element disabled=fixture("false","false",false,"LIMIT").networks.get(0).elements.get("98");
        check(!disabled.pinDirections.containsKey("EN")&&!disabled.pinDirections.containsKey("ENO"),"Explicit false disables unwired enable pins");
        Element enabled=fixture("true","true",false,"LIMIT").networks.get(0).elements.get("98");
        check(enabled.powerInputs.contains("EN")&&enabled.powerOutputs.contains("ENO"),"Explicit true retains enable pins");
        linked(fixture(null,null,true,"LIMIT"));linked(fixture("false","false",true,"LIMIT"));
        linked(fixture(null,null,true,"CUSTOM_LIBRARY"));
        if(args.length>0)realNetwork(args[0]);
        System.out.println("Library enable defaults, explicit flags, wired pins, connections and execution order passed");
    }
    private static void realNetwork(String file) throws Exception {
        for(JsonNode block:MAPPER.readTree(Files.readAllBytes(Paths.get(file)))) {
            if(!block.path("type").asText().equals("FB")||block.path("number").asInt()!=3)continue;
            ArrayList<JsonNode> docs=new ArrayList<>();for(JsonNode d:block.path("documents"))docs.add(d);
            ProgramNode p=ProgramNodeParser.parse(docs,block.path("name").asText(),3,0x8a120003L);
            Network n=p.networks.stream().filter(x->x.position==3).findFirst().get();
            check(n.elements.get("98").incoming.stream().anyMatch(c->c.wireId.equals("84")&&c.fromElementId.equals("35")&&c.fromPin.equals("ENO")&&c.toPin.equals("EN")),"SUB -> LIMIT survives initial parsing");
            ProgramNodeParser.resolveCalls(Arrays.asList(p));
            Element limit=n.elements.get("98");
            check(limit.outgoing.stream().anyMatch(c->c.wireId.equals("80")&&c.toElementId.equals("23")&&c.fromPin.equals("ENO")),"LIMIT -> contact survives call resolution");
            check(n.executionOrder.indexOf("35")<n.executionOrder.indexOf("98")&&n.executionOrder.indexOf("98")<n.executionOrder.indexOf("23"),"SUB, LIMIT and contact execute in sequence");
            check(n.executionOrder.size()==n.elements.size(),"The full FB3 network 3 execution chain is connected");
            check(n.issues.stream().noneMatch(i->i.startsWith("Wire ")||i.startsWith("Execution order incomplete")),"Real network has no missing enable wires");
            System.out.println("Real FB3 network 3 passed; execution order="+n.executionOrder);return;
        }
        throw new AssertionError("FB3 fixture missing");
    }
}
