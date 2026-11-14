package com.dbbackup;

import com.dbbackup.config.BackupConfig;
import com.dbbackup.config.BackupFormat;
import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.connection.ConnectionManager;
import com.dbbackup.exception.DbBackupException;
import com.dbbackup.gui.AppWindow;
import com.dbbackup.model.BackupResult;
import com.dbbackup.model.RestoreResult;
import com.dbbackup.restore.RestoreManager;
import com.dbbackup.util.Logger;

import java.io.Console;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Entry point. With no arguments (or {@code gui}) the Swing GUI opens;
 * otherwise a CLI command runs and the process exits with 0 on success.
 */
public final class Main {

    private static final Set<String> FLAGS = Set.of("schema-only", "data-only", "verbose", "yes", "no-color");

    private Main() { }

    public static void main(String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("gui")) {
            AppWindow.launch();
            return;
        }
        System.exit(run(args));
    }

    /** Runs a CLI command and returns the process exit code. */
    static int run(String[] args) {
        String command = args[0].toLowerCase();
        Map<String, String> opts;
        try {
            opts = parseOptions(Arrays.copyOfRange(args, 1, args.length));
        } catch (IllegalArgumentException e) {
            Logger.error(e.getMessage());
            return 2;
        }
        if (opts.containsKey("verbose")) Logger.setDebugEnabled(true);
        if (opts.containsKey("no-color")) Logger.setAnsiEnabled(false);

        try {
            switch (command) {
                case "backup":          return backup(opts);
                case "restore":         return restore(opts);
                case "validate":        return validate(opts);
                case "test-connection": return testConnection(opts);
                case "help": case "-h": case "--help":
                    printUsage();
                    return 0;
                default:
                    Logger.error("Unknown command: " + command);
                    printUsage();
                    return 2;
            }
        } catch (IllegalArgumentException e) {   // includes ConfigurationException
            Logger.error(e.getMessage());
            return 2;
        } catch (DbBackupException e) {
            Logger.error(e.getMessage());
            return 1;
        }
    }

    private static int backup(Map<String, String> o) {
        DatabaseConfig db = databaseConfig(o);
        boolean schemaOnly = o.containsKey("schema-only");
        boolean dataOnly = o.containsKey("data-only");
        BackupConfig cfg = BackupConfig.builder()
                .format(BackupFormat.fromString(o.getOrDefault("format", "sql")))
                .outputDirectory(o.getOrDefault("out", "backups"))
                .includeSchema(!dataOnly)
                .includeData(!schemaOnly)
                .batchSize(Integer.parseInt(o.getOrDefault("batch-size", String.valueOf(BackupConfig.DEFAULT_BATCH_SIZE))))
                .tables(o.containsKey("tables") ? Arrays.asList(o.get("tables").split(",")) : null)
                .build();
        BackupResult r = new com.dbbackup.backup.BackupManager(db, cfg).performBackup();
        if (r.isSuccess()) {
            System.out.println();
            System.out.println("  Output   : " + r.getOutputPath().toAbsolutePath());
            System.out.println("  Tables   : " + r.getTableCount());
            System.out.println("  Rows     : " + String.format("%,d", r.getTotalRows()));
            System.out.println("  Size     : " + BackupResult.formatBytes(r.getSizeBytes()));
            System.out.println("  Duration : " + r.getFormattedDuration());
        }
        return r.isSuccess() ? 0 : 1;
    }

    private static int restore(Map<String, String> o) throws DbBackupException {
        String file = require(o, "file");
        DatabaseConfig db = databaseConfig(o);
        if (!o.containsKey("yes")) {
            Console console = System.console();
            if (console != null) {
                String answer = console.readLine("Restore %s into '%s' on %s? Existing tables in the backup will be dropped. [y/N] ",
                        file, db.getDatabase(), db.getHost());
                if (answer == null || !answer.trim().equalsIgnoreCase("y")) {
                    Logger.warn("Restore aborted");
                    return 1;
                }
            }
        }
        RestoreResult r = new RestoreManager(db).restore(Paths.get(file));
        System.out.println("  Statements : " + r.getStatementsExecuted());
        System.out.println("  Duration   : " + r.getFormattedDuration());
        return 0;
    }

    private static int validate(Map<String, String> o) throws DbBackupException {
        String file = require(o, "file");
        // validation never connects, so a placeholder config is fine
        DatabaseConfig placeholder = DatabaseConfig.builder().database("none").username("none").build();
        int n = new RestoreManager(placeholder).validateBackupFile(Paths.get(file));
        System.out.println("  " + n + " executable statements");
        return 0;
    }

    private static int testConnection(Map<String, String> o) throws DbBackupException {
        DatabaseConfig db = databaseConfig(o);
        long t0 = System.nanoTime();
        String version = new ConnectionManager(db).testConnection();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        Logger.success("Connected to " + version + " in " + ms + " ms");
        return 0;
    }

    private static DatabaseConfig databaseConfig(Map<String, String> o) {
        String password = o.containsKey("password") ? o.get("password") : System.getenv("PGPASSWORD");
        return DatabaseConfig.builder()
                .host(o.getOrDefault("host", env("PGHOST", DatabaseConfig.DEFAULT_HOST)))
                .port(Integer.parseInt(o.getOrDefault("port", env("PGPORT", String.valueOf(DatabaseConfig.DEFAULT_PORT)))))
                .database(o.getOrDefault("db", System.getenv("PGDATABASE")))
                .username(o.getOrDefault("user", System.getenv("PGUSER")))
                .password(password)
                .schema(o.getOrDefault("schema", DatabaseConfig.DEFAULT_SCHEMA))
                .maxRetries(Integer.parseInt(o.getOrDefault("retries", "3")))
                .build();
    }

    static Map<String, String> parseOptions(String[] args) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (!a.startsWith("--")) {
                throw new IllegalArgumentException("Unexpected argument: " + a);
            }
            String key = a.substring(2);
            int eq = key.indexOf('=');
            if (eq > 0) {
                map.put(key.substring(0, eq), key.substring(eq + 1));
            } else if (FLAGS.contains(key)) {
                map.put(key, "true");
            } else if (i + 1 < args.length) {
                map.put(key, args[++i]);
            } else {
                throw new IllegalArgumentException("Missing value for --" + key);
            }
        }
        return map;
    }

    private static String require(Map<String, String> o, String key) {
        String v = o.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("--" + key + " is required");
        }
        return v;
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }

    private static void printUsage() {
        System.out.println(String.join("\n",
                "PostgreSQL Backup Tool",
                "",
                "Usage:",
                "  java -jar postgres-backup-tool.jar                 Launch the GUI",
                "  java -jar postgres-backup-tool.jar <command> [options]",
                "",
                "Commands:",
                "  backup            Back up a database to SQL or CSV",
                "  restore           Restore a .sql backup (single transaction, rollback on error)",
                "  validate          Dry-run parse of a .sql backup, no database needed",
                "  test-connection   Check that the database is reachable",
                "  gui               Launch the GUI",
                "",
                "Connection options (fall back to PGHOST, PGPORT, PGDATABASE, PGUSER, PGPASSWORD):",
                "  --host <h>  --port <p>  --db <name>  --user <u>  --password <pw>",
                "  --schema <s>          default: public",
                "  --retries <n>         connection attempts, default 3",
                "",
                "Backup options:",
                "  --format sql|csv      default: sql",
                "  --out <dir>           default: ./backups",
                "  --tables a,b,c        only these tables (default: all)",
                "  --batch-size <n>      rows per fetch / INSERT, default 500",
                "  --schema-only | --data-only",
                "",
                "Restore / validate options:",
                "  --file <path.sql>     backup file",
                "  --yes                 skip the confirmation prompt",
                "",
                "Other:  --verbose  --no-color",
                "",
                "Examples:",
                "  java -jar postgres-backup-tool.jar backup --db shop --user postgres --format csv",
                "  java -jar postgres-backup-tool.jar restore --db shop_copy --user postgres --file backups/shop_20250301_142233.sql --yes"));
    }
}
