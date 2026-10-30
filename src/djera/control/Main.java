package djera.control;

import java.io.IOException;
import java.sql.SQLException;

import djera.analyzer.helpers.PropUtils;
import djera.control.dbstorage.PostgresDatabase;
import djera.control.models.WebStatusMap;
import djera.control.ws.WsServer;

public class Main {
	public static void main(String[] args) {
		// TODO: Remove this temporary certificate-verification bypass once PLC certificate trust is fixed.
		System.setProperty("plcanalyzer.tls.insecure", "true");
		try {
			PropUtils.load(System.getenv("PROPERTIES"));
		} catch (IOException e) {
			e.printStackTrace();
			return;
		}

		WebStatusMap wsMap = new WebStatusMap();
		Line line = new Line(wsMap);
		if (PropUtils.properties.getProperty("db-server") != null) {
			try {
				line.database = new PostgresDatabase(PropUtils.properties);
				line.database.initialize();
				System.out.println("PostgreSQL connected: liba");
			} catch (SQLException | IllegalArgumentException e) {
				System.err.println("PostgreSQL initialization failed: " + e.getMessage());
			}
		}

		String wsPort = PropUtils.properties.getProperty("ws-port");
		if (wsPort == null) throw new IllegalArgumentException("Missing ws-port in application.properties");
		line.startSessionPersistence();
		Runtime.getRuntime().addShutdownHook(new Thread(line::closeSessionPersistence, "Session persistence shutdown"));
		WsServer wsServer = new WsServer(Integer.parseInt(wsPort.trim()));
		line.wsServer = wsServer;
		wsServer.setSessionManager(line.sessionManager);
		// Add routes with line.wsServer.registerHandler("identifier", (session, message) -> ...).
		Runtime.getRuntime().addShutdownHook(new Thread(wsServer::close, "WebSocket server shutdown"));
		final Thread wsServerThread = new Thread(wsServer, "WebSocket server thread");
		wsServerThread.start();
		final Thread lt = new Thread(line);
		lt.setName("Line thread");
		lt.start();

		ChatGatewayRelay relay = ChatGatewayRelay.fromProperties(line.sessionManager, PropUtils.properties);
		if (relay != null) {
			Thread relayThread = new Thread(relay, "Chat gateway relay thread");
			relayThread.setDaemon(true);
			relayThread.start();
		}
	}
}
