package com.kemis.backup;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.message.MessageFactory;
import org.apache.logging.log4j.message.ParameterizedMessageFactory;
import org.apache.logging.log4j.util.StackLocatorUtil;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Sends prefixed server logs and colored command feedback through one status model. */
public class KemiLogger {
    /** Maps one operation status to its server log level and chat color. */
    public enum Status {
        INFO(Level.INFO, ChatFormatting.WHITE),
        SUCCESS(Level.INFO, ChatFormatting.GREEN),
        WARNING(Level.WARN, ChatFormatting.YELLOW),
        DENIED(Level.WARN, ChatFormatting.RED),
        ERROR(Level.ERROR, ChatFormatting.RED);

        private final Level level;
        private final ChatFormatting color;

        Status(Level level, ChatFormatting color) {
            this.level = level;
            this.color = color;
        }
    }

    private final MessageFactory messageFactory;
    private final Logger logger;
    private final String prefix = "[" + KemiBackup.MOD_NAME + "] ";

    public KemiLogger() {
        this.messageFactory = ParameterizedMessageFactory.INSTANCE;
        this.logger = LogManager.getLogger(StackLocatorUtil.getCallerClass(2), messageFactory);
    }

    private void log(Level level, String msg, Object... data) {
        logger.log(level, prefix + msg, data);
    }

    public void info(String msg, Object... data) { log(Level.INFO, msg, data); }
    public void warn(String msg, Object... data) { log(Level.WARN, msg, data); }
    public void error(String msg, Object... data) { log(Level.ERROR, msg, data); }

    public void error(String message, Throwable throwable) {
        logger.error(prefix + message, throwable);
    }

    public void sendInfo(CommandSourceStack source, String msg, Object... args) {
        sendStatus(source, Status.INFO, msg, args);
    }

    public void sendInfo(CommandSourceStack source, MutableComponent message) {
        sendComponent(source, Status.INFO, message);
    }

    public void sendSuccess(CommandSourceStack source, String msg, Object... args) {
        sendStatus(source, Status.SUCCESS, msg, args);
    }

    public void sendSuccess(CommandSourceStack source, MutableComponent message) {
        sendComponent(source, Status.SUCCESS, message);
    }

    private void sendComponent(CommandSourceStack source, Status status, MutableComponent message) {
        if (source != null && source.isPlayer()) {
            MutableComponent text = decorate(message.copy(), status);
            if (status == Status.ERROR) source.sendFailure(text);
            else source.sendSuccess(() -> text, false);
        } else {
            log(status.level, message.getString());
        }
    }

    /** Sends a header followed by one component per line, or the default empty list text. */
    public void sendList(CommandSourceStack source, String header, List<? extends Component> entries) {
        sendList(source, header, entries, header + "\n(none)");
    }

    /** Sends a header followed by one component per line, or the supplied empty text. */
    public void sendList(CommandSourceStack source, String header, List<? extends Component> entries, String emptyText) {
        if (entries.isEmpty()) {
            sendInfo(source, emptyText);
            return;
        }
        MutableComponent message = Component.literal(header);
        for (Component entry : entries) message.append("\n").append(entry);
        sendInfo(source, message);
    }

    /** Broadcasts status feedback to every player and records the same message in the log. */
    public void broadcast(MinecraftServer server, Status status, String message) {
        MutableComponent text = decorate(Component.literal(message), status);
        server.getPlayerList().broadcastSystemMessage(text, false);
        log(status.level, message);
    }

    public void sendWarning(CommandSourceStack source, String msg, Object... args) {
        sendStatus(source, Status.WARNING, msg, args);
    }

    public void sendDenied(CommandSourceStack source, String msg, Object... args) {
        sendStatus(source, Status.DENIED, msg, args);
    }

    public void sendError(CommandSourceStack source, String msg, Object... args) {
        sendStatus(source, Status.ERROR, msg, args);
    }

    /** Sends formatted feedback to a command source, using server logs for non-player sources. */
    private void sendStatus(CommandSourceStack source, Status status, String msg, Object... args) {
        sendComponent(source, status, Component.literal(messageFactory.newMessage(msg, args).getFormattedMessage()));
    }

    private MutableComponent decorate(MutableComponent message, Status status) {
        return Component.literal(prefix).withStyle(ChatFormatting.GRAY)
                .append(message.withStyle(status.color));
    }
}