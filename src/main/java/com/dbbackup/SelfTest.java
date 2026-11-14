package com.dbbackup;

import com.dbbackup.backup.BackupManager;
import com.dbbackup.backup.DdlGenerator;
import com.dbbackup.config.BackupConfig;
import com.dbbackup.config.BackupFormat;
import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.exception.BackupException;
import com.dbbackup.exception.ConfigurationException;
import com.dbbackup.exception.ConnectionException;
import com.dbbackup.exception.DbBackupException;
import com.dbbackup.exception.RestoreException;
import com.dbbackup.model.BackupResult;
import com.dbbackup.model.ColumnMetadata;
import com.dbbackup.model.RestoreResult;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import com.dbbackup.restore.RestoreManager;
import com.dbbackup.restore.SqlScriptParser;
import com.dbbackup.util.Logger;
import com.dbbackup.util.SqlUtils;

import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Dependency-free self test: exercises every public class with plain
 * assertions, so correctness can be checked on any machine with just a JRE.
 *
 * <pre>java -cp target/postgres-backup-tool-1.0.0-all.jar com.dbbackup.SelfTest</pre>
 */
public final class SelfTest {

    private static int passed;
    private static final List<String> failures = new ArrayList<>();

    private SelfTest() { }

    public static void main(String[] args) throws Exception {
        Logger.setConsoleEnabled(false);
        System.out.println("PostgreSQL Backup Tool - self test\n");

        section("config");
        DatabaseConfig db = DatabaseConfig.builder().database("shop").username("postgres").password("pw").build();
        check("default host", "localhost".equals(db.getHost()));
        check("default port", db.getPort() == 5432);
        check("jdbc url", db.getJdbcUrl().equals("jdbc:postgresql://localhost:5432/shop?connectTimeout=10"));
        check("password masked", !db.toString().contains("pw") && db.toString().contains("****"));
        check("missing database rejected", throwsType(ConfigurationException.class,
                () -> DatabaseConfig.builder().username("u").build()));
        check("bad port rejected", throwsType(ConfigurationException.class,
                () -> DatabaseConfig.builder().database("d").username("u").port(-1).build()));
        BackupConfig bc = BackupConfig.builder().format(BackupFormat.CSV).table("users").build();
        check("backup format", bc.getFormat() == BackupFormat.CSV);
        check("table filter", bc.includesTable("users") && !bc.includesTable("orders"));
        check("empty contents rejected", throwsType(ConfigurationException.class,
                () -> BackupConfig.builder().includeData(false).includeSchema(false).build()));
        check("format parse", BackupFormat.fromString("sql") == BackupFormat.SQL);
        check("format extension", "csv".equals(BackupFormat.CSV.getExtension()));

        section("util.SqlUtils");
        check("null literal", "NULL".equals(SqlUtils.toSqlLiteral(null)));
        check("int literal", "42".equals(SqlUtils.toSqlLiteral(42)));
        check("bigdecimal plain", "1000000".equals(SqlUtils.toSqlLiteral(new BigDecimal("1E+6"))));
        check("boolean literal", "TRUE".equals(SqlUtils.toSqlLiteral(true)));
        check("quote doubling", "'O''Brien'".equals(SqlUtils.toSqlLiteral("O'Brien")));
        check("injection inert", "'x''); DROP TABLE t; --'".equals(SqlUtils.toSqlLiteral("x'); DROP TABLE t; --")));
        check("NaN quoted", "'NaN'".equals(SqlUtils.toSqlLiteral(Double.NaN)));
        check("bytea hex", "'\\x00ff'::bytea".equals(SqlUtils.toSqlLiteral(new byte[]{0, (byte) 255})));
        check("identifier quoting", "\"we\"\"ird\"".equals(SqlUtils.quoteIdentifier("we\"ird")));
        check("csv plain", "abc".equals(SqlUtils.toCsvField("abc")));
        check("csv comma", "\"a,b\"".equals(SqlUtils.toCsvField("a,b")));
        check("csv quotes", "\"say \"\"hi\"\"\"".equals(SqlUtils.toCsvField("say \"hi\"")));
        check("csv null vs empty", "".equals(SqlUtils.toCsvField(null)) && "\"\"".equals(SqlUtils.toCsvField("")));

        section("model");
        ColumnMetadata serial = new ColumnMetadata("id", "serial", false);
        check("serial -> integer", "integer".equals(serial.getSqlType()));
        check("array type", "text[]".equals(new ColumnMetadata("t", "_text", true).getSqlType()));
        TableMetadata users = TableMetadata.builder("users").column(serial)
                .column(new ColumnMetadata("email", "varchar", 255, 0, false, null, 2))
                .primaryKeyColumn("id").build();
        check("qualified name", "public.users".equals(users.getQualifiedName()));
        check("column names", List.of("id", "email").equals(users.getColumnNames()));
        check("columns immutable", throwsType(UnsupportedOperationException.class, () -> users.getColumns().clear()));
        BackupResult br = BackupResult.builder().tableRows("a", 3).tableRows("b", 4).build();
        check("total rows", br.getTotalRows() == 7 && br.getTableCount() == 2);
        check("failure result", !BackupResult.builder().failure("x").build().isSuccess());
        check("bytes format", "2.0 KB".equals(BackupResult.formatBytes(2048)));
        check("restore result", new RestoreResult(null, 5, Duration.ofSeconds(1)).getStatementsExecuted() == 5);

        section("backup.DdlGenerator / dependency order");
        String ddl = DdlGenerator.createTable(users);
        check("create table", ddl.startsWith("CREATE TABLE \"public\".\"users\" (") && ddl.contains("PRIMARY KEY (\"id\")"));
        check("index idempotent", DdlGenerator.createIndex("CREATE INDEX i ON t (c)").equals("CREATE INDEX IF NOT EXISTS i ON t (c);"));
        SequenceMetadata seq = new SequenceMetadata("s", "bigint", 1, 1, 100, 1, false, 7, true);
        check("setval", DdlGenerator.setSequenceValue("public", seq).equals("SELECT setval('\"public\".\"s\"', 7, true);"));
        List<String> order = BackupManager.sortByDependencies(List.of(DemoRunner.orders(), DemoRunner.users(),
                DemoRunner.products())).stream().map(TableMetadata::getName).collect(Collectors.toList());
        check("parents before children", order.indexOf("orders") > order.indexOf("users")
                && order.indexOf("orders") > order.indexOf("products"));

        section("restore.SqlScriptParser");
        List<String> stmts = SqlScriptParser.parse(new StringReader(
                "-- c\nBEGIN;\nINSERT INTO t VALUES ('a;b'), ('x\ny;');\nSELECT 1; SELECT 2;\nCOMMIT;\n"));
        check("statement count", stmts.size() == 5);
        check("semicolon in literal kept", stmts.get(1).contains("'a;b'") && stmts.get(1).contains("'x\ny;'"));
        check("transaction control detected", SqlScriptParser.isTransactionControl("BEGIN")
                && SqlScriptParser.isTransactionControl("commit") && !SqlScriptParser.isTransactionControl("SELECT 1"));
        check("unterminated rejected", throwsType(RestoreException.class,
                () -> SqlScriptParser.parse(new StringReader("SELECT 1"))));

        section("exceptions");
        check("hierarchy", new BackupException("x") instanceof DbBackupException
                && new RestoreException("x") instanceof DbBackupException
                && new ConnectionException("x") instanceof DbBackupException);
        check("config exception unchecked", new ConfigurationException("x") instanceof IllegalArgumentException);
        check("failed index", new RestoreException("x", null, 3).getFailedStatementIndex() == 3);

        section("logger");
        List<String> seen = new ArrayList<>();
        Logger.LogListener l = (lvl, ts, msg) -> seen.add(lvl + ":" + msg);
        Logger.addListener(l);
        Logger.info("hello");
        Logger.debug("hidden");
        Logger.removeListener(l);
        Logger.info("after");
        check("listener receives", seen.equals(List.of("INFO:hello")));

        section("end-to-end (DemoRunner + validation)");
        Path dir = Files.createTempDirectory("selftest");
        Path file = DemoRunner.run(dir);
        String sql = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        check("demo file has BEGIN/COMMIT", sql.contains("\nBEGIN;\n") && sql.contains("\nCOMMIT;\n"));
        check("demo file escapes quotes", sql.contains("'O''Brien 5'"));
        check("demo file validates", new RestoreManager(db).validateBackupFile(file) > 0);
        check("missing file rejected", throwsType(RestoreException.class,
                () -> new RestoreManager(db).validateBackupFile(dir.resolve("nope.sql"))));

        System.out.println();
        int total = passed + failures.size();
        if (failures.isEmpty()) {
            System.out.println("ALL " + total + " ASSERTIONS PASSED");
        } else {
            System.out.println(failures.size() + " of " + total + " assertions FAILED:");
            failures.forEach(f -> System.out.println("  - " + f));
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ mini harness

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void section(String name) {
        System.out.println("[" + name + "]");
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok    " + name);
        } else {
            failures.add(name);
            System.out.println("  FAIL  " + name);
        }
    }

    private static boolean throwsType(Class<? extends Throwable> type, ThrowingRunnable r) {
        try {
            r.run();
            return false;
        } catch (Throwable t) {
            return type.isInstance(t);
        }
    }
}
