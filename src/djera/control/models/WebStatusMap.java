package djera.control.models;

import java.util.HashMap;

public class WebStatusMap {
	public HashMap<String, Object> map = new HashMap<String, Object>();
	public HashMap<String, Integer> hashMap = new HashMap<String, Integer>();
	public transient String statusJson = "";
	public transient String hashMapJson = "";
	public transient boolean ready = false;
}
