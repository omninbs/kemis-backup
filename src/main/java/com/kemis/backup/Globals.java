package com.kemis.backup;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns the server session queue and the single active state-changing operation. */
public class Globals {
    public static final Globals INSTANCE = new Globals();
    private volatile ExecutorService executorService;

    /** Operations that cannot overlap because they change snapshot or world state. */
    public enum Operation { BACKUP, DELETE, RESTORE }

    private Operation activeOperation;

    private Globals() {}

    /** Returns the current queue, or null before the server starts or after it stops. */
    public ExecutorService getQueueExecutor() { return executorService; }

    /** Creates the single worker queue when the previous server session has ended. */
    public void resetQueueExecutor() {
        if (executorService != null && !executorService.isShutdown()) return;
        executorService = Executors.newSingleThreadExecutor(r -> new Thread(r, "Kemi's Backup"));
    }

    /** Closes the session's backup queue; pending work finishes before the worker exits. */
    public void shutdownQueueExecutor() {
        ExecutorService executor = executorService;
        executorService = null;
        if (executor != null) executor.shutdown();
    }

    /** Claims the active operation when no other state-changing operation is running. */
    public synchronized boolean begin(Operation operation) {
        if (activeOperation != null) return false;
        activeOperation = operation;
        return true;
    }

    /** Releases the claim only when it belongs to the supplied operation. */
    public synchronized void finish(Operation operation) {
        if (activeOperation == operation) activeOperation = null;
    }
}
