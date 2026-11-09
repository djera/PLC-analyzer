package djera.control.ws;

import com.google.gson.Gson;
import com.google.gson.JsonElement;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.GZIPInputStream;

public class SessionCompressionSmokeTest {
    public static void main(String[] args) throws Exception {
        for (String json : new String[]{"{}", "{\"name\":\"Žaga 日本語\",\"lid\":[12,9],\"readable\":false}", "null"}) {
            byte[] compressed = Base64.getDecoder().decode(WsServer.gzipBase64Snapshot(
                    new Gson().fromJson(json, Object.class)));
            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
                byte[] buffer = new byte[256];
                int count;
                while ((count = gzip.read(buffer)) != -1) decoded.write(buffer, 0, count);
            }
            if (!new Gson().fromJson(json, JsonElement.class).equals(
                    new Gson().fromJson(new String(decoded.toByteArray(), StandardCharsets.UTF_8), JsonElement.class)))
                throw new AssertionError("Session payload did not round-trip");
        }
        System.out.println("Session gzip/Base64 round-trip passed");
    }
}
