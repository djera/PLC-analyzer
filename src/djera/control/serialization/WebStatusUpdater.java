package djera.control.serialization;

import java.lang.reflect.Field;

import djera.control.models.WebStatusMap;

public interface WebStatusUpdater {
	/** Override for fields owned by another thread or structurally mutable registries. */
	public default Object readWebStatusField(Field field) throws IllegalAccessException {
		return field.get(this);
	}

	public default void updateWebStatusMap(WebStatusMap wmap) {
		try {
			String machineString = "";
			try {
				Field machine = this.getClass().getField("machineString");
				machineString = (String) machine.get(this);
			} catch (NoSuchFieldException ignored) {
			}

			for (Field field : WebStatusSnapshots.annotatedFields(this.getClass())) {
				String key = machineString != null && !machineString.isEmpty() ? machineString + "-" + field.getName() : field.getName();
				wmap.map.put(key, readWebStatusField(field));
			}
		} catch (Exception e) {
			throw new IllegalStateException(
					"Failed to collect Web status from " + this.getClass().getName(), e);
		}
	}
}
