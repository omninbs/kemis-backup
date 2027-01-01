package com.kemis.backup;

import net.minecraft.server.MinecraftServer;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/** Provides server paths, archive path validation, and filesystem operations shared by backup flows. */
public final class Utilities {
    private Utilities() {}
    /** Returns the server directory across Minecraft versions exposing Path or File. */
    public static Path getServerDirectory(MinecraftServer server) {
        Object directory = server.getServerDirectory();
        return directory instanceof Path path ? path : ((java.io.File) directory).toPath();
    }

    /** Returns the active world directory name used as the snapshot namespace. */
    public static String getLevelName(MinecraftServer server) {
        return getWorldFolder(server).getFileName().toString();
    }

    /** Returns the normalized root directory of the active world. */
    public static Path getWorldFolder(MinecraftServer server) {
        return server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
    }

    /** Deletes a directory tree and propagates the first filesystem failure. */
    public static void deleteDirectory(Path path) throws IOException {
        Files.walkFileTree(path, new java.nio.file.SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) throw exc;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    public static final long MAX_ARCHIVE_EXPANDED_BYTES = 64L * 1024 * 1024 * 1024;

    /**
     * Resolves an archive entry name against the extraction root, rejecting anything that would
     * escape it - relative traversal ({@code ../}), absolute paths and Windows drive paths.
     * Without this, a crafted backup archive could write anywhere the process can write.
     */
    private static String normalizeArchiveEntryName(String entryName) throws IOException {
        if (entryName == null || entryName.isBlank()) throw new IOException("Archive entry has an empty name");
        String portable = java.text.Normalizer.normalize(entryName.replace('\\', '/'), java.text.Normalizer.Form.NFC);
        if (portable.startsWith("/") || portable.matches("^[A-Za-z]:.*") || portable.indexOf('\0') >= 0) {
            throw new IOException("Blocked absolute archive entry: " + entryName);
        }
        Path normalized = Path.of(portable).normalize();
        if (normalized.isAbsolute() || normalized.startsWith("..")) throw new IOException("Blocked archive entry outside the restore directory: " + entryName);
        String result = normalized.toString().replace('\\', '/');
        if (result.isBlank() || result.equals(".")) throw new IOException("Archive entry resolves to the restore root: " + entryName);
        return result;
    }

    /** Registers an archive path and rejects duplicates and file-directory conflicts. */
    public static void registerArchiveEntry(java.util.NavigableMap<String, Boolean> entries, String entryName, boolean directory) throws IOException {
        String normalized = normalizeArchiveEntryName(entryName);
        String key = archiveEntryKey(normalized);
        if (entries.putIfAbsent(key, directory) != null) throw new IOException("Duplicate archive entry path: " + entryName);
        int separator = key.indexOf('/');
        while (separator >= 0) {
            if (Boolean.FALSE.equals(entries.get(key.substring(0, separator)))) throw new IOException("Archive entry is nested under a file: " + entryName);
            separator = key.indexOf('/', separator + 1);
        }
        String childPrefix = key + "/";
        String child = entries.ceilingKey(childPrefix);
        if (!directory && child != null && child.startsWith(childPrefix)) {
            throw new IOException("Archive file conflicts with an existing directory: " + entryName);
        }
    }

    private static String archiveEntryKey(String normalized) {
        return isCaseInsensitiveFileSystem() ? normalized.toLowerCase(java.util.Locale.ROOT) : normalized;
    }

    private static boolean isCaseInsensitiveFileSystem() {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        return java.io.File.separatorChar == '\\' || os.contains("mac");
    }

    /** Resolves a validated archive path while rejecting traversal and symlink escapes. */
    public static Path resolveArchiveEntry(Path root, String entryName) throws IOException {
        String portableName = normalizeArchiveEntryName(entryName);
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path resolved = normalizedRoot.resolve(portableName).normalize();
        if (!resolved.startsWith(normalizedRoot)) {
            throw new IOException("Blocked archive entry outside the restore directory: " + entryName);
        }
        Path current = normalizedRoot;
        for (Path part : normalizedRoot.relativize(resolved)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                throw new IOException("Blocked archive entry through symbolic link: " + entryName);
            }
        }
        return resolved;
    }

    /** Resolves and creates the configured snapshot root for a server session. */
    public static Path getBackupRootPath(MinecraftServer server) {
        return getBackupRootPath(KemiConfigStore.INSTANCE.get(), getServerDirectory(server));
    }

    /** Resolves and creates the configured snapshot root relative to the game directory. */
    private static Path getBackupRootPath(KemiConfig config, Path serverDir) {
        Path path = Path.of(config.path);
        Path basePath = path.isAbsolute() ? path.normalize() : findGameRoot(serverDir).resolve(path).normalize();
        try {
            Files.createDirectories(basePath);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("Could not create backup directory " + basePath, e);
        }
        return basePath;
    }

    /**
     * Walks up from a server directory to find the game root directory.
     * The game root is identified as the first parent that contains a "config" subdir.
     * Falls back to the immediate parent of the server directory if not found.
     */
    private static Path findGameRoot(Path start) {
        Path current = start.toAbsolutePath().normalize();
        for (int i = 0; i < 10; i++) {
            if (Files.isDirectory(current.resolve("config"))) return current;
            current = current.getParent();
            if (current == null) break;
        }
        // Fallback: parent of the world directory
        Path parent = start.toAbsolutePath().normalize().getParent();
        return parent != null ? parent : start.toAbsolutePath().normalize();
    }

}