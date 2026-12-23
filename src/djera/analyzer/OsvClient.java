package djera.analyzer;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Matches installed apt package versions against known vulnerabilities via OSV.dev's public
 * querybatch API - Ubuntu's security team publishes USNs into OSV under ecosystem strings like
 * "Ubuntu:24.04:LTS". No local vulnerability database to install or maintain; needs outbound
 * internet access from wherever this runs (this host, not the kiosk terminals, which may not
 * have it). Snap-sourced packages have no OSV ecosystem and are reported as not checked.
 */
public final class OsvClient {
    private OsvClient() { }

    private static final String QUERYBATCH_URL = "https://api.osv.dev/v1/querybatch";
    private static final int BATCH_SIZE = 500;
    private static final Gson GSON = new Gson();

    public static List<Map<String, Object>> checkPackages(List<Map<String, String>> packages, String osVersion) {
        String ecosystem = "Ubuntu:" + osVersion + ":LTS";
        List<Map<String, Object>> results = new ArrayList<>();
        List<Map<String, String>> aptPackages = new ArrayList<>();
        List<Map<String, String>> unchecked = new ArrayList<>();
        for (Map<String, String> pkg : packages) {
            if ("apt".equals(pkg.get("source"))) aptPackages.add(pkg);
            else unchecked.add(pkg);
        }

        for (int start = 0; start < aptPackages.size(); start += BATCH_SIZE) {
            List<Map<String, String>> batch = aptPackages.subList(start, Math.min(start + BATCH_SIZE, aptPackages.size()));
            List<List<String>> vulnIdsPerPackage = queryBatch(batch, ecosystem);
            for (int i = 0; i < batch.size(); i++) {
                results.add(resultFor(batch.get(i), true, i < vulnIdsPerPackage.size() ? vulnIdsPerPackage.get(i) : new ArrayList<>()));
            }
        }
        for (Map<String, String> pkg : unchecked) {
            results.add(resultFor(pkg, false, new ArrayList<>()));
        }
        return results;
    }

    private static Map<String, Object> resultFor(Map<String, String> pkg, boolean checked, List<String> vulnerabilityIds) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", pkg.get("name"));
        result.put("version", pkg.get("version"));
        result.put("checked", checked);
        result.put("vulnerabilityIds", vulnerabilityIds);
        return result;
    }

    private static List<List<String>> queryBatch(List<Map<String, String>> batch, String ecosystem) {
        JsonArray queries = new JsonArray();
        for (Map<String, String> pkg : batch) {
            JsonObject packageObj = new JsonObject();
            packageObj.addProperty("ecosystem", ecosystem);
            packageObj.addProperty("name", pkg.get("name"));
            JsonObject query = new JsonObject();
            query.add("package", packageObj);
            query.addProperty("version", pkg.get("version"));
            queries.add(query);
        }
        JsonObject body = new JsonObject();
        body.add("queries", queries);

        List<List<String>> out = new ArrayList<>();
        try (CloseableHttpClient client = HttpClients.createDefault()) {
            HttpPost post = new HttpPost(QUERYBATCH_URL);
            post.setEntity(new StringEntity(GSON.toJson(body), ContentType.APPLICATION_JSON));
            try (CloseableHttpResponse response = client.execute(post)) {
                String responseBody = EntityUtils.toString(response.getEntity());
                JsonElement parsed = JsonParser.parseString(responseBody);
                JsonArray resultsArray = parsed.getAsJsonObject().has("results") ? parsed.getAsJsonObject().getAsJsonArray("results") : null;
                for (int i = 0; i < batch.size(); i++) {
                    List<String> ids = new ArrayList<>();
                    if (resultsArray != null && i < resultsArray.size() && resultsArray.get(i).isJsonObject()) {
                        JsonArray vulns = resultsArray.get(i).getAsJsonObject().getAsJsonArray("vulns");
                        if (vulns != null) {
                            for (JsonElement vuln : vulns) ids.add(vuln.getAsJsonObject().get("id").getAsString());
                        }
                    }
                    out.add(ids);
                }
            }
        } catch (IOException | RuntimeException e) {
            for (int i = 0; i < batch.size(); i++) out.add(new ArrayList<>());
        }
        return out;
    }
}
