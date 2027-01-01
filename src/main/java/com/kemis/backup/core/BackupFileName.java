package com.kemis.backup.core;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Defines the fixed, non-configurable naming contract for backup files. */
public final class BackupFileName {
    public static final String SNAPSHOT_EXTENSION = ".snapshot.json";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final Pattern CURRENT = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})-(\\d{2,})(?:_@([^#]+?))?(?:_#(.+))?$");

    private BackupFileName() {}

    public record Parts(LocalDate date, int sequence, String player, String comment) {}

    public static String format(LocalDate date, int sequence, String player, String comment) {
        StringBuilder name = new StringBuilder(datePart(date, sequence));
        String cleanPlayer = normalize(player);
        String cleanComment = normalize(comment);
        if (cleanPlayer != null) name.append("_@").append(cleanPlayer);
        if (cleanComment != null) name.append("_#").append(cleanComment);
        return name.toString();
    }

    public static String selector(LocalDate date, int sequence, String player, String comment, String filename) {
        if (filename.endsWith(SNAPSHOT_EXTENSION)) {
            return filename.substring(0, filename.length() - SNAPSHOT_EXTENSION.length());
        }
        return format(date, sequence, player, comment);
    }

    public static Component component(LocalDate date, int sequence, String player, String comment) {
        MutableComponent name = Component.literal(datePart(date, sequence)).withStyle(ChatFormatting.GRAY);
        if (player != null && !player.isBlank()) {
            name.append(Component.literal("_").withStyle(ChatFormatting.GRAY));
            name.append(Component.literal("@" + sanitize(player)).withStyle(ChatFormatting.AQUA));
        }
        if (comment != null && !comment.isBlank()) {
            name.append(Component.literal("_").withStyle(ChatFormatting.GRAY));
            name.append(Component.literal("#" + sanitize(comment)).withStyle(ChatFormatting.GOLD));
        }
        return name;
    }

    public static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = sanitize(value);
        return normalized.isBlank() ? null : normalized;
    }

    public static String datePart(LocalDate date, int sequence) {
        return DATE.format(date) + "-" + String.format(Locale.ROOT, "%02d", sequence);
    }

    public static String snapshot(LocalDate date, int sequence, String player, String comment) {
        return format(date, sequence, player, comment) + SNAPSHOT_EXTENSION;
    }

    public static Parts parse(String name) {
        Matcher matcher = CURRENT.matcher(name);
        if (!matcher.matches()) return null;
        try {
            return new Parts(LocalDate.parse(matcher.group(1), DATE), Integer.parseInt(matcher.group(2)),
                    matcher.group(3), matcher.group(4));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static Parts parseSnapshot(String filename) {
        if (!filename.endsWith(SNAPSHOT_EXTENSION)) return null;
        return parse(filename.substring(0, filename.length() - SNAPSHOT_EXTENSION.length()));
    }

    private static String sanitize(String value) {
        return value.replaceAll("[\\\\/:*?\"<>|#@]", "").strip().replaceAll("\\s+", "_");
    }
}
