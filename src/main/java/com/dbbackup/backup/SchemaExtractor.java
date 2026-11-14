package com.dbbackup.backup;

import com.dbbackup.exception.BackupException;
import com.dbbackup.model.ColumnMetadata;
import com.dbbackup.model.ForeignKeyMetadata;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import com.dbbackup.util.Logger;
import com.dbbackup.util.SqlUtils;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Discovers tables, columns, keys, indexes and sequences in one schema.
 * <ul>
 *   <li>Tables: {@code information_schema.tables}</li>
 *   <li>Columns / PKs / FKs: {@link DatabaseMetaData}; CHECK constraints: {@code pg_constraint}</li>
 *   <li>Secondary indexes: {@code pg_indexes} (primary-key index excluded)</li>
 *   <li>Sequences: {@code information_schema.sequences} (identity-owned ones excluded)</li>
 * </ul>
 */
public class SchemaExtractor {

    private static final String SQL_TABLES =
            "SELECT table_name FROM information_schema.tables "
            + "WHERE table_schema = ? AND table_type = 'BASE TABLE' ORDER BY table_name";

    private static final String SQL_INDEXES =
            "SELECT ix.indexdef FROM pg_indexes ix "
            + "JOIN pg_namespace n ON n.nspname = ix.schemaname "
            + "JOIN pg_class c ON c.relname = ix.indexname AND c.relnamespace = n.oid "
            + "JOIN pg_index x ON x.indexrelid = c.oid "
            + "WHERE ix.schemaname = ? AND ix.tablename = ? AND NOT x.indisprimary "
            + "ORDER BY ix.indexname";

    private static final String SQL_IDENTITY =
            "SELECT column_name, identity_generation FROM information_schema.columns "
            + "WHERE table_schema = ? AND table_name = ? AND is_identity = 'YES'";

    private static final String SQL_CHECKS =
            "SELECT con.conname, pg_get_constraintdef(con.oid) FROM pg_constraint con "
            + "JOIN pg_class c ON c.oid = con.conrelid JOIN pg_namespace n ON n.oid = c.relnamespace "
            + "WHERE n.nspname = ? AND c.relname = ? AND con.contype = 'c' ORDER BY con.conname";

    private static final String SQL_ROW_ESTIMATE =
            "SELECT GREATEST(c.reltuples, 0)::bigint FROM pg_class c "
            + "JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = ? AND c.relname = ?";

    private static final String SQL_SEQUENCES =
            "SELECT s.sequence_name, s.data_type, s.start_value, s.minimum_value, s.maximum_value, "
            + "s.increment, s.cycle_option FROM information_schema.sequences s "
            + "WHERE s.sequence_schema = ? AND NOT EXISTS ("
            + "  SELECT 1 FROM pg_depend d JOIN pg_class c ON c.oid = d.objid "
            + "  JOIN pg_namespace n ON n.oid = c.relnamespace "
            + "  WHERE c.relname = s.sequence_name AND n.nspname = s.sequence_schema AND d.deptype = 'i') "
            + "ORDER BY s.sequence_name";

    private final Connection connection;
    private final String schema;

    public SchemaExtractor(Connection connection, String schema) {
        this.connection = Objects.requireNonNull(connection);
        this.schema = Objects.requireNonNull(schema);
    }

    /** Names of every base table in the schema, alphabetically. */
    public List<String> listTableNames() throws BackupException {
        List<String> names = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(SQL_TABLES)) {
            ps.setString(1, schema);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    names.add(rs.getString(1));
                }
            }
        } catch (SQLException e) {
            throw new BackupException("Failed to list tables in schema '" + schema + "': " + e.getMessage(), e);
        }
        return names;
    }

    /** Full metadata for every table accepted by {@code filter}. */
    public List<TableMetadata> extractTables(Predicate<String> filter) throws BackupException {
        List<TableMetadata> result = new ArrayList<>();
        for (String name : listTableNames()) {
            if (filter.test(name)) {
                result.add(extractTable(name));
            }
        }
        return result;
    }

    public TableMetadata extractTable(String table) throws BackupException {
        try {
            DatabaseMetaData md = connection.getMetaData();
            TableMetadata.Builder b = TableMetadata.builder(table).schema(schema);

            Map<String, String> identity = identityColumns(table);
            for (ColumnMetadata c : columns(md, table, identity)) {
                b.column(c);
            }

            // primary key, ordered by KEY_SEQ
            TreeMap<Integer, String> pk = new TreeMap<>();
            String pkName = null;
            try (ResultSet rs = md.getPrimaryKeys(null, schema, table)) {
                while (rs.next()) {
                    pk.put(rs.getInt("KEY_SEQ"), rs.getString("COLUMN_NAME"));
                    pkName = rs.getString("PK_NAME");
                }
            }
            pk.values().forEach(b::primaryKeyColumn);
            b.primaryKeyName(pkName);

            for (String ddl : indexes(table)) {
                b.indexDefinition(ddl);
            }
            for (ForeignKeyMetadata fk : foreignKeys(md, table)) {
                b.foreignKey(fk);
            }
            try (PreparedStatement ps = connection.prepareStatement(SQL_CHECKS)) {
                ps.setString(1, schema);
                ps.setString(2, table);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        b.checkConstraint(rs.getString(1), rs.getString(2));
                    }
                }
            }
            b.estimatedRowCount(estimateRows(table));

            TableMetadata t = b.build();
            Logger.debug("Extracted " + t);
            return t;
        } catch (SQLException e) {
            throw new BackupException("Failed to read metadata for table '" + table + "': " + e.getMessage(), e);
        }
    }

    private List<ColumnMetadata> columns(DatabaseMetaData md, String table, Map<String, String> identity)
            throws SQLException {
        List<ColumnMetadata> cols = new ArrayList<>();
        String pattern = escapePattern(md, table);
        try (ResultSet rs = md.getColumns(null, schema, pattern, "%")) {
            while (rs.next()) {
                if (!table.equals(rs.getString("TABLE_NAME"))) {
                    continue;   // pattern matched a similarly named table
                }
                String name = rs.getString("COLUMN_NAME");
                cols.add(new ColumnMetadata(
                        name,
                        rs.getString("TYPE_NAME"),
                        rs.getInt("COLUMN_SIZE"),
                        rs.getInt("DECIMAL_DIGITS"),
                        rs.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls,
                        rs.getString("COLUMN_DEF"),
                        rs.getInt("ORDINAL_POSITION"),
                        identity.get(name)));
            }
        }
        cols.sort((a, c) -> Integer.compare(a.getOrdinalPosition(), c.getOrdinalPosition()));
        return cols;
    }

    private Map<String, String> identityColumns(String table) throws SQLException {
        Map<String, String> map = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(SQL_IDENTITY)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getString(1), rs.getString(2));
                }
            }
        }
        return map;
    }

    private List<String> indexes(String table) throws SQLException {
        List<String> defs = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(SQL_INDEXES)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    defs.add(rs.getString(1));
                }
            }
        }
        return defs;
    }

    private List<ForeignKeyMetadata> foreignKeys(DatabaseMetaData md, String table) throws SQLException {
        // FK_NAME -> (KEY_SEQ -> [fkCol, pkCol]) plus rules / referenced table
        Map<String, TreeMap<Integer, String[]>> cols = new LinkedHashMap<>();
        Map<String, String[]> info = new HashMap<>();
        try (ResultSet rs = md.getImportedKeys(null, schema, table)) {
            while (rs.next()) {
                String fkName = rs.getString("FK_NAME");
                cols.computeIfAbsent(fkName, k -> new TreeMap<>())
                        .put(rs.getInt("KEY_SEQ"),
                                new String[]{rs.getString("FKCOLUMN_NAME"), rs.getString("PKCOLUMN_NAME")});
                info.put(fkName, new String[]{
                        rs.getString("PKTABLE_NAME"),
                        rule(rs.getShort("UPDATE_RULE")),
                        rule(rs.getShort("DELETE_RULE"))});
            }
        }
        List<ForeignKeyMetadata> fks = new ArrayList<>();
        for (Map.Entry<String, TreeMap<Integer, String[]>> e : cols.entrySet()) {
            List<String> fkCols = new ArrayList<>();
            List<String> pkCols = new ArrayList<>();
            for (String[] pair : e.getValue().values()) {
                fkCols.add(pair[0]);
                pkCols.add(pair[1]);
            }
            String[] i = info.get(e.getKey());
            fks.add(new ForeignKeyMetadata(e.getKey(), fkCols, i[0], pkCols, i[1], i[2]));
        }
        return fks;
    }

    private long estimateRows(String table) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(SQL_ROW_ESTIMATE)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    /** Sequences with their current position (last_value / is_called). */
    public List<SequenceMetadata> extractSequences() throws BackupException {
        List<SequenceMetadata> seqs = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(SQL_SEQUENCES)) {
            ps.setString(1, schema);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String name = rs.getString("sequence_name");
                    long[] pos = currentPosition(name);
                    seqs.add(new SequenceMetadata(
                            name,
                            rs.getString("data_type"),
                            Long.parseLong(rs.getString("start_value")),
                            Long.parseLong(rs.getString("minimum_value")),
                            Long.parseLong(rs.getString("maximum_value")),
                            Long.parseLong(rs.getString("increment")),
                            "YES".equalsIgnoreCase(rs.getString("cycle_option")),
                            pos[0], pos[1] == 1));
                }
            }
        } catch (SQLException | NumberFormatException e) {
            throw new BackupException("Failed to read sequences: " + e.getMessage(), e);
        }
        return seqs;
    }

    private long[] currentPosition(String sequence) throws SQLException {
        String sql = "SELECT last_value, is_called FROM " + SqlUtils.qualifiedName(schema, sequence);
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return new long[]{rs.getLong(1), rs.getBoolean(2) ? 1 : 0};
        }
    }

    private static String escapePattern(DatabaseMetaData md, String name) throws SQLException {
        String esc = md.getSearchStringEscape();
        if (esc == null || esc.isEmpty()) {
            return name;
        }
        return name.replace(esc, esc + esc).replace("_", esc + "_").replace("%", esc + "%");
    }

    private static String rule(short r) {
        switch (r) {
            case DatabaseMetaData.importedKeyCascade:    return "CASCADE";
            case DatabaseMetaData.importedKeyRestrict:   return "RESTRICT";
            case DatabaseMetaData.importedKeySetNull:    return "SET NULL";
            case DatabaseMetaData.importedKeySetDefault: return "SET DEFAULT";
            default:                                     return "NO ACTION";
        }
    }
}
