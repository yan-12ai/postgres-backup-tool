package com.dbbackup.backup;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.exception.BackupException;
import com.dbbackup.model.SequenceMetadata;
import com.dbbackup.model.TableMetadata;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;

/**
 * <b>Strategy</b> interface for backup output formats.
 * <p>
 * {@code BackupManager} drives every implementation through the same lifecycle,
 * so adding a new format (JSON, compressed SQL …) needs no change to the manager:
 * <pre>
 * writeHeader -> (writeTableSchema? -> writeTableData?)* -> writeFooter -> close
 * </pre>
 */
public interface BackupWriter extends AutoCloseable {

    /** Opens the output and writes preamble, drop statements and sequence definitions. */
    void writeHeader(DatabaseConfig db, List<TableMetadata> tables, List<SequenceMetadata> sequences)
            throws BackupException;

    /** Writes the CREATE TABLE for one table. */
    void writeTableSchema(TableMetadata table) throws BackupException;

    /**
     * Streams all rows of one table to the output.
     *
     * @return number of rows written
     */
    long writeTableData(Connection connection, TableMetadata table) throws BackupException;

    /** Writes indexes, foreign keys, sequence positions and the closing marker. */
    void writeFooter(List<TableMetadata> tables, List<SequenceMetadata> sequences) throws BackupException;

    /** File (SQL) or directory (CSV) that holds the backup. */
    Path getOutputPath();

    @Override
    void close() throws BackupException;
}
