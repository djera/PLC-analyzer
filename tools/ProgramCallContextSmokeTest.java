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
        local(child,"value","#value","Static","value");
        local(fc,"arg","#IN","Input","IN"); fc.parameterDirections.put("IN","INPUT");
        call(ob,"23",fb,191,null); call(ob,"24",fb,192,null); call(fb,"nested",child,null,"mi");
        call(fb,"helper",fc,null,null).operandRefs.put("IN","constant");
        s.programNodes.addAll(Arrays.asList(ob,fb,child,fc));
        for(int db : new int[]{191,192}) {
            String prefix = db==191 ? "8A0E00BF" : "8A0E00C0";
            DBValue flag=value("flag",prefix+"-000A"), nested=value("child",prefix+"-002C",value("value",prefix+"-002C-0010"));
            s.dbList.add(new DataBlock(db,db==191?"XC":"XC2",new ArrayList<>(Arrays.asList(flag,nested)),db==191?0x8a0e00bfL:0x8a0e00c0L));
        }
        JsonArray path = new JsonArray(); path.add(step(ob,"n","23"));
        JsonObject opened=ProgramCallContext.open(s,path);
        check(symbols(opened).getAsJsonObject("flag").get("memAddress").getAsString().equals("8A0E00BF-000A"),"Static binding uses DB191");
        check(!symbols(opened).getAsJsonObject("constant").has("memAddress"),"Constants do not acquire memory identities");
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
        if(args.length>0) realData(args[0]);
        System.out.println("Program call contexts: static binding, constants, FC arguments, nested FBs, independent instances and validation passed");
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
}
