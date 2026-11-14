package com.dbbackup.exception;

/**
 * Thrown when a restore fails. When thrown from {@code RestoreManager.restore},
 * the surrounding transaction has already been rolled back.
 */
public class RestoreException extends DbBackupException {

    private final int failedStatementIndex;

    public RestoreException(String message) {
        this(message, null, -1);
    }

    public RestoreException(String message, Throwable cause) {
        this(message, cause, -1);
    }

    public RestoreException(String message, Throwable cause, int failedStatementIndex) {
        super(message, cause);
        this.failedStatementIndex = failedStatementIndex;
    }

    /** 1-based index of the statement that failed, or -1 if not applicable. */
    public int getFailedStatementIndex() {
        return failedStatementIndex;
    }
}
