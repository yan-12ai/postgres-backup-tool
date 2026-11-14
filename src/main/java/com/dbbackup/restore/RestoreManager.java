package com.dbbackup.restore;

import com.dbbackup.backup.ProgressListener;
import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.connection.ConnectionManager;
import com.dbbackup.exception.ConnectionException;
import com.dbbackup.exception.RestoreException;
import com.dbbackup.model.RestoreResult;
import com.dbbackup.util.Logger;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Replays a {@code .sql} backup inside a single transaction.
 * <p>
 * Either every statement succeeds and the transaction commits, or the first
 * failure rolls everything back and a {@link RestoreException} is thrown —
 * the target database is never left half-restored.
 */
public class RestoreManager {

    private static final int PROGRESS_EVERY = 25;

    private final ConnectionManager connectionManager;
    private ProgressListener progressListener = ProgressListener.NONE;

    public RestoreManager(DatabaseConfig config) {
        this(new ConnectionManager(config));
    }

    public RestoreManager(ConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager);
    }

    public RestoreManager setProgressListener(ProgressListener l) {
        this.progressListener = l == null ? ProgressListener.NONE : l;
        return this;
    }

    /**
     * Dry run: parses the file without touching the database.
     *
     * @return number of executable statements
     * @throws RestoreException if the file is missing, empty or malformed
     */
    public int validateBackupFile(Path file) throws RestoreException {
        List<String> statements = loadStatements(file);
        long executable = statements.stream().filter(s -> !SqlScriptParser.isTransactionControl(s)).count();
        if (executable == 0) {
            throw new RestoreException("Backup file contains no executable SQL statements: " + file);
        }
        Logger.info("Validated " + file.getFileName() + ": " + executable + " statement(s), syntax OK");
        return (int) executable;
    }

    /** Restores {@code file} into the configured database, atomically. */
    public RestoreResult restore(Path file) throws RestoreException {
        Instant start = Instant.now();
        List<String> statements = loadStatements(file);
        List<String> executable = statements.stream()
                .filter(s -> !SqlScriptParser.isTransactionControl(s))
                .collect(java.util.stream.Collectors.toList());
        if (executable.isEmpty()) {
            throw new RestoreException("Backup file contains no executable SQL statements: " + file);
        }

        Logger.info("Restoring " + file.getFileName() + " (" + executable.size() + " statements)");

        try (ConnectionManager cm = connectionManager) {
            Connection conn = cm.getConnection();
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            int index = 0;
            try (Statement st = conn.createStatement()) {
                for (String sql : executable) {
                    index++;
                    st.execute(sql);
                    if (index % PROGRESS_EVERY == 0 || index == executable.size()) {
                        progressListener.onProgress(index, executable.size(), preview(sql));
                    }
                }
                conn.commit();
            } catch (SQLException e) {
                rollback(conn);
                String msg = "Statement " + index + " of " + executable.size() + " failed: " + e.getMessage()
                        + " - all changes rolled back";
                Logger.error(msg);
                Logger.error("  -> " + preview(executable.get(Math.max(0, index - 1))));
                throw new RestoreException(msg, e, index);
            } finally {
                try {
                    conn.setAutoCommit(previousAutoCommit);
                } catch (SQLException ignored) {
                    // connection closes next
                }
            }
            Duration d = Duration.between(start, Instant.now());
            RestoreResult result = new RestoreResult(file, executable.size(), d);
            Logger.success("Restore complete: " + executable.size() + " statements in " + result.getFormattedDuration());
            return result;
        } catch (ConnectionException e) {
            throw new RestoreException("Cannot connect for restore: " + e.getMessage(), e);
        } catch (SQLException e) {
            throw new RestoreException("Restore failed: " + e.getMessage(), e);
        }
    }

    private static List<String> loadStatements(Path file) throws RestoreException {
        if (file == null) {
            throw new RestoreException("No backup file specified");
        }
        if (Files.isDirectory(file)) {
            throw new RestoreException(file + " is a directory. For CSV backups, restore its schema.sql "
                    + "and then load the CSV files (see manifest.txt).");
        }
        if (!Files.isRegularFile(file)) {
            throw new RestoreException("Backup file not found: " + file);
        }
        if (!Files.isReadable(file)) {
            throw new RestoreException("Backup file is not readable: " + file);
        }
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return SqlScriptParser.parse(r);
        } catch (IOException e) {
            throw new RestoreException("Failed reading " + file + ": " + e.getMessage(), e);
        }
    }

    private static void rollback(Connection conn) {
        try {
            conn.rollback();
            Logger.warn("Transaction rolled back");
        } catch (SQLException e) {
            Logger.error("Rollback failed: " + e.getMessage());
        }
    }

    private static String preview(String sql) {
        String oneLine = sql.replaceAll("\\s+", " ");
        return oneLine.length() > 80 ? oneLine.substring(0, 77) + "..." : oneLine;
    }
}
