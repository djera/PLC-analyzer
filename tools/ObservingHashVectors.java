package ledinek.session.manager;

import java.util.ArrayList;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import ledinek.iba.models.DBValue;

public class ObservingHashVectors {
    public static void main(String[] args) throws Exception {
        Gson gson = new GsonBuilder().serializeNulls().create();
        JsonArray vectors = new JsonArray();
        ArrayList<DBValue> values = new ArrayList<>();
        add(vectors, gson, values);
        DBValue value = new DBValue();
        value.name = "Temperature \u00b0C \ud83c\udf21";
        value.type = DBValue.DBValueType.STRUCT;
        value.relationId = 0x8a0e0003L;
        value.lid = new long[] {23, 0xffffffffL};
        DBValue child = new DBValue();
        child.type = DBValue.DBValueType.REAL;
        child.name = null;
        child.children = null;
        child.lid = null;
        value.children.add(child);
        values.add(value);
        values.add(null);
        add(vectors, gson, values);
        value.actualValue = "42";
        value.lastUpdateTime = 123456;
        add(vectors, gson, values);
        add(vectors, gson, null);
        java.nio.file.Files.write(java.nio.file.Paths.get(args[0]),
                gson.toJson(vectors).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private static void add(JsonArray vectors, Gson gson, ArrayList<DBValue> values) {
        JsonObject vector = new JsonObject();
        vector.add("values", gson.toJsonTree(values));
        vector.addProperty("hash", SessionSchemaHash.calculateObserving(values));
        vectors.add(vector);
    }
}
