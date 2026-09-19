import java.util.*;
import com.google.gson.Gson;
import djera.control.serialization.WebStatusSnapshots;
import djera.control.serialization.PathExcludingJson;

public class UuidSerializationSmokeTest {
    static class Recording {
        final UUID recordingId = UUID.fromString("0b9746de-c0d1-450b-857a-b8ccb7b7abd7");
    }
    public static void main(String[] args) {
        Recording recording = new Recording();
        String id = recording.recordingId.toString();
        Map<?, ?> snapshot = (Map<?, ?>) WebStatusSnapshots.snapshot(recording);
        if (!id.equals(snapshot.get("recordingId"))) throw new AssertionError("UUID snapshot is not a string");
        Object nested = WebStatusSnapshots.snapshot(Collections.singletonMap("ids", Arrays.asList(recording.recordingId)));
        if (!new Gson().toJson(nested).equals("{\"ids\":[\"" + id + "\"]}")) throw new AssertionError("Nested UUID failed");
        PathExcludingJson filtered = new PathExcludingJson(new Gson(), Arrays.asList("$['recordingId']['unused']"));
        if (!filtered.toJson(recording).equals("{\"recordingId\":\"" + id + "\"}")) throw new AssertionError("Filtered UUID failed");
        System.out.println("UUID serialization checks passed");
    }
}
