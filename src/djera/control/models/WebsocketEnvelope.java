package djera.control.models;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

public class WebsocketEnvelope {
	public String type;
	public long timeStamp;
	public boolean sent;
	public String guid;
	public String data;
	public String processIdentifier = "";
	public String printerIdentifier = "";
	public String labelIdentifier = "";
	public String cltstatusHashcode;
	
	public WebsocketEnvelope() {
		this.timeStamp = System.currentTimeMillis() / 1000L;
		sent = false;
	}

	public String serializeData() {
		return new Gson().toJson(this); // Converts this object into a JSON string
	}

	/**
	 * Deserializes data whether it contains a JSON object directly or that object
	 * has accidentally been JSON-string encoded one or more times.
	 */
	public <T> T deserializeData(Gson gson, Class<T> targetType) {
		if (gson == null) throw new IllegalArgumentException("Gson cannot be null");
		if (targetType == null) throw new IllegalArgumentException("Target type cannot be null");
		if (data == null) throw new IllegalArgumentException("Envelope data cannot be null");

		String current = data.trim();
		JsonParser parser = new JsonParser();

		for (int depth = 0; depth < 6; depth++) {
			JsonElement parsed;
			try {
				parsed = parser.parse(current);
			} catch (RuntimeException parseError) {
				// Some senders provide an escaped JSON fragment such as
				// \"{\\\"ip\\\":\\\"127.0.0.1\\\"}\" without making it a
				// valid standalone JSON string. Wrapping it decodes that layer.
				try {
					String decoded = gson.fromJson("\"" + current + "\"", String.class);
					if (decoded == null || decoded.equals(current)) throw parseError;
					current = decoded.trim();
					continue;
				} catch (RuntimeException decodeError) {
					throw new IllegalArgumentException("Envelope data is not valid JSON", parseError);
				}
			}

			if (parsed.isJsonPrimitive() && parsed.getAsJsonPrimitive().isString()) {
				String decoded = parsed.getAsString();
				if (decoded.equals(current)) break;
				current = decoded.trim();
				continue;
			}

			if (!parsed.isJsonObject()) {
				throw new IllegalArgumentException("Envelope data must contain a JSON object");
			}

			return gson.fromJson(parsed, targetType);
		}

		throw new IllegalArgumentException("Envelope data contains too many JSON encoding layers");
	}
}
