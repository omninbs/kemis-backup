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
    private static final Pattern CURRENT = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})-(\\d{2,})(?:\\+([^+]*))?(?:\\+([^+]+))?$");

    private BackupFileName() {}

    /** Holds the parsed identity encoded by a snapshot filename. */
    public record Parts(LocalDate date, int sequence, String player, String comment) {
        /** Returns the styled name used by management commands. */
        public Component component() { return BackupFileName.component(date, sequence, player, comment); }
    }

    /** Formats a snapshot identity without the manifest extension. */
    public static String format(LocalDate date, int sequence, String player, String comment) {
        StringBuilder name = new StringBuilder(datePart(date, sequence));
        String cleanPlayer = normalize(player);
        String cleanComment = normalize(comment);
        if (cleanPlayer != null) name.append("+").append(cleanPlayer);
        if (cleanComment != null) name.append(cleanPlayer == null ? "++" : "+").append(cleanComment);
        return name.toString();
    }


    /** Returns the selector encoded by a manifest filename. */
    public static String selector(String filename) {
        return filename.endsWith(SNAPSHOT_EXTENSION)
                ? filename.substring(0, filename.length() - SNAPSHOT_EXTENSION.length())
                : filename;
    }

    /** Returns the styled name using the same normalized text as the filename. */
    public static Component component(LocalDate date, int sequence, String player, String comment) {
        MutableComponent name = Component.literal(datePart(date, sequence)).withStyle(ChatFormatting.GRAY);
        String cleanPlayer = normalize(player);
        String cleanComment = normalize(comment);
        if (cleanPlayer != null) {
            name.append(Component.literal("+").withStyle(ChatFormatting.GRAY));
            name.append(Component.literal(cleanPlayer).withStyle(ChatFormatting.AQUA));
        }
        if (cleanComment != null) {
            name.append(Component.literal(cleanPlayer == null ? "++" : "+").withStyle(ChatFormatting.GRAY));
            name.append(Component.literal(cleanComment).withStyle(ChatFormatting.GOLD));
        }
        return name;
    }

    /** Normalizes optional user text for safe and stable filename storage. */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = sanitize(value);
        return normalized.isBlank() ? null : normalized;
    }

    /** Formats the date and sequence portion shared by every snapshot name. */
    public static String datePart(LocalDate date, int sequence) {
        return DATE.format(date) + "-" + String.format(Locale.ROOT, "%02d", sequence);
    }

    /** Returns the complete manifest filename for a snapshot identity. */
    public static String snapshot(LocalDate date, int sequence, String player, String comment) {
        return format(date, sequence, player, comment) + SNAPSHOT_EXTENSION;
    }

    /** Parses a selector and returns null when it does not follow the naming contract. */
    public static Parts parse(String name) {
        Matcher matcher = CURRENT.matcher(name);
        if (!matcher.matches()) return null;
        try {
            return new Parts(LocalDate.parse(matcher.group(1), DATE), Integer.parseInt(matcher.group(2)),
                    normalize(matcher.group(3)), normalize(matcher.group(4)));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Parses a manifest filename and returns null for other files. */
    public static Parts parseSnapshot(String filename) {
        if (!filename.endsWith(SNAPSHOT_EXTENSION)) return null;
        return parse(filename.substring(0, filename.length() - SNAPSHOT_EXTENSION.length()));
    }

    private static String sanitize(String value) {
        return value.replaceAll("[\\\\/:*?\"<>|#@+]", "").strip().replaceAll("\\s+", "_");
    }
}
