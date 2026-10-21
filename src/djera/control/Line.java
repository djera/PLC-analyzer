package djera.control;

import java.util.ConcurrentModificationException;
import java.util.UUID;
import java.sql.SQLException;

import djera.control.dbstorage.PostgresDatabase;
import djera.control.dbstorage.RecordingWriter;
import djera.control.dbstorage.SessionStore;
import djera.control.models.WebStatusMap;
import djera.control.serialization.LineArchiver;
import djera.control.ws.WsServer;
import djera.session.manager.SessionManager;

public class Line implements Runnable {
	public static final int TICK_RATE = 500;
	private static final long DB_CLEANUP_INTERVAL_NANOS = 20_000_000L;
	private static final long ACTUAL_VALUES_CLEANUP_INTERVAL_NANOS = 2_000_000_000L;
	private static final double TICKS = 10.0;
	public Thread lineArchiverThread;
	public LineArchiver larch = null;
	public int lineTick = 0;

	public SessionManager sessionManager;
	public WsServer wsServer;
	public PostgresDatabase database;
	public SessionStore sessionStore;
    public djera.control.dbstorage.RecordingWriter recordingWriter;
	public Object lock = new Object();
	public WebStatusMap wsMap;
	public String apiServer;
	public double maxCycle = 0;
	private double totalCycle;
	
	public Line(WebStatusMap wsMap) {
		this.sessionManager = new SessionManager(this);
		this.wsMap = wsMap;
		this.lock = new Object();
	}

	private void initLine() {
		try {
			this.sessionManager.updateSessions(true);
			this.sessionManager.cleanupDBList(true);			
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

    public void startSessionPersistence() {
        if (database == null || sessionStore != null) return;
        sessionStore = new SessionStore(database, sessionManager);
        sessionStore.start();
        recordingWriter = new RecordingWriter(database, sessionManager);
        recordingWriter.start();
    }

    public UUID createBooleanTestRecording() throws SQLException {
        if (recordingWriter == null) throw new SQLException("Recording storage is not configured");
        return recordingWriter.createBooleanTestRecording();
    }

    public void closeSessionPersistence() {
        if (sessionStore != null) sessionStore.close();
        if (recordingWriter != null) recordingWriter.close();
    }

	public void updateWebStatus() {
		try {
			this.sessionManager.updateWebStatusMap(this.wsMap);
		} catch (ConcurrentModificationException e) {
			e.printStackTrace();
		}
	}

	@Override
	public void run() {
		
		initLine();

		try {
		} catch (Exception e) {
			e.printStackTrace();
		}

		long nextDbCleanupAt = System.nanoTime();
		long nextActualValuesCleanupAt = System.nanoTime() + ACTUAL_VALUES_CLEANUP_INTERVAL_NANOS;
		while (true) {
			
			long startTime = System.currentTimeMillis();
			/*
			 * 	SESSION MANAGER
			 */
			
			try {
				this.sessionManager.updateSessions(false);
			} catch (Exception e) {
				e.printStackTrace();
			}

			if (System.nanoTime() - nextActualValuesCleanupAt >= 0) {
				try {
					this.sessionManager.cleanupActualValues();
				} catch (Exception e) {
					e.printStackTrace();
				}
				nextActualValuesCleanupAt = System.nanoTime() + ACTUAL_VALUES_CLEANUP_INTERVAL_NANOS;
			}

            if (System.nanoTime() - nextDbCleanupAt >= 0) {
                try {
                    this.sessionManager.cleanupDBList(false);
                } catch (Exception e) {
                    e.printStackTrace();
                }
                nextDbCleanupAt = System.nanoTime() + DB_CLEANUP_INTERVAL_NANOS;
            }
			try {
				this.lineTick++;
				long diff = System.currentTimeMillis() - startTime;
				if (diff > this.maxCycle) this.maxCycle = diff;
				this.totalCycle += diff;
				if (this.lineTick % TICKS == 0) {
					if (this.totalCycle == 0) this.totalCycle = 1;
					System.out.println("Line.java - diff max: " + this.maxCycle + ", total: " + this.totalCycle + ", avg: " + (this.totalCycle / TICKS));
					this.maxCycle = 0;
					this.totalCycle = 0;
				}
				long sleep = diff < TICK_RATE ? diff : 0;
				Thread.sleep(TICK_RATE - sleep);
			} catch (InterruptedException e) {
				e.printStackTrace();
			}
		}
	}
}
