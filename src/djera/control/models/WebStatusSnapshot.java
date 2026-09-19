package djera.control.models;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import djera.control.serialization.WebStatusSnapshots;

/** Immutable published status; no live application objects are retained. */
public final class WebStatusSnapshot {
    public final Map<String, Object> map;
    public final Map<String, Integer> hashMap;

    @SuppressWarnings("unchecked")
    public WebStatusSnapshot(WebStatusMap source) {
        this.map = (Map<String, Object>) WebStatusSnapshots.snapshot(source.map);
        this.hashMap = Collections.unmodifiableMap(new LinkedHashMap<>(source.hashMap));
    }
}
