package com.dbbackup.config;

import com.dbbackup.exception.ConfigurationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupConfigTest {

    @Test
    @DisplayName("Defaults: SQL format, ./backups, schema + data, batch of 500, all tables")
    void defaults() {
        BackupConfig c = BackupConfig.builder().build();
        assertEquals(BackupFormat.SQL, c.getFormat());
        assertEquals(Paths.get("backups"), c.getOutputDirectory());
        assertTrue(c.isIncludeSchema());
        assertTrue(c.isIncludeData());
        assertEquals(500, c.getBatchSize());
        assertTrue(c.getTables().isEmpty());
        assertTrue(c.includesTable("anything"));
    }

    @Test
    @DisplayName("Format parsing is case-insensitive and table filter is honoured")
    void formatsAndTableFilter() {
        assertEquals(BackupFormat.CSV, BackupFormat.fromString(" csv "));
        assertEquals(BackupFormat.SQL, BackupFormat.fromString("Sql"));
        assertThrows(IllegalArgumentException.class, () -> BackupFormat.fromString("xml"));

        BackupConfig c = BackupConfig.builder().format(BackupFormat.CSV)
                .tables(List.of("users", " orders ", "")).build();
        assertEquals(List.of("users", "orders"), c.getTables());
        assertTrue(c.includesTable("orders"));
        assertFalse(c.includesTable("products"));
    }

    @Test
    @DisplayName("Table list is defensively copied and unmodifiable")
    void immutability() {
        List<String> source = new ArrayList<>(List.of("users"));
        BackupConfig c = BackupConfig.builder().tables(source).build();
        source.add("orders");
        assertEquals(1, c.getTables().size());
        assertThrows(UnsupportedOperationException.class, () -> c.getTables().add("x"));
    }

    @Test
    @DisplayName("Guards: needs schema or data, a positive batch size and an output directory")
    void guards() {
        assertThrows(ConfigurationException.class,
                () -> BackupConfig.builder().includeSchema(false).includeData(false).build());
        assertThrows(ConfigurationException.class, () -> BackupConfig.builder().batchSize(0).build());
        assertThrows(ConfigurationException.class, () -> BackupConfig.builder().outputDirectory((String) null).build());
        assertThrows(ConfigurationException.class, () -> BackupConfig.builder().format(null).build());
    }
}
