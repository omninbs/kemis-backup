package com.kemis.backup.core.restore;

import com.kemis.backup.Globals;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.Utilities;
import com.kemis.backup.client.ClientRestoreSupport;
import com.kemis.backup.core.store.SnapshotStore;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Restores a verified snapshot through a temporary world and rollback-capable swap. */
public class RestoreBackupRunnable implements Runnable {
    private static final KemiLogger log = new KemiLogger();
    private final RestoreContext ctx;

    public RestoreBackupRunnable(RestoreContext ctx) { this.ctx = ctx; }

    private record StopOutcome(boolean stopped, boolean clientExited) {}

    @Override
    public void run() {
        MinecraftServer server = ctx.server();
        Path tempWorld = null;
        boolean clientExited = false;
        String worldName = null;
        try {
            Path worldFile = Utilities.getWorldFolder(server);
            worldName = worldFile.getFileName().toString();
            tempWorld = createTempWorld(server);
            if (tempWorld == null) return;
            if (!extractSnapshot(server, tempWorld)) return;
            if (Files.notExists(tempWorld.resolve("level.dat"))) {
                log.error("Restore aborted: extracted backup has no level.dat");
                fail("The backup does not contain a complete world (level.dat is missing) - restore cancelled.");
                return;
            }
            Path displacedWorld = displacedWorld(worldFile);
            if (displacedWorld == null) return;
            StopOutcome stop = stopServer(server);
            if (stop == null) return;
            clientExited = stop.clientExited();
            if (!stop.stopped()) return;
            if (!swapWorld(worldFile, tempWorld, displacedWorld)) return;
            log.info("World replaced.");
            log.info("Restore complete.");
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

    private Path createTempWorld(MinecraftServer server) {
        try {
            return Files.createTempDirectory(Utilities.getServerDirectory(server).toAbsolutePath(), "kemis_backup_restore_");
        } catch (IOException e) {
            log.error("Failed to create temp dir", e);
            fail("Could not create a temporary directory - restore cancelled.");
            return null;
        }
    }

    private boolean extractSnapshot(MinecraftServer server, Path target) {
        try {
            SnapshotStore.restore(Utilities.getBackupRootPath(server), ctx.snapshot(), target);
        } catch (IOException e) {
            log.error("Failed to restore snapshot", e);
            fail("Failed to restore the snapshot - your world was not touched.");
            return false;
        }
        log.info("Snapshot restore data prepared.");
        return true;
    }

    private Path displacedWorld(Path worldFile) {
        Path displaced = worldFile.resolveSibling(worldFile.getFileName() + ".kemis-backup-pre-restore");
        if (!Files.exists(displaced)) return displaced;
        log.error("Restore aborted: previous world copy already exists at {}", displaced);
        fail("A previous restore left a world copy at " + displaced.getFileName()
                + ". It was preserved; move it aside before restoring again.");
        return null;
    }

    private StopOutcome stopServer(MinecraftServer server) {
        boolean singleplayerClient = server.isSingleplayer()
                && FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
        try {
            if (singleplayerClient) {
                log.info("Halting integrated server and exiting singleplayer world...");
                ClientRestoreSupport.exitWorld(server);
                log.info("Singleplayer world exited.");
            } else {
                log.info("Halting server...");
                server.halt(false);
                log.info("Server halted.");
            }
        } catch (Exception e) {
            log.error("Could not stop the server cleanly - restore cancelled", e);
            fail("Could not stop the server - restore cancelled. Your world was not touched.");
            return null;
        }
        if (!waitForServerThread(server)) {
            log.error("Server thread did not stop within 60 seconds - restore cancelled");
            fail("The server did not stop - restore cancelled. Your world was not touched.");
            return new StopOutcome(false, singleplayerClient);
        }
        return new StopOutcome(true, singleplayerClient);
    }

    private boolean swapWorld(Path worldFile, Path extracted, Path displacedWorld) {
        log.info("Replacing world...");
        try {
            Files.move(worldFile, displacedWorld);
        } catch (IOException e) {
            log.error("Failed to move the current world aside - restore cancelled", e);
            fail("Could not move the current world aside - restore cancelled. Your world is intact.");
            return false;
        }
        try {
            Files.move(extracted, worldFile);
        } catch (IOException e) {
            log.error("Failed to install the restored world - rolling back", e);
            failRollback("Could not install the restored world", displacedWorld, worldFile);
            return false;
        }
        if (Files.notExists(worldFile.resolve("level.dat"))) {
            log.error("Installed world has no level.dat - rolling back");
            failRollback("The restored world is incomplete", displacedWorld, worldFile);
            return false;
        }
        try { Utilities.deleteDirectory(displacedWorld); }
        catch (IOException e) { log.warn("Could not remove old world copy {}", displacedWorld, e); }
        return true;
    }

    /** Waits for the server thread to finish; returns false when the world may still be in use. */
    private boolean waitForServerThread(MinecraftServer server) {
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

    private void failRollback(String reason, Path displacedWorld, Path worldFile) {
        try {
            if (Files.exists(worldFile)) Utilities.deleteDirectory(worldFile);
            Files.move(displacedWorld, worldFile);
            log.info("Rolled back to the previous world.");
            fail(reason + ". The previous world has been restored.");
        } catch (IOException rollbackFailure) {
            log.error("ROLLBACK FAILED - the previous world is still at {}", displacedWorld, rollbackFailure);
            fail(reason + ". Could not restore the previous world; it is preserved at " + displacedWorld + ".");
        }
    }

    private void fail(String playerMessage) {
        log.error("Restore failed: {}", playerMessage);
        PendingRestoreFailure.save(ctx.server(), playerMessage);
    }
}
