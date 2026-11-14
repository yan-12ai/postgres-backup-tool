package com.dbbackup.exception;

/**
 * Root of the tool's checked exception hierarchy.
 *
 * <pre>
 * DbBackupException
 *  ├── ConnectionException   – driver / network / auth failures
 *  ├── BackupException       – schema extraction or file-writing failures
 *  └── RestoreException      – parse or execution failures during restore
 * </pre>
 *
 * {@link ConfigurationException} is unchecked because it signals a programming
 * error (an incomplete Builder), not a recoverable runtime condition.
 */
public class DbBackupException extends Exception {

    public DbBackupException(String message) {
        super(message);
    }

    public DbBackupException(String message, Throwable cause) {
        super(message, cause);
    }
}
