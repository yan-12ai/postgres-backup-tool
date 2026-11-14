package com.dbbackup.exception;

/** Thrown when a JDBC connection cannot be established after all retries. */
public class ConnectionException extends DbBackupException {

    public ConnectionException(String message) {
        super(message);
    }

    public ConnectionException(String message, Throwable cause) {
        super(message, cause);
    }
}
