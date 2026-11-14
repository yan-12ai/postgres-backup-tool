package com.dbbackup.backup;

import com.dbbackup.model.ColumnMetadata;
import com.dbbackup.model.ForeignKeyMetadata;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import com.dbbackup.util.SqlUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns metadata objects into PostgreSQL DDL. Shared by both writer strategies
 * so the SQL script and the CSV bundle's schema.sql are always identical in shape.
 */
public final class DdlGenerator {

    private DdlGenerator() { }

    public static String dropTable(TableMetadata t) {
        return "DROP TABLE IF EXISTS " + SqlUtils.qualifiedName(t.getSchema(), t.getName()) + " CASCADE;";
    }

    public static String dropSequence(String schema, SequenceMetadata s) {
        return "DROP SEQUENCE IF EXISTS " + SqlUtils.qualifiedName(schema, s.getName()) + " CASCADE;";
    }

    public static String createSequence(String schema, SequenceMetadata s) {
        return "CREATE SEQUENCE " + SqlUtils.qualifiedName(schema, s.getName())
                + " AS " + s.getDataType()
                + " INCREMENT BY " + s.getIncrement()
                + " MINVALUE " + s.getMinValue()
                + " MAXVALUE " + s.getMaxValue()
                + " START WITH " + s.getStartValue()
                + (s.isCycle() ? " CYCLE" : " NO CYCLE") + ";";
    }

    /** Restores the sequence's position so new rows continue the original numbering. */
    public static String setSequenceValue(String schema, SequenceMetadata s) {
        String qualified = SqlUtils.qualifiedName(schema, s.getName());
        return "SELECT setval(" + SqlUtils.quoteString(qualified) + ", " + s.getLastValue()
                + ", " + (s.isCalled() ? "true" : "false") + ");";
    }

    /** Re-syncs an identity column's hidden sequence with the restored data. */
    public static String resetIdentity(TableMetadata t, ColumnMetadata c) {
        String table = SqlUtils.qualifiedName(t.getSchema(), t.getName());
        String col = SqlUtils.quoteIdentifier(c.getName());
        return "SELECT setval(pg_get_serial_sequence(" + SqlUtils.quoteString(table) + ", "
                + SqlUtils.quoteString(c.getName()) + "), COALESCE((SELECT MAX(" + col + ") FROM " + table
                + "), 1), (SELECT MAX(" + col + ") FROM " + table + ") IS NOT NULL);";
    }

    /** CREATE TABLE with columns and inline primary key. */
    public static String createTable(TableMetadata t) {
        List<String> parts = new ArrayList<>();
        for (ColumnMetadata c : t.getColumns()) {
            parts.add("    " + c.toDdl(SqlUtils.quoteIdentifier(c.getName())));
        }
        if (t.hasPrimaryKey()) {
            String constraint = t.getPrimaryKeyName() != null
                    ? "CONSTRAINT " + SqlUtils.quoteIdentifier(t.getPrimaryKeyName()) + " "
                    : "";
            parts.add("    " + constraint + "PRIMARY KEY (" + SqlUtils.columnList(t.getPrimaryKeyColumns()) + ")");
        }
        for (String[] check : t.getCheckConstraints()) {
            parts.add("    CONSTRAINT " + SqlUtils.quoteIdentifier(check[0]) + " " + check[1]);
        }
        return "CREATE TABLE " + SqlUtils.qualifiedName(t.getSchema(), t.getName()) + " (\n"
                + String.join(",\n", parts) + "\n);";
    }

    /** pg_indexes.indexdef made idempotent and terminated. */
    public static String createIndex(String indexDef) {
        String ddl = indexDef.trim();
        String upper = ddl.toUpperCase(Locale.ROOT);
        if (upper.startsWith("CREATE UNIQUE INDEX ") && !upper.startsWith("CREATE UNIQUE INDEX IF NOT EXISTS")) {
            ddl = "CREATE UNIQUE INDEX IF NOT EXISTS " + ddl.substring("CREATE UNIQUE INDEX ".length());
        } else if (upper.startsWith("CREATE INDEX ") && !upper.startsWith("CREATE INDEX IF NOT EXISTS")) {
            ddl = "CREATE INDEX IF NOT EXISTS " + ddl.substring("CREATE INDEX ".length());
        }
        return ddl.endsWith(";") ? ddl : ddl + ";";
    }

    public static String addForeignKey(TableMetadata t, ForeignKeyMetadata fk) {
        return "ALTER TABLE " + SqlUtils.qualifiedName(t.getSchema(), t.getName())
                + " ADD CONSTRAINT " + SqlUtils.quoteIdentifier(fk.getName())
                + " FOREIGN KEY (" + SqlUtils.columnList(fk.getColumns()) + ")"
                + " REFERENCES " + SqlUtils.qualifiedName(t.getSchema(), fk.getReferencedTable())
                + " (" + SqlUtils.columnList(fk.getReferencedColumns()) + ")"
                + " ON UPDATE " + fk.getOnUpdate() + " ON DELETE " + fk.getOnDelete() + ";";
    }

    /** Data query, ordered by primary key so output is deterministic. */
    public static String selectAll(TableMetadata t) {
        String sql = "SELECT " + SqlUtils.columnList(t.getColumnNames())
                + " FROM " + SqlUtils.qualifiedName(t.getSchema(), t.getName());
        if (t.hasPrimaryKey()) {
            sql += " ORDER BY " + SqlUtils.columnList(t.getPrimaryKeyColumns());
        }
        return sql;
    }

    /** True if any column is GENERATED ALWAYS AS IDENTITY (INSERTs then need OVERRIDING SYSTEM VALUE). */
    public static boolean hasAlwaysIdentity(TableMetadata t) {
        return t.getColumns().stream().anyMatch(c -> "ALWAYS".equals(c.getIdentityGeneration()));
    }
}
