package djera.control.serialization;

import java.io.Serializable;

import java.io.ByteArrayOutputStream;


import java.io.ObjectOutput;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;

import djera.session.manager.SessionManager;

public class LineSerializer implements Serializable {
	/**
	 * 
	 */
	private static final long serialVersionUID = 5998314117543492807L;
	
	public SessionManager sessionManager = null;
	
	public void getSizes() {
		ObjectOutput out = null;
		ByteArrayOutputStream byteStream = null;
    
		try {
			for(Field field  : this.getClass().getDeclaredFields()) {
			   if (field.get(this) != null) {
				   System.out.println(field.getName());
				   Object o = field.get(this);
				   byteStream = new ByteArrayOutputStream();
				   out = new ObjectOutputStream(byteStream);
				   out.writeObject(o);
				   System.out.println(byteStream.size());
			   }
			}	
		} catch (Exception e) {
			e.printStackTrace();
		}
	}
}