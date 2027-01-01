package com.kemis.backup.core.restore;

import com.kemis.backup.Globals;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.Utilities;
import com.kemis.backup.core.SnapshotSelector;
import com.kemis.backup.core.store.SnapshotStore;
import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.List;

/** Resolves available snapshots and starts restore work outside the server thread. */
public final class RestoreHelper {
    private static final KemiLogger LOG = new KemiLogger();

    private RestoreHelper() {}

    /** Resolves a command selector against the active world's available snapshots. */
    public static SnapshotSelector.Result findSnapshot(String selector, MinecraftServer server) {
        return SnapshotSelector.resolve(getAvailableBackups(server), selector);
    }

    /** Starts a restore, returning false when another operation is already active. */
    public static boolean start(RestoreContext ctx) {
        if (!Globals.INSTANCE.begin(Globals.Operation.RESTORE)) return false;
        try {
            LOG.info("Restore initiated by {}", ctx.initiatorName());
            LOG.broadcast(ctx.server(), KemiLogger.Status.WARNING, "Restoring world...");
            Thread restore = new Thread(new RestoreBackupRunnable(ctx), "Kemi-Restore");
            PendingRestoreFailure.clear(ctx.server());
            restore.start();
            return true;
        } catch (RuntimeException e) {
            Globals.INSTANCE.finish(Globals.Operation.RESTORE);
            throw e;
        }
    }

    /** Lists snapshots and degrades to an empty result when storage cannot be read. */
    public static List<SnapshotMetadata> getAvailableBackups(MinecraftServer server) {
        Path root = Utilities.getBackupRootPath(server);
        try {
            return SnapshotStore.list(root, Utilities.getLevelName(server));
        } catch (java.io.IOException e) {
            LOG.error("Error listing snapshots", e);
            return List.of();
        }
    }
}
