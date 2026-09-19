import java.io.FileInputStream;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.*;
import java.util.logging.Logger;
import ledinek.control.storage.PostgresDatabase;

public class PostgresDatabaseSmokeTest {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "--live".equals(args[0])) {
            Properties config = new Properties();
            try (FileInputStream input = new FileInputStream("resources/application.properties")) {
                config.load(input);
            }
            PostgresDatabase database = new PostgresDatabase(config);
            database.initialize();
            database.initialize(); // Existing database path must also succeed.
            try (Connection connection = database.openConnection();
                 Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT current_database()")) {
                if (!result.next() || !"liba".equals(result.getString(1))) throw new AssertionError();
            }
            System.out.println("Live PostgreSQL liba connection and repeated initialization passed");
            return;
        }
        Class.forName("org.postgresql.Driver");
        for (Driver driver : Collections.list(DriverManager.getDrivers())) DriverManager.deregisterDriver(driver);
        FakeDriver driver = new FakeDriver();
        DriverManager.registerDriver(driver);
        Properties config = new Properties();
        config.setProperty("db-server", "localhost:5432");
        config.setProperty("db-user", "test");
        config.setProperty("db-password", "test");
        PostgresDatabase database = new PostgresDatabase(config);
        database.initialize();
        check(driver.opens.equals(Arrays.asList("liba")) && driver.closed == 1);
        driver.reset("3D000", null);
        database.initialize();
        check(driver.opens.equals(Arrays.asList("liba", "postgres", "liba")) && driver.creates == 1 && driver.closed == 2);
        driver.reset("3D000", "42P04");
        database.initialize(); // Concurrent creator is harmless.
        check(driver.opens.size() == 3 && driver.closed == 2);
        driver.reset("3D000", "23505");
        database.initialize(); // Concurrent catalog insertion may report unique_violation.
        check(driver.opens.size() == 3 && driver.closed == 2);
        for (String state : Arrays.asList("28P01", "08001", "42501")) {
            driver.reset(state, null);
            fails(database, state);
            check(driver.creates == 0 && driver.opens.size() == 1);
        }
        driver.reset("3D000", "42501");
        fails(database, "42501");
        check(driver.closed == 1 && driver.opens.size() == 2);
        System.out.println("PostgreSQL startup, creation, concurrent creation, error handling and cleanup tests passed");
    }

    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    private static void fails(PostgresDatabase database, String state) throws Exception {
        try { database.initialize(); throw new AssertionError("Expected " + state); }
        catch (SQLException e) { check(state.equals(e.getSQLState())); }
    }

    private static class FakeDriver implements Driver {
        final List<String> opens = new ArrayList<>();
        String failure, createFailure;
        int creates, closed;
        void reset(String failure, String createFailure) {
            opens.clear(); creates = closed = 0; this.failure = failure; this.createFailure = createFailure;
        }
        public Connection connect(String url, Properties info) throws SQLException {
            opens.add(url.substring(url.lastIndexOf('/') + 1));
            if (opens.size() == 1 && failure != null) throw new SQLException("Simulated", failure);
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (p, m, a) -> {
                if (m.getName().equals("close")) { closed++; return null; }
                if (m.getName().equals("setAutoCommit")) { check(Boolean.TRUE.equals(a[0])); return null; }
                if (m.getName().equals("createStatement")) return statement();
                throw new UnsupportedOperationException(m.getName());
            });
        }
        private Statement statement() {
            return (Statement) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Statement.class}, (p, m, a) -> {
                if (m.getName().equals("close")) return null;
                if (m.getName().equals("executeUpdate")) {
                    check("CREATE DATABASE liba".equals(a[0])); creates++;
                    if (createFailure != null) throw new SQLException("Simulated", createFailure);
                    return 0;
                }
                if (m.getName().equals("executeQuery")) return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ResultSet.class}, (r, method, values) -> {
                    if (method.getName().equals("next")) return true;
                    if (method.getName().equals("getInt")) return 1;
                    if (method.getName().equals("close")) return null;
                    throw new UnsupportedOperationException(method.getName());
                });
                throw new UnsupportedOperationException(m.getName());
            });
        }
        public boolean acceptsURL(String url) { return url.startsWith("jdbc:postgresql:"); }
        public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) { return new DriverPropertyInfo[0]; }
        public int getMajorVersion() { return 1; }
        public int getMinorVersion() { return 0; }
        public boolean jdbcCompliant() { return false; }
        public Logger getParentLogger() { return Logger.getGlobal(); }
    }
}
