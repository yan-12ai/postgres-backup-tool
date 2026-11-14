package com.dbbackup.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable foreign-key constraint (possibly multi-column). */
public final class ForeignKeyMetadata {

    private final String name;
    private final List<String> columns;
    private final String referencedTable;
    private final List<String> referencedColumns;
    private final String onUpdate;
    private final String onDelete;

    public ForeignKeyMetadata(String name, List<String> columns, String referencedTable,
                              List<String> referencedColumns, String onUpdate, String onDelete) {
        this.name = Objects.requireNonNull(name);
        this.columns = Collections.unmodifiableList(new ArrayList<>(columns));
        this.referencedTable = Objects.requireNonNull(referencedTable);
        this.referencedColumns = Collections.unmodifiableList(new ArrayList<>(referencedColumns));
        this.onUpdate = onUpdate == null ? "NO ACTION" : onUpdate;
        this.onDelete = onDelete == null ? "NO ACTION" : onDelete;
    }

    public String getName() { return name; }
    public List<String> getColumns() { return columns; }
    public String getReferencedTable() { return referencedTable; }
    public List<String> getReferencedColumns() { return referencedColumns; }
    public String getOnUpdate() { return onUpdate; }
    public String getOnDelete() { return onDelete; }

    @Override
    public String toString() {
        return name + " (" + String.join(",", columns) + ") -> "
                + referencedTable + "(" + String.join(",", referencedColumns) + ")";
    }
}
