package com.kemis.backup.core.restore;

import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public record RestoreContext(
        SnapshotMetadata snapshot,
        MinecraftServer server,
        String initiatorName
) {
    public static RestoreContext fromCommand(SnapshotMetadata snapshot, CommandSourceStack source) {
        String initiatorName = source.getEntity() instanceof ServerPlayer ? source.getTextName() : "Server Console";
        return new RestoreContext(snapshot, source.getServer(), initiatorName);
    }
}
