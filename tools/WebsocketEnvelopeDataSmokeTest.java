package ledinek.control.models;

import com.google.gson.Gson;

import ledinek.iba.models.IbaFrontendRequest;

public final class WebsocketEnvelopeDataSmokeTest {
    public static void main(String[] args) {
        Gson gson = new Gson();
        String object = "{\"ip\":\"111.111.111.111\"}";

        check(gson, object);
        check(gson, gson.toJson(object));
        check(gson, gson.toJson(gson.toJson(object)));
        check(gson, "\\\"{\\\\\\\"ip\\\\\\\":\\\\\\\"111.111.111.111\\\\\\\"}\\\"");

        System.out.println("Websocket envelope data smoke test passed");
    }

    private static void check(Gson gson, String data) {
        WebsocketEnvelope envelope = new WebsocketEnvelope();
        envelope.data = data;
        IbaFrontendRequest request = envelope.deserializeData(gson, IbaFrontendRequest.class);
        if (!"111.111.111.111".equals(request.ip)) {
            throw new AssertionError("Incorrect decoded IP: " + request.ip);
        }
    }
}
