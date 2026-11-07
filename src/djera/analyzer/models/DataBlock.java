package djera.analyzer.models;

import java.util.ArrayList;

import djera.control.serialization.RealtimeSerializable;

public class DataBlock extends RealtimeSerializable {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1458546969736006739L;
	public int dbNumber;
	public String name;
	public long relationId;
	public String memAddress;
	public ArrayList<DBValue> values;
    public volatile java.util.Map<String, Object> packedInspection;
	
	public DataBlock(int dbNumber, String name, ArrayList<DBValue> dbValues, long relationId) {
		this.dbNumber = dbNumber;
		this.name = name;
		this.values = dbValues;
		this.relationId = relationId;
		this.memAddress = Long.toHexString(relationId).toUpperCase();
	}
}
