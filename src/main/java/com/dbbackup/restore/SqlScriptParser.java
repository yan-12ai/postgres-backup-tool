package com.dbbackup.restore;

import com.dbbackup.exception.RestoreException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * Splits a SQL script into statements.
 * <p>
 * Reads line by line and accumulates text until a {@code ;} terminates the
 * statement. Blank lines and {@code --} comments are skipped. Semicolons
 * inside single-quoted string literals and double-quoted identifiers are
 * ignored, so data such as {@code 'a;b'} survives a round trip.
 * <p>
 * <b>Limitation:</b> dollar-quoted bodies ({@code $$ … $$}, used by functions
 * and DO blocks) and {@code E'\''}-style escapes are not understood. The
 * backups produced by this tool never contain either.
 */
public final class SqlScriptParser {

    private SqlScriptParser() { }

    public static List<String> parse(Reader source) throws RestoreException {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;
        int lineNo = 0;
        int statementStartLine = 0;

        try (BufferedReader reader = new BufferedReader(source)) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                if (!inSingle && !inDouble && current.toString().isBlank()) {
                    String trimmed = line.strip();
                    if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                        continue;
                    }
                    statementStartLine = lineNo;
                }

                for (int i = 0; i < line.length(); i++) {
                    char ch = line.charAt(i);
                    if (inSingle) {
                        current.append(ch);
                        if (ch == '\'') inSingle = false;   // '' re-enters on the next char
                    } else if (inDouble) {
                        current.append(ch);
                        if (ch == '"') inDouble = false;
                    } else if (ch == '\'') {
                        inSingle = true;
                        current.append(ch);
                    } else if (ch == '"') {
                        inDouble = true;
                        current.append(ch);
                    } else if (ch == '-' && i + 1 < line.length() && line.charAt(i + 1) == '-') {
                        break;   // trailing comment
                    } else if (ch == ';') {
                        String stmt = current.toString().strip();
                        if (!stmt.isEmpty()) {
                            statements.add(stmt);
                        }
                        current.setLength(0);
                        statementStartLine = lineNo;
                    } else {
                        current.append(ch);
                    }
                }
                if (current.length() > 0) {
                    current.append('\n');
                }
            }
        } catch (IOException e) {
            throw new RestoreException("Failed reading backup file: " + e.getMessage(), e);
        }

        if (inSingle || inDouble) {
            throw new RestoreException("Unterminated " + (inSingle ? "string literal" : "quoted identifier")
                    + " starting near line " + statementStartLine);
        }
        if (!current.toString().isBlank()) {
            throw new RestoreException("Statement starting at line " + statementStartLine
                    + " is not terminated with ';'");
        }
        return statements;
    }

    /** BEGIN/COMMIT in the file are ignored: RestoreManager owns the transaction. */
    public static boolean isTransactionControl(String statement) {
        String s = statement.strip().toUpperCase(java.util.Locale.ROOT);
        return s.equals("BEGIN") || s.equals("COMMIT") || s.equals("END") || s.equals("ROLLBACK")
                || s.startsWith("BEGIN TRANSACTION") || s.startsWith("START TRANSACTION")
                || s.equals("BEGIN WORK") || s.equals("COMMIT WORK");
    }
}
