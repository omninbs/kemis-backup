package com.kemis.backup.commands.restore;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.Commands;

import com.kemis.backup.Globals;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.commands.FileSuggestionProvider;
import com.kemis.backup.commands.StringArguments;
import com.kemis.backup.core.SnapshotSelector;
import com.kemis.backup.core.restore.RestoreContext;
import com.kemis.backup.core.restore.RestoreHelper;


public class RestoreBackupCommand {
    private final static KemiLogger log = new KemiLogger();

    public static LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> register() {
        return Commands.literal("restore")
                .then(Commands.argument("file", StringArguments.string())
                        .suggests(FileSuggestionProvider.Instance())
                        .executes(ctx -> execute(StringArgumentType.getString(ctx, "file"), ctx.getSource())))
                .executes(ctx -> execute("latest", ctx.getSource()));
    }

    private static int execute(String file, net.minecraft.commands.CommandSourceStack source) throws CommandSyntaxException {
        SnapshotSelector.Result selection = RestoreHelper.findSnapshot(file, source.getServer());
        if (selection.status() == SnapshotSelector.Status.AMBIGUOUS) {
            log.sendError(source, "Several snapshots match. Use the exact selector shown by /backup list.");
            return 0;
        }
        if (selection.status() == SnapshotSelector.Status.MISSING) {
            log.sendError(source, "No backup found for: {}", file);
            return 0;
        }

        log.info("Found snapshot to restore: {}", selection.snapshot().path().getFileName());
        try {
            RestoreHelper.start(RestoreContext.fromCommand(selection.snapshot(), source));
            return 1;
        } catch (IllegalStateException e) {
            log.sendWarning(source, "A task is already in progress.");
            return 0;
        }
    }
}
