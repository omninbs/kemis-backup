package com.kemis.backup.core.restore;

import com.kemis.backup.*;
import com.kemis.backup.client.ClientRestoreSupport;
import com.kemis.backup.core.store.SnapshotStore;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class RestoreBackupRunnable implements Runnable {
    private final static KemiLogger log = new KemiLogger();
    private final static KemiConfigStore config = KemiConfigStore.INSTANCE;

    private final RestoreContext ctx;

    public RestoreBackupRunnable(RestoreContext ctx) { this.ctx = ctx; }

    @Override
    public void run() {
        final net.minecraft.server.MinecraftServer server = ctx.server();
        Path tempWorld = null;
        boolean clientExited = false;
        String worldName = null;

        try {
            final Path worldFile = Utilities.getWorldFolder(server);
            if (worldFile == null) {
                fail("Could not resolve the world folder - restore cancelled.");
                return;
            }
            worldName = Utilities.getLevelName(server);

            // === STEP 1: decompress next to the world (same volume) ===
            try {
                tempWorld = Files.createTempDirectory(Utilities.getServerDirectory(server).toAbsolutePath(), "kemis_backup_restore_");
            } catch (IOException e) {
                log.error("Failed to create temp dir", e);
                fail("Could not create a temporary directory - restore cancelled.");
                return;
            }
            final Path extracted = tempWorld;

            try {
                var selectedSnapshot = ctx.snapshot();
                Path backupRoot = Utilities.getBackupRootPath(config.get(), Utilities.getServerDirectory(server));
                SnapshotStore.withSnapshot(backupRoot, selectedSnapshot, snapshot -> {
                    SnapshotStore.restore(backupRoot, snapshot, extracted);
                    return null;
                });
            } catch (IOException e) {
                log.error("Failed to restore snapshot", e);
                fail("Failed to restore the snapshot - your world was not touched.");
                return;
            }
            log.info("Snapshot restore data prepared.");

            // === STEP 3: the extracted world must be complete before anything is replaced ===
            if (Files.notExists(extracted.resolve("level.dat"))) {
                log.error("Restore aborted: extracted backup has no level.dat");
                fail("The backup does not contain a complete world (level.dat is missing) - restore cancelled.");
                return;
            }

            Path displacedWorld = worldFile.resolveSibling(worldFile.getFileName() + ".kemis-backup-pre-restore");
            if (Files.exists(displacedWorld)) {
                log.error("Restore aborted: previous world copy already exists at {}", displacedWorld);
                fail("A previous restore left a world copy at " + displacedWorld.getFileName()
                        + ". It was preserved; move it aside before restoring again.");
                return;
            }

            // === STEP 4: stop the running session ===
            // A dedicated server only needs its server thread halted. A singleplayer client
            // must also leave the world through Minecraft itself, otherwise the client keeps
            // rendering the old level and never reloads the restored world from disk.
            boolean singleplayerClient = server.isSingleplayer()
                    && FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
            try {
                if (singleplayerClient) {
                    log.info("Halting integrated server and exiting singleplayer world...");
                    ClientRestoreSupport.exitWorld(server);
                    clientExited = true;
                    log.info("Singleplayer world exited.");
                } else {
                    log.info("Halting server...");
                    server.halt(false);
                    log.info("Server halted.");
                }
            } catch (Exception e) {
                log.error("Could not stop the server cleanly - restore cancelled", e);
                fail("Could not stop the server - restore cancelled. Your world was not touched.");
                return;
            }

            // === STEP 5: the world folder must be released before it is touched ===
            if (!waitForServerThread(server)) {
                log.error("Server thread did not stop within 60 seconds - restore cancelled");
                fail("The server did not stop - restore cancelled. Your world was not touched.");
                return;
            }

            // === STEP 6: swap the world, keeping the old one until the new one is verified ===
            log.info("Replacing world...");
            try {
                Files.move(worldFile, displacedWorld);
            } catch (IOException e) {
                log.error("Failed to move the current world aside - restore cancelled", e);
                fail("Could not move the current world aside - restore cancelled. Your world is intact.");
                return;
            }
            try {
                Files.move(extracted, worldFile);
            } catch (IOException e) {
                log.error("Failed to install the restored world - rolling back", e);
                fail("Could not install the restored world. The previous world has been restored.");
                rollback(displacedWorld, worldFile);
                return;
            }
            if (Files.notExists(worldFile.resolve("level.dat"))) {
                log.error("Installed world has no level.dat - rolling back");
                fail("The restored world is incomplete. The previous world has been restored.");
                try { Utilities.deleteDirectory(worldFile); } catch (IOException ignored) {}
                rollback(displacedWorld, worldFile);
                return;
            }
            try { Utilities.deleteDirectory(displacedWorld); } catch (IOException e) { log.warn("Could not remove old world copy {}", displacedWorld, e); }
            log.info("World replaced.");
            log.info("Restore complete.");

            log.info("Done!");
        } finally {
            Globals.INSTANCE.finish(Globals.Operation.RESTORE);
            // The temp world is only left behind when the swap did not happen; never leak it.
            if (tempWorld != null && Files.exists(tempWorld)) {
                try { Utilities.deleteDirectory(tempWorld); }
                catch (IOException e) { log.warn("Could not remove temporary world {}", tempWorld, e); }
            }
            // A singleplayer client left the old level before the swap; open the world again
            // now that the disk holds either the restored world, the rolled-back original,
            // or the untouched original after a cancelled restore.
            if (clientExited && worldName != null) {
                try {
                    ClientRestoreSupport.reopenWorld(worldName);
                } catch (Exception e) {
                    log.warn("Could not reopen the singleplayer world; return to it from the title screen", e);
                }
            }
        }
    }

    /** Waits for the server thread to finish; returns false when the world may still be in use. */
    private boolean waitForServerThread(net.minecraft.server.MinecraftServer server) {
        log.info("Waiting for server to stop...");
        Thread thread = server.getRunningThread();
        if (thread == null) return true;
        try {
            thread.join(60_000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        if (thread.isAlive()) {
            log.warn("Server thread is still alive after 60 seconds");
            return false;
        }
        log.info("Server stopped.");
        return true;
    }

    private void rollback(Path displacedWorld, Path worldFile) {
        try {
            Files.move(displacedWorld, worldFile);
            log.info("Rolled back to the previous world.");
        } catch (IOException rollbackFailure) {
            log.error("ROLLBACK FAILED - the previous world is still at {}", displacedWorld, rollbackFailure);
        }
    }

    private void fail(String playerMessage) {
        log.error("Restore failed: {}", playerMessage);
        PendingRestoreFailure.save(ctx.server(), playerMessage);
    }
}