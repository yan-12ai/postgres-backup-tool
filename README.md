# PostgreSQL Backup Tool

[![CI](https://github.com/yan-12ai/postgres-backup-tool/actions/workflows/ci.yml/badge.svg)](https://github.com/yan-12ai/postgres-backup-tool/actions/workflows/ci.yml)

A Java 17 application for backing up and restoring PostgreSQL databases over JDBC, with both a **command-line interface** and a **Swing GUI**.

- Discovers tables, columns, primary keys, indexes, foreign keys, CHECK constraints and sequences
- Exports to a single **SQL script** (restorable with `psql -f` or this tool) or a **CSV bundle** (one RFC 4180 file per table)
- Restores inside **one transaction**: if any statement fails, everything is rolled back
- Connects with **retry and back-off** (1 s, 2 s, 3 s …)
- GUI work runs on **SwingWorker** threads, so the window never freezes

![Backup tab](docs/gui_backup.png)

---

## Requirements

| Tool       | Version |
|------------|---------|
| JDK        | 17 or newer |
| Maven      | 3.8+ |
| PostgreSQL | 12+ (verified on 16) |

## Build

```bash
mvn clean package
```

This compiles the code, runs the JUnit 5 tests and produces two jars in `target/`:

- `postgres-backup-tool-1.0.0.jar` (classes only)
- `postgres-backup-tool-1.0.0-all.jar` (**runnable**, includes the PostgreSQL JDBC driver)

## Run the GUI

```bash
java -jar target/postgres-backup-tool-1.0.0-all.jar
```

1. Enter the connection details and press **Test connection**.
2. **Backup** tab: choose SQL or CSV, the output folder and optionally specific tables, then press **Start backup**.
3. **Restore** tab: choose a `.sql` file, press **Validate** (offline syntax check), then **Restore**.

## Use the CLI

```bash
JAR=target/postgres-backup-tool-1.0.0-all.jar

# check connectivity
java -jar $JAR test-connection --db shop --user postgres --password secret

# full SQL backup to ./backups/shop_<timestamp>.sql
java -jar $JAR backup --db shop --user postgres --password secret

# CSV bundle of two tables
java -jar $JAR backup --db shop --user postgres --format csv --tables users,orders --out exports

# schema only / data only
java -jar $JAR backup --db shop --user postgres --schema-only

# offline validation (no database needed)
java -jar $JAR validate --file backups/shop_20250301_142233.sql

# restore into another database (prompts for confirmation unless --yes)
java -jar $JAR restore --db shop_copy --user postgres --file backups/shop_20250301_142233.sql --yes
```

Connection flags fall back to the standard `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER` and `PGPASSWORD` environment variables. Run `java -jar $JAR help` for every option. The exit code is `0` on success, `1` on failure and `2` on bad arguments.

## Try it with sample data

`sample/ecommerce_sample.sql` creates the dataset used in the report: **users** (1,250 rows), **orders** (8,730) and **products** (342), for **10,322 rows** in total. It deliberately includes quotes, semicolons, multi-line text, unicode, NULLs, JSON, arrays and bytea.

```bash
createdb shop
psql -d shop -f sample/ecommerce_sample.sql
java -jar target/postgres-backup-tool-1.0.0-all.jar backup --db shop --user postgres
```

---

## Architecture

```
com.dbbackup
├── Main               CLI entry point (no args → GUI)
├── SelfTest           49 plain assertions, no JUnit needed
├── DemoRunner         full backup cycle with no database
├── config             DatabaseConfig, BackupConfig, BackupFormat      (Builder)
├── connection         ConnectionManager: retry, validation, AutoCloseable
├── backup             BackupManager (Façade + Factory Method)
│                      BackupWriter → SqlBackupWriter / CsvBackupWriter (Strategy)
│                      SchemaExtractor, DdlGenerator, ProgressListener
├── restore            RestoreManager, SqlScriptParser
├── model              TableMetadata, ColumnMetadata, ForeignKeyMetadata,
│                      SequenceMetadata, BackupResult, RestoreResult
├── exception          DbBackupException → Connection/Backup/RestoreException,
│                      ConfigurationException (unchecked)
├── util               Logger (ANSI + listeners), SqlUtils (literals, quoting, CSV)
└── gui                AppWindow, ConnectionPanel, BackupPanel, RestorePanel,
                       AboutPanel, LogPanel, ProgressBar, Theme, RoundedPanel, RoundedButton
```

### Design patterns

| Pattern | Where | Why |
|---|---|---|
| **Builder** | `DatabaseConfig.Builder`, `BackupConfig.Builder` (also `TableMetadata`, `BackupResult`) | `build()` validates mandatory fields, so a half-configured object can never exist |
| **Strategy** | `BackupWriter` ← `SqlBackupWriter`, `CsvBackupWriter` | The output format is chosen at runtime with no change to `BackupManager` |
| **Façade** | `BackupManager.performBackup()` | One call hides connection, snapshot, schema extraction, ordering and writing |
| **Factory Method** | `BackupManager.createWriter()` | Picks the concrete writer, creates the directory and generates the timestamped name |

### How a backup works

1. `ConnectionManager` opens a connection, retrying with back-off on failure (authentication errors fail fast).
2. The connection is switched to a **read-only REPEATABLE READ** transaction, so all tables are captured from one consistent snapshot.
3. `SchemaExtractor` reads `information_schema.tables`, `DatabaseMetaData.getColumns/getPrimaryKeys/getImportedKeys`, `pg_indexes`, `pg_constraint` and `information_schema.sequences`.
4. Tables are **sorted by foreign-key dependency** (parents first).
5. Rows are streamed with `setFetchSize(500)` and written as 500-row multi-row `INSERT`s, so memory stays flat on large tables.
6. The footer adds indexes and foreign keys after the data, then `setval()` calls so sequences and identity columns continue numbering correctly after a restore.

Every value goes through `SqlUtils.toSqlLiteral()`, which dispatches on type and doubles single quotes, so data such as `x'); DROP TABLE users; --` is written as an inert string.

### How a restore works

`SqlScriptParser` reads the file line by line, skipping blank lines and `--` comments, and splits statements on `;`. It tracks single-quoted strings and double-quoted identifiers, so semicolons inside data don't split a statement. `RestoreManager` turns off auto-commit, runs every statement, and either commits or rolls back on the first `SQLException`, then throws a `RestoreException` that includes the index of the failing statement. The file's own `BEGIN`/`COMMIT` lines are skipped because the restore manages the transaction itself.

### CSV bundles

```
shop_20250301_142233_csv/
├── schema.sql      tables, primary keys, CHECKs, indexes, sequence definitions
├── users.csv       header row + RFC 4180 rows (empty unquoted field = NULL, "" = empty string)
├── orders.csv
├── products.csv
└── manifest.txt    row counts + ready-to-run restore commands
```

To restore, apply `schema.sql` (from the GUI's Restore tab or `psql -f`), then run the `\copy` commands listed in `manifest.txt`. CSV bundles do not include foreign keys or sequence positions.

---

## Testing

Every push runs [GitHub Actions](.github/workflows/ci.yml) on Java 17 and 21 against a PostgreSQL 16 service: Maven build + JUnit, then `scripts/ci-e2e.sh` loads the sample data, backs it up, restores it into a fresh database, checks the data is identical, and checks that a broken backup rolls back.

```bash
mvn test                                                            # JUnit 5 + Mockito (27 tests)
java -cp target/postgres-backup-tool-1.0.0-all.jar com.dbbackup.SelfTest     # 49 assertions, no JUnit
java -cp target/postgres-backup-tool-1.0.0-all.jar com.dbbackup.DemoRunner   # writes demo-output/demo_backup.sql
```

| Test class | Focus | Cases |
|---|---|---|
| `DatabaseConfigTest` | Builder defaults, JDBC URL, validation, password masking | 5 |
| `BackupConfigTest` | Formats, table filter, immutability, guards | 4 |
| `SqlBackupWriterTest` | Header, schema DDL, INSERTs from a mocked `ResultSet`, footer | 4 |
| `RestoreManagerTest` | Transaction flow, rollback, offline validation, bad input | 5 |
| `ModelTest` | Value objects, `toString`, duration and size formatting | 9 |

Database classes (`Connection`, `PreparedStatement`, `ResultSet`) are mocked with Mockito, so the suite runs without PostgreSQL.

### Verified against PostgreSQL 16

Using the sample dataset (10,322 rows):

| Format | Rows | Size | Restore |
|---|---|---|---|
| SQL (`.sql`) | 10,322 | ~704 KB | Yes: identical data, indexes, FKs, CHECKs and sequence positions |
| CSV (folder) | 10,322 | ~531 KB | Partial*: identical data after applying `schema.sql` + `\copy` |

\* CSV restore needs `schema.sql` applied separately, and doesn't recreate foreign keys.

Also checked: restoring the same file twice gives the same result, a deliberately broken file rolls back and leaves the database unchanged, the SQL output also restores with plain `psql -f`, and failed backups leave no partial files behind.

---

## Limitations

- One schema per run (`--schema`, default `public`).
- The restore parser doesn't understand dollar-quoted bodies (`$$ … $$`), so functions, triggers and `DO` blocks are not backed up or restored. Views, materialised views, custom types/enums and permissions are not captured either.
- Unique constraints are recreated as unique indexes, which enforce the same rule.
- CSV bundles omit foreign keys and sequence positions.

## Troubleshooting

**`FATAL: invalid value for parameter "TimeZone": "Asia/Calcutta"`**: some JVMs report the legacy zone ID `Asia/Calcutta`, which newer PostgreSQL builds reject. `ConnectionManager` maps it to `Asia/Kolkata` automatically. If you use the driver elsewhere, start Java with `-Duser.timezone=Asia/Kolkata`.

**`password authentication failed`**: the tool doesn't retry authentication errors. Check `--user`/`--password` or `PGPASSWORD`.

---

Department of Computer Engineering and Technology, MIT World Peace University, Pune.
