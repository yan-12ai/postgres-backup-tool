package com.dbbackup.restore;

import com.dbbackup.connection.ConnectionManager;
import com.dbbackup.exception.RestoreException;
import com.dbbackup.model.RestoreResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RestoreManagerTest {

    @TempDir
    Path tmp;

    private ConnectionManager cm;
    private Connection conn;
    private Statement stmt;
    private RestoreManager manager;

    private static final String SCRIPT = String.join("\n",
            "-- header comment",
            "BEGIN;",
            "",
            "CREATE TABLE \"t\" (id int, note text);",
            "INSERT INTO \"t\" VALUES",
            "(1, 'semi;colon'),",
            "(2, 'multi",
            "line; -- not a comment');",
            "COMMIT;",
            "");

    @BeforeEach
    void setUp() throws Exception {
        cm = mock(ConnectionManager.class);
        conn = mock(Connection.class);
        stmt = mock(Statement.class);
        when(cm.getConnection()).thenReturn(conn);
        when(conn.createStatement()).thenReturn(stmt);
        when(conn.getAutoCommit()).thenReturn(true);
        manager = new RestoreManager(cm);
    }

    private Path write(String name, String content) throws Exception {
        Path p = tmp.resolve(name);
        Files.write(p, content.getBytes(StandardCharsets.UTF_8));
        return p;
    }

    @Test
    @DisplayName("Successful restore runs statements in order inside one transaction and commits")
    void successfulFlow() throws Exception {
        RestoreResult r = manager.restore(write("ok.sql", SCRIPT));

        assertEquals(2, r.getStatementsExecuted());
        InOrder order = inOrder(conn, stmt);
        order.verify(conn).setAutoCommit(false);
        order.verify(stmt).execute("CREATE TABLE \"t\" (id int, note text)");
        order.verify(stmt).execute("INSERT INTO \"t\" VALUES\n(1, 'semi;colon'),\n(2, 'multi\nline; -- not a comment')");
        order.verify(conn).commit();
        verify(stmt, never()).execute("BEGIN");      // file's own BEGIN/COMMIT are skipped
        verify(stmt, never()).execute("COMMIT");
        verify(conn, never()).rollback();
        verify(cm).close();
    }

    @Test
    @DisplayName("A failing statement triggers rollback and a RestoreException with its index")
    void rollbackOnFailure() throws Exception {
        when(stmt.execute(anyString()))
                .thenReturn(false)
                .thenThrow(new SQLException("duplicate key value violates unique constraint"));

        RestoreException ex = assertThrows(RestoreException.class, () -> manager.restore(write("bad.sql", SCRIPT)));

        assertEquals(2, ex.getFailedStatementIndex());
        assertTrue(ex.getMessage().contains("rolled back"));
        verify(conn).rollback();
        verify(conn, never()).commit();
        verify(conn).setAutoCommit(true);   // previous mode restored
    }

    @Test
    @DisplayName("validateBackupFile() parses offline and never connects")
    void validateIsOffline() throws Exception {
        int n = manager.validateBackupFile(write("v.sql", SCRIPT));
        assertEquals(2, n);
        verify(cm, never()).getConnection();
    }

    @Test
    @DisplayName("Missing, empty and directory paths are rejected before connecting")
    void rejectsBadPaths() throws Exception {
        assertThrows(RestoreException.class, () -> manager.restore(tmp.resolve("nope.sql")));
        assertThrows(RestoreException.class, () -> manager.restore(write("empty.sql", "-- nothing\n\nBEGIN;\nCOMMIT;\n")));
        RestoreException dir = assertThrows(RestoreException.class, () -> manager.restore(tmp));
        assertTrue(dir.getMessage().contains("schema.sql"));
        verify(cm, never()).getConnection();
    }

    @Test
    @DisplayName("Unterminated statements and string literals fail validation")
    void malformedScripts() throws Exception {
        RestoreException noSemicolon = assertThrows(RestoreException.class,
                () -> manager.validateBackupFile(write("a.sql", "CREATE TABLE x (id int);\nINSERT INTO x VALUES (1)\n")));
        assertTrue(noSemicolon.getMessage().contains("line 2"));

        RestoreException openQuote = assertThrows(RestoreException.class,
                () -> manager.validateBackupFile(write("b.sql", "INSERT INTO x VALUES ('oops);\n")));
        assertTrue(openQuote.getMessage().contains("string literal"));
        verify(stmt, times(0)).execute(anyString());
    }
}
