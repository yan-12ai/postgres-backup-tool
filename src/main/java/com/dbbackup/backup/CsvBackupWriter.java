package com.dbbackup.backup;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.exception.BackupException;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import com.dbbackup.util.SqlUtils;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * <b>Strategy</b>: writes a session directory containing
 * <pre>
 *   schema.sql      CREATE SEQUENCE / CREATE TABLE / CREATE INDEX
 *   &lt;table&gt;.csv     one RFC 4180 file per table, with header row
 *   manifest.txt    row counts and ready-to-run restore commands
 * </pre>
 * Foreign keys and sequence positions are not captured; this format is meant
 * for data exchange (spreadsheets, other databases) rather than exact restores.
 */
public class CsvBackupWriter implements BackupWriter {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Path sessionDir;
    private final int fetchSize;
    private final boolean includeSchema;
    private final boolean includeData;
    private final Map<String, Long> rowCounts = new LinkedHashMap<>();
    private BufferedWriter schemaOut;
    private DatabaseConfig db;

    public CsvBackupWriter(Path sessionDir, int fetchSize, boolean includeSchema, boolean includeData) {
        this.sessionDir = Objects.requireNonNull(sessionDir);
        this.fetchSize = fetchSize;
        this.includeSchema = includeSchema;
        this.includeData = includeData;
    }

    @Override
    public Path getOutputPath() {
        return sessionDir;
    }

    @Override
    public void writeHeader(DatabaseConfig db, List<TableMetadata> tables, List<SequenceMetadata> sequences)
            throws BackupException {
        this.db = db;
        try {
            Files.createDirectories(sessionDir);
            if (includeSchema) {
                schemaOut = Files.newBufferedWriter(sessionDir.resolve("schema.sql"), StandardCharsets.UTF_8);
                schemaOut.write("-- Schema for " + db.getDatabase() + "." + db.getSchema()
                        + " (" + LocalDateTime.now().format(TS) + ")\n");
                schemaOut.write("-- Apply this before loading the CSV files.\n\n");
                // sequences are defined (not positioned) so nextval() defaults resolve
                for (SequenceMetadata s : sequences) {
                    schemaOut.write("CREATE SEQUENCE IF NOT EXISTS "
                            + DdlGenerator.createSequence(db.getSchema(), s).substring("CREATE SEQUENCE ".length()) + "\n");
                }
                if (!sequences.isEmpty()) {
                    schemaOut.write("\n");
                }
            }
        } catch (IOException e) {
            throw new BackupException("Cannot create CSV session directory " + sessionDir + ": " + e.getMessage(), e);
        }
    }

    @Override
    public void writeTableSchema(TableMetadata table) throws BackupException {
        if (schemaOut == null) {
            return;
        }
        try {
            schemaOut.write(DdlGenerator.createTable(table));
            schemaOut.write("\n\n");
        } catch (IOException e) {
            throw new BackupException("Failed writing schema.sql for " + table.getName(), e);
        }
    }

    @Override
    public long writeTableData(Connection connection, TableMetadata table) throws BackupException {
        Path csv = sessionDir.resolve(fileNameFor(table));
        long rows = 0;
        try (PreparedStatement ps = connection.prepareStatement(DdlGenerator.selectAll(table));
             BufferedWriter w = Files.newBufferedWriter(csv, StandardCharsets.UTF_8)) {
            ps.setFetchSize(fetchSize);
            w.write(table.getColumnNames().stream().map(SqlUtils::toCsvField).collect(Collectors.joining(",")));
            w.write("\r\n");
            try (ResultSet rs = ps.executeQuery()) {
                int n = rs.getMetaData().getColumnCount();
                StringBuilder sb = new StringBuilder();
                while (rs.next()) {
                    sb.setLength(0);
                    for (int i = 1; i <= n; i++) {
                        if (i > 1) sb.append(',');
                        sb.append(SqlUtils.toCsvField(rs.getString(i)));
                    }
                    sb.append("\r\n");   // RFC 4180 line break
                    w.write(sb.toString());
                    rows++;
                }
            }
        } catch (SQLException | IOException e) {
            throw new BackupException("Failed exporting " + table.getName() + " to CSV: " + e.getMessage(), e);
        }
        rowCounts.put(table.getName(), rows);
        return rows;
    }

    @Override
    public void writeFooter(List<TableMetadata> tables, List<SequenceMetadata> sequences) throws BackupException {
        try {
            if (schemaOut != null) {
                for (TableMetadata t : tables) {
                    for (String idx : t.getIndexDefinitions()) {
                        schemaOut.write(DdlGenerator.createIndex(idx) + "\n");
                    }
                }
            }
            writeManifest(tables);
        } catch (IOException e) {
            throw new BackupException("Failed writing manifest: " + e.getMessage(), e);
        }
    }

    private void writeManifest(List<TableMetadata> tables) throws IOException {
        try (BufferedWriter m = Files.newBufferedWriter(sessionDir.resolve("manifest.txt"), StandardCharsets.UTF_8)) {
            m.write("PostgreSQL Backup Tool - CSV backup manifest\n");
            m.write("Database : " + db.getDatabase() + " @ " + db.getHost() + ":" + db.getPort() + "\n");
            m.write("Schema   : " + db.getSchema() + "\n");
            m.write("Created  : " + LocalDateTime.now().format(TS) + "\n");
            m.write("Format   : RFC 4180 CSV, UTF-8, header row, empty unquoted field = NULL\n\n");
            m.write(String.format("%-40s %12s%n", "FILE", "ROWS"));
            long total = 0;
            for (TableMetadata t : tables) {
                Long rows = rowCounts.get(t.getName());
                if (rows != null) {
                    m.write(String.format("%-40s %12d%n", fileNameFor(t), rows));
                    total += rows;
                }
            }
            m.write(String.format("%-40s %12d%n%n", "TOTAL", total));
            if (includeSchema) {
                m.write("schema.sql contains tables, primary keys, indexes and sequence definitions.\n");
                m.write("Foreign keys and sequence positions are NOT included in CSV backups.\n\n");
            }
            if (includeData) {
                m.write("Restore (run from this directory):\n");
                if (includeSchema) {
                    m.write("  psql -d <db> -f schema.sql\n");
                }
                for (TableMetadata t : tables) {
                    if (rowCounts.containsKey(t.getName())) {
                        m.write("  psql -d <db> -c \"\\copy " + SqlUtils.qualifiedName(t.getSchema(), t.getName())
                                .replace("\"", "\\\"") + " FROM '" + fileNameFor(t)
                                + "' WITH (FORMAT csv, HEADER true)\"\n");
                    }
                }
            }
        }
    }

    /** Table names are used as file names; anything unsafe becomes '_'. */
    static String fileNameFor(TableMetadata t) {
        return t.getName().replaceAll("[^A-Za-z0-9_.-]", "_") + ".csv";
    }

    @Override
    public void close() throws BackupException {
        if (schemaOut != null) {
            try {
                schemaOut.close();
            } catch (IOException e) {
                throw new BackupException("Failed closing schema.sql", e);
            } finally {
                schemaOut = null;
            }
        }
    }
}
