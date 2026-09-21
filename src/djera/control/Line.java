package djera.control;

import java.util.ConcurrentModificationException;

import djera.control.dbstorage.PostgresDatabase;
import djera.control.dbstorage.SessionStore;
import djera.control.models.WebStatusMap;
import djera.control.models.WebStatusSnapshot;
import djera.control.serialization.LineArchiver;
import djera.control.ws.WsServer;
import djera.session.manager.SessionManager;

public class Line implements Runnable {
	public static final int TICK_RATE = 10;
	private static final long STATUS_INTERVAL_NANOS = 20_000_000L;
	private static final double TICKS = 100.0;
	public Thread lineArchiverThread;
	public LineArchiver larch = null;
	public int lineTick = 0;

	public SessionManager sessionManager;
	public WsServer wsServer;
	public PostgresDatabase database;
	public SessionStore sessionStore;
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
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

    public void startSessionPersistence() {
        if (database == null || sessionStore != null) return;
        sessionStore = new SessionStore(database, sessionManager);
        sessionStore.start();
    }

    public void closeSessionPersistence() {
        if (sessionStore != null) sessionStore.close();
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

		long nextStatusAt = System.nanoTime();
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

            if (System.nanoTime() - nextStatusAt >= 0) {
                try {
                    this.sessionManager.cleanupDBList();
                    WebStatusMap next = new WebStatusMap();
                    this.sessionManager.updateWebStatusMap(next);
                    this.wsMap = next;
                    this.wsServer.setWsMap(new WebStatusSnapshot(next));
                } catch (Exception e) {
                    e.printStackTrace();
                }
                // Publication is bounded even if snapshot construction takes longer than a tick.
                nextStatusAt = System.nanoTime() + STATUS_INTERVAL_NANOS;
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
