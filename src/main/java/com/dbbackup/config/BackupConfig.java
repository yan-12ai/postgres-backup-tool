package com.dbbackup.config;

import com.dbbackup.exception.ConfigurationException;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable description of <em>what</em> to back up and <em>where</em> to put it.
 * Constructed via {@link Builder}.
 */
public final class BackupConfig {

    public static final int DEFAULT_BATCH_SIZE = 500;

    private final BackupFormat format;
    private final Path outputDirectory;
    private final boolean includeSchema;
    private final boolean includeData;
    private final List<String> tables;   // empty = all tables
    private final int batchSize;

    private BackupConfig(Builder b) {
        this.format = b.format;
        this.outputDirectory = b.outputDirectory;
        this.includeSchema = b.includeSchema;
        this.includeData = b.includeData;
        this.tables = Collections.unmodifiableList(new ArrayList<>(b.tables));
        this.batchSize = b.batchSize;
    }

    public static Builder builder() {
        return new Builder();
    }

    public BackupFormat getFormat() { return format; }
    public Path getOutputDirectory() { return outputDirectory; }
    public boolean isIncludeSchema() { return includeSchema; }
    public boolean isIncludeData() { return includeData; }
    /** Unmodifiable. Empty means "every table in the schema". */
    public List<String> getTables() { return tables; }
    public int getBatchSize() { return batchSize; }

    public boolean includesTable(String name) {
        return tables.isEmpty() || tables.contains(name);
    }

    @Override
    public String toString() {
        return "BackupConfig{format=" + format + ", out=" + outputDirectory
                + ", schema=" + includeSchema + ", data=" + includeData
                + ", tables=" + (tables.isEmpty() ? "ALL" : tables)
                + ", batch=" + batchSize + "}";
    }

    public static final class Builder {
        private BackupFormat format = BackupFormat.SQL;
        private Path outputDirectory = Paths.get("backups");
        private boolean includeSchema = true;
        private boolean includeData = true;
        private final List<String> tables = new ArrayList<>();
        private int batchSize = DEFAULT_BATCH_SIZE;

        private Builder() { }

        public Builder format(BackupFormat format) { this.format = format; return this; }
        public Builder outputDirectory(Path dir) { this.outputDirectory = dir; return this; }
        public Builder outputDirectory(String dir) { this.outputDirectory = dir == null ? null : Paths.get(dir); return this; }
        public Builder includeSchema(boolean v) { this.includeSchema = v; return this; }
        public Builder includeData(boolean v) { this.includeData = v; return this; }
        public Builder batchSize(int n) { this.batchSize = n; return this; }

        public Builder table(String name) {
            if (name != null && !name.isBlank()) {
                tables.add(name.trim());
            }
            return this;
        }

        public Builder tables(List<String> names) {
            if (names != null) {
                names.forEach(this::table);
            }
            return this;
        }

        public BackupConfig build() {
            if (format == null) {
                throw new ConfigurationException("format is required");
            }
            if (outputDirectory == null) {
                throw new ConfigurationException("outputDirectory is required");
            }
            if (!includeSchema && !includeData) {
                throw new ConfigurationException("at least one of includeSchema / includeData must be true");
            }
            if (batchSize < 1) {
                throw new ConfigurationException("batchSize must be positive");
            }
            return new BackupConfig(this);
        }
    }
}
