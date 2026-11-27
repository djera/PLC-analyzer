package djera.analyzer.models;

import java.util.Map;

import java.util.ArrayList;
import java.util.List;
import djera.analyzer.models.S7CommPlusPacket.BlobValue;
import djera.analyzer.models.S7CommPlusPacket.MultiVarStructValue;
import djera.analyzer.models.S7CommPlusPacket.S7Value;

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
    /** Layout discovered from DB metadata; null only when metadata is inconclusive. */
    public volatile Boolean optimized;
    public volatile Map<String, Object> packedInspection;

    /** The discovery Explore response already includes the actual-value envelope. */
    public static Boolean detectOptimizedLayout(S7Value response) {
        List<S7Value> fields;
        if (response instanceof MultiVarStructValue && ((MultiVarStructValue) response).getInterfaceId() == 1533)
            fields = ((MultiVarStructValue) response).getChildren();
        else if (response instanceof S7CommPlusPacket.Struct && ((S7CommPlusPacket.Struct) response).getStructId() == 1533)
            fields = ((S7CommPlusPacket.Struct) response).getValues();
        else return null;
        boolean standard = false, optimized = false, retained = false, typeHeader = false;
        for (S7Value field : fields) if (field instanceof BlobValue) {
            BlobValue blob = (BlobValue) field;
            int bytes = blob.getValue().length;
            if (field.idNumber == 3 && bytes > 0) standard = true;
            if (field.idNumber == 4 && bytes > 0) retained = true;
            // A four-byte type header alone contains no optimized variable data.
            if (field.idNumber == 5 && bytes > 4) optimized = true;
            if (field.idNumber == 5 && bytes >= 4) typeHeader = true;
        }
        if (standard) return Boolean.FALSE;
        if (optimized || retained && typeHeader) return Boolean.TRUE;
        return retained ? Boolean.FALSE : null;
    }

    public static BlobValue packedData(S7Value response) {
        List<S7Value> fields = response instanceof MultiVarStructValue ? ((MultiVarStructValue) response).getChildren()
            : response instanceof S7CommPlusPacket.Struct ? ((S7CommPlusPacket.Struct) response).getValues() : List.of();
        Boolean layout = detectOptimizedLayout(response);
        BlobValue largest = null, standard = null, legacy = null, optimized = null;
        for (S7Value field : fields) if (field instanceof BlobValue) {
            BlobValue blob = (BlobValue) field;
            int bytes = blob.getValue().length;
            if (largest == null || bytes > largest.getValue().length) largest = blob;
            if (field.idNumber == 3 && bytes > 0) standard = blob;
            if (field.idNumber == 4 && bytes > 0) legacy = blob;
            if (field.idNumber == 5 && bytes >= 4) optimized = blob;
        }
        return layout == null ? largest : layout ? optimized : standard != null ? standard : legacy;
    }
	
	public DataBlock(int dbNumber, String name, ArrayList<DBValue> dbValues, long relationId) {
		this.dbNumber = dbNumber;
		this.name = name;
		this.values = dbValues;
        this.systemDb = !dbValues.isEmpty() && dbValues.stream().allMatch(value -> value.packedOnly);
		this.relationId = relationId;
		this.memAddress = Long.toHexString(relationId).toUpperCase();
	}
}
