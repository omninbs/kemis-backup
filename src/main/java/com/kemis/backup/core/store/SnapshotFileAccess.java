package com.kemis.backup.core.store;

import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Coordinates snapshot reads with Minecraft region-file writes. */
public final class SnapshotFileAccess {
    private static final ReentrantReadWriteLock LOCK = new ReentrantReadWriteLock(true);

    private SnapshotFileAccess() {}

    public static void lockSnapshotRead() { LOCK.readLock().lock(); }
    public static void unlockSnapshotRead() { LOCK.readLock().unlock(); }
    public static void lockRegionWrite() { LOCK.writeLock().lock(); }
    public static void unlockRegionWrite() { LOCK.writeLock().unlock(); }
}
