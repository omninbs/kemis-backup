package com.kemis.backup.core.restore;

import com.kemis.backup.Globals;
import com.kemis.backup.KemiConfigStore;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.Utilities;
import com.kemis.backup.core.SnapshotSelector;
import com.kemis.backup.core.store.SnapshotStore;
import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.List;

public final class RestoreHelper {
    private static final KemiLogger LOG = new KemiLogger();

    private RestoreHelper() {}

    public static SnapshotSelector.Result findSnapshot(String selector, MinecraftServer server) {
        return SnapshotSelector.resolve(getAvailableBackups(server), selector);
    }

    public static void start(RestoreContext ctx) {
        if (!Globals.INSTANCE.begin(Globals.Operation.RESTORE)) {
            throw new IllegalStateException("A restore is already in progress");
        }
        try {
            LOG.info("Restore initiated by {}", ctx.initiatorName());
            Utilities.notifyPlayers(ctx.server(), KemiLogger.Status.WARNING, "Restoring world...");
            Thread restore = new Thread(new RestoreBackupRunnable(ctx), "Kemi-Restore");
            PendingRestoreFailure.clear(ctx.server());
            restore.start();
        } catch (RuntimeException e) {
            Globals.INSTANCE.finish(Globals.Operation.RESTORE);
            throw e;
        }
    }

    public static List<SnapshotMetadata> getAvailableBackups(MinecraftServer server) {
        Path root = Utilities.getBackupRootPath(KemiConfigStore.INSTANCE.get(), Utilities.getServerDirectory(server));
        try {
            return SnapshotStore.list(root, Utilities.getLevelName(server));
        } catch (java.io.IOException e) {
            LOG.error("Error listing snapshots", e);
            return List.of();
        }
    }
}
