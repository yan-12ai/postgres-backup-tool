package com.dbbackup;

import com.dbbackup.backup.BackupManager;
import com.dbbackup.backup.SqlBackupWriter;
import com.dbbackup.config.BackupFormat;
import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.model.BackupResult;
import com.dbbackup.model.ColumnMetadata;
import com.dbbackup.model.ForeignKeyMetadata;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;
import com.dbbackup.restore.RestoreManager;
import com.dbbackup.util.Logger;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Simulates a complete backup cycle <em>without a database</em>: hand-built
 * {@link TableMetadata} plus in-memory rows are pushed through the real
 * {@link SqlBackupWriter}, and the resulting file is validated by the real
 * restore parser. Useful for demos on machines without PostgreSQL.
 *
 * <pre>java -cp target/postgres-backup-tool-1.0.0-all.jar com.dbbackup.DemoRunner [outputDir]</pre>
 */
public final class DemoRunner {

    private DemoRunner() { }

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args.length > 0 ? args[0] : "demo-output");
        Path file = run(dir);
        System.out.println();
        System.out.println("  Restore it into a real database with:");
        System.out.println("    psql -d <db> -f " + file.toAbsolutePath());
    }

    /** Runs the demo and returns the generated .sql file. */
    public static Path run(Path dir) throws Exception {
        Instant start = Instant.now();
        Files.createDirectories(dir);
        Path file = dir.resolve("demo_backup.sql");

        DatabaseConfig db = DatabaseConfig.builder().database("demo_shop").username("demo").build();
        List<TableMetadata> tables = BackupManager.sortByDependencies(List.of(orders(), users(), products()));
        List<SequenceMetadata> sequences = List.of(
                new SequenceMetadata("users_id_seq", "integer", 1, 1, Integer.MAX_VALUE, 1, false, 25, true));

        Logger.info("DemoRunner: writing " + file + " (no database connection)");
        BackupResult.Builder result = BackupResult.builder().startTime(start).format(BackupFormat.SQL).outputPath(file);

        try (SqlBackupWriter w = new SqlBackupWriter(file, 10)) {
            w.writeHeader(db, tables, sequences);
            for (TableMetadata t : tables) {
                w.writeTableSchema(t);
                List<Object[]> rows = rowsFor(t.getName());
                for (int i = 0; i < rows.size(); i += 10) {
                    w.writeInsertBatch(t, rows.subList(i, Math.min(i + 10, rows.size())));
                }
                result.tableRows(t.getName(), rows.size());
                Logger.info(String.format("  %-10s %3d rows", t.getName(), rows.size()));
            }
            w.writeFooter(tables, sequences);
        }

        BackupResult r = result.sizeBytes(Files.size(file)).endTime(Instant.now()).build();
        Logger.success("Demo backup written: " + r);

        // round-trip through the real restore parser (offline)
        int statements = new RestoreManager(db).validateBackupFile(file);
        Logger.success("Validation passed: " + statements + " executable statements in "
                + BackupResult.formatDuration(Duration.between(start, Instant.now())));
        return file;
    }

    // ------------------------------------------------------------------ mocked metadata

    static TableMetadata users() {
        return TableMetadata.builder("users")
                .column(new ColumnMetadata("id", "serial", 10, 0, false, "nextval('users_id_seq'::regclass)", 1))
                .column(new ColumnMetadata("email", "varchar", 255, 0, false, null, 2))
                .column(new ColumnMetadata("full_name", "varchar", 120, 0, false, null, 3))
                .column(new ColumnMetadata("is_active", "bool", 1, 0, false, "true", 4))
                .primaryKeyColumn("id").primaryKeyName("users_pkey")
                .indexDefinition("CREATE UNIQUE INDEX users_email_key ON public.users USING btree (email)")
                .build();
    }

    static TableMetadata products() {
        return TableMetadata.builder("products")
                .column(new ColumnMetadata("id", "int4", 10, 0, false, null, 1))
                .column(new ColumnMetadata("name", "varchar", 200, 0, false, null, 2))
                .column(new ColumnMetadata("price", "numeric", 10, 2, false, null, 3))
                .primaryKeyColumn("id").primaryKeyName("products_pkey")
                .checkConstraint("products_price_check", "CHECK ((price >= (0)::numeric))")
                .build();
    }

    static TableMetadata orders() {
        return TableMetadata.builder("orders")
                .column(new ColumnMetadata("id", "int8", 19, 0, false, null, 1))
                .column(new ColumnMetadata("user_id", "int4", 10, 0, false, null, 2))
                .column(new ColumnMetadata("product_id", "int4", 10, 0, false, null, 3))
                .column(new ColumnMetadata("quantity", "int2", 5, 0, false, "1", 4))
                .column(new ColumnMetadata("notes", "text", true))
                .primaryKeyColumn("id").primaryKeyName("orders_pkey")
                .foreignKey(new ForeignKeyMetadata("orders_user_id_fkey", List.of("user_id"), "users",
                        List.of("id"), null, "CASCADE"))
                .foreignKey(new ForeignKeyMetadata("orders_product_id_fkey", List.of("product_id"), "products",
                        List.of("id"), null, null))
                .indexDefinition("CREATE INDEX idx_orders_user ON public.orders USING btree (user_id)")
                .build();
    }

    private static List<Object[]> rowsFor(String table) {
        List<Object[]> rows = new ArrayList<>();
        switch (table) {
            case "users":
                for (int i = 1; i <= 25; i++) {
                    String name = i % 5 == 0 ? "O'Brien " + i : i % 7 == 0 ? "Semi;colon " + i : "User " + i;
                    rows.add(new Object[]{i, "user" + i + "@example.com", name, i % 4 != 0});
                }
                break;
            case "products":
                for (int i = 1; i <= 10; i++) {
                    rows.add(new Object[]{i, "Product " + i, new BigDecimal(i * 10 + ".99")});
                }
                break;
            case "orders":
                for (long i = 1; i <= 40; i++) {
                    rows.add(new Object[]{i, (int) (1 + i % 25), (int) (1 + i % 10), (short) (1 + i % 3),
                            i % 8 == 0 ? "Ring twice;\nleave at door" : null});
                }
                break;
            default:
                throw new IllegalArgumentException(table);
        }
        return rows;
    }
}
