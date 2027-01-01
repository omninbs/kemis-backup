package com.kemis.backup.core.restore;

import com.kemis.backup.KemiBackup;
import com.kemis.backup.Utilities;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;

/** Stores the latest restore failure until a backup, restore, or delete operation starts. */
public final class PendingRestoreFailure {
    private PendingRestoreFailure() {}

    public static synchronized void save(MinecraftServer server, String message) {
        try {
            Path file = file(server);
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, message);
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            KemiBackup.LOGGER.error("Could not save pending restore failure", e);
        }
    }

    public static synchronized void reportTo(MinecraftServer server, ServerPlayer player) {
        try {
            Path file = file(server);
            if (Files.exists(file)) player.sendSystemMessage(Component.literal(
                    "[Kemi's Backup] Previous restore failed: " + Files.readString(file)));
        } catch (IOException e) {
            KemiBackup.LOGGER.error("Could not read pending restore failure", e);
        }
    }

    public static synchronized void clear(MinecraftServer server) {
        try {
            Files.deleteIfExists(file(server));
        } catch (IOException e) {
            KemiBackup.LOGGER.error("Could not clear pending restore failure", e);
        }
    }

    private static Path file(MinecraftServer server) {
        String world = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Utilities.getLevelName(server).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return Utilities.getServerDirectory(server).resolve(".kemis-backup-restore-failure-" + world);
    }
}
