package com.dbbackup.config;

import com.dbbackup.exception.ConfigurationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseConfigTest {

    private static DatabaseConfig.Builder valid() {
        return DatabaseConfig.builder().database("shop").username("postgres").password("s3cret");
    }

    @Test
    @DisplayName("Builder applies defaults for host, port, schema and retries")
    void builderAppliesDefaults() {
        DatabaseConfig c = valid().build();
        assertEquals("localhost", c.getHost());
        assertEquals(5432, c.getPort());
        assertEquals("public", c.getSchema());
        assertEquals(3, c.getMaxRetries());
        assertEquals("s3cret", c.getPassword());
    }

    @Test
    @DisplayName("JDBC URL is assembled from host, port and database")
    void jdbcUrl() {
        DatabaseConfig c = valid().host("db.internal").port(6543).connectTimeoutSeconds(7).build();
        assertEquals("jdbc:postgresql://db.internal:6543/shop?connectTimeout=7", c.getJdbcUrl());
    }

    @Test
    @DisplayName("build() rejects a missing database or username")
    void mandatoryFieldsValidated() {
        ConfigurationException noDb = assertThrows(ConfigurationException.class,
                () -> DatabaseConfig.builder().username("postgres").build());
        assertTrue(noDb.getMessage().contains("database"));

        ConfigurationException noUser = assertThrows(ConfigurationException.class,
                () -> DatabaseConfig.builder().database("shop").username("  ").build());
        assertTrue(noUser.getMessage().contains("username"));
    }

    @Test
    @DisplayName("build() rejects out-of-range port and retry values")
    void rangesValidated() {
        assertThrows(ConfigurationException.class, () -> valid().port(0).build());
        assertThrows(ConfigurationException.class, () -> valid().port(70000).build());
        assertThrows(ConfigurationException.class, () -> valid().maxRetries(0).build());
    }

    @Test
    @DisplayName("toString() never reveals the password")
    void toStringMasksPassword() {
        String s = valid().build().toString();
        assertFalse(s.contains("s3cret"));
        assertTrue(s.contains("****"));
        assertTrue(s.contains("postgres@localhost:5432/shop"));
    }
}
