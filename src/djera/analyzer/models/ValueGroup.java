package djera.analyzer.models;

import java.util.ArrayList;

import djera.control.serialization.RealtimeSerializable;

public class ValueGroup extends RealtimeSerializable {
    private static final long serialVersionUID = 1L;

    public String id;
    public String title;
    public boolean expanded;
    public ArrayList<SelectedObject> objects = new ArrayList<>();

    public static class SelectedObject {
        public DBValue value;
    }

    public ArrayList<DBValue> getValues() {
        if (objects == null) throw new IllegalArgumentException("Group objects cannot be null");
        ArrayList<DBValue> values = new ArrayList<>();
        for (SelectedObject object : objects) {
            if (object == null || object.value == null) {
                throw new IllegalArgumentException("Each group object must contain a DBValue value");
            }
            values.add(object.value);
        }
        return values;
    }
}
