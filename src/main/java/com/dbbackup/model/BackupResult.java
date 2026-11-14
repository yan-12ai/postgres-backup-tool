package com.dbbackup.model;

import com.dbbackup.config.BackupFormat;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable outcome of a backup run, returned by {@code BackupManager.performBackup()}.
 */
public final class BackupResult {

    private final boolean success;
    private final BackupFormat format;
    private final Path outputPath;
    private final Map<String, Long> rowsPerTable;
    private final long sizeBytes;
    private final Instant startTime;
    private final Instant endTime;
    private final String errorMessage;

    private BackupResult(Builder b) {
        this.success = b.success;
        this.format = b.format;
        this.outputPath = b.outputPath;
        this.rowsPerTable = Collections.unmodifiableMap(new LinkedHashMap<>(b.rowsPerTable));
        this.sizeBytes = b.sizeBytes;
        this.startTime = b.startTime;
        this.endTime = b.endTime == null ? Instant.now() : b.endTime;
        this.errorMessage = b.errorMessage;
    }

    public static Builder builder() {
        return new Builder();
    }

    public boolean isSuccess() { return success; }
    public BackupFormat getFormat() { return format; }
    public Path getOutputPath() { return outputPath; }
    public Map<String, Long> getRowsPerTable() { return rowsPerTable; }
    public long getSizeBytes() { return sizeBytes; }
    public Instant getStartTime() { return startTime; }
    public Instant getEndTime() { return endTime; }
    public String getErrorMessage() { return errorMessage; }

    public int getTableCount() {
        return rowsPerTable.size();
    }

    public long getTotalRows() {
        return rowsPerTable.values().stream().mapToLong(Long::longValue).sum();
    }

    public Duration getDuration() {
        if (startTime == null) {
            return Duration.ZERO;
        }
        return Duration.between(startTime, endTime);
    }

    /** e.g. "1.234s" or "2m 03.5s". */
    public String getFormattedDuration() {
        return formatDuration(getDuration());
    }

    public static String formatDuration(Duration d) {
        long ms = d.toMillis();
        if (ms < 60_000) {
            return String.format(Locale.ROOT, "%.3fs", ms / 1000.0);
        }
        return String.format(Locale.ROOT, "%dm %04.1fs", ms / 60_000, (ms % 60_000) / 1000.0);
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    @Override
    public String toString() {
        if (!success) {
            return "BackupResult{FAILED: " + errorMessage + ", after " + getFormattedDuration() + "}";
        }
        return "BackupResult{" + format + ", tables=" + getTableCount() + ", rows=" + getTotalRows()
                + ", size=" + formatBytes(sizeBytes) + ", duration=" + getFormattedDuration()
                + ", path=" + outputPath + "}";
    }

    public static final class Builder {
        private boolean success = true;
        private BackupFormat format;
        private Path outputPath;
        private final Map<String, Long> rowsPerTable = new LinkedHashMap<>();
        private long sizeBytes;
        private Instant startTime = Instant.now();
        private Instant endTime;
        private String errorMessage;

        private Builder() { }

        public Builder success(boolean s) { this.success = s; return this; }
        public Builder format(BackupFormat f) { this.format = f; return this; }
        public Builder outputPath(Path p) { this.outputPath = p; return this; }
        public Builder tableRows(String table, long rows) { rowsPerTable.put(table, rows); return this; }
        public Builder sizeBytes(long n) { this.sizeBytes = n; return this; }
        public Builder startTime(Instant t) { this.startTime = t; return this; }
        public Builder endTime(Instant t) { this.endTime = t; return this; }

        public Builder failure(String message) {
            this.success = false;
            this.errorMessage = message;
            return this;
        }

        public BackupResult build() {
            return new BackupResult(this);
        }
    }
}
