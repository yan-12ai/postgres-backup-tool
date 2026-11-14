package com.dbbackup.exception;

/** Thrown when schema extraction or backup file generation fails. */
public class BackupException extends DbBackupException {

    public BackupException(String message) {
        super(message);
    }

    public BackupException(String message, Throwable cause) {
        super(message, cause);
    }
}
