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
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public class WhitelistCommand {
    private static final KemiLogger log = new KemiLogger();
    private static final KemiConfigStore config = KemiConfigStore.INSTANCE;

    public static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("whitelist")
                .then(Commands.literal("add")
                        .then(Commands.argument("uuid", uuidArgument())
                                .executes(ctx -> {
                                    CommandSourceStack source = ctx.getSource();
                                    UUID uuid = UuidArgument.getUuid(ctx, "uuid");
                                    String cachedName = cachedName(source.getServer(), uuid);
                                    return executeAdd(source, uuid, cachedName);
                                }))
                        .then(Commands.argument("player", playerArgument())
                                .executes(ctx -> {
                                    ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
                                    return executeAdd(ctx.getSource(), player.getUUID(), player.getScoreboardName());
                                })))
                .then(Commands.literal("remove")
                        .then(Commands.argument("uuid", uuidArgument())
                                .executes(ctx -> {
                                    CommandSourceStack source = ctx.getSource();
                                    UUID uuid = UuidArgument.getUuid(ctx, "uuid");
                                    String cachedName = cachedName(source.getServer(), uuid);
                                    return executeRemove(source, uuid, cachedName);
                                }))
                        .then(Commands.argument("player", playerArgument())
                                .executes(ctx -> {
                                    ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
                                    return executeRemove(ctx.getSource(), player.getUUID(), player.getScoreboardName());
                                })))
                .then(Commands.literal("list")
                        .executes(ctx -> executeList(ctx.getSource())))
                .executes(ctx -> executeList(ctx.getSource()));
    }

    private static ArgumentType<UUID> uuidArgument() {
//? if >=26.1 {
        return argument(UuidArgument.class, "uuid");
//?} else {
        /*return UuidArgument.uuid();
        *///?}
    }

    private static ArgumentType<?> playerArgument() {
//? if >=26.1 {
        return argument(EntityArgument.class, "player");
//?} else {
        /*return EntityArgument.player();
        *///?}
    }

//? if >=26.1 {
    @SuppressWarnings("unchecked")
    private static <T> ArgumentType<T> argument(Class<?> owner, String factory) {
        try {
            return (ArgumentType<T>) owner.getMethod(factory).invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not create " + factory + " command argument", e);
        }
    }
//?}

    private static String cachedName(net.minecraft.server.MinecraftServer server, UUID uuid) {
//? if >=1.21.9 {
        var entry = server.services().nameToIdCache().get(uuid).orElse(null);
        return entry == null ? null : entry.name();
//?} else {
        /*var profile = server.getProfileCache().get(uuid).orElse(null);
        return profile == null ? null : profile.getName();
        *///?}
    }

    private static int executeList(CommandSourceStack s) {
        var entries = config.get().playerWhitelist;
        log.sendList(s, "Whitelisted players:",
                entries.stream().map(WhitelistCommand::format).toList());
        return 1;
    }

    private static MutableComponent format(KemiConfig.WhitelistedPlayer player) {
        return Component.literal(player.displayName())
                .append(Component.literal(" (" + player.uuid + ")").withStyle(ChatFormatting.GRAY));
    }

    private static int executeAdd(CommandSourceStack source, UUID uuid, String playerName) {
        KemiConfig cfg = config.get();
        KemiConfig.WhitelistChange change = cfg.whitelist(uuid, playerName);
        KemiConfig.WhitelistedPlayer entry = change.player();
        config.save();
        if (!change.added()) {
            log.sendInfo(source, "{} is already whitelisted.", entry.label());
            return 1;
        }
        refreshCommands(source, uuid);
        log.sendSuccess(source, Component.literal("Added ").append(format(entry))
                .append(" to whitelist."));
        return 1;
    }

    private static int executeRemove(CommandSourceStack source, UUID uuid, String playerName) {
        KemiConfig cfg = config.get();
        var removed = cfg.unwhitelist(uuid);
        if (removed.isEmpty()) {
            String label = new KemiConfig.WhitelistedPlayer(uuid, playerName).label();
            log.sendInfo(source, "{} was not whitelisted.", label);
            return 1;
        }
        config.save();
        refreshCommands(source, uuid);
        log.sendSuccess(source, Component.literal("Removed ").append(format(removed.get()))
                .append(" from whitelist."));
        return 1;
    }

    private static void refreshCommands(CommandSourceStack source, UUID uuid) {
        ServerPlayer player = source.getServer().getPlayerList().getPlayer(uuid);
        if (player != null) source.getServer().getCommands().sendCommands(player);
    }
}
