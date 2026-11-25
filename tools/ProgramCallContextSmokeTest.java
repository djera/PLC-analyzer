package djera.session.manager;

import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import com.google.gson.*;
import djera.analyzer.models.*;
import djera.analyzer.models.ProgramNode.*;
import djera.analyzer.helpers.ProgramNodeParser;
import djera.control.http.ApiServlet;

public final class ProgramCallContextSmokeTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static ProgramNode program(int number, String type) {
        ProgramNode p = new ProgramNode(); p.name = type + number; p.blockType = type; p.blockNumber = number;
        p.relationId = ("OB".equals(type) ? 0x8a320000L : "FB".equals(type) ? 0x8a120000L : 0x8a130000L) + number;
        p.blockRid = ("OB".equals(type) ? 0x95000000L : "FB".equals(type) ? 0x93000000L : 0x94000000L) + number;
        Network n = new Network(); n.refId = "n"; n.position = 1; p.networks.add(n); return p;
    }
    private static Symbol local(ProgramNode p, String ref, String name, String section, String... path) {
        Symbol s = new Symbol(); s.refId = ref; s.name = name; s.scope = "Local"; s.type = "Bool";
        s.interfacePath.addAll(Arrays.asList(path)); p.symbols.put(ref, s);
        p.interfaceSections.put(path[0], section); return s;
    }
    private static Element call(ProgramNode p, String id, ProgramNode target, Integer db, String instance) {
        Element c = new Element(); c.id = id; c.kind = ElementKind.CALL; c.calleeBlockNumber = target.blockNumber;
        c.calleeBlockType = target.blockType; c.calleeBlockRid = target.blockRid; c.calleeRelationId = target.relationId;
        c.instanceDbNumber = db; c.instanceSymbolRefId = instance; p.networks.get(0).elements.put(id, c); return c;
    }
    private static DBValue value(String name, String mem, DBValue... children) {
        DBValue v = new DBValue(); v.name = name; v.memAddress = mem;
        v.type = children.length == 0 ? DBValue.DBValueType.BOOL : DBValue.DBValueType.STRUCT;
        v.children.addAll(Arrays.asList(children)); v.readable = true; v.missingLid = false; v.lid = new long[]{1}; return v;
    }
    private static JsonObject step(ProgramNode p, String network, String id) {
        JsonObject s = new JsonObject(); s.addProperty("programRelationId", p.relationId);
        s.addProperty("networkRefId", network); s.addProperty("elementId", id); return s;
    }
    private static JsonObject symbols(JsonObject result) { return result.getAsJsonObject("program").getAsJsonObject("symbols"); }
    public static void main(String[] args) throws Exception {
        Session s = new Session(); s.ip = "test-plc";
        ProgramNode ob = program(1,"OB"), fb = program(3,"FB"), child = program(6,"FB"), fc = program(7,"FC");
        local(fb,"flag","#flag","Static","flag");
        Symbol multi = local(fb,"mi","#child","Static","child"); multi.accessKind = "MultiInstanceAccess";
        local(fb,"temp","#temp","Temp","temp"); local(fb,"missing","#missing","Static","missing");
        local(fb,"wrong","#wrong","Static","child").typeRid = "33554433";
        Symbol constant = new Symbol(); constant.refId="constant"; constant.name="enabled"; constant.scope="Constant"; constant.constantValue="true";
        fb.symbols.put("constant",constant);
        Symbol hardware=local(fb,"hardware","#hardware","Input","hardware");hardware.type="HW_IO";hardware.typeRid="33554581";
        fb.parameterDirections.put("hardware","INPUT");
        Symbol hardwareId=new Symbol();hardwareId.refId="hardwareId";hardwareId.scope="Constant";hardwareId.constantValue="440";
        ob.symbols.put("hardwareId",hardwareId);
        Symbol global = new Symbol(); global.refId="global"; global.name="\"OtherDB\".flag"; global.scope="Global";
        global.accessKind="GlobalAccess"; global.interfacePath.addAll(Arrays.asList("OtherDB","flag"));
        global.memAddress="8A0E0014-000A"; global.address="%DB20.DBX0.0"; global.dbNumber=20; fb.symbols.put("global",global);
        local(child,"value","#value","Static","value");
        local(fc,"arg","#IN","Input","IN"); fc.parameterDirections.put("IN","INPUT");
        call(ob,"23",fb,191,null).operandRefs.put("hardware","hardwareId"); call(ob,"24",fb,192,null); call(fb,"nested",child,null,"mi");
        call(fb,"helper",fc,null,null).operandRefs.put("IN","constant");
        s.programNodes.addAll(Arrays.asList(ob,fb,child,fc));
        for(int db : new int[]{191,192}) {
            String prefix = db==191 ? "8A0E00BF" : "8A0E00C0";
            DBValue flag=value("flag",prefix+"-000A"), nested=value("child",prefix+"-002C",value("value",prefix+"-002C-0010"));
            DBValue hw=value("hardware",null);hw.type=DBValue.DBValueType.UNKNOWN;hw.readable=false;
            s.dbList.add(new DataBlock(db,db==191?"XC":"XC2",new ArrayList<>(Arrays.asList(flag,nested,hw)),db==191?0x8a0e00bfL:0x8a0e00c0L));
        }
        JsonArray path = new JsonArray(); path.add(step(ob,"n","23"));
        JsonObject opened=ProgramCallContext.open(s,path);
        check(symbols(opened).getAsJsonObject("flag").get("memAddress").getAsString().equals("8A0E00BF-000A"),"Static binding uses DB191");
        check(!symbols(opened).getAsJsonObject("constant").has("memAddress"),"Constants do not acquire memory identities");
        check("440".equals(symbols(opened).getAsJsonObject("hardware").get("constantValue").getAsString()),
                "An unreadable hardware input uses its wired caller constant");
        check(symbols(opened).getAsJsonObject("global").get("memAddress").getAsString().equals("8A0E0014-000A")
                && symbols(opened).getAsJsonObject("global").get("address").getAsString().equals("%DB20.DBX0.0"),
                "Global DB references keep their original binding when an FB instance is opened");
        check(symbols(opened).getAsJsonObject("missing").get("bindingStatus").getAsString().equals("Unresolved"),"Missing static is not guessed");
        check(!symbols(opened).getAsJsonObject("temp").has("memAddress"),"Temp is not bound to static storage");
        check(symbols(opened).getAsJsonObject("wrong").get("bindingStatus").getAsString().equals("Unresolved"),"A scalar must not alias an enclosing structure");
        JsonArray nested=path.deepCopy(); nested.add(step(fb,"n","nested"));
        check(symbols(ProgramCallContext.open(s,nested)).getAsJsonObject("value").get("memAddress").getAsString().equals("8A0E00BF-002C-0010"),"Nested multi-instance preserves enclosing DB and member path");
        JsonArray helper=path.deepCopy(); helper.add(step(fb,"n","helper"));
        check(symbols(ProgramCallContext.open(s,helper)).getAsJsonObject("arg").get("constantValue").getAsString().equals("true"),"FC parameter follows caller constant");
        JsonArray second=new JsonArray(); second.add(step(ob,"n","24"));
        check(symbols(ProgramCallContext.open(s,second)).getAsJsonObject("flag").get("memAddress").getAsString().equals("8A0E00C0-000A"),"Same FB with DB192 remains independent");
        check(fb.symbols.get("flag").memAddress==null && fb.symbols.get("flag").scope.equals("Local"),"Definitions remain immutable");
        try { ProgramCallContext.open(s,new JsonArray()); throw new AssertionError("Empty path accepted"); } catch(IllegalArgumentException expected) { }
        JsonArray bad=path.deepCopy(); bad.add(step(child,"n","nested"));
        try { ProgramCallContext.open(s,bad); throw new AssertionError("Broken call chain accepted"); } catch(IllegalArgumentException expected) { }
        api(s,path);
        parserInterfaces();
        if(args.length>0) realData(args[0]);
        if(args.length>1) cutData(args[1]);
        System.out.println("Program call contexts: static binding, constants, FC arguments, nested FBs, independent instances and validation passed");
    }
    private static void parserInterfaces() throws Exception {
        JsonNode source=new ObjectMapper().readTree("{\"BlockInterface\":{\"Part\":{\"Payload\":{\"Root\":{\"Member\":["
            +"{\"@Name\":\"Input\",\"@SubPartIndex\":\"0\"},"
            +"{\"@Name\":\"Constant\",\"Member\":{\"@Name\":\"speed\"}}]}},\"SubParts\":{\"Part\":["
            +"{\"@Kind\":\"InputSection\",\"Payload\":{\"Member\":{\"Member\":{\"@Name\":\"enabled\",\"@RID\":\"0x02000001\"}}}},"
            +"{\"@Kind\":\"BlockSource\",\"SubParts\":{\"Part\":{\"@Kind\":\"InputSection\",\"Payload\":{\"Member\":{\"Member\":{\"@Name\":\"nestedOnly\",\"@RID\":\"0x02000001\"}}}}}}]}}}}");
        ProgramNode p=ProgramNodeParser.parse(Arrays.asList(source),"Caller",3,0x8a120003L);
        check(p.parameterDirections.size()==1&&"INPUT".equals(p.parameterDirections.get("enabled")),"Only the current block declares its call pins");
        check("Constant".equals(p.interfaceSections.get("speed")),"Inline constant section is retained");
    }
    private static void api(Session session, JsonArray path) throws Exception {
        SessionManager manager=new SessionManager(null); manager.sessions.put(session.ip,session);
        ApiServlet servlet=new ApiServlet(()->manager);
        for(String body:new String[]{"{\"ip\":\"test-plc\",\"callPath\":"+path+"}","{\"ip\":\"test-plc\",\"callPath\":[]}"}) {
            java.io.StringWriter output=new java.io.StringWriter();
            int[] status={200};
            javax.servlet.http.HttpServletRequest request=(javax.servlet.http.HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(
                ProgramCallContextSmokeTest.class.getClassLoader(),new Class[]{javax.servlet.http.HttpServletRequest.class},(p,m,a)->{
                    if(m.getName().equals("getPathInfo"))return "/programCall";
                    if(m.getName().equals("getReader"))return new java.io.BufferedReader(new java.io.StringReader(body));
                    return null;
                });
            javax.servlet.http.HttpServletResponse response=(javax.servlet.http.HttpServletResponse)java.lang.reflect.Proxy.newProxyInstance(
                ProgramCallContextSmokeTest.class.getClassLoader(),new Class[]{javax.servlet.http.HttpServletResponse.class},(p,m,a)->{
                    if(m.getName().equals("getWriter"))return new java.io.PrintWriter(output);
                    if(m.getName().equals("setStatus"))status[0]=(Integer)a[0];
                    return null;
                });
            java.lang.reflect.Method post=ApiServlet.class.getDeclaredMethod("doPost",javax.servlet.http.HttpServletRequest.class,javax.servlet.http.HttpServletResponse.class);
            post.setAccessible(true); post.invoke(servlet,request,response);
            check(status[0]==(body.contains("[]")?400:200),"Program call API validates its read-only context request");
            check(output.toString().contains(body.contains("[]")?"error":"instanceContext"),"Program call API returns context or an explicit error");
        }
    }
    private static void realData(String file) throws Exception {
        ObjectMapper mapper=new ObjectMapper(); Session s=new Session(); s.ip="10.12.22.10";
        ProgramNode ob=null,fb=null,child=null; ArrayList<JsonNode> fbDocs=null;
        for(JsonNode b:mapper.readTree(Files.readAllBytes(Paths.get(file)))) {
            ArrayList<JsonNode> docs=new ArrayList<>(); for(JsonNode d:b.path("documents"))docs.add(d);
            long family=b.path("type").asText().equals("OB")?0x8a320000L:0x8a120000L;
            ProgramNode p=ProgramNodeParser.parse(docs,b.path("name").asText(),b.path("number").asInt(),family+b.path("number").asInt());
            s.programNodes.add(p);
            if(p.blockType.equals("OB"))ob=p; else if(p.blockNumber==3){fb=p;fbDocs=docs;}else if(p.blockNumber==6)child=p;
        }
        ProgramNodeParser.resolveCalls(s.programNodes);
        HashMap<String,DBValue> flat=new HashMap<>();
        ArrayList<DBValue> members=SessionManager.parseFromJson(fbDocs,191,0x8a0e00bfL,flat);
        s.dbList.add(new DataBlock(191,"XC",members,0x8a0e00bfL)); s.updateHashMap(flat);
        Network caller=ob.networks.stream().filter(n->n.position==2).findFirst().get();
        JsonArray path=new JsonArray();path.add(step(ob,caller.refId,"23"));
        JsonObject opened=ProgramCallContext.open(s,path); int bound=0,constants=0;
        JsonObject lut=symbols(opened).getAsJsonObject("578");
        check(lut!=null&&"8A0E00BF-0020-0045".equals(lut.get("memAddress").getAsString())
                &&"Instance".equals(lut.get("bindingStatus").getAsString()),"CALC CUTLIST OP.LUT_Mode binds the selected DB191 instance");
        for(Map.Entry<String,JsonElement> e:symbols(opened).entrySet()) {
            JsonObject symbol=e.getValue().getAsJsonObject();
            if(symbol.has("bindingStatus")&&symbol.get("bindingStatus").getAsString().equals("Instance"))bound++;
            if(symbol.has("constantValue")&&symbol.get("constantValue").getAsString().equals("50"))constants++;
        }
        check(bound>10&&constants>0,"Real FB3 statics and i550_motor_Hz constant bind");
        Network nestedNetwork=fb.networks.stream().filter(n->n.elements.values().stream().anyMatch(e->Integer.valueOf(6).equals(e.calleeBlockNumber))).findFirst().get();
        Element nestedCall=nestedNetwork.elements.values().stream().filter(e->Integer.valueOf(6).equals(e.calleeBlockNumber)).findFirst().get();
        path.add(step(fb,nestedNetwork.refId,nestedCall.id));
        JsonObject openedChild=ProgramCallContext.open(s,path);
        boolean exact=false;
        for(JsonElement e:symbols(openedChild).asMap().values()) {
            JsonObject symbol=e.getAsJsonObject();
            if(symbol.has("memAddress")&&symbol.get("memAddress").getAsString().equals("8A0E00BF-002C-0010"))exact=true;
        }
        check(exact,"Real nested dataCheck output binds DB191 child LID");
        System.out.println("Real OB1 -> FB3/DB191 -> FB6 multi-instance passed; bound FB3 symbols="+bound+", indexed DB191 members="+flat.size());
    }
    private static void cutData(String file) throws Exception {
        ObjectMapper mapper=new ObjectMapper(); Gson gson=new Gson(); Session s=new Session();
        ProgramNode ob=null,xc=null,cut=null; Map<Integer,ArrayList<JsonNode>> documents=new HashMap<>();
        for(JsonNode b:mapper.readTree(Files.readAllBytes(Paths.get(file)))) {
            String type=b.path("type").asText(); int number=b.path("number").asInt();
            if(!(type.equals("OB")&&number==1)&&!(type.equals("FB")&&(number==3||number==21||number==22||number==23)))continue;
            ArrayList<JsonNode> docs=new ArrayList<>();for(JsonNode d:b.path("documents"))docs.add(d);
            ProgramNode p=ProgramNodeParser.parse(docs,b.path("name").asText(),number,(type.equals("OB")?0x8a320000L:0x8a120000L)+number);
            s.programNodes.add(p); if(type.equals("OB"))ob=p;else {documents.put(number,docs);if(number==3)xc=p;else if(number==23)cut=p;}
        }
        check(cut!=null&&cut.parameterDirections.size()==15,"CUT has exactly its 13 inputs and 2 outputs, without nested Emotron pins");
        check(!cut.parameterDirections.containsKey("TSA_Run"),"Nested FB interfaces do not leak into CUT");
        HashMap<String,DBValue> flat=new HashMap<>();
        s.dbList.add(new DataBlock(191,"XC",SessionManager.parseFromJson(documents.get(3),191,0x8a0e00bfL,flat),0x8a0e00bfL));
        s.dbList.add(new DataBlock(16,"XC_CUT",SessionManager.parseFromJson(documents.get(23),16,0x8a0e0010L,flat),0x8a0e0010L));
        s.dbList.add(new DataBlock(14,"XC_INFEED",SessionManager.parseFromJson(documents.get(21),14,0x8a0e000eL,flat),0x8a0e000eL));
        s.dbList.add(new DataBlock(15,"XC_FEED",SessionManager.parseFromJson(documents.get(22),15,0x8a0e000fL,flat),0x8a0e000fL));
        s.updateHashMap(flat);ProgramNodeParser.resolveCalls(s.programNodes);
        for(ProgramNode p:s.programNodes)ProgramNodeParser.bindAddresses(p,flat.values(),s.dbList);
        JsonArray path=new JsonArray();Network obNetwork=ob.networks.stream().filter(n->n.position==2).findFirst().get();path.add(step(ob,obNetwork.refId,"23"));
        ProgramNode opened=gson.fromJson(ProgramCallContext.open(s,path).get("program"),ProgramNode.class);
        String[][] globalSignals={{"844","8A0E000E-0133"},{"857","8A0E000F-002E"}};
        for(String[] signal:globalSignals) {
            Symbol original=xc.symbols.get(signal[0]),bound=opened.symbols.get(signal[0]);
            check(signal[1].equals(original.memAddress),"Address book resolves "+original.name);
            check(signal[1].equals(bound.memAddress)&&!bound.address.isEmpty()&&!"Unresolved".equals(bound.bindingStatus),
                    "Opening XCUT preserves external instance reference "+original.name);
            check(flat.get(signal[1])!=null&&flat.get(signal[1]).readable,"External instance member is available for snapshot acquisition");
        }
        System.out.println("XCUT external instance references passed: m-board-aligned=8A0E000E-0133, m-feed-ready-for-next-board=8A0E000F-002E");
        Network network=opened.networks.stream().filter(n->n.position==6).findFirst().get();Element call=network.elements.get("26");
        check(Integer.valueOf(16).equals(call.instanceDbNumber),"XCUT network 6 calls CUT with DB16, not caller DB191");
        String[][] inputAddresses={{"i-th-brake-EXCENTER","%I100.5"},{"i-o-wood-before-sawblade","%I200.0"},
            {"i-o-wood-after-sawblade","%I200.1"},{"i-r-flap-UP","%I201.5"},{"i-r-flap-DOWN","%I201.6"},
            {"i-b-flap-UP/DOWN","%I621.1"},{"i-fb-saw-blade-standstill","%I100.6"},{"i-b-cut-cycle","%I621.0"}};
        for(String[] input:inputAddresses)check(input[1].equals(opened.symbols.get(call.operandRefs.get(input[0])).address),"Correct source for "+input[0]);
        check("440".equals(opened.symbols.get(call.operandRefs.get("excenter_HWIO")).constantValue),"Excenter hardware ID constant is 440");
        check("5400".equals(opened.symbols.get(call.operandRefs.get("IO_Addr_Saw")).constantValue),"Saw I/O address constant is 5400");
        check("".equals(call.operandRefs.get("auto_pos_excenter")),"Raw source has no referenced signal for auto_pos_excenter");
        Symbol speed=opened.symbols.get(call.operandRefs.get("excenter_speed"));
        check(Integer.valueOf(20).equals(speed.dbNumber)&&!"Unresolved".equals(speed.bindingStatus),"XC_RECIPES source is not rebound to DB191");
        Symbol waste=opened.symbols.get(call.operandRefs.get("waste-belt-on"));
        check(waste.memAddress!=null&&waste.memAddress.startsWith("8A0E0010-"),"Self-fed waste-belt-on retains DB16 binding");
        path.add(step(xc,network.refId,call.id));JsonObject nested=ProgramCallContext.open(s,path);
        int inputs=0;
        for(JsonElement item:symbols(nested).asMap().values()) {
            JsonObject symbol=item.getAsJsonObject();JsonArray memberPath=symbol.getAsJsonArray("interfacePath");
            if(memberPath==null||memberPath.size()==0||!"Input".equals(cut.interfaceSections.get(memberPath.get(0).getAsString())))continue;
            if(memberPath.get(0).getAsString().equals("excenter_HWIO"))
                check("Constant".equals(symbol.get("bindingStatus").getAsString())&&"440".equals(symbol.get("constantValue").getAsString()),
                    "Unreadable hardware identifier input uses its explicit caller constant");
            else check(symbol.has("memAddress")&&symbol.get("memAddress").getAsString().startsWith("8A0E0010-"),"CUT input binds its own DB16 member: "+symbol);
            inputs++;
        }
        check(inputs==12,"All 12 input symbols used inside CUT have exact instance members");
        System.out.println("Real XCUT -> CUT/DB16 passed: 13 input connections checked, 11 used input symbols bound to DB16 plus hardware ID constant 440, no nested Emotron pins");
    }
}
