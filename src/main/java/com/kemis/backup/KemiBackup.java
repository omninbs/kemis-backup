package com.kemis.backup;

import com.kemis.backup.commands.create.StartBackupCommand;
import com.kemis.backup.commands.manage.DeleteCommand;
import com.kemis.backup.commands.manage.ListBackupsCommand;
import com.kemis.backup.commands.manage.WhitelistCommand;
import com.kemis.backup.commands.restore.RestoreBackupCommand;
import com.kemis.backup.core.restore.PendingRestoreFailure;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class KemiBackup implements ModInitializer {
    public static final String MOD_ID = "kemis_backup";
    public static final String MOD_NAME = "Kemi's Backup";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        KemiConfigStore.INSTANCE.load();

        // Lifecycle events
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            Globals.INSTANCE.resetQueueExecutor();
            LOGGER.info("[{}] SERVER_STARTING — executor reset", MOD_NAME);
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            Globals.INSTANCE.shutdownQueueExecutor();
            LOGGER.info("[{}] SERVER_STOPPED — backup queue closed", MOD_NAME);
        });

        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var player = handler.player;
            PendingRestoreFailure.reportTo(server, player);
            var cfg = KemiConfigStore.INSTANCE.get();
            if (cfg.cacheName(player.getUUID(), player.getScoreboardName())) KemiConfigStore.INSTANCE.save();
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(net.minecraft.commands.Commands.literal("backup")
                        .requires(commandRequirement(this::canRunKemiCommand))
                        .then(StartBackupCommand.register())
                        .then(WhitelistCommand.register())
                        .then(RestoreBackupCommand.register())
                        .then(ListBackupsCommand.register())
                        .then(DeleteCommand.register())
                )
        );

        LOGGER.info("{} loaded.", MOD_NAME);
    }

    private java.util.function.Predicate<net.minecraft.commands.CommandSourceStack> commandRequirement(
            java.util.function.Predicate<net.minecraft.commands.CommandSourceStack> requirement) {
        try {
            // 26.4.1's command API rejects plain lambda requirements and only accepts vanilla
            // PermissionProviderCheck or PermissionPredicates results. custom() exists only since 26.4.1.
            var custom = net.fabricmc.fabric.api.permission.v1.PermissionPredicates.class
                    .getMethod("custom", java.util.function.Predicate.class, boolean.class);
            java.util.function.Predicate<net.fabricmc.fabric.api.permission.v1.PermissionContext> adapted = context -> {
                var source = context.get(net.fabricmc.fabric.api.permission.v1.PermissionContext.COMMAND_SOURCE_STACK);
                return source != null && requirement.test(source);
            };
            @SuppressWarnings("unchecked")
            var wrapped = (java.util.function.Predicate<net.minecraft.commands.CommandSourceStack>)
                    custom.invoke(null, adapted, false);
            return wrapped;
        } catch (NoSuchMethodException e) {
            return requirement;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not adapt the /backup command requirement", e);
        }
    }

    private boolean canRunKemiCommand(net.minecraft.commands.CommandSourceStack ctx) {
        try {
            var cfg = KemiConfigStore.INSTANCE.get();
            return canPlayerRunCommand(cfg.permissionLevel, ctx)
                    || ctx.isPlayer() && cfg.isWhitelisted(ctx.getPlayer().getUUID());
        } catch (Exception e) {
            // Fail closed: a broken config must never expose /backup restore or
            // /backup delete to every player.
            LOGGER.warn("Could not evaluate /backup permission, denying access", e);
            return false;
        }
    }

    private boolean canPlayerRunCommand(int level, net.minecraft.commands.CommandSourceStack source) {
        if (level == 0) return true;
        // Permissions.COMMANDS_* + hasPermission() is what Commands.LEVEL_* checked before 26.4
        // and what CommandPermissionLevels.LEVEL_* checks since; the constants moved, the model did not.
        var required = switch (level) {
            case 1 -> net.minecraft.server.permissions.Permissions.COMMANDS_MODERATOR;
            case 2 -> net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER;
            case 3 -> net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN;
            default -> net.minecraft.server.permissions.Permissions.COMMANDS_OWNER;
        };
        return source.permissions().hasPermission(required);
    }
}
