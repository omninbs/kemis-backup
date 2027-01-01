package com.kemis.backup;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Persistent configuration model for Kemi; owns its defaults and invariants. */
public class KemiConfig {
    public static final String DEFAULT_PATH = "kemis-backups/";
    public String path = DEFAULT_PATH;
    public List<String> fileBlacklist = new ArrayList<>();
    public int backupsToKeep = 5;
    public long maxAge = 0;
    public long maxSize = 0;
    public int compression = 4;
    public int permissionLevel = 4;
    public List<WhitelistedPlayer> playerWhitelist = new ArrayList<>();

    /** Returns whether the player UUID is explicitly whitelisted. */
    public boolean isWhitelisted(UUID uuid) {
        return uuid != null && playerWhitelist.stream().anyMatch(player -> uuid.toString().equals(player.uuid));
    }

    /** Adds a player or refreshes the saved name for an existing UUID. */
    public boolean whitelist(UUID uuid, String name) {
        if (uuid == null) return false;
        for (int i = 0; i < playerWhitelist.size(); i++) {
            WhitelistedPlayer player = playerWhitelist.get(i);
            if (!uuid.toString().equals(player.uuid)) continue;
            player.cacheName(name);
            return false;
        }
        playerWhitelist.add(new WhitelistedPlayer(uuid, name));
        return true;
    }

    /** Updates the display cache for an already-whitelisted UUID. */
    public boolean cacheName(UUID uuid, String name) {
        if (uuid == null || name == null || name.isBlank()) return false;
        for (WhitelistedPlayer player : playerWhitelist) {
            if (uuid.toString().equals(player.uuid)) return player.cacheName(name);
        }
        return false;
    }

    /** Removes a player by UUID. */
    public boolean unwhitelist(UUID uuid) {
        return uuid != null && playerWhitelist.removeIf(player -> uuid.toString().equals(player.uuid));
    }

    /** Stores the authoritative UUID and an optional cached name for display only. */
    public static class WhitelistedPlayer {
        public String uuid;
        public String cachedName;

        public WhitelistedPlayer() {}

        public WhitelistedPlayer(UUID uuid, String cachedName) {
            this.uuid = uuid.toString();
            this.cachedName = cachedName == null || cachedName.isBlank() ? null : cachedName;
        }

        private boolean cacheName(String name) {
            if (name == null || name.isBlank() || name.equals(cachedName)) return false;
            cachedName = name;
            return true;
        }

        public String displayName() {
            return cachedName == null || cachedName.isBlank() ? "?" : cachedName;
        }

        public String label() {
            return displayName() + " (" + uuid + ")";
        }

        public MutableComponent component() {
            return Component.literal(displayName())
                    .append(Component.literal(" (" + uuid + ")").withStyle(ChatFormatting.GRAY));
        }
    }

    /** Enforces the configuration invariants, repairing invalid values and describing each repair. */
    public List<String> normalize() {
        List<String> notes = new ArrayList<>();
        if (path == null || path.isBlank()) {
            path = DEFAULT_PATH;
            notes.add("path was empty; reset to default");
        }
        if (backupsToKeep < 0) {
            backupsToKeep = 0;
            notes.add("backupsToKeep was negative; disabled");
        }
        if (maxAge < 0) {
            maxAge = 0;
            notes.add("maxAge was negative; disabled");
        }
        if (maxSize < 0) {
            maxSize = 0;
            notes.add("maxSize was negative; disabled");
        }
        if (compression < 0 || compression > 9) {
            compression = Math.max(0, Math.min(9, compression));
            notes.add("compression was out of range 0..9; reset to " + compression);
        }
        if (permissionLevel < 0 || permissionLevel > 4) {
            permissionLevel = 4;
            notes.add("permissionLevel was out of range 0..4; reset to 4 (most restrictive)");
        }
        fileBlacklist = cleanList(fileBlacklist, "fileBlacklist", notes);
        if (playerWhitelist == null) {
            playerWhitelist = new ArrayList<>();
            notes.add("playerWhitelist was missing; reset to empty");
        } else {
            playerWhitelist = cleanWhitelist(playerWhitelist, notes);
        }
        return notes;
    }

    private static List<WhitelistedPlayer> cleanWhitelist(List<WhitelistedPlayer> values, List<String> notes) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<WhitelistedPlayer> cleaned = new ArrayList<>(values.size());
        int dropped = 0;
        for (WhitelistedPlayer player : values) {
            if (player == null || player.uuid == null) {
                dropped++;
                continue;
            }
            try {
                player.uuid = UUID.fromString(player.uuid.trim()).toString();
            } catch (IllegalArgumentException e) {
                dropped++;
                continue;
            }
            if (!seen.add(player.uuid)) {
                dropped++;
                continue;
            }
            player.cachedName = player.cachedName == null || player.cachedName.isBlank() ? null : player.cachedName;
            cleaned.add(player);
        }
        if (dropped > 0) notes.add("playerWhitelist dropped " + dropped + " invalid or duplicate entries");
        return cleaned;
    }

    private static List<String> cleanList(List<String> values, String name, List<String> notes) {
        if (values == null) {
            notes.add(name + " was missing; reset to empty");
            return new ArrayList<>();
        }
        List<String> cleaned = new ArrayList<>(values.size());
        for (String value : values) {
            if (value != null) cleaned.add(value);
        }
        if (cleaned.size() != values.size()) {
            notes.add(name + " contained null entries; removed");
            return cleaned;
        }
        return values;
    }

}
