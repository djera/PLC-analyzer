import com.google.gson.*;
import com.google.gson.annotations.SerializedName;
import java.util.*;
import ledinek.control.serialization.PathExcludingJson;

public class PathExcludingJsonTest {
    static class Session {
        Object rootObject = new Bomb();
        String name = "CPU";
        String nullable = null;
        transient Object ignored = new Bomb();
        @SerializedName("renamed") String original = "keep";
    }
    static class Bomb {}
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        Gson gson = new GsonBuilder().serializeNulls().registerTypeAdapter(Bomb.class, new JsonSerializer<Bomb>() {
            public JsonElement serialize(Bomb b, java.lang.reflect.Type t, JsonSerializationContext c) {
                throw new AssertionError("Excluded branch was traversed");
            }
        }).create();
        Map<String, Object> sessions = new LinkedHashMap<>();
        sessions.put("10.9.250.88", new Session());
        sessions.put("10.9.250.89", new Session());
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("sessions", sessions);
        map.put("rootObject", "unrelated field stays");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("map", map);
        List<String> paths = Arrays.asList("$['map']['sessions'][*]['rootObject']", "$['map']['sessions']['10.9.250.88']['name']", "$['map']['sessions'][*]['renamed']", "$['missing']['child']");
        PathExcludingJson serializer = new PathExcludingJson(gson, paths);
        JsonObject result = new JsonParser().parse(serializer.toJson(payload)).getAsJsonObject().getAsJsonObject("map");
        check(result.get("rootObject").getAsString().equals("unrelated field stays"));
        JsonObject first = result.getAsJsonObject("sessions").getAsJsonObject("10.9.250.88");
        JsonObject second = result.getAsJsonObject("sessions").getAsJsonObject("10.9.250.89");
        check(!first.has("rootObject") && !second.has("rootObject"));
        check(!first.has("name") && second.has("name"));
        check(!first.has("renamed") && !second.has("renamed"));
        check(first.has("nullable") && first.get("nullable").isJsonNull());
        check(!first.has("ignored"));
        check(((Session) sessions.get("10.9.250.88")).rootObject != null);
        Map<String, Object> arrays = new HashMap<>();
        arrays.put("items", Arrays.asList(1, 2, 3));
        arrays.put("array", new int[] {1, 2, 3});
        String arrayJson = new PathExcludingJson(gson, Arrays.asList("$['items'][1]", "$[\"array\"][*]")).toJson(arrays);
        JsonObject arrayResult = new JsonParser().parse(arrayJson).getAsJsonObject();
        check(arrayResult.getAsJsonArray("items").toString().equals("[1,3]"));
        check(arrayResult.getAsJsonArray("array").size() == 0);
        try { new PathExcludingJson(gson, Arrays.asList("$..rootObject")); throw new AssertionError(); }
        catch (IllegalArgumentException expected) {}
        for (int index = 0; index < 1000; index++) serializer.toJson(payload);
        System.out.println("Path exclusions passed: wildcard, exact IP, multiple rules, same-named fields, arrays, nulls, transient, aliases, no traversal, no mutation, invalid paths and repeated serialization.");
    }
}
