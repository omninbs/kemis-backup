package com.kemis.backup;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Globals {
    public static final Globals INSTANCE = new Globals();
    private ExecutorService executorService = null;
    public enum Operation { BACKUP, DELETE, RESTORE }

    private Operation activeOperation;

    private Globals() {}

    public ExecutorService getQueueExecutor() { return executorService; }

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

    public synchronized boolean begin(Operation operation) {
        if (activeOperation != null) return false;
        activeOperation = operation;
        return true;
    }

    public synchronized void finish(Operation operation) {
        if (activeOperation == operation) activeOperation = null;
    }
}
