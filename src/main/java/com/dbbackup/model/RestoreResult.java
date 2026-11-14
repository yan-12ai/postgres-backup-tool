package com.dbbackup.model;

import java.nio.file.Path;
import java.time.Duration;

/** Immutable outcome of a successful restore. Failures surface as {@code RestoreException}. */
public final class RestoreResult {

    private final Path sourceFile;
    private final int statementsExecuted;
    private final Duration duration;

    public RestoreResult(Path sourceFile, int statementsExecuted, Duration duration) {
        this.sourceFile = sourceFile;
        this.statementsExecuted = statementsExecuted;
        this.duration = duration == null ? Duration.ZERO : duration;
    }

    public Path getSourceFile() { return sourceFile; }
    public int getStatementsExecuted() { return statementsExecuted; }
    public Duration getDuration() { return duration; }

    public String getFormattedDuration() {
        return BackupResult.formatDuration(duration);
    }

    @Override
    public String toString() {
        return "RestoreResult{file=" + sourceFile + ", statements=" + statementsExecuted
                + ", duration=" + getFormattedDuration() + "}";
    }
}
