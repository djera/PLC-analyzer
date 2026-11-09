package djera.analyzer.models;

import java.util.ArrayList;

import djera.control.serialization.RealtimeSerializable;

public class AnalyzerFrontendRequest extends RealtimeSerializable {
	/**
	 * 
	 */
	private static final long serialVersionUID = -5275381389175577423L;
	public String ip;
    public boolean readDeviceData;
	public ValueGroup group = null;
}
