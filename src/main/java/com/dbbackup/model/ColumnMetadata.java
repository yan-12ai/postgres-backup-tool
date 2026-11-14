package com.dbbackup.model;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable description of a single table column, as reported by
 * {@link java.sql.DatabaseMetaData#getColumns}.
 */
public final class ColumnMetadata {

    private final String name;
    private final String typeName;      // driver TYPE_NAME, e.g. int4, varchar, serial, _text
    private final int size;             // COLUMN_SIZE
    private final int decimalDigits;    // DECIMAL_DIGITS
    private final boolean nullable;
    private final String defaultValue;  // COLUMN_DEF, may be null
    private final int ordinalPosition;
    private final String identityGeneration;  // null, "ALWAYS" or "BY DEFAULT"

    public ColumnMetadata(String name, String typeName, int size, int decimalDigits,
                          boolean nullable, String defaultValue, int ordinalPosition) {
        this(name, typeName, size, decimalDigits, nullable, defaultValue, ordinalPosition, null);
    }

    public ColumnMetadata(String name, String typeName, int size, int decimalDigits,
                          boolean nullable, String defaultValue, int ordinalPosition,
                          String identityGeneration) {
        this.name = Objects.requireNonNull(name, "name");
        this.typeName = Objects.requireNonNull(typeName, "typeName");
        this.size = size;
        this.decimalDigits = decimalDigits;
        this.nullable = nullable;
        this.defaultValue = defaultValue;
        this.ordinalPosition = ordinalPosition;
        this.identityGeneration = identityGeneration;
    }

    /** Convenience constructor for simple columns (tests / demo). */
    public ColumnMetadata(String name, String typeName, boolean nullable) {
        this(name, typeName, 0, 0, nullable, null, 0);
    }

    public String getName() { return name; }
    public String getTypeName() { return typeName; }
    public int getSize() { return size; }
    public int getDecimalDigits() { return decimalDigits; }
    public boolean isNullable() { return nullable; }
    public String getDefaultValue() { return defaultValue; }
    public int getOrdinalPosition() { return ordinalPosition; }
    public String getIdentityGeneration() { return identityGeneration; }
    public boolean isIdentity() { return identityGeneration != null; }

    /**
     * Translates the driver's TYPE_NAME into a type usable in CREATE TABLE.
     * <ul>
     *   <li>{@code serial/bigserial/smallserial} become their integer base type —
     *       the {@code nextval(...)} default is kept and the sequence is emitted
     *       separately, so the restore does not create a duplicate sequence.</li>
     *   <li>{@code varchar/bpchar} keep their length; {@code numeric} keeps precision/scale.</li>
     *   <li>Array types ({@code _int4}) become {@code int4[]}.</li>
     * </ul>
     */
    public String getSqlType() {
        String t = typeName.toLowerCase(Locale.ROOT);
        if (t.startsWith("_")) {
            return t.substring(1) + "[]";
        }
        switch (t) {
            case "serial":      return "integer";
            case "bigserial":   return "bigint";
            case "smallserial": return "smallint";
            case "varchar":
                return isBoundedLength() ? "varchar(" + size + ")" : "varchar";
            case "bpchar":
                return isBoundedLength() ? "char(" + size + ")" : "char";
            case "numeric":
                // pgjdbc reports unconstrained numeric with size 0 or 1000
                if (size > 0 && size < 1000) {
                    return "numeric(" + size + "," + Math.max(decimalDigits, 0) + ")";
                }
                return "numeric";
            default:
                return typeName;
        }
    }

    private boolean isBoundedLength() {
        return size > 0 && size < 10_485_760;
    }

    /** Column definition fragment, e.g. {@code "email" varchar(255) NOT NULL}. */
    public String toDdl(String quotedName) {
        StringBuilder sb = new StringBuilder(quotedName).append(' ').append(getSqlType());
        if (identityGeneration != null) {
            sb.append(" GENERATED ").append(identityGeneration).append(" AS IDENTITY");
        } else if (defaultValue != null && !defaultValue.isBlank()) {
            sb.append(" DEFAULT ").append(defaultValue);
        }
        if (!nullable) {
            sb.append(" NOT NULL");
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ColumnMetadata)) return false;
        ColumnMetadata c = (ColumnMetadata) o;
        return name.equals(c.name) && typeName.equals(c.typeName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, typeName);
    }

    @Override
    public String toString() {
        return name + " " + getSqlType() + (nullable ? "" : " NOT NULL");
    }
}
