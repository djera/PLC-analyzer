package djera.control.serialization;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Streaming exclusions for bracket paths: $['field'], ["field"], [*], [0].
 * Targeted ancestors must be ordinary Gson field-based objects, maps or arrays/lists.
 * Untargeted branches retain their configured Gson adapters. No source objects are changed.
 */
public final class PathExcludingJson {
    private static final Pattern SEGMENT = Pattern.compile("\\[(?:'([^']*)'|\"([^\"]*)\"|(\\*)|(\\d+))\\]");
    private final Gson gson;
    private final Node root = new Node();
    private final Map<Class<?>, List<Field>> fields = new ConcurrentHashMap<>();

    private static final class Node {
        final Map<String, Node> named = new HashMap<>();
        Node wildcard;
        boolean excluded;
    }

    public PathExcludingJson(Gson gson, List<String> paths) {
        this.gson = gson;
        for (String path : paths) {
            if (path == null || !path.startsWith("$[") || path.indexOf('\\') >= 0) {
                throw new IllegalArgumentException("Unsupported exclusion path: " + path);
            }
            Node node = root;
            Matcher matcher = SEGMENT.matcher(path);
            int end = 1;
            while (end < path.length()) {
                matcher.region(end, path.length());
                if (!matcher.lookingAt()) throw new IllegalArgumentException("Unsupported exclusion path: " + path);
                if (matcher.group(3) != null) {
                    if (node.wildcard == null) node.wildcard = new Node();
                    node = node.wildcard;
                } else {
                    String key = matcher.group(1) != null ? matcher.group(1) : matcher.group(2) != null ? matcher.group(2) : matcher.group(4);
                    Node child = node.named.get(key);
                    if (child == null) {
                        child = new Node();
                        node.named.put(key, child);
                    }
                    node = child;
                }
                end = matcher.end();
            }
            node.excluded = true;
        }
    }

    public String toJson(Object value) {
        StringWriter output = new StringWriter();
        try {
            JsonWriter writer = new JsonWriter(output);
            writer.setHtmlSafe(true);
            write(value, Collections.singletonList(root), writer);
            writer.flush();
            return output.toString();
        } catch (IOException | IllegalAccessException error) {
            throw new IllegalStateException("Cannot serialize status", error);
        }
    }

    private List<Node> next(List<Node> nodes, String key) {
        List<Node> result = new ArrayList<>();
        for (Node node : nodes) {
            Node child = node.named.get(key);
            if (child != null) result.add(child);
            if (node.wildcard != null) result.add(node.wildcard);
        }
        return result;
    }

    private boolean excluded(List<Node> nodes) {
        for (Node node : nodes) if (node.excluded) return true;
        return false;
    }

    private void write(Object value, List<Node> nodes, JsonWriter writer) throws IOException, IllegalAccessException {
        if (value instanceof UUID) {
            writer.value(value.toString());
            return;
        }
        if (value == null || nodes.isEmpty() || value instanceof String || value instanceof Number || value instanceof Boolean || value instanceof Character || value instanceof Enum<?>) {
            gson.toJson(value, value == null ? Object.class : value.getClass(), writer);
            return;
        }
        if (value instanceof Map<?, ?>) {
            writer.beginObject();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                String key = String.valueOf(entry.getKey());
                List<Node> children = next(nodes, key);
                if (excluded(children)) continue;
                writer.name(key);
                write(entry.getValue(), children, writer);
            }
            writer.endObject();
        } else if (value instanceof Iterable<?> || value.getClass().isArray()) {
            writer.beginArray();
            if (value instanceof Iterable<?>) {
                int index = 0;
                for (Object item : (Iterable<?>) value) {
                    List<Node> children = next(nodes, String.valueOf(index++));
                    if (!excluded(children)) write(item, children, writer);
                }
            } else {
                for (int index = 0; index < Array.getLength(value); index++) {
                    List<Node> children = next(nodes, String.valueOf(index));
                    if (!excluded(children)) write(Array.get(value, index), children, writer);
                }
            }
            writer.endArray();
        } else {
            writer.beginObject();
            for (Field field : serializableFields(value.getClass())) {
                SerializedName annotation = field.getAnnotation(SerializedName.class);
                String name = annotation == null ? field.getName() : annotation.value();
                List<Node> children = next(nodes, name);
                if (excluded(children)) continue;
                writer.name(name);
                write(field.get(value), children, writer);
            }
            writer.endObject();
        }
    }

    private List<Field> serializableFields(Class<?> type) {
        return fields.computeIfAbsent(type, key -> {
            List<Field> result = new ArrayList<>();
            for (Class<?> current = key; current != null && current != Object.class; current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (field.isSynthetic() || Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) continue;
                    field.setAccessible(true);
                    result.add(field);
                }
            }
            return result;
        });
    }
}
