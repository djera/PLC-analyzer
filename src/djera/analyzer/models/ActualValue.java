package djera.analyzer.models;
import java.util.Date;

import djera.analyzer.models.DBValue.DBValueType;
import djera.control.serialization.RealtimeSerializable;

public class ActualValue extends RealtimeSerializable {
	/**
	 * 
	 */
	private static final long serialVersionUID = 2957424594425471448L;
	public long lastUpdateTime;
	public String memAddress = "";
	public String value;
	public transient DBValueType type = DBValueType.UNKNOWN;
	
	public ActualValue(String value) {
		this.value = value;
		this.lastUpdateTime = new Date().getTime();
	}

	public ActualValue(DBValue value) {
		this.memAddress = value.memAddress;
		this.lastUpdateTime = value.lastUpdateTime;
		this.value = value.actualValue;
		this.type = value.type;
	}
}
