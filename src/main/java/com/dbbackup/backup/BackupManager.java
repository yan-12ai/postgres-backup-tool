package com.dbbackup.backup;

import com.dbbackup.config.BackupConfig;
import com.dbbackup.config.BackupFormat;
import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.connection.ConnectionManager;
import com.dbbackup.exception.BackupException;
import com.dbbackup.exception.DbBackupException;
import com.dbbackup.model.BackupResult;
import com.dbbackup.model.ForeignKeyMetadata;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import com.dbbackup.util.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * <b>Façade</b> over the whole backup pipeline.
 * <p>
 * Callers (CLI or GUI) only need:
 * <pre>{@code
 * BackupResult r = new BackupManager(dbConfig, backupConfig).performBackup();
 * }</pre>
 * Internally this acquires a connection, opens a read-only REPEATABLE READ
 * snapshot (so all tables are captured at the same instant), discovers the
 * schema, orders tables by foreign-key dependency, selects a writer strategy
 * and streams every table through it.
 */
public class BackupManager {

    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final DatabaseConfig dbConfig;
    private final BackupConfig backupConfig;
    private final ConnectionManager connectionManager;
    private ProgressListener progressListener = ProgressListener.NONE;
    private volatile boolean cancelled;

    public BackupManager(DatabaseConfig dbConfig, BackupConfig backupConfig) {
        this(new ConnectionManager(dbConfig), backupConfig);
    }

    public BackupManager(ConnectionManager connectionManager, BackupConfig backupConfig) {
        this.connectionManager = Objects.requireNonNull(connectionManager);
        this.dbConfig = connectionManager.getConfig();
        this.backupConfig = Objects.requireNonNull(backupConfig);
    }

    public BackupManager setProgressListener(ProgressListener listener) {
        this.progressListener = listener == null ? ProgressListener.NONE : listener;
        return this;
    }

    /** Requests a stop after the current table finishes. */
    public void cancel() {
        cancelled = true;
    }

    /**
     * Runs the backup. Never throws: failures are reported through
     * {@link BackupResult#isSuccess()} / {@link BackupResult#getErrorMessage()},
     * and any partially written output is removed.
     */
    public BackupResult performBackup() {
        Instant start = Instant.now();
        BackupResult.Builder result = BackupResult.builder()
                .startTime(start)
                .format(backupConfig.getFormat());
        Path output = null;

        Logger.info("Starting " + backupConfig.getFormat() + " backup of " + dbConfig.getDatabase()
                + " (" + dbConfig.getHost() + ":" + dbConfig.getPort() + ")");

        try (ConnectionManager cm = connectionManager) {
            Connection conn = cm.getConnection();
            conn.setAutoCommit(false);   // required for cursor-based fetching
            conn.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            conn.setReadOnly(true);

            try {
                SchemaExtractor extractor = new SchemaExtractor(conn, dbConfig.getSchema());
                List<TableMetadata> tables = discoverTables(extractor);
                List<SequenceMetadata> sequences = extractor.extractSequences();
                Logger.info("Found " + tables.size() + " table(s), " + sequences.size() + " sequence(s)");

                try (BackupWriter writer = createWriter()) {
                    output = writer.getOutputPath();
                    writer.writeHeader(dbConfig, tables, sequences);

                    for (int i = 0; i < tables.size(); i++) {
                        if (cancelled) {
                            throw new BackupException("Backup cancelled by user");
                        }
                        TableMetadata t = tables.get(i);
                        progressListener.onProgress(i + 1, tables.size(), t.getName());
                        if (backupConfig.isIncludeSchema()) {
                            writer.writeTableSchema(t);
                        }
                        long rows = 0;
                        if (backupConfig.isIncludeData()) {
                            rows = writer.writeTableData(conn, t);
                        }
                        result.tableRows(t.getName(), rows);
                        Logger.info(String.format("  [%d/%d] %-30s %,d rows", i + 1, tables.size(), t.getName(), rows));
                    }
                    writer.writeFooter(tables, sequences);
                }
            } finally {
                safeRollback(conn);   // read-only snapshot: nothing to commit
            }

            BackupResult r = result.outputPath(output).sizeBytes(sizeOf(output)).endTime(Instant.now()).build();
            Logger.success("Backup complete: " + r.getTotalRows() + " rows from " + r.getTableCount()
                    + " table(s) in " + r.getFormattedDuration() + " -> " + output
                    + " (" + BackupResult.formatBytes(r.getSizeBytes()) + ")");
            return r;

        } catch (DbBackupException | SQLException | RuntimeException e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Logger.error("Backup failed: " + msg);
            deleteQuietly(output);
            return result.failure(msg).endTime(Instant.now()).build();
        }
    }

    private List<TableMetadata> discoverTables(SchemaExtractor extractor) throws BackupException {
        if (!backupConfig.getTables().isEmpty()) {
            Set<String> existing = new LinkedHashSet<>(extractor.listTableNames());
            List<String> missing = backupConfig.getTables().stream()
                    .filter(t -> !existing.contains(t)).collect(Collectors.toList());
            if (!missing.isEmpty()) {
                throw new BackupException("Table(s) not found in schema '" + dbConfig.getSchema() + "': "
                        + String.join(", ", missing));
            }
        }
        List<TableMetadata> tables = extractor.extractTables(backupConfig::includesTable);
        if (tables.isEmpty()) {
            throw new BackupException("No tables found in schema '" + dbConfig.getSchema() + "'");
        }
        return sortByDependencies(tables);
    }

    /**
     * Orders tables so that referenced (parent) tables come before the tables
     * that reference them. Cycles fall back to alphabetical order - FKs are
     * added after all data is loaded, so that is still restorable.
     */
    public static List<TableMetadata> sortByDependencies(List<TableMetadata> tables) {
        Map<String, TableMetadata> byName = new LinkedHashMap<>();
        tables.stream().sorted(Comparator.comparing(TableMetadata::getName))
                .forEach(t -> byName.put(t.getName(), t));

        List<TableMetadata> ordered = new ArrayList<>();
        Set<String> done = new LinkedHashSet<>();
        Set<String> visiting = new LinkedHashSet<>();
        for (String name : byName.keySet()) {
            visit(name, byName, done, visiting, ordered);
        }
        return Collections.unmodifiableList(ordered);
    }

    private static void visit(String name, Map<String, TableMetadata> byName, Set<String> done,
                              Set<String> visiting, List<TableMetadata> ordered) {
        if (done.contains(name) || visiting.contains(name)) {
            return;
        }
        TableMetadata t = byName.get(name);
        if (t == null) {
            return;   // referenced table not part of this backup
        }
        visiting.add(name);
        for (ForeignKeyMetadata fk : t.getForeignKeys()) {
            visit(fk.getReferencedTable(), byName, done, visiting, ordered);
        }
        visiting.remove(name);
        done.add(name);
        ordered.add(t);
    }

    /**
     * <b>Factory Method</b>: picks the concrete writer for the configured format,
     * creates the output directory and generates a timestamped name such as
     * {@code shop_20250301_142233.sql} or {@code shop_20250301_142233_csv/}.
     */
    private BackupWriter createWriter() throws BackupException {
        Path dir = backupConfig.getOutputDirectory();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BackupException("Cannot create output directory " + dir + ": " + e.getMessage(), e);
        }
        String base = dbConfig.getDatabase().replaceAll("[^A-Za-z0-9_.-]", "_")
                + "_" + LocalDateTime.now().format(FILE_TS);
        BackupFormat format = backupConfig.getFormat();
        switch (format) {
            case SQL:
                return new SqlBackupWriter(dir.resolve(base + ".sql"), backupConfig.getBatchSize(),
                        backupConfig.isIncludeSchema(), backupConfig.isIncludeData());
            case CSV:
                return new CsvBackupWriter(dir.resolve(base + "_csv"), backupConfig.getBatchSize(),
                        backupConfig.isIncludeSchema(), backupConfig.isIncludeData());
            default:
                throw new BackupException("Unsupported format: " + format);
        }
    }

    private static long sizeOf(Path p) {
        if (p == null || !Files.exists(p)) {
            return 0;
        }
        try (Stream<Path> s = Files.walk(p)) {
            return s.filter(Files::isRegularFile).mapToLong(f -> {
                try {
                    return Files.size(f);
                } catch (IOException e) {
                    return 0;
                }
            }).sum();
        } catch (IOException e) {
            return 0;
        }
    }

    private static void deleteQuietly(Path p) {
        if (p == null || !Files.exists(p)) {
            return;
        }
        try (Stream<Path> s = Files.walk(p)) {
            s.sorted(Comparator.reverseOrder()).forEach(f -> {
                try {
                    Files.deleteIfExists(f);
                } catch (IOException ignored) {
                    // best effort
                }
            });
            Logger.warn("Removed incomplete output " + p);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static void safeRollback(Connection c) {
        try {
            c.rollback();
        } catch (SQLException ignored) {
            // connection is about to be closed anyway
        }
    }
}
