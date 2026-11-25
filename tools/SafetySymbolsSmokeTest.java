import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.google.gson.*;
import djera.analyzer.helpers.ProgramNodeParser;
import djera.analyzer.models.ProgramNode;
import djera.session.manager.Session;

public final class SafetySymbolsSmokeTest {
    private static final ObjectMapper MAPPER=new ObjectMapper();
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static ProgramNode fixture(String language,boolean safe) throws Exception {
        JsonNode symbols=MAPPER.readTree("{\"IdentContainer\":{\"Ident\":["
            +"{\"@RefId\":\"safe\",\"@Name\":\"FDBACK\",\"@Scope\":\"Instruction\",\"@FailSafe\":\""+safe+"\",\"Access\":{\"Instruction\":{\"Parameter\":{\"@Name\":\"ON\",\"@Section\":\"Input\",\"@Type\":\"Bool\"}}}},"
            +"{\"@RefId\":\"constant\",\"@Name\":\"FALSE\",\"@FailSafe\":\"True\",\"Access\":{\"Constant\":{\"@ValueString\":\"false\",\"@Type\":\"Bool\"}}},"
            +"{\"@RefId\":\"instance\",\"@Name\":\"Area-XC-FB\",\"@FailSafe\":\"True\",\"Access\":{\"AufDBBlock\":{\"@BlockType\":\"DB\",\"@BlockNumber\":\"9\"}}},"
            +"{\"@RefId\":\"ordinary\",\"@Name\":\"Feedback\",\"@FailSafe\":\"False\"},"
            +"{\"@RefId\":\"absent\",\"@Name\":\"Plain\"}]}}");
        JsonNode network=MAPPER.readTree("{\"Network\":{\"@Lang\":\""+language+"\",\"@RefID\":\"n\",\"@NetPos\":\"1\",\"FlgNet\":{"
            +"\"Parts\":{\"LRef\":{\"@RefId\":\"safe\",\"@UId\":\"26\",\"Instance\":{\"@RefId\":\"instance\"}},\"ORef\":[{\"@UId\":\"35\"},{\"@UId\":\"40\",\"@RefId\":\"missing\"}]},"
            +"\"Wires\":{\"Wire\":{\"@UId\":\"41\",\"Powerrail\":\"\",\"PCon\":{\"@UId\":\"26\",\"@PinName\":\"en\"}}}}}}");
        ProgramNode p=ProgramNodeParser.parse(Arrays.asList(symbols,network),"Safety",1,0x8a120001L);
        ProgramNodeParser.resolveCalls(Arrays.asList(p));return p;
    }
    public static void main(String[] args)throws Exception {
        ProgramNode p=fixture("F_LAD",true);
        check(p.symbols.get("safe").failSafe&&p.symbols.get("constant").failSafe&&p.symbols.get("instance").failSafe,"Safety flags survive instruction, constant and DB parsing");
        check(!p.symbols.get("ordinary").failSafe&&!p.symbols.get("absent").failSafe,"Ordinary symbols remain unmarked");
        check(p.networks.get(0).issues.isEmpty(),"Requested F_LAD diagnostics are suppressed");
        check(p.networks.get(0).elements.get("26").incoming.size()==1&&p.networks.get(0).elements.get("26").instanceDbNumber==9,"Safety block, instance and links remain intact");
        check(!fixture("F_LAD",false).networks.get(0).issues.isEmpty(),"Unflagged unknown libraries still produce diagnostics");
        ProgramNode ordinary=fixture("LAD_CLASSIC",false);
        check(ordinary.networks.get(0).issues.stream().anyMatch(i->i.startsWith("Unresolved symbol reference")),"Standard LAD unresolved-reference diagnostics remain");
        check(fixture("OTHER",true).networks.get(0).issues.stream().anyMatch(i->i.startsWith("Unsupported diagram language")),"Other unsupported languages remain diagnosed");
        Session session=new Session();session.programNodes.add(p);
        JsonObject exported=new Gson().toJsonTree(session.getMachineData()).getAsJsonObject().getAsJsonArray("programNodes").get(0).getAsJsonObject();
        check(exported.getAsJsonObject("symbols").getAsJsonObject("safe").get("failSafe").getAsBoolean(),"Safety flags are exported to clients");
        if(args.length>0)realData(args[0]);
        System.out.println("Safety symbol flags, client export and scoped parser diagnostics passed");
    }
    private static void realData(String file)throws Exception {
        JsonNode block=MAPPER.readTree(Files.readAllBytes(Paths.get(file)));
        ArrayList<JsonNode> docs=new ArrayList<>();for(JsonNode d:block.path("documents"))docs.add(d);
        ProgramNode p=ProgramNodeParser.parse(docs,"Main_Safety_RTG1",1,0x8a120001L);ProgramNodeParser.resolveCalls(Arrays.asList(p));
        int marked=0;for(JsonNode d:docs){JsonNode all=d.path("IdentContainer").path("Ident");if(!all.isArray())continue;for(JsonNode s:all){boolean expected=Boolean.parseBoolean(s.path("@FailSafe").asText());check(p.symbols.get(s.path("@RefId").asText()).failSafe==expected,"Raw safety flag retained");if(expected)marked++;}}
        check(p.networks.size()==32&&p.networks.stream().allMatch(n->n.issues.isEmpty()),"All 32 existing safety networks keep their graph without suppressed diagnostics");
        System.out.println("Real Main_Safety_RTG1 passed: "+marked+" safety symbols; 32 networks without requested warnings");
    }
}
