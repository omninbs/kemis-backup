package com.kemis.backup;

import blue.endless.jankson.Jankson;
import blue.endless.jankson.JsonElement;
import blue.endless.jankson.JsonGrammar;
import blue.endless.jankson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Loads and saves Kemi's Backup configuration without a UI dependency. */
public class KemiConfigStore {
    public static final KemiConfigStore INSTANCE = new KemiConfigStore();
    private static final String CONFIG_FILE = "kemis-backup.json5";
    private static final Jankson JANKSON = Jankson.builder().build();

    private Path configFile;
    private KemiConfig config = new KemiConfig();

    private KemiConfigStore() {}

    public synchronized void load() {
        Path configDir = FabricLoader.getInstance().getConfigDir();
        configFile = configDir.resolve(CONFIG_FILE);
        boolean writeConfig = !Files.exists(configFile);
        try {
            Files.createDirectories(configDir);
            if (Files.exists(configFile)) {
                JsonObject root = JANKSON.load(configFile.toFile());
                KemiConfig loaded = JANKSON.fromJson(root, KemiConfig.class);
                config = loaded != null ? loaded : new KemiConfig();
            } else {
                config = new KemiConfig();
                writeConfig = true;
            }
        } catch (Exception e) {
            KemiBackup.LOGGER.warn("Could not load config {}; using defaults", configFile, e);
            config = new KemiConfig();
            writeConfig = false;
        }
        List<String> notes = config.normalize();
        report(notes);
        if (!notes.isEmpty()) writeConfig = true;
        if (writeConfig) save();
    }

    public KemiConfig get() { return config; }

    public synchronized void save() {
        if (config == null) config = new KemiConfig();
        config.normalize();
        if (configFile == null) configFile = FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE);
        try {
            Files.createDirectories(configFile.getParent());
            JsonObject json = (JsonObject) JANKSON.toJson(config);
            addComments(json);
            Path tmp = configFile.resolveSibling(CONFIG_FILE + ".tmp");
            Files.writeString(tmp, json.toJson(JsonGrammar.JSON5, 0));
            try {
                Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            KemiBackup.LOGGER.error("Could not save config {}", configFile, e);
        }
    }

    private static void addComments(JsonObject json) {
        putComment(json, "path", "Backup storage directory; relative paths resolve from the game directory.");
        putComment(json, "fileBlacklist", "File names or relative paths to skip; session.lock is always skipped.");
        putComment(json, "backupsToKeep", "Maximum snapshots to retain; 0 disables the count limit.");
        putComment(json, "maxAge", "Delete snapshots older than this many seconds; 0 disables the age limit.");
        putComment(json, "maxSize", "Per-world object storage limit in KB; 0 disables.");
        putComment(json, "compression", "GZIP compression level for new objects: 0 fastest, 9 smallest.");
        putComment(json, "permissionLevel", "Minimum vanilla permission level for /backup commands: 0 to 4.");
        putComment(json, "playerWhitelist", "Whitelisted UUIDs and optional cached names for display.");
    }

    private static void putComment(JsonObject json, String key, String comment) {
        JsonElement value = json.get(key);
        if (value != null) json.put(key, value, comment);
    }

    private static void report(Iterable<String> notes) {
        for (String note : notes) KemiBackup.LOGGER.warn("Config: {}", note);
    }
}
