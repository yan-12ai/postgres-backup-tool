<div align="center">

# 🗄️ PostgreSQL Backup Tool

**Back up and restore PostgreSQL databases from a desktop app or the command line.**

[![CI](https://github.com/yan-12ai/postgres-backup-tool/actions/workflows/ci.yml/badge.svg)](https://github.com/yan-12ai/postgres-backup-tool/actions/workflows/ci.yml)

![Java](https://img.shields.io/badge/Java_17-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![JDBC](https://img.shields.io/badge/JDBC-555?style=flat-square)
![Swing](https://img.shields.io/badge/Swing_GUI-555?style=flat-square)
![Maven](https://img.shields.io/badge/Maven-C71A36?style=flat-square&logo=apachemaven&logoColor=white)
![JUnit 5](https://img.shields.io/badge/JUnit_5-25A162?style=flat-square&logo=junit5&logoColor=white)

<img src="docs/gui_backup.png" alt="Backup tab of the desktop app" width="750">

</div>

I built this to get properly comfortable with JDBC and databases in Java. It connects to a PostgreSQL database, reads its structure, and saves everything to a file you can restore later.

What it can do:

- Read the tables, columns, primary keys, indexes, foreign keys, CHECK constraints and sequences of a database
- Save a backup as one **SQL file** (which also restores with plain `psql -f`) or as a **folder of CSV files**, one per table
- Restore inside **one transaction**, so if anything fails nothing is changed
- Retry the connection if it fails, waiting a bit longer each time (1 s, 2 s, 3 s…)
- Keep the window responsive during long backups, because the work runs on background threads (`SwingWorker`)

## What you need

- JDK 17 or newer
- Maven 3.8+
- PostgreSQL 12+ (I tested on 16)

## Building it

```bash
mvn clean package
```

This compiles everything, runs the tests and puts two jars in `target/`. The one to run is `postgres-backup-tool-1.0.0-all.jar`, because it already includes the PostgreSQL driver.

## Using the app

```bash
java -jar target/postgres-backup-tool-1.0.0-all.jar
```

1. Enter your connection details and press **Test connection**.
2. On the **Backup** tab, choose SQL or CSV, pick a folder (and specific tables if you want), then press **Start backup**.
3. On the **Restore** tab, choose a `.sql` file, press **Validate** to check it without touching the database, then **Restore**.

| Restore tab | About tab |
|---|---|
| <img src="docs/gui_restore.png" alt="Restore tab" width="400"> | <img src="docs/gui_about.png" alt="About tab" width="400"> |

## Using the command line

```bash
JAR=target/postgres-backup-tool-1.0.0-all.jar

# check the connection
java -jar $JAR test-connection --db shop --user postgres --password secret

# full SQL backup to ./backups/shop_<timestamp>.sql
java -jar $JAR backup --db shop --user postgres --password secret

# two tables as CSV
java -jar $JAR backup --db shop --user postgres --format csv --tables users,orders --out exports

# only the structure
java -jar $JAR backup --db shop --user postgres --schema-only

# check a backup file without a database
java -jar $JAR validate --file backups/shop_20250301_142233.sql

# restore into another database (asks to confirm unless you add --yes)
java -jar $JAR restore --db shop_copy --user postgres --file backups/shop_20250301_142233.sql --yes
```

If you leave out the connection options, it uses the usual `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER` and `PGPASSWORD` environment variables. `java -jar $JAR help` lists every option. It exits with `0` when it works, `1` when something fails and `2` for wrong arguments.

## Trying it with sample data

`sample/ecommerce_sample.sql` makes a small shop database: 1,250 users, 8,730 orders and 342 products (10,322 rows). I filled it with awkward data on purpose: quotes, semicolons, text over several lines, unicode, NULLs, JSON, arrays and binary data.

```bash
createdb shop
psql -d shop -f sample/ecommerce_sample.sql
java -jar target/postgres-backup-tool-1.0.0-all.jar backup --db shop --user postgres
```

## How it works

### Taking a backup

1. It connects, and retries if that fails. Wrong passwords fail straight away, since retrying won't help.
2. It switches to a **read-only REPEATABLE READ** transaction, so every table is read from the same moment in time, even if someone is writing to the database.
3. It reads the database structure from `information_schema`, JDBC's `DatabaseMetaData`, `pg_indexes` and `pg_constraint`.
4. It **sorts the tables by their foreign keys**, so parent tables come before the tables that point to them.
5. It reads rows 500 at a time and writes them as 500-row `INSERT`s, so memory use stays flat even for big tables.
6. At the end it adds indexes and foreign keys, then `setval()` calls so ID numbering carries on correctly after a restore.

Every value goes through `SqlUtils.toSqlLiteral()`, which escapes single quotes. So something nasty like `x'); DROP TABLE users; --` is saved as a harmless string.

### Restoring

`SqlScriptParser` reads the file line by line, skips comments and blank lines, and splits statements on `;`. It keeps track of quoted strings and names, so a semicolon inside some text doesn't cut a statement in half. `RestoreManager` then runs everything in one transaction. If any statement fails it rolls back and tells you which statement it was.

### CSV backups

```
shop_20250301_142233_csv/
├── schema.sql      tables, primary keys, CHECKs, indexes, sequences
├── users.csv       header row + rows (empty unquoted field = NULL, "" = empty string)
├── orders.csv
├── products.csv
└── manifest.txt    row counts + the commands to restore
```

To restore one, apply `schema.sql` first, then run the `\copy` commands in `manifest.txt`. CSV backups don't include foreign keys or sequence positions.

### Code structure

```
com.dbbackup
├── Main               command line entry point (no arguments opens the app)
├── config             DatabaseConfig, BackupConfig, BackupFormat
├── connection         ConnectionManager: retries, checks, closes cleanly
├── backup             BackupManager, SqlBackupWriter / CsvBackupWriter,
│                      SchemaExtractor, DdlGenerator, ProgressListener
├── restore            RestoreManager, SqlScriptParser
├── model              table, column, foreign key and sequence info, results
├── exception          one exception type per kind of failure
├── util               Logger, SqlUtils (escaping, quoting, CSV)
└── gui                the Swing windows, panels and custom components
```

A few design patterns from my OOP course turned out to be genuinely useful here:

- **Builder** for the config objects. `build()` checks the required fields, so you can't end up with a half-filled config.
- **Strategy** for the output format. SQL and CSV writers share one `BackupWriter` interface, so adding a new format doesn't touch `BackupManager`.
- **Facade**: `BackupManager.performBackup()` is the one call that hides connecting, reading the structure, ordering the tables and writing.
- **Factory method**: `BackupManager.createWriter()` picks the right writer and creates the output file name.

## Testing

On every push, [GitHub Actions](.github/workflows/ci.yml) builds and tests it on Java 17 and 21 with a real PostgreSQL 16. Then `scripts/ci-e2e.sh` loads the sample data, backs it up, restores it into a fresh database, checks the data matches exactly, and checks that a broken backup file rolls back properly.

```bash
mvn test                                                                      # 27 JUnit 5 + Mockito tests
java -cp target/postgres-backup-tool-1.0.0-all.jar com.dbbackup.SelfTest     # 49 quick checks, no JUnit needed
java -cp target/postgres-backup-tool-1.0.0-all.jar com.dbbackup.DemoRunner   # a full backup with no database
```

The unit tests mock the database classes with Mockito, so they run without PostgreSQL installed.

With the sample data on PostgreSQL 16:

| Format | Rows | Size | Restore |
|---|---|---|---|
| SQL | 10,322 | ~704 KB | Same data, indexes, foreign keys, CHECKs and sequence positions |
| CSV | 10,322 | ~531 KB | Same data after applying `schema.sql` and `\copy` (no foreign keys) |

I also checked that restoring the same file twice gives the same result, that a broken file leaves the database untouched, that the SQL file works with plain `psql -f`, and that a failed backup doesn't leave half a file behind.

## Limitations

- One schema per run (`--schema`, default `public`).
- The parser doesn't understand `$$ … $$` blocks, so functions, triggers and `DO` blocks aren't backed up. Views, custom types and permissions aren't either.
- Unique constraints come back as unique indexes. They enforce the same rule.
- CSV backups don't include foreign keys or sequence positions.

## Problems I ran into

**`FATAL: invalid value for parameter "TimeZone": "Asia/Calcutta"`**: some Java versions report the old time zone name `Asia/Calcutta`, which newer PostgreSQL versions reject. `ConnectionManager` swaps it for `Asia/Kolkata` automatically. If you hit this with the driver somewhere else, start Java with `-Duser.timezone=Asia/Kolkata`.

**`password authentication failed`**: the tool doesn't retry these. Check `--user` / `--password` or `PGPASSWORD`.

---

Made as a project at MIT World Peace University, Pune (Computer Engineering and Technology).
