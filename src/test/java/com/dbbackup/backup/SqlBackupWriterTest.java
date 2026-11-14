package com.dbbackup.backup;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.model.ColumnMetadata;
import com.dbbackup.model.ForeignKeyMetadata;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SqlBackupWriterTest {

    @TempDir
    Path tmp;

    private DatabaseConfig db;
    private TableMetadata users;
    private TableMetadata orders;
    private SequenceMetadata seq;

    @BeforeEach
    void setUp() {
        db = DatabaseConfig.builder().database("shop").username("postgres").build();
        users = TableMetadata.builder("users")
                .column(new ColumnMetadata("id", "serial", 10, 0, false, "nextval('users_id_seq'::regclass)", 1))
                .column(new ColumnMetadata("name", "varchar", 120, 0, true, null, 2))
                .primaryKeyColumn("id").primaryKeyName("users_pkey")
                .indexDefinition("CREATE INDEX idx_users_name ON public.users USING btree (name)")
                .build();
        orders = TableMetadata.builder("orders")
                .column(new ColumnMetadata("id", "int8", false))
                .column(new ColumnMetadata("user_id", "int4", false))
                .primaryKeyColumn("id")
                .foreignKey(new ForeignKeyMetadata("orders_user_fk", List.of("user_id"), "users",
                        List.of("id"), null, "CASCADE"))
                .build();
        seq = new SequenceMetadata("users_id_seq", "integer", 1, 1, 2147483647, 1, false, 42, true);
    }

    private String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("Header has metadata comments, BEGIN, drop statements and sequences")
    void header() throws Exception {
        Path out = tmp.resolve("b.sql");
        try (SqlBackupWriter w = new SqlBackupWriter(out, 500)) {
            w.writeHeader(db, List.of(users, orders), List.of(seq));
        }
        String sql = read(out);
        assertTrue(sql.contains("-- Database : shop @ localhost:5432"));
        assertTrue(sql.contains("SET standard_conforming_strings = on;"));
        assertTrue(sql.contains("\nBEGIN;\n"));
        // children are dropped before parents
        assertTrue(sql.indexOf("DROP TABLE IF EXISTS \"public\".\"orders\"")
                < sql.indexOf("DROP TABLE IF EXISTS \"public\".\"users\""));
        assertTrue(sql.contains("CREATE SEQUENCE \"public\".\"users_id_seq\" AS integer INCREMENT BY 1"));
    }

    @Test
    @DisplayName("Schema: serial becomes integer + nextval default, PK is inline")
    void schema() throws Exception {
        Path out = tmp.resolve("s.sql");
        try (SqlBackupWriter w = new SqlBackupWriter(out, 500)) {
            w.writeHeader(db, List.of(users), Collections.emptyList());
            w.writeTableSchema(users);
        }
        String sql = read(out);
        assertTrue(sql.contains("CREATE TABLE \"public\".\"users\" ("));
        assertTrue(sql.contains("\"id\" integer DEFAULT nextval('users_id_seq'::regclass) NOT NULL"));
        assertTrue(sql.contains("\"name\" varchar(120)"));
        assertTrue(sql.contains("CONSTRAINT \"users_pkey\" PRIMARY KEY (\"id\")"));
    }

    @Test
    @DisplayName("INSERTs are generated from a (mocked) ResultSet with safe literals and fetch size")
    void insertsFromMockedResultSet() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        ResultSetMetaData md = mock(ResultSetMetaData.class);

        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.getMetaData()).thenReturn(md);
        when(md.getColumnCount()).thenReturn(2);
        when(md.getColumnTypeName(1)).thenReturn("int4");
        when(md.getColumnTypeName(2)).thenReturn("varchar");
        when(rs.next()).thenReturn(true, true, true, false);
        when(rs.getObject(1)).thenReturn(1, 2, 3);
        when(rs.getString(2)).thenReturn("O'Brien", "a;b", null);

        Path out = tmp.resolve("d.sql");
        long rows;
        try (SqlBackupWriter w = new SqlBackupWriter(out, 2)) {   // batch of 2 → 2 INSERT statements
            w.writeHeader(db, List.of(users), Collections.emptyList());
            rows = w.writeTableData(conn, users);
        }
        assertEquals(3, rows);
        verify(ps).setFetchSize(2);
        verify(conn).prepareStatement("SELECT \"id\", \"name\" FROM \"public\".\"users\" ORDER BY \"id\"");

        String sql = read(out);
        assertTrue(sql.contains("INSERT INTO \"public\".\"users\" (\"id\", \"name\") VALUES\n(1, 'O''Brien'),\n(2, 'a;b');"));
        assertTrue(sql.contains("VALUES\n(3, NULL);"));
    }

    @Test
    @DisplayName("Footer has indexes, foreign keys, sequence positions and COMMIT")
    void footer() throws Exception {
        Path out = tmp.resolve("f.sql");
        try (SqlBackupWriter w = new SqlBackupWriter(out, 500)) {
            w.writeHeader(db, List.of(users, orders), List.of(seq));
            w.writeFooter(List.of(users, orders), List.of(seq));
        }
        String sql = read(out);
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS idx_users_name ON public.users USING btree (name);"));
        assertTrue(sql.contains("ALTER TABLE \"public\".\"orders\" ADD CONSTRAINT \"orders_user_fk\" FOREIGN KEY (\"user_id\") "
                + "REFERENCES \"public\".\"users\" (\"id\") ON UPDATE NO ACTION ON DELETE CASCADE;"));
        assertTrue(sql.contains("SELECT setval('\"public\".\"users_id_seq\"', 42, true);"));
        assertTrue(sql.trim().endsWith("-- End of backup"));
        assertTrue(sql.contains("\nCOMMIT;\n"));
        assertFalse(sql.contains("OVERRIDING SYSTEM VALUE"));
    }
}
