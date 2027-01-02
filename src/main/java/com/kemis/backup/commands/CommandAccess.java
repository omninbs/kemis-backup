package com.kemis.backup.commands;

import com.kemis.backup.KemiBackup;
import com.kemis.backup.KemiConfigStore;
import net.minecraft.commands.CommandSourceStack;

import java.util.function.Predicate;

/** Owns the /backup access rule across supported Minecraft permission APIs. */
public final class CommandAccess {
    private CommandAccess() {}

    /** Returns the server command requirement for the /backup tree. */
    public static Predicate<CommandSourceStack> requirement() {
        Predicate<CommandSourceStack> check = CommandAccess::canRun;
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
                    var source = (CommandSourceStack) getSource.invoke(context, sourceKey);
                    return source != null && check.test(source);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Could not read command source from permission context", e);
                }
            };
            @SuppressWarnings("unchecked")
            var wrapped = (Predicate<CommandSourceStack>)
                    predicates.getMethod("custom", Predicate.class, boolean.class)
                            .invoke(null, adapted, false);
            return wrapped;
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            return check;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not adapt the /backup command requirement", e);
        }
    }

    private static boolean canRun(CommandSourceStack ctx) {
        try {
            var player = ctx.isPlayer() ? ctx.getPlayer() : null;
//? if >=1.21.9 {
            if (player != null && ctx.getServer().isSingleplayerOwner(
                    new net.minecraft.server.players.NameAndId(player.getUUID(), player.getScoreboardName()))) {
                return true;
            }
//?} else {
            /*if (player != null && ctx.getServer().isSingleplayerOwner(
                    new com.mojang.authlib.GameProfile(player.getUUID(), player.getScoreboardName()))) {
                return true;
            }
            *///?}
            var cfg = KemiConfigStore.INSTANCE.get();
            return canPlayerRun(cfg.permissionLevel, ctx)
                    || player != null && cfg.isWhitelisted(player.getUUID());
        } catch (Exception e) {
            // Fail closed: a broken config must never expose /backup restore or
            // /backup delete to every player.
            KemiBackup.LOGGER.warn("Could not evaluate /backup permission, denying access", e);
            return false;
        }
    }

    private static boolean canPlayerRun(int level, CommandSourceStack source) {
        if (level == 0) return true;
//? if >=1.21.11 {
        var permission = switch (level) {
            case 1 -> net.minecraft.server.permissions.Permissions.COMMANDS_MODERATOR;
            case 2 -> net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER;
            case 3 -> net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN;
            default -> net.minecraft.server.permissions.Permissions.COMMANDS_OWNER;
        };
        return source.permissions().hasPermission(permission);
//?} else {
        /*return source.hasPermission(level);
        *///?}
    }
}
