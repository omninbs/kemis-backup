package com.kemis.backup.commands.manage;

import com.kemis.backup.KemiLogger;
import com.kemis.backup.core.BackupFileName;
import com.kemis.backup.core.restore.RestoreHelper;
import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

public class ListBackupsCommand {
    private static final KemiLogger log = new KemiLogger();

    public static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("list")
                .executes(ctx -> {
                    var source = ctx.getSource();
                    var backups = RestoreHelper.getAvailableBackups(source.getServer());
                    log.sendList(source, "Available backups:",
                            backups.stream().map(ListBackupsCommand::format).toList(),
                            "No backups available for this world.");
                    return 1;
                });
    }

    private static Component format(SnapshotMetadata snapshot) {
        BackupFileName.Parts name = snapshot.name();
        MutableComponent text = Component.literal(BackupFileName.datePart(name.date(), name.sequence()))
                .withStyle(ChatFormatting.GRAY);
        if (name.player() != null) {
            text.append(Component.literal("+").withStyle(ChatFormatting.GRAY));
            text.append(Component.literal(name.player()).withStyle(ChatFormatting.AQUA));
        }
        if (name.comment() != null) {
            text.append(Component.literal(name.player() == null ? "++" : "+").withStyle(ChatFormatting.GRAY));
            text.append(Component.literal(name.comment()).withStyle(ChatFormatting.GOLD));
        }
        return text;
    }
}
