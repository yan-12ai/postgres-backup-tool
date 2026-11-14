package com.dbbackup.backup;

/** Callback for long-running backup/restore steps. Called on the worker thread. */
@FunctionalInterface
public interface ProgressListener {

    ProgressListener NONE = (current, total, item) -> { };

    /**
     * @param current 1-based step being processed
     * @param total   total number of steps
     * @param item    human-readable label (table name, statement preview …)
     */
    void onProgress(int current, int total, String item);
}
