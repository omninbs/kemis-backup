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
            var predicates = Class.forName("net.fabricmc.fabric.api.permission.v1.PermissionPredicates");
            var contextType = Class.forName("net.fabricmc.fabric.api.permission.v1.PermissionContext");
            var sourceKey = contextType.getField("COMMAND_SOURCE_STACK").get(null);
            var getSource = java.util.Arrays.stream(contextType.getMethods())
                    .filter(method -> method.getName().equals("get"))
                    .filter(method -> method.getParameterCount() == 1)
                    .filter(method -> method.getParameterTypes()[0].isInstance(sourceKey))
                    .findFirst().orElseThrow();
            java.util.function.Predicate<Object> adapted = context -> {
                try {
                    var source = (net.minecraft.commands.CommandSourceStack) getSource.invoke(context, sourceKey);
                    return source != null && requirement.test(source);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Could not read command source from permission context", e);
                }
            };
            @SuppressWarnings("unchecked")
            var wrapped = (java.util.function.Predicate<net.minecraft.commands.CommandSourceStack>)
                    predicates.getMethod("custom", java.util.function.Predicate.class, boolean.class)
                            .invoke(null, adapted, false);
            return wrapped;
        } catch (ClassNotFoundException | NoSuchMethodException e) {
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
        try {
            var permissions = Class.forName("net.minecraft.server.permissions.Permissions");
            var permission = switch (level) {
                case 1 -> permissions.getField("COMMANDS_MODERATOR").get(null);
                case 2 -> permissions.getField("COMMANDS_GAMEMASTER").get(null);
                case 3 -> permissions.getField("COMMANDS_ADMIN").get(null);
                default -> permissions.getField("COMMANDS_OWNER").get(null);
            };
            var permissionSet = source.getClass().getMethod("permissions").invoke(source);
            var hasPermission = java.util.Arrays.stream(permissionSet.getClass().getMethods())
                    .filter(method -> method.getName().equals("hasPermission"))
                    .filter(method -> method.getParameterCount() == 1)
                    .filter(method -> method.getParameterTypes()[0].isInstance(permission))
                    .findFirst().orElseThrow();
            return (boolean) hasPermission.invoke(permissionSet, permission);
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            try {
                var legacyMethod = java.util.Arrays.stream(source.getClass().getMethods())
                        .filter(method -> method.getParameterCount() == 1)
                        .filter(method -> method.getParameterTypes()[0] == int.class)
                        .filter(method -> method.getReturnType() == boolean.class)
                        .findFirst().orElseThrow();
                return (boolean) legacyMethod.invoke(source, level);
            } catch (ReflectiveOperationException legacyError) {
                throw new IllegalStateException("Could not evaluate command permission", legacyError);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not evaluate command permission", e);
        }
    }
}
