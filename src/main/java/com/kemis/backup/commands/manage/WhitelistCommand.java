package com.kemis.backup.commands.manage;

import com.kemis.backup.KemiConfig;
import com.kemis.backup.KemiConfigStore;
import com.kemis.backup.KemiLogger;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.UUID;

public class WhitelistCommand {
    private final static KemiLogger log = new KemiLogger();
    private final static KemiConfigStore config = KemiConfigStore.INSTANCE;

    public static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("whitelist")
                .then(Commands.literal("add")
                        .then(Commands.argument("uuid", argument(UuidArgument.class, "uuid"))
                                .executes(ctx -> {
                                    CommandSourceStack source = ctx.getSource();
                                    UUID uuid = UuidArgument.getUuid(ctx, "uuid");
                                    String cachedName = cachedName(source.getServer(), uuid);
                                    return executeAdd(source, uuid, cachedName);
                                }))
                        .then(Commands.argument("player", argument(EntityArgument.class, "player"))
                                .executes(ctx -> {
                                    ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
                                    return executeAdd(ctx.getSource(), player.getUUID(), player.getScoreboardName());
                                })))
                .then(Commands.literal("remove")
                        .then(Commands.argument("uuid", argument(UuidArgument.class, "uuid"))
                                .executes(ctx -> {
                                    CommandSourceStack source = ctx.getSource();
                                    UUID uuid = UuidArgument.getUuid(ctx, "uuid");
                                    String cachedName = cachedName(source.getServer(), uuid);
                                    return executeRemove(source, uuid, cachedName);
                                }))
                        .then(Commands.argument("player", argument(EntityArgument.class, "player"))
                                .executes(ctx -> {
                                    ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
                                    return executeRemove(ctx.getSource(), player.getUUID(), player.getScoreboardName());
                                })))
                .then(Commands.literal("list")
                        .executes(ctx -> executeList(ctx.getSource())))
                .executes(ctx -> help(ctx.getSource()));
    }

    @SuppressWarnings("unchecked")
    private static <T> ArgumentType<T> argument(Class<?> owner, String factory) {
        try {
            return (ArgumentType<T>) owner.getMethod(factory).invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not create " + factory + " command argument", e);
        }
    }

    private static String cachedName(net.minecraft.server.MinecraftServer server, UUID uuid) {
        try {
            Object services = server.getClass().getMethod("services").invoke(server);
            Object cache = services.getClass().getMethod("nameToIdCache").invoke(services);
            Object nameAndId = cache.getClass().getMethod("get", UUID.class).invoke(cache, uuid);
            if (!(nameAndId instanceof java.util.Optional<?> value)) return null;
            Object entry = value.orElse(null);
            return entry == null ? null : (String) entry.getClass().getMethod("name").invoke(entry);
        } catch (NoSuchMethodException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not read cached player name", e);
        }
    }

    private static int help(CommandSourceStack s) {
        log.sendInfo(s, "Commands: add <player|uuid>, remove <player|uuid>, list");
        return 1;
    }

    private static int executeList(CommandSourceStack s) {
        var entries = config.get().playerWhitelist;
        MutableComponent message = Component.literal("Whitelisted players:");
        if (entries.isEmpty()) {
            message.append("\n(none)");
        } else {
            for (int i = 0; i < entries.size(); i++) {
                message.append("\n").append(entries.get(i).component()).append(",");
            }
        }
        log.sendInfo(s, message);
        return 1;
    }

    private static int executeAdd(CommandSourceStack source, UUID uuid, String playerName) {
        KemiConfig cfg = config.get();
        boolean added = cfg.whitelist(uuid, playerName);
        KemiConfig.WhitelistedPlayer entry = cfg.playerWhitelist.stream()
                .filter(player -> uuid.toString().equals(player.uuid)).findFirst().orElseThrow();
        config.save();
        if (!added) {
            log.sendInfo(source, "{} is already whitelisted.", entry.label());
            return 1;
        }
        refreshCommands(source, uuid);
        log.sendSuccess(source, Component.literal("Added ").append(entry.component())
                .append(" to whitelist."));
        return 1;
    }

    private static int executeRemove(CommandSourceStack source, UUID uuid, String playerName) {
        KemiConfig cfg = config.get();
        KemiConfig.WhitelistedPlayer removed = cfg.playerWhitelist.stream()
                .filter(player -> uuid.toString().equals(player.uuid)).findFirst()
                .orElseGet(() -> new KemiConfig.WhitelistedPlayer(uuid, playerName));
        String label = removed.label();
        if (!cfg.unwhitelist(uuid)) {
            log.sendInfo(source, "{} was not whitelisted.", label);
            return 1;
        }
        config.save();
        refreshCommands(source, uuid);
        log.sendSuccess(source, Component.literal("Removed ").append(removed.component())
                .append(" from whitelist."));
        return 1;
    }

    private static void refreshCommands(CommandSourceStack source, UUID uuid) {
        ServerPlayer player = source.getServer().getPlayerList().getPlayer(uuid);
        if (player != null) source.getServer().getCommands().sendCommands(player);
    }
}
