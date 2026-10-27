package djera.control.dbstorage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

/** PostgreSQL connection settings and one-time database initialization. */
public final class PostgresDatabase {
    private final String server;
    private final String databaseName;
    private final Properties credentials = new Properties();

    public PostgresDatabase(Properties configuration) {
        server = required(configuration, "db-server").trim();
        databaseName = required(configuration, "db-database").trim();
        // Accept host[:port] (including bracketed IPv6), not a JDBC URL or URL parameters.
        if (!server.matches("(?:[a-zA-Z0-9_.-]+|\\[[0-9a-fA-F:]+\\])(?::[0-9]{1,5})?")) {
            throw new IllegalArgumentException("db-server must be a PostgreSQL host[:port]");
        }
        credentials.setProperty("user", required(configuration, "db-user").trim());
        String password = configuration.getProperty("db-password");
        if (password == null) throw new IllegalArgumentException("Missing db-password in application.properties");
        credentials.setProperty("password", password);
        credentials.setProperty("sslmode", "disable");
        credentials.setProperty("connectTimeout", "5");
        credentials.setProperty("socketTimeout", "10");
        credentials.setProperty("ApplicationName", "PLCANALYZER");
    }

    private static String required(Properties configuration, String key) {
        String value = configuration.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Missing " + key + " in application.properties");
        }
        return value;
    }

    public Connection openConnection() throws SQLException {
        return connect(databaseName);
    }

    private Connection connect(String database) throws SQLException {
        // Explicit loading also works in the assembled JAR with merged JDBC dependencies.
        try {
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("PostgreSQL JDBC driver is missing", e);
        }
        return DriverManager.getConnection("jdbc:postgresql://" + server + "/" + database, credentials);
    }

    public void initialize() throws SQLException {
        try {
            verifyConnection();
            return;
        } catch (SQLException e) {
            // Authentication, network and permission failures must not trigger creation.
            if (!"3D000".equals(e.getSQLState())) throw e;
        }

        // CREATE DATABASE must run outside a transaction, on an existing database.
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            admin.setAutoCommit(true);
            try {
                statement.executeUpdate("CREATE DATABASE " + databaseName);
            } catch (SQLException e) {
                // Another application instance may have created it since our first attempt.
                // PostgreSQL can also report a catalog unique violation during that race.
                if (!"42P04".equals(e.getSQLState()) && !"23505".equals(e.getSQLState())) throw e;
            }
        }
        verifyConnection();
    }

    private void verifyConnection() throws SQLException {
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT 1")) {
            if (!result.next() || result.getInt(1) != 1) {
                throw new SQLException("PostgreSQL connection verification failed");
            }
        }
    }
}
