package com.kemis.backup.commands.manage;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import com.kemis.backup.KemiLogger;
import com.kemis.backup.core.BackupFileName;
import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import com.kemis.backup.core.restore.RestoreHelper;


public class ListBackupsCommand {
    private final static KemiLogger log = new KemiLogger();

    public static LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> register() {
        return Commands.literal("list")
                .executes(ctx -> {
                    var backups = RestoreHelper.getAvailableBackups(ctx.getSource().getServer());
                    if (backups.isEmpty()) {
                        log.sendInfo(ctx.getSource(), "No backups available for this world.");
                    } else {
                        var message = Component.literal("Available backups:");
                        for (SnapshotMetadata file : backups) {
                            message.append("\n").append(BackupFileName.component(
                                    file.time().toLocalDate(), file.sequence(), file.player(), file.comment()));
                        }
                        log.sendInfo(ctx.getSource(), message);
                    }
                    return 1;
                });
    }
}
