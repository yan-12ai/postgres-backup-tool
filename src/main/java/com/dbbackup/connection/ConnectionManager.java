package com.dbbackup.connection;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.exception.ConnectionException;
import com.dbbackup.util.Logger;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.TimeZone;

/**
 * Owns the JDBC connection for one backup/restore session.
 * <ul>
 *   <li>Lazily loads the PostgreSQL driver on first use.</li>
 *   <li>Retries failed connects with linear back-off (1s, 2s, 3s …).</li>
 *   <li>Re-validates a cached connection with {@code isValid(5)} before reuse.</li>
 *   <li>Implements {@link AutoCloseable} for try-with-resources.</li>
 * </ul>
 */
public class ConnectionManager implements AutoCloseable {

    /** Seam for tests: how a raw connection is opened. */
    @FunctionalInterface
    public interface ConnectionFactory {
        Connection open(DatabaseConfig config) throws SQLException;
    }

    private static final String DRIVER = "org.postgresql.Driver";
    private static volatile boolean driverLoaded;

    private final DatabaseConfig config;
    private final ConnectionFactory factory;
    private final long backoffMillis;
    private Connection connection;

    public ConnectionManager(DatabaseConfig config) {
        this(config, ConnectionManager::openWithDriverManager, 1000L);
    }

    /** Package-visible for tests: custom factory and back-off unit. */
    ConnectionManager(DatabaseConfig config, ConnectionFactory factory, long backoffMillis) {
        this.config = Objects.requireNonNull(config, "config");
        this.factory = Objects.requireNonNull(factory, "factory");
        this.backoffMillis = backoffMillis;
    }

    public DatabaseConfig getConfig() {
        return config;
    }

    /**
     * Returns a live connection, reconnecting if the cached one is closed or
     * no longer valid.
     */
    public synchronized Connection getConnection() throws ConnectionException {
        try {
            if (connection != null && !connection.isClosed() && connection.isValid(5)) {
                return connection;
            }
        } catch (SQLException e) {
            Logger.warn("Cached connection is unusable, reconnecting: " + e.getMessage());
        }
        closeQuietly();
        connection = connectWithRetry();
        return connection;
    }

    private Connection connectWithRetry() throws ConnectionException {
        int maxRetries = config.getMaxRetries();
        SQLException last = null;
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                Logger.debug("Connecting to " + config.getJdbcUrl() + " (attempt " + attempt + "/" + maxRetries + ")");
                Connection c = factory.open(config);
                Logger.debug("Connected to " + config.getHost() + ":" + config.getPort() + "/" + config.getDatabase());
                return c;
            } catch (SQLException e) {
                last = e;
                if (isAuthFailure(e)) {
                    // retrying a wrong password only delays the inevitable
                    break;
                }
                if (attempt < maxRetries) {
                    Logger.warn("Connection attempt " + attempt + " failed: " + e.getMessage()
                            + " - retrying in " + attempt + "s");
                    sleep(backoffMillis * attempt);   // 1s, 2s, 3s
                }
            }
        }
        throw new ConnectionException("Could not connect to " + config.getHost() + ":" + config.getPort()
                + "/" + config.getDatabase() + ": " + (last == null ? "unknown error" : last.getMessage()), last);
    }

    /**
     * Opens and immediately closes a fresh connection. Does not touch the
     * cached session connection, so the GUI can call it at any time.
     *
     * @return server product name and version, e.g. "PostgreSQL 16.4"
     */
    public String testConnection() throws ConnectionException {
        ensureDriver();
        try (Connection c = factory.open(config)) {
            DatabaseMetaData md = c.getMetaData();
            return md.getDatabaseProductName() + " " + md.getDatabaseProductVersion();
        } catch (SQLException e) {
            throw new ConnectionException("Connection test failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // nothing useful to do
            }
            connection = null;
        }
    }

    private static boolean isAuthFailure(SQLException e) {
        String state = e.getSQLState();
        return state != null && (state.equals("28P01") || state.equals("28000") || state.equals("3D000"));
    }

    private static void sleep(long ms) throws ConnectionException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new ConnectionException("Interrupted while waiting to retry", ie);
        }
    }

    private static Connection openWithDriverManager(DatabaseConfig cfg) throws SQLException {
        ensureDriver();
        return DriverManager.getConnection(cfg.getJdbcUrl(), cfg.getUsername(), cfg.getPassword());
    }

    /**
     * The JDBC driver sends the JVM's time zone to the server at login. Some
     * JVMs still report legacy IDs (notably {@code Asia/Calcutta} in India),
     * which servers built against current tzdata reject with
     * {@code FATAL: invalid value for parameter "TimeZone"}. Map those to
     * their canonical names before the first connection.
     */
    static void normalizeJvmTimeZone() {
        String id = TimeZone.getDefault().getID();
        String canonical = LEGACY_ZONES.get(id);
        if (canonical != null) {
            TimeZone.setDefault(TimeZone.getTimeZone(canonical));
            Logger.debug("JVM time zone " + id + " mapped to " + canonical);
        }
    }

    private static final Map<String, String> LEGACY_ZONES = Map.of(
            "Asia/Calcutta", "Asia/Kolkata",
            "Asia/Saigon", "Asia/Ho_Chi_Minh",
            "Asia/Katmandu", "Asia/Kathmandu",
            "Asia/Rangoon", "Asia/Yangon",
            "Europe/Kiev", "Europe/Kyiv",
            "America/Buenos_Aires", "America/Argentina/Buenos_Aires",
            "Atlantic/Faeroe", "Atlantic/Faroe",
            "Pacific/Truk", "Pacific/Chuuk");

    private static void ensureDriver() {
        if (!driverLoaded) {
            synchronized (ConnectionManager.class) {
                if (!driverLoaded) {
                    normalizeJvmTimeZone();
                    try {
                        Class.forName(DRIVER);
                    } catch (ClassNotFoundException e) {
                        throw new IllegalStateException("PostgreSQL JDBC driver not found on classpath", e);
                    }
                    driverLoaded = true;
                }
            }
        }
    }
}
