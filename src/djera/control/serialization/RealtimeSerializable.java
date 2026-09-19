package djera.control.serialization;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serializable;

public abstract class RealtimeSerializable implements Serializable {
	/**
	 * 
	 */
	public static final long serialVersionUID = 1L;
	public transient Object lock = new Object();
	
    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        lock = new Object();
    }

}
