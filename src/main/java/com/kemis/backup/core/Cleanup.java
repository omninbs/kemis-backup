package com.kemis.backup.core;

import com.kemis.backup.KemiConfigStore;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.Utilities;
import com.kemis.backup.core.store.SnapshotStore;
import net.minecraft.commands.CommandSourceStack;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** Applies retention limits to the current world's snapshot manifests and objects. */
public final class Cleanup implements Callable<Integer> {
    private static final KemiLogger LOG = new KemiLogger();
    private static final KemiConfigStore CONFIG = KemiConfigStore.INSTANCE;

    private final CommandSourceStack source;
    private final Path serverDir;

    public Cleanup(CommandSourceStack source, Path serverDir) {
        this.source = source;
        this.serverDir = serverDir;
    }

    @Override
    public Integer call() {
        Path root = Utilities.getBackupRootPath(CONFIG.get(), serverDir);
        try {
            String world = source == null ? null : Utilities.getLevelName(source.getServer());
            if (world == null) {
                SnapshotStore.collectGarbage(root);
                return 0;
            }
            var snapshots = new ArrayList<>(SnapshotStore.list(root, world));
            var eligible = List.copyOf(snapshots);
            long now = LocalDateTime.now().toEpochSecond(ZoneOffset.UTC);
            int deleted = 0;
            for (var snapshot : eligible) {
                if (CONFIG.get().maxAge > 0 && now - snapshot.time().toEpochSecond(ZoneOffset.UTC) > CONFIG.get().maxAge) {
                    SnapshotStore.deleteSnapshot(root, snapshot);
                    snapshots.remove(snapshot);
                    deleted++;
                }
            }
            int keep = CONFIG.get().backupsToKeep > 0 ? CONFIG.get().backupsToKeep : Integer.MAX_VALUE;
            long configuredMaxSize = CONFIG.get().maxSize;
            long maxSize = configuredMaxSize > 0
                    ? configuredMaxSize > Long.MAX_VALUE / 1024 ? Long.MAX_VALUE : configuredMaxSize * 1024
                    : Long.MAX_VALUE;
            long totalSize = SnapshotStore.physicalSize(root, snapshots);
            for (var snapshot : eligible) {
                if (snapshots.size() <= keep && totalSize <= maxSize) break;
                if (!snapshots.remove(snapshot)) continue;
                SnapshotStore.deleteSnapshot(root, snapshot);
                deleted++;
                totalSize = SnapshotStore.physicalSize(root, snapshots);
            }
            SnapshotStore.collectGarbage(root);
            return deleted;
        } catch (IOException e) {
            LOG.error("Snapshot cleanup failed", e);
            return 0;
        }
    }
}
