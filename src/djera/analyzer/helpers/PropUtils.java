package djera.analyzer.helpers;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
public class PropUtils {
	public static Properties properties;
	
	public static void load(String path) throws IOException {
		Properties props = new Properties();
		
		InputStream fis;
		
		if (path == null) {
			//to load application's properties, we use this class
		    //the base folder is ./, the root of the main.properties file  
		    //String p = ClassLoader.getSystemClassLoader().getResource("application.properties").getPath();

			fis = ClassLoader.getSystemClassLoader().getResource("application.properties").openStream();
			//fis = new FileInputStream(p);
		}else{
			fis = new FileInputStream(new File(path));
		}
		
		props.load(fis);
		fis.close();
		
		properties = props;
	}
	
	public static String[] getPropertyArray(String propertyName) {
		String m = PropUtils.properties.getProperty(propertyName);
		String[] ms = new String[0];
		if (m != null) {
			ms = m.split(",");
		}
		
		return ms;		
	}
	
	public static String[] getPropertySubArray(String p) {
		return p.split("=");		
	}
}