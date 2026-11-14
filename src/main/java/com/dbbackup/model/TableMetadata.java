package com.dbbackup.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Immutable snapshot of a table's structure: columns, primary key, secondary
 * indexes and foreign keys. Produced by {@code SchemaExtractor}.
 */
public final class TableMetadata {

    private final String schema;
    private final String name;
    private final List<ColumnMetadata> columns;
    private final List<String> primaryKeyColumns;
    private final String primaryKeyName;
    private final List<String> indexDefinitions;      // full CREATE INDEX statements from pg_indexes
    private final List<ForeignKeyMetadata> foreignKeys;
    private final List<String[]> checkConstraints;     // {name, definition}
    private final long estimatedRowCount;

    private TableMetadata(Builder b) {
        this.schema = b.schema;
        this.name = b.name;
        this.columns = Collections.unmodifiableList(new ArrayList<>(b.columns));
        this.primaryKeyColumns = Collections.unmodifiableList(new ArrayList<>(b.primaryKeyColumns));
        this.primaryKeyName = b.primaryKeyName;
        this.indexDefinitions = Collections.unmodifiableList(new ArrayList<>(b.indexDefinitions));
        this.foreignKeys = Collections.unmodifiableList(new ArrayList<>(b.foreignKeys));
        this.checkConstraints = Collections.unmodifiableList(new ArrayList<>(b.checkConstraints));
        this.estimatedRowCount = b.estimatedRowCount;
    }

    public static Builder builder(String name) {
        return new Builder(name);
    }

    public String getSchema() { return schema; }
    public String getName() { return name; }
    public List<ColumnMetadata> getColumns() { return columns; }
    public List<String> getPrimaryKeyColumns() { return primaryKeyColumns; }
    public String getPrimaryKeyName() { return primaryKeyName; }
    public List<String> getIndexDefinitions() { return indexDefinitions; }
    public List<ForeignKeyMetadata> getForeignKeys() { return foreignKeys; }
    /** Each entry is {constraintName, "CHECK (...)"} as returned by pg_get_constraintdef. */
    public List<String[]> getCheckConstraints() { return checkConstraints; }
    public long getEstimatedRowCount() { return estimatedRowCount; }

    public String getQualifiedName() {
        return schema + "." + name;
    }

    public List<String> getColumnNames() {
        return columns.stream().map(ColumnMetadata::getName).collect(Collectors.toList());
    }

    public boolean hasPrimaryKey() {
        return !primaryKeyColumns.isEmpty();
    }

    public int getColumnCount() {
        return columns.size();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TableMetadata)) return false;
        TableMetadata t = (TableMetadata) o;
        return schema.equals(t.schema) && name.equals(t.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(schema, name);
    }

    @Override
    public String toString() {
        return "TableMetadata{" + getQualifiedName() + ", columns=" + columns.size()
                + ", pk=" + primaryKeyColumns + ", indexes=" + indexDefinitions.size()
                + ", fks=" + foreignKeys.size() + ", ~rows=" + estimatedRowCount + "}";
    }

    public static final class Builder {
        private String schema = "public";
        private final String name;
        private final List<ColumnMetadata> columns = new ArrayList<>();
        private final List<String> primaryKeyColumns = new ArrayList<>();
        private String primaryKeyName;
        private final List<String> indexDefinitions = new ArrayList<>();
        private final List<ForeignKeyMetadata> foreignKeys = new ArrayList<>();
        private final List<String[]> checkConstraints = new ArrayList<>();
        private long estimatedRowCount;

        private Builder(String name) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("table name is required");
            }
            this.name = name;
        }

        public Builder schema(String schema) { this.schema = schema; return this; }
        public Builder column(ColumnMetadata c) { columns.add(c); return this; }
        public Builder columns(List<ColumnMetadata> cs) { columns.addAll(cs); return this; }
        public Builder primaryKeyColumn(String col) { primaryKeyColumns.add(col); return this; }
        public Builder primaryKeyName(String n) { this.primaryKeyName = n; return this; }
        public Builder indexDefinition(String ddl) { indexDefinitions.add(ddl); return this; }
        public Builder foreignKey(ForeignKeyMetadata fk) { foreignKeys.add(fk); return this; }
        public Builder checkConstraint(String name, String definition) {
            checkConstraints.add(new String[]{name, definition});
            return this;
        }
        public Builder estimatedRowCount(long n) { this.estimatedRowCount = n; return this; }

        public TableMetadata build() {
            return new TableMetadata(this);
        }
    }
}
