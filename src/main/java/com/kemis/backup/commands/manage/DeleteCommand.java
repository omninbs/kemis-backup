package com.kemis.backup.commands.manage;

import com.kemis.backup.Globals;
import com.kemis.backup.KemiConfigStore;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.Utilities;
import com.kemis.backup.commands.FileSuggestionProvider;
import com.kemis.backup.commands.StringArguments;
import com.kemis.backup.core.SnapshotSelector;
import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import com.kemis.backup.core.restore.PendingRestoreFailure;
import com.kemis.backup.core.restore.RestoreHelper;
import com.kemis.backup.core.store.SnapshotStore;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.io.IOException;
import java.nio.file.Path;

public final class DeleteCommand {
    private static final KemiLogger LOG = new KemiLogger();

    public static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("delete")
                .then(Commands.argument("file", StringArguments.string())
                        .suggests(FileSuggestionProvider.Instance())
                        .executes(ctx -> execute(ctx.getSource(), StringArgumentType.getString(ctx, "file"))));
    }

    private static int execute(CommandSourceStack source, String fileName) {
        if (!Globals.INSTANCE.begin(Globals.Operation.DELETE)) {
            LOG.sendWarning(source, "A task is already in progress.");
            return 0;
        }
        try {
            return delete(source, fileName);
        } finally {
            Globals.INSTANCE.finish(Globals.Operation.DELETE);
        }
    }

    private static int delete(CommandSourceStack source, String fileName) {
        LOG.sendWarning(source, "Deleting snapshot...");
        Path root = Utilities.getBackupRootPath(KemiConfigStore.INSTANCE.get(), Utilities.getServerDirectory(source.getServer()));
        SnapshotSelector.Result selection = SnapshotSelector.resolve(
                RestoreHelper.getAvailableBackups(source.getServer()), fileName);
        if (selection.status() == SnapshotSelector.Status.AMBIGUOUS) {
            LOG.sendError(source, "Several snapshots match. Use the exact selector shown by /backup list.");
            return 0;
        }
        SnapshotMetadata selected = selection.snapshot();
        if (selection.status() == SnapshotSelector.Status.MISSING) {
            LOG.sendInfo(source, "Snapshot not found. Try /backup list");
            return 0;
        }
        try {
            SnapshotStore.deleteSnapshot(root, selected);
            PendingRestoreFailure.clear(source.getServer());
        } catch (IOException e) {
            LOG.error("Snapshot manifest deletion failed", e);
            LOG.sendError(source, "Could not delete snapshot.");
            return 0;
        }
        try {
            long reclaimedBytes = SnapshotStore.collectGarbage(root);
            LOG.sendSuccess(source, "Snapshot deleted; {} unreferenced bytes reclaimed.", reclaimedBytes);
            return 1;
        } catch (IOException e) {
            LOG.error("Snapshot was deleted, but object cleanup failed", e);
            LOG.sendWarning(source, "Snapshot deleted, but storage cleanup could not finish. See server log for details.");
            return 1;
        }
    }
}
