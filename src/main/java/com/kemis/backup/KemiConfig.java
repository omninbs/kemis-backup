package com.kemis.backup;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Persistent configuration model that owns defaults and value normalization. */
public class KemiConfig {
    public static final String DEFAULT_PATH = "kemis-backups/";
    public String path = DEFAULT_PATH;
    public int backupsToKeep = 5;
    public int compression = 4;
    public int permissionLevel = 4;
    public List<WhitelistedPlayer> playerWhitelist = new ArrayList<>();

    /** Finds the entry owned by a UUID, if it is whitelisted. */
    public Optional<WhitelistedPlayer> findWhitelisted(UUID uuid) {
        if (uuid == null) return Optional.empty();
        String id = uuid.toString();
        return playerWhitelist.stream().filter(player -> id.equals(player.uuid)).findFirst();
    }

    /** Returns whether the player UUID is explicitly whitelisted. */
    public boolean isWhitelisted(UUID uuid) { return findWhitelisted(uuid).isPresent(); }

    /** Describes the entry affected by a whitelist change. */
    public record WhitelistChange(boolean added, WhitelistedPlayer player) {}

    /** Adds a player or refreshes the saved name for an existing UUID. */
    public WhitelistChange whitelist(UUID uuid, String name) {
        Optional<WhitelistedPlayer> existing = findWhitelisted(uuid);
        if (existing.isPresent()) {
            existing.get().cacheName(name);
            return new WhitelistChange(false, existing.get());
        }
        if (uuid == null) return new WhitelistChange(false, null);
        WhitelistedPlayer added = new WhitelistedPlayer(uuid, name);
        playerWhitelist.add(added);
        return new WhitelistChange(true, added);
    }

    /** Updates the display cache for an already-whitelisted UUID. */
    public boolean cacheName(UUID uuid, String name) {
        return findWhitelisted(uuid).map(player -> player.cacheName(name)).orElse(false);
    }

    /** Removes a player by UUID and returns the removed entry. */
    public Optional<WhitelistedPlayer> unwhitelist(UUID uuid) {
        Optional<WhitelistedPlayer> existing = findWhitelisted(uuid);
        existing.ifPresent(playerWhitelist::remove);
        return existing;
    }

    /** Stores a UUID and an optional display-only name cache. */
    public static class WhitelistedPlayer {
        public String uuid;
        public String cachedName;

        public WhitelistedPlayer() {}

        public WhitelistedPlayer(UUID uuid, String cachedName) {
            this.uuid = uuid.toString();
            this.cachedName = normalizeName(cachedName);
        }

        private boolean cacheName(String name) {
            String normalized = normalizeName(name);
            if (normalized == null || normalized.equals(cachedName)) return false;
            cachedName = normalized;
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

        private static String normalizeName(String name) {
            return name == null || name.isBlank() ? null : name;
        }
    }

    /** Enforces configuration invariants and returns descriptions of repairs made. */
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
        if (compression < 0 || compression > 9) {
            compression = Math.max(0, Math.min(9, compression));
            notes.add("compression was out of range 0..9; reset to " + compression);
        }
        if (permissionLevel < 0 || permissionLevel > 4) {
            permissionLevel = 4;
            notes.add("permissionLevel was out of range 0..4; reset to 4 (most restrictive)");
        }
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
            player.cachedName = WhitelistedPlayer.normalizeName(player.cachedName);
            cleaned.add(player);
        }
        if (dropped > 0) notes.add("playerWhitelist dropped " + dropped + " invalid or duplicate entries");
        return cleaned;
    }
}
