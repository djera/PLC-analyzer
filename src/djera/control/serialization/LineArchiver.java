package djera.control.serialization;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import djera.analyzer.helpers.DateDeserializer;
import djera.control.Line;

import org.apache.http.HttpResponse;
import org.apache.http.HttpStatus;
import org.apache.http.NameValuePair;
import org.apache.http.client.HttpClient;
import org.apache.http.client.entity.UrlEncodedFormEntity;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.message.BasicNameValuePair;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;

public class LineArchiver implements Runnable {

    private static final String configPath = "config/";
    private static final String serviceIdentifier = "IBA";

	public static String getServiceIdentifier() {
		return serviceIdentifier;
	}
	
	public static long ARCHIVE_CYCLE = 10;
	public static int REVOLVER_SIZE = 5;
	Gson gson;
	Line line;
	public LineSerializer ls;
	public long archiverTick = 0;
	public int fileTick = 0;
	private boolean readError = false;
	public LineArchiver (Line l) {
		this.line = l;
		this.gson = new GsonBuilder().serializeNulls().setDateFormat("yyyy-MM-dd'T'HH:mm:ssZ").registerTypeAdapter(Date.class, new DateDeserializer()).serializeSpecialFloatingPointValues().create();
		this.ls = new LineSerializer();
	}
	
	private void updateToLineData() {
		if (this.ls.sessionManager != null) {
			this.line.sessionManager = this.ls.sessionManager;
			this.line.sessionManager.line = this.line;
		}
	}
	
	private void updateFromLine() {
		this.ls.sessionManager = this.line.sessionManager;
	}

	public void updateToLine() {
		
		ObjectInputStream out = null;
		ByteArrayInputStream byteStream = null;
		
		byte[] data = null;
		
		try {
			File f = new File("config/lineStatus.json");
			Path p = f.toPath();
			data = Files.readAllBytes(p);
			
			if (data != null) {
				try {
					byteStream = new ByteArrayInputStream(data);
		        	out = new ObjectInputStream(byteStream);
		     
        			this.ls = (LineSerializer) out.readObject();
	   		        this.updateToLineData();
	        	} catch (Exception sE) {
	        		this.tryToGetFromRevolver();
	        		sE.printStackTrace();
	        	}
			}
		} catch (IOException e1) {
			this.readError = true;
			this.tryToGetFromRevolver();
			e1.printStackTrace();
		} catch (Exception e) {
			this.readError = true;
			e.printStackTrace();
		} finally {
			if (out != null) {
				try {
					out.close();
				} catch (IOException e) {
					this.readError = true;
					e.printStackTrace();
				}
			}
			
			if (byteStream != null) {
				try {
					byteStream.close();
				} catch (IOException e) {
					this.readError = true;
					e.printStackTrace();
				}
			}
		}
	}
	
	private void tryToGetFromRevolver() {
		for (int i=0; i<REVOLVER_SIZE; i++) {
			try {
				File f = new File("config/lineStatus_" + (i+1) + ".json");
				Path p = f.toPath();
				byte[] data = Files.readAllBytes(p);
				ByteArrayInputStream byteStream = new ByteArrayInputStream(data);
				ObjectInputStream out = new ObjectInputStream(byteStream);
				this.ls = (LineSerializer) out.readObject();
		        this.updateToLineData();
				out.close();
				byteStream.close();
		        System.out.println("LineArchiver.java - core file corrupted, got backup from file " + (i+1));
		        break;		        
			} catch (Exception pE) {
				pE.printStackTrace();
			}
		}
	}

	public void writeToFile() {
		this.updateFromLine();
		
		if (!this.readError || true) {
			try {
				this.fileTick++;
				FileOutputStream fos = new FileOutputStream("config/lineStatusTemp.json");
	            ObjectOutputStream oos = new ObjectOutputStream(fos);
	            oos.writeObject(this.ls);
	            oos.close();
	            fos.close();
	            
	            // revolver file writer
	            int fileIndex = this.fileTick % REVOLVER_SIZE + 1;            
				FileOutputStream ros = new FileOutputStream("config/lineStatus_" + fileIndex + ".json");
	            ObjectOutputStream rostr = new ObjectOutputStream(ros);
	            rostr.writeObject(this.ls);
	            rostr.close();
	            ros.close();
	            //
	            
	            Path s = Paths.get("config/lineStatusTemp.json");
	            Path d = Paths.get("config/lineStatus.json");
	            Files.move(s, d, StandardCopyOption.REPLACE_EXISTING);
	        } catch (IOException e2) {
				e2.printStackTrace();
			}
		}
	
	}
	
	@Override
	public void run() {
		
		// check if config path exists
		File f = new File(configPath);		
		if (!f.exists()) {
			f.mkdir();
		}
		
		while(true) {
			try {
				
				this.writeToFile();
	            this.archiverTick++;
				Thread.sleep(1000);
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
	}

}
