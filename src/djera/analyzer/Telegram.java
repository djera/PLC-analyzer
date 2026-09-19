package djera.analyzer;

public class Telegram {
	
	public static final byte[] COTP_HEADER = {
	    0x03, 0x00
	};

	public static final byte[] S7PLUS_V1_HEADER = {
	    0x72, 0x01
	};

	public static final byte[] S7PLUS_V2_HEADER = {
	    0x72, 0x02
	};

	public static final byte[] S7PLUS_V3_HEADER = {
	    0x72, 0x03
	};
		
    public enum Type {
        COTP,
        S7PLUS_V1,
        S7PLUS_V2,
        S7PLUS_V3,
        MALFORMED
    }

    private final Type type;
    final byte[] data;

    public Telegram(Type type, byte[] data) {
        this.type = type;
        this.data = data;
    }

    public Type getType() {
        return type;
    }

    public byte[] getData() {
        return data;
    }

    public int getLength() {
        return data != null ? data.length : 0;
    }

    @Override
    public String toString() {
        return "Telegram{" +
                "type=" + type +
                ", length=" + getLength() +
                '}';
    }
}