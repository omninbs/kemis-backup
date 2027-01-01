package com.kemis.backup.commands;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.kemis.backup.core.BackupFileName;
import com.kemis.backup.Utilities;
import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;
import com.kemis.backup.core.restore.RestoreHelper;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.concurrent.CompletableFuture;
import java.util.Objects;

/** Suggests available backups; returns the server-side wrapper 26.4.1 requires. */
public final class FileSuggestionProvider implements SuggestionProvider<CommandSourceStack> {
    private static final FileSuggestionProvider INSTANCE = new FileSuggestionProvider();
    private static final SuggestionProvider<CommandSourceStack> ADAPTED = adapt();

    public static SuggestionProvider<CommandSourceStack> Instance() { return ADAPTED; }

    @Override
    public CompletableFuture<Suggestions> getSuggestions(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        return suggest(ctx.getSource().getServer(), ctx.getSource().isPlayer(), builder);
    }

    private static CompletableFuture<Suggestions> suggest(MinecraftServer server, boolean sentByPlayer, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining();
        String prefix = remaining.startsWith("\"") ? remaining.substring(1) : remaining;
        var files = RestoreHelper.getAvailableBackups(server);

        for (SnapshotMetadata file : files) {
            String formatted = BackupFileName.selector(file.time().toLocalDate(), file.sequence(),
                    file.player(), file.comment(), file.path().getFileName().toString());
            String suggestion = "\"" + formatted + "\"";
            if (formatted.startsWith(prefix)) {
                if (sentByPlayer) builder.suggest(suggestion, new LiteralMessage("Backup by " + Objects.requireNonNullElse(file.player(), "server")));
                else builder.suggest(suggestion);
            }
        }

        if ("latest".startsWith(remaining) && !files.isEmpty()) {
            var latest = files.get(files.size() - 1);
            builder.suggest("latest", new LiteralMessage(
                    BackupFileName.selector(latest.time().toLocalDate(), latest.sequence(),
                            latest.player(), latest.comment(), latest.path().getFileName().toString())));
        }
        return builder.buildFuture();
    }

    private static SuggestionProvider<CommandSourceStack> adapt() {
        Class<?> customSuggestion;
        Class<?> serverOnly;
        try {
            customSuggestion = Class.forName("net.minecraft.commands.suggestions.CustomSuggestion");
            serverOnly = Class.forName("net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion");
        } catch (ClassNotFoundException e) {
            return INSTANCE; // pre-26.4
        }
        try {
            Object askServer = Class.forName("net.minecraft.commands.suggestions.AskServer").getField("INSTANCE").get(null);
            Object suggestion = Proxy.newProxyInstance(serverOnly.getClassLoader(), new Class<?>[]{serverOnly},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "generate" -> args.length == 3
                                ? suggestServer((MinecraftServer) args[0], (CommandContext<?>) args[1], (SuggestionsBuilder) args[2])
                                : suggestServer((CommandContext<?>) args[0], (SuggestionsBuilder) args[1]);
                        case "serializable" -> askServer;
                        case "toBrigadier" -> InvocationHandler.invokeDefault(proxy, method, args);
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "toString" -> "FileSuggestionProvider";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            Class<?> wrapper = Class.forName("net.minecraft.commands.suggestions.CustomSuggestion$BrigadierWrapper");
            return (SuggestionProvider<CommandSourceStack>) wrapper.getConstructor(customSuggestion).newInstance(suggestion);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not register Kemi file suggestions", e);
        }
    }

    private static CompletableFuture<Suggestions> suggestServer(CommandContext<?> ctx, SuggestionsBuilder builder) {
        try {
            Object source = ctx.getSource();
            MinecraftServer server = (MinecraftServer) source.getClass().getMethod("server").invoke(source);
            return suggestServer(server, ctx, builder);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not read Kemi suggestion context", e);
        }
    }

    private static CompletableFuture<Suggestions> suggestServer(MinecraftServer server, CommandContext<?> ctx, SuggestionsBuilder builder) {
        try {
            Object source = ctx.getSource();
            boolean sentByPlayer = source.getClass().getMethod("entity").invoke(source) instanceof ServerPlayer;
            return suggest(server, sentByPlayer, builder);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not read Kemi suggestion context", e);
        }
    }
}
