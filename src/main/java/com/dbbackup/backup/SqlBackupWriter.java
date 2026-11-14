package com.dbbackup.backup;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.exception.BackupException;
import com.dbbackup.model.ColumnMetadata;
import com.dbbackup.model.ForeignKeyMetadata;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import com.dbbackup.util.Logger;
import com.dbbackup.util.SqlUtils;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * <b>Strategy</b>: writes a single UTF-8 {@code .sql} script.
 * <p>
 * The script is wrapped in {@code BEGIN; … COMMIT;} so it can be replayed
 * atomically with {@code psql -f}, or with this tool's RestoreManager.
 * Rows are fetched with a JDBC cursor ({@code setFetchSize}) and emitted as
 * multi-row INSERTs of {@code batchSize} rows, so memory use stays bounded
 * regardless of table size.
 */
public class SqlBackupWriter implements BackupWriter {

    /** Column types read with getObject() and written unquoted. */
    private static final Set<String> NUMERIC_TYPES =
            Set.of("int2", "int4", "int8", "float4", "float8", "numeric", "oid", "serial", "bigserial", "smallserial");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Path outputFile;
    private final int batchSize;
    private final boolean includeSchema;
    private final boolean includeData;
    private BufferedWriter out;
    private String schema = "public";

    public SqlBackupWriter(Path outputFile, int batchSize, boolean includeSchema, boolean includeData) {
        this.outputFile = Objects.requireNonNull(outputFile);
        if (batchSize < 1) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        this.batchSize = batchSize;
        this.includeSchema = includeSchema;
        this.includeData = includeData;
    }

    public SqlBackupWriter(Path outputFile, int batchSize) {
        this(outputFile, batchSize, true, true);
    }

    @Override
    public Path getOutputPath() {
        return outputFile;
    }

    // ------------------------------------------------------------------ header

    @Override
    public void writeHeader(DatabaseConfig db, List<TableMetadata> tables, List<SequenceMetadata> sequences)
            throws BackupException {
        try {
            if (outputFile.getParent() != null) {
                Files.createDirectories(outputFile.getParent());
            }
            out = Files.newBufferedWriter(outputFile, StandardCharsets.UTF_8);
            schema = db.getSchema();

            line("-- ============================================================");
            line("-- PostgreSQL Backup Tool - SQL backup");
            line("-- Database : " + db.getDatabase() + " @ " + db.getHost() + ":" + db.getPort());
            line("-- Schema   : " + db.getSchema());
            line("-- Created  : " + LocalDateTime.now().format(TS));
            line("-- Tables   : " + tables.size());
            line("-- Contents : " + (includeSchema ? "schema" : "") + (includeSchema && includeData ? " + " : "")
                    + (includeData ? "data" : ""));
            line("-- Restore  : psql -d <db> -f " + outputFile.getFileName());
            line("-- ============================================================");
            line("");
            line("SET client_encoding = 'UTF8';");
            line("SET standard_conforming_strings = on;");
            line("");
            line("BEGIN;");
            line("");

            if (includeSchema) {
                section("Drop existing objects");
                // reverse dependency order so children go first
                for (int i = tables.size() - 1; i >= 0; i--) {
                    line(DdlGenerator.dropTable(tables.get(i)));
                }
                for (SequenceMetadata s : sequences) {
                    line(DdlGenerator.dropSequence(schema, s));
                }
                line("");
                if (!sequences.isEmpty()) {
                    section("Sequences");
                    for (SequenceMetadata s : sequences) {
                        line(DdlGenerator.createSequence(schema, s));
                    }
                    line("");
                }
            }
        } catch (IOException e) {
            throw new BackupException("Cannot write " + outputFile + ": " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ schema

    @Override
    public void writeTableSchema(TableMetadata table) throws BackupException {
        ensureOpen();
        try {
            section("Table: " + table.getQualifiedName());
            line(DdlGenerator.createTable(table));
            line("");
        } catch (IOException e) {
            throw new BackupException("Failed writing schema for " + table.getName(), e);
        }
    }

    // ------------------------------------------------------------------ data

    @Override
    public long writeTableData(Connection connection, TableMetadata table) throws BackupException {
        ensureOpen();
        String sql = DdlGenerator.selectAll(table);
        long rows = 0;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setFetchSize(batchSize);
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                int n = md.getColumnCount();
                String[] types = new String[n];
                for (int i = 0; i < n; i++) {
                    types[i] = md.getColumnTypeName(i + 1).toLowerCase(Locale.ROOT);
                }

                section("Data: " + table.getQualifiedName());
                List<Object[]> batch = new ArrayList<>(batchSize);
                while (rs.next()) {
                    Object[] row = new Object[n];
                    for (int i = 0; i < n; i++) {
                        row[i] = readValue(rs, i + 1, types[i]);
                    }
                    batch.add(row);
                    if (batch.size() == batchSize) {
                        writeInsertBatch(table, batch);
                        rows += batch.size();
                        batch.clear();
                    }
                }
                if (!batch.isEmpty()) {
                    writeInsertBatch(table, batch);
                    rows += batch.size();
                }
                if (rows == 0) {
                    line("-- (no rows)");
                }
                line("");
            }
        } catch (SQLException e) {
            throw new BackupException("Failed reading data from " + table.getName() + ": " + e.getMessage(), e);
        } catch (IOException e) {
            throw new BackupException("Failed writing data for " + table.getName() + ": " + e.getMessage(), e);
        }
        Logger.debug("  " + table.getName() + ": " + rows + " rows");
        return rows;
    }

    /**
     * Emits one multi-row INSERT. Public so the DemoRunner can drive the writer
     * with in-memory rows instead of a live ResultSet.
     */
    public void writeInsertBatch(TableMetadata table, List<Object[]> rows) throws IOException {
        if (rows.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder(64 + rows.size() * 32);
        sb.append("INSERT INTO ").append(SqlUtils.qualifiedName(table.getSchema(), table.getName()))
          .append(" (").append(SqlUtils.columnList(table.getColumnNames())).append(")");
        if (DdlGenerator.hasAlwaysIdentity(table)) {
            sb.append(" OVERRIDING SYSTEM VALUE");
        }
        sb.append(" VALUES\n");
        for (int r = 0; r < rows.size(); r++) {
            Object[] row = rows.get(r);
            sb.append('(');
            for (int c = 0; c < row.length; c++) {
                if (c > 0) sb.append(", ");
                sb.append(SqlUtils.toSqlLiteral(row[c]));
            }
            sb.append(r == rows.size() - 1 ? ");" : "),").append('\n');
        }
        out.write(sb.toString());
    }

    /** Typed read: numbers and booleans as Java objects, bytea as bytes, everything else as PostgreSQL text. */
    static Object readValue(ResultSet rs, int col, String pgType) throws SQLException {
        if (NUMERIC_TYPES.contains(pgType)) {
            Object v = rs.getObject(col);
            return v instanceof Number ? v : (v == null ? null : rs.getString(col));
        }
        if ("bool".equals(pgType)) {
            boolean b = rs.getBoolean(col);
            return rs.wasNull() ? null : b;
        }
        if ("bytea".equals(pgType)) {
            return rs.getBytes(col);
        }
        // text, varchar, dates/timestamps (keeps time zone), json, uuid, arrays, enums …
        return rs.getString(col);
    }

    // ------------------------------------------------------------------ footer

    @Override
    public void writeFooter(List<TableMetadata> tables, List<SequenceMetadata> sequences) throws BackupException {
        ensureOpen();
        try {
            if (includeSchema) {
                List<String> idx = new ArrayList<>();
                tables.forEach(t -> t.getIndexDefinitions().forEach(d -> idx.add(DdlGenerator.createIndex(d))));
                if (!idx.isEmpty()) {
                    section("Indexes");
                    for (String d : idx) line(d);
                    line("");
                }
                List<String> fks = new ArrayList<>();
                for (TableMetadata t : tables) {
                    for (ForeignKeyMetadata fk : t.getForeignKeys()) {
                        fks.add(DdlGenerator.addForeignKey(t, fk));
                    }
                }
                if (!fks.isEmpty()) {
                    section("Foreign keys");
                    for (String d : fks) line(d);
                    line("");
                }
            }
            if (includeData) {
                List<String> seqLines = new ArrayList<>();
                for (SequenceMetadata s : sequences) {
                    seqLines.add(DdlGenerator.setSequenceValue(schema, s));
                }
                for (TableMetadata t : tables) {
                    for (ColumnMetadata c : t.getColumns()) {
                        if (c.isIdentity()) seqLines.add(DdlGenerator.resetIdentity(t, c));
                    }
                }
                if (!seqLines.isEmpty()) {
                    section("Sequence positions");
                    for (String l : seqLines) line(l);
                    line("");
                }
            }
            line("COMMIT;");
            line("");
            line("-- End of backup");
        } catch (IOException e) {
            throw new BackupException("Failed writing footer: " + e.getMessage(), e);
        }
    }

    @Override
    public void close() throws BackupException {
        if (out != null) {
            try {
                out.close();
            } catch (IOException e) {
                throw new BackupException("Failed closing " + outputFile, e);
            } finally {
                out = null;
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private void ensureOpen() throws BackupException {
        if (out == null) {
            throw new BackupException("writeHeader() must be called first");
        }
    }

    private void section(String title) throws IOException {
        line("-- ------------------------------------------------------------");
        line("-- " + title);
        line("-- ------------------------------------------------------------");
    }

    private void line(String s) throws IOException {
        out.write(s);
        out.write('\n');
    }
}
