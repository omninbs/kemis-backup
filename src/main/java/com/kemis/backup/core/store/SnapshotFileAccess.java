package com.kemis.backup.core.store;

import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Coordinates staged snapshot reads with the region-file writes covered by the mixin. */
public final class SnapshotFileAccess {
    private static final ReentrantReadWriteLock LOCK = new ReentrantReadWriteLock(true);

    private SnapshotFileAccess() {}

    /** Enters the shared read phase for one file staging operation. */
    public static void lockSnapshotRead() { LOCK.readLock().lock(); }

    /** Leaves the shared read phase. */
    public static void unlockSnapshotRead() { LOCK.readLock().unlock(); }

    /** Blocks staged snapshot reads while a region file is being written. */
    public static void lockRegionWrite() { LOCK.writeLock().lock(); }

    /** Leaves the region write phase. */
    public static void unlockRegionWrite() { LOCK.writeLock().unlock(); }
}
