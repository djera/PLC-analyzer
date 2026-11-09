package djera.analyzer.models;

import java.util.Map;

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
    public boolean systemDb;
    /** null until a whole-DB packed response identifies its layout. */
    public volatile Boolean optimized;
    public volatile Map<String, Object> packedInspection;
	
	public DataBlock(int dbNumber, String name, ArrayList<DBValue> dbValues, long relationId) {
		this.dbNumber = dbNumber;
		this.name = name;
		this.values = dbValues;
        this.systemDb = !dbValues.isEmpty() && dbValues.stream().allMatch(value -> value.packedOnly);
		this.relationId = relationId;
		this.memAddress = Long.toHexString(relationId).toUpperCase();
	}
}
