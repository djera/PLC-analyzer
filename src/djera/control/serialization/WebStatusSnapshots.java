package djera.control.serialization;

import com.google.gson.annotations.SerializedName;

import djera.control.models.WSMAnnotation;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.SimpleDateFormat;
import java.util.*;

/** Copies owned state into immutable maps/lists. Call while the source is stable.
 * Concurrently owned objects must implement WebStatusSnapshotProvider.
 */
public final class WebStatusSnapshots {
    private WebStatusSnapshots() {}

    private static final ClassValue<List<Field>> FIELDS = new ClassValue<List<Field>>() {
        protected List<Field> computeValue(Class<?> type) {
            List<Field> result = new ArrayList<>();
            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (field.isSynthetic() || Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) continue;
                    field.setAccessible(true);
                    result.add(field);
                }
            }
            return Collections.unmodifiableList(result);
        }
    };

    private static final ClassValue<List<Field>> ANNOTATED = new ClassValue<List<Field>>() {
        protected List<Field> computeValue(Class<?> type) {
            List<Field> result = new ArrayList<>();
            for (Field field : FIELDS.get(type)) if (field.isAnnotationPresent(WSMAnnotation.class)) result.add(field);
            return Collections.unmodifiableList(result);
        }
    };

    public static List<Field> annotatedFields(Class<?> type) { return ANNOTATED.get(type); }

    public static Object snapshot(Object source) {
        return copy(source, new IdentityHashMap<Object, Boolean>());
    }

    private static Object copy(Object source, IdentityHashMap<Object, Boolean> active) {
        if (source == null || source instanceof String || source instanceof Boolean || source instanceof Character
                || source instanceof Byte || source instanceof Short || source instanceof Integer || source instanceof Long
                || source instanceof Float || source instanceof Double || source instanceof BigInteger || source instanceof BigDecimal) return source;
        
        if (source instanceof UUID) return source.toString();
        if (source instanceof Enum<?>) {
            try {
                SerializedName alias = source.getClass().getField(((Enum<?>) source).name()).getAnnotation(SerializedName.class);
                return alias == null ? ((Enum<?>) source).name() : alias.value();
            } catch (NoSuchFieldException error) { throw new IllegalArgumentException(error); }
        }
        if (source instanceof Date) return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ").format((Date) source);
        if (source instanceof WebStatusSnapshotProvider) return ((WebStatusSnapshotProvider) source).createWebStatusSnapshot();
        if (active.put(source, Boolean.TRUE) != null) throw new IllegalArgumentException("Cycle in Web status: " + source.getClass().getName());
        
        try {
            if (source instanceof Map<?, ?>) {
                Map<String, Object> result = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) source).entrySet()) result.put(String.valueOf(entry.getKey()), copy(entry.getValue(), active));
                return Collections.unmodifiableMap(result);
            }
            if (source instanceof Iterable<?> || source.getClass().isArray()) {
                List<Object> result = new ArrayList<>();
                if (source instanceof Iterable<?>) {
                    for (Object value : (Iterable<?>) source) result.add(copy(value, active));
                } else {
                    for (int index = 0; index < Array.getLength(source); index++) result.add(copy(Array.get(source, index), active));
                }
                return Collections.unmodifiableList(result);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            for (Field field : FIELDS.get(source.getClass())) {
                SerializedName alias = field.getAnnotation(SerializedName.class);
                result.put(alias == null ? field.getName() : alias.value(), copy(field.get(source), active));
            }
            return Collections.unmodifiableMap(result);
        } catch (IllegalAccessException error) {
            throw new IllegalStateException("Cannot snapshot " + source.getClass().getName(), error);
        } finally { active.remove(source); }
    }
}
