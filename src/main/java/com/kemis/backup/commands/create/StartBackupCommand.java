package com.kemis.backup.commands.create;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;

import com.kemis.backup.Globals;
import com.kemis.backup.commands.CommandOperations;
import com.kemis.backup.commands.StringArguments;
import com.kemis.backup.KemiLogger;
import com.kemis.backup.core.create.ExecutableBackup;
import com.kemis.backup.core.restore.PendingRestoreFailure;

import org.jetbrains.annotations.Nullable;

public class StartBackupCommand {
    private final static KemiLogger log = new KemiLogger();

    public static LiteralArgumentBuilder<CommandSourceStack> register() {
        return attachDefault(Commands.literal("start")
                .then(Commands.argument("comment", StringArguments.string())
                        .executes(ctx -> execute(ctx.getSource(), StringArgumentType.getString(ctx, "comment")))));
    }

    /** Adds the default backup action to a literal command builder. */
    public static LiteralArgumentBuilder<CommandSourceStack> attachDefault(
            LiteralArgumentBuilder<CommandSourceStack> builder) {
        return builder.executes(ctx -> execute(ctx.getSource(), null));
    }

    private static int execute(CommandSourceStack source, @Nullable String comment) {
        var executor = Globals.INSTANCE.getQueueExecutor();
        if (executor == null || executor.isShutdown()) {
            log.sendError(source, "Backup executor is not available (server may be shutting down).");
            return 0;
        }
        if (!CommandOperations.begin(source, Globals.Operation.BACKUP)) return 0;
        try {
            executor.submit(() -> {
                PendingRestoreFailure.clear(source.getServer());
                return ExecutableBackup.fromCommand(source, comment).call();
            });
            return 1;
        } catch (java.util.concurrent.RejectedExecutionException e) {
            Globals.INSTANCE.finish(Globals.Operation.BACKUP);
            log.sendError(source, "Backup could not be queued because the server is stopping.");
            return 0;
        }
    }
}
