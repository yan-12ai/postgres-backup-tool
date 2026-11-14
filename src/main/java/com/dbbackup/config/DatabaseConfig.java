package com.dbbackup.config;

import com.dbbackup.exception.ConfigurationException;

/**
 * Immutable PostgreSQL connection settings.
 * <p>
 * Built exclusively through {@link Builder}; {@link Builder#build()} validates
 * mandatory fields so a partially-initialised config can never exist.
 *
 * <pre>{@code
 * DatabaseConfig cfg = DatabaseConfig.builder()
 *         .host("localhost").port(5432)
 *         .database("shop").username("postgres").password("secret")
 *         .build();
 * }</pre>
 */
public final class DatabaseConfig {

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = 5432;
    public static final String DEFAULT_SCHEMA = "public";

    private final String host;
    private final int port;
    private final String database;
    private final String username;
    private final String password;
    private final String schema;
    private final int maxRetries;
    private final int connectTimeoutSeconds;

    private DatabaseConfig(Builder b) {
        this.host = b.host;
        this.port = b.port;
        this.database = b.database;
        this.username = b.username;
        this.password = b.password;
        this.schema = b.schema;
        this.maxRetries = b.maxRetries;
        this.connectTimeoutSeconds = b.connectTimeoutSeconds;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** e.g. {@code jdbc:postgresql://localhost:5432/shop?connectTimeout=10} */
    public String getJdbcUrl() {
        return "jdbc:postgresql://" + host + ":" + port + "/" + database
                + "?connectTimeout=" + connectTimeoutSeconds;
    }

    public String getHost() { return host; }
    public int getPort() { return port; }
    public String getDatabase() { return database; }
    public String getUsername() { return username; }
    public String getPassword() { return password; }
    public String getSchema() { return schema; }
    public int getMaxRetries() { return maxRetries; }
    public int getConnectTimeoutSeconds() { return connectTimeoutSeconds; }

    /** Password is deliberately masked. */
    @Override
    public String toString() {
        return "DatabaseConfig{" + username + "@" + host + ":" + port + "/" + database
                + ", schema=" + schema + ", password=****}";
    }

    public static final class Builder {
        private String host = DEFAULT_HOST;
        private int port = DEFAULT_PORT;
        private String database;
        private String username;
        private String password = "";
        private String schema = DEFAULT_SCHEMA;
        private int maxRetries = 3;
        private int connectTimeoutSeconds = 10;

        private Builder() { }

        public Builder host(String host) { this.host = host; return this; }
        public Builder port(int port) { this.port = port; return this; }
        public Builder database(String database) { this.database = database; return this; }
        public Builder username(String username) { this.username = username; return this; }
        public Builder password(String password) { this.password = password == null ? "" : password; return this; }
        public Builder schema(String schema) { this.schema = schema; return this; }
        public Builder maxRetries(int maxRetries) { this.maxRetries = maxRetries; return this; }
        public Builder connectTimeoutSeconds(int s) { this.connectTimeoutSeconds = s; return this; }

        public DatabaseConfig build() {
            requireText(host, "host");
            requireText(database, "database");
            requireText(username, "username");
            requireText(schema, "schema");
            if (port < 1 || port > 65535) {
                throw new ConfigurationException("port must be between 1 and 65535, got " + port);
            }
            if (maxRetries < 1) {
                throw new ConfigurationException("maxRetries must be at least 1");
            }
            if (connectTimeoutSeconds < 1) {
                throw new ConfigurationException("connectTimeoutSeconds must be at least 1");
            }
            return new DatabaseConfig(this);
        }

        private static void requireText(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new ConfigurationException(field + " is required");
            }
        }
    }
}
