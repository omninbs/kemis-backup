package com.kemis.backup.commands.manage;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.core.restore.RestoreHelper;
import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

public class ListBackupsCommand {
    private final static KemiLogger log = new KemiLogger();

    public static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("list")
                .executes(ctx -> {
                    var source = ctx.getSource();
                    var backups = RestoreHelper.getAvailableBackups(source.getServer());
                    log.sendList(source, "Available backups:",
                            backups.stream().map(SnapshotMetadata::component).toList(),
                            "No backups available for this world.");
                    return 1;
                });
    }
}
