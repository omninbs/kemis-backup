package com.kemis.backup.core;

import com.kemis.backup.core.store.SnapshotStore;
import java.io.IOException;
import java.nio.file.Path;

/** Applies the configured snapshot count limit and collects unreferenced objects. */
public final class Cleanup {
    private Cleanup() {}

    /** Removes snapshots outside the retention limit and collects unreferenced objects. */
    public static int run(Path root, String world, int keep) throws IOException {
        var snapshots = SnapshotStore.list(root, world);
        int remove = keep > 0 ? Math.max(0, snapshots.size() - keep) : 0;
        for (int i = 0; i < remove; i++) SnapshotStore.deleteSnapshot(snapshots.get(i));
        SnapshotStore.collectGarbage(root);
        return remove;
    }
}
