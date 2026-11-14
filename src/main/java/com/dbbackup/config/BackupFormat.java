package com.dbbackup.config;

/** Output formats supported by the backup engine (see Strategy pattern in {@code backup}). */
public enum BackupFormat {
    /** Single UTF-8 .sql script wrapped in BEGIN/COMMIT, restorable with psql or RestoreManager. */
    SQL("sql"),
    /** Session directory: one .csv per table + schema.sql + manifest.txt. */
    CSV("csv");

    private final String extension;

    BackupFormat(String extension) {
        this.extension = extension;
    }

    public String getExtension() {
        return extension;
    }

    /** Case-insensitive parse, used by the CLI. */
    public static BackupFormat fromString(String s) {
        if (s == null) {
            throw new IllegalArgumentException("format is required");
        }
        for (BackupFormat f : values()) {
            if (f.name().equalsIgnoreCase(s.trim())) {
                return f;
            }
        }
        throw new IllegalArgumentException("Unknown format '" + s + "'. Use SQL or CSV.");
    }
}
