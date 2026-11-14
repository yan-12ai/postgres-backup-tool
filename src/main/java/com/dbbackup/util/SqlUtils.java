package com.dbbackup.util;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Helpers for generating safe SQL text.
 * <p>
 * Every value written into a backup script goes through {@link #toSqlLiteral(Object)}
 * and every identifier through {@link #quoteIdentifier(String)}, so data such as
 * {@code O'Brien'); DROP TABLE users; --} is emitted as an inert string literal.
 */
public final class SqlUtils {

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private SqlUtils() { }

    /**
     * Converts a Java value into a PostgreSQL literal by dispatching on its class.
     * <ul>
     *   <li>{@code null} -> {@code NULL}</li>
     *   <li>{@link Boolean} -> {@code TRUE}/{@code FALSE}</li>
     *   <li>{@link Number} -> unquoted (NaN/Infinity are quoted, as PostgreSQL requires)</li>
     *   <li>{@code byte[]} -> {@code '\xDEADBEEF'::bytea}</li>
     *   <li>anything else -> {@code toString()} wrapped in single quotes, embedded quotes doubled</li>
     * </ul>
     */
    public static String toSqlLiteral(Object value) {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof Boolean) {
            return ((Boolean) value) ? "TRUE" : "FALSE";
        }
        if (value instanceof BigDecimal) {
            return ((BigDecimal) value).toPlainString();
        }
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d)) return "'NaN'";
            if (Double.isInfinite(d)) return d > 0 ? "'Infinity'" : "'-Infinity'";
            return value.toString();
        }
        if (value instanceof Number) {
            return value.toString();
        }
        if (value instanceof byte[]) {
            return "'\\x" + toHex((byte[]) value) + "'::bytea";
        }
        return quoteString(value.toString());
    }

    /** Wraps in single quotes and doubles any embedded single quote. */
    public static String quoteString(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    /** Double-quotes an identifier, doubling any embedded double quote. */
    public static String quoteIdentifier(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    /** {@code "public"."users"} */
    public static String qualifiedName(String schema, String table) {
        return quoteIdentifier(schema) + "." + quoteIdentifier(table);
    }

    /** {@code "id", "name", "email"} */
    public static String columnList(List<String> columns) {
        return columns.stream().map(SqlUtils::quoteIdentifier).collect(Collectors.joining(", "));
    }

    /**
     * Escapes a value for RFC 4180 CSV. {@code null} becomes an empty unquoted
     * field; an empty string becomes {@code ""} so PostgreSQL's COPY can tell
     * the two apart.
     */
    public static String toCsvField(String value) {
        if (value == null) {
            return "";
        }
        if (value.isEmpty()) {
            return "\"\"";
        }
        boolean needsQuotes = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    public static String toHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(out);
    }
}
