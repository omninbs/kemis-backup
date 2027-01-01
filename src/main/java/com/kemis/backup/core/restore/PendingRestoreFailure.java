package com.kemis.backup.core.restore;

import com.kemis.backup.AtomicFiles;
import com.kemis.backup.KemiBackup;
import com.kemis.backup.Utilities;
import com.kemis.backup.core.store.SnapshotStore;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Stores the latest restore failure until a backup, restore, or delete operation starts. */
public final class PendingRestoreFailure {
    private PendingRestoreFailure() {}

    /** Persists a failure for the next player join; write errors are logged and contained. */
    public static synchronized void save(MinecraftServer server, String message) {
        try {
            Path file = file(server);
            AtomicFiles.writeString(file, message);
        } catch (IOException e) {
            KemiBackup.LOGGER.error("Could not save pending restore failure", e);
        }
    }

    /** Reports the pending failure to one joining player when a marker exists. */
    public static synchronized void reportTo(MinecraftServer server, ServerPlayer player) {
        try {
            Path file = file(server);
            if (Files.exists(file)) player.sendSystemMessage(Component.literal(
                    "[Kemi's Backup] Previous restore failed: " + Files.readString(file)));
        } catch (IOException e) {
            KemiBackup.LOGGER.error("Could not read pending restore failure", e);
        }
    }

    /** Removes the pending failure marker after a new operation begins. */
    public static synchronized void clear(MinecraftServer server) {
        try {
            Files.deleteIfExists(file(server));
        } catch (IOException e) {
            KemiBackup.LOGGER.error("Could not clear pending restore failure", e);
        }
    }

    private static Path file(MinecraftServer server) {
        String world = SnapshotStore.worldKey(Utilities.getLevelName(server));
        return Utilities.getServerDirectory(server).resolve(".kemis-backup-restore-failure-" + world);
    }
}
