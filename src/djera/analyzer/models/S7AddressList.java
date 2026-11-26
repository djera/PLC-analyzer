package djera.analyzer.models;

import java.util.ArrayList;

import com.fasterxml.jackson.databind.JsonNode;

import djera.analyzer.models.S7CommPlusPacket.Attribute;
import djera.analyzer.models.S7CommPlusPacket.BlobValue;
import djera.analyzer.models.S7CommPlusPacket.S7Object;
import djera.analyzer.models.S7CommPlusPacket.StringValue;
import djera.analyzer.models.S7CommPlusPacket.UIntValue;
import djera.control.serialization.RealtimeSerializable;

public class S7AddressList extends RealtimeSerializable {
	/**
	 * 
	 */
	private static final long serialVersionUID = 8798498424858417520L;
	private static final int DB_NAME = 0xE9;
	private static final int DB_NUMBER = 0x9D9;
	
	public static enum ReadState {
        TO_SEND,
        SENT,
        RECEIVED;
    }
	
	public S7Object initObject;
	public S7Object detailedObject;
	public String name;
	public long relationId;
	
	public long getRelationId() {
		return relationId;
	}

	public void setRelationId(long relationId) {
		this.relationId = relationId;
	}

	public ReadState readState;
	
	public S7AddressList(String name, long relationId) {
		this.readState = ReadState.TO_SEND;
		this.relationId = relationId;
	}

	public S7AddressList(S7Object child) {
		this.relationId = child.getRelationId();
		this.initObject = child;
		this.readState = ReadState.TO_SEND;
		this.name = child.getName();
	}

	public String fetchName() {
		if (this.detailedObject != null) {
			for (Attribute a : this.detailedObject.attributes) {
				if (a.id == DB_NAME) {
					StringValue value = (StringValue) a.value;
					return value.value;
				}
			}
		}
		return "";
	}

	public int fetchDBNum() {
		if (this.detailedObject != null) {
			for (Attribute a : this.detailedObject.attributes) {
				if (a.id == DB_NUMBER) {
					UIntValue value = (UIntValue) a.value;
					return (int) value.value;
				}
			}
		}
		return 0;
	}
	
	public boolean isDataBlock() {
		if (this.initObject != null) return this.initObject.isDataBlock(false, 0x0L);
		return false;
	}

    public Boolean fetchOptimizedLayout() {
        if (detailedObject == null) return null;
        for (Attribute attribute : detailedObject.attributes) if (attribute.getId() == 2550)
            return DataBlock.detectOptimizedLayout(attribute.value);
        return null;
    }

	public boolean isProgramBlock() {
		if (this.initObject != null) return this.initObject.isProgramBlock(false, 0x0L);
		return false;
	}
	
	public ArrayList<JsonNode> getJsonValues() {
		ArrayList<JsonNode> ret = new ArrayList<>();
		for (Attribute value : this.detailedObject.attributes) {
			if (value.value instanceof BlobValue) {
				BlobValue blob = (BlobValue) value.value;
				if (blob.containsJson()) ret.addAll(blob.getJsonValue());
			}
		}
		return ret;
	}
}
