package com.kemis.backup.core.store;

import blue.endless.jankson.Jankson;
import blue.endless.jankson.JsonElement;
import blue.endless.jankson.JsonObject;
import com.kemis.backup.AtomicFiles;
import com.kemis.backup.KemiBackup;
import com.kemis.backup.core.BackupFileName;
import com.kemis.backup.Utilities;
import net.minecraft.network.chat.Component;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Stores immutable file objects and atomically published snapshot manifests. */
public final class SnapshotStore {
    private static final Jankson JSON = Jankson.builder().build();
    private static final int BUFFER_SIZE = 128 * 1024;

    private SnapshotStore() {}

    /** Identifies one world-relative file by its content-addressed object. */
    public record FileEntry(String path, String objectId) {}

    /** Identifies a published snapshot by its manifest path and filename metadata. */
    public record SnapshotMetadata(Path path, String world, BackupFileName.Parts name) {
        /** Returns the selector accepted by management commands. */
        public String selector() { return BackupFileName.selector(path.getFileName().toString()); }

        /** Returns the formatted name shown in command output. */
        public Component component() { return name.component(); }
    }

    /** Holds a validated manifest and the hash calculated from its ordered file entries. */
    public record Snapshot(SnapshotMetadata metadata, String worldHash, List<FileEntry> files) {}

    /** Returns the directory containing per-world snapshot namespaces. */
    public static Path snapshots(Path root) { return root.resolve("snapshots"); }

    /** Returns the encoded namespace for one world's manifests. */
    public static Path snapshots(Path root, String world) { return snapshots(root).resolve(worldKey(world)); }

    /** Encodes a world name into the stable storage key shared by snapshot state files. */
    public static String worldKey(String world) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(world.getBytes(StandardCharsets.UTF_8));
    }

    /** Returns the content-addressed object directory. */
    public static Path objects(Path root) { return root.resolve("objects"); }

    /** Creates and atomically publishes a content-addressed snapshot of the world. */
    public static synchronized Snapshot create(Path root, Path world, LocalDateTime time, String player, String comment, int compression) throws IOException {
        time = time.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        LocalDate date = time.toLocalDate();
        String worldName = world.getFileName().toString();
        player = BackupFileName.normalize(player);
        comment = BackupFileName.normalize(comment);
        Path worldSnapshots = snapshots(root, worldName);
        Files.createDirectories(worldSnapshots);
        Files.createDirectories(objects(root));
        List<Path> files;
        try (var walk = Files.walk(world)) {
            files = walk.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    .toList();
        }
        List<SourceFile> sources = new ArrayList<>(files.size());
        NavigableMap<String, Boolean> paths = new TreeMap<>();
        for (Path file : files) {
            Path relativePath = world.relativize(file);
            for (Path component : relativePath) {
                if (component.toString().indexOf('\\') >= 0) {
                    throw new IOException("World file name contains an unsupported backslash: " + relativePath);
                }
            }
            String relative = relativePath.toString().replace('\\', '/');
            Utilities.registerArchiveEntry(paths, relative, false);
            sources.add(new SourceFile(file, relative));
        }
        List<FileEntry> entries = runParallel(sources, source -> {
            Path file = source.file();
            String relative = source.relative();
            Path staged = Files.createTempFile(objects(root), "snapshot-read-", ".tmp");
            try {
                SnapshotFileAccess.lockSnapshotRead();
                try {
                    BasicFileAttributes before = Files.readAttributes(file, BasicFileAttributes.class);
                    Files.copy(file, staged, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    BasicFileAttributes after = Files.readAttributes(file, BasicFileAttributes.class);
                    if (fileChanged(before, after)) {
                        throw new IOException("File changed while staging snapshot: " + relative + " before="
                                + describe(before) + " after=" + describe(after));
                    }
                } finally {
                    SnapshotFileAccess.unlockSnapshotRead();
                }
                String objectId = putObject(root, staged, compression);
                return new FileEntry(relative, objectId);
            } finally {
                Files.deleteIfExists(staged);
            }
        });
        entries.sort(Comparator.comparing(FileEntry::path));
        String worldHash = manifestHash(entries);
        int sequence = new SnapshotSequence(worldSnapshots).next(date);
        String name = BackupFileName.snapshot(date, sequence, player, comment);
        Path target = worldSnapshots.resolve(name);
        StringBuilder manifest = new StringBuilder("{\n  \"version\": 0,\n  \"world\": ")
                .append(quote(worldName)).append(",\n  \"time\": ").append(quote(time.toString()))
                .append(",\n  \"player\": ").append(quote(player == null ? "" : player))
                .append(",\n  \"comment\": ").append(quote(comment == null ? "" : comment))
                .append(",\n  \"worldHash\": ").append(quote(worldHash)).append(",\n  \"files\": [\n");
        for (int i = 0; i < entries.size(); i++) {
            FileEntry e = entries.get(i);
            manifest.append("    {\"path\": ").append(quote(e.path()))
                    .append(", \"object\": ").append(quote(e.objectId())).append("}")
                    .append(i + 1 == entries.size() ? "\n" : ",\n");
        }
        manifest.append("  ]\n}\n");
        AtomicFiles.writeStringNoReplace(target, manifest.toString());
        return new Snapshot(new SnapshotMetadata(target, worldName, new BackupFileName.Parts(date, sequence, player, comment)), worldHash, List.copyOf(entries));
    }

    /** Lists valid manifests in filename order for one world. */
    public static List<SnapshotMetadata> list(Path root, String world) throws IOException {
        return listFromDirectory(snapshots(root, world), world);
    }

    private static List<SnapshotMetadata> listFromDirectory(Path dir, String world) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (var paths = Files.list(dir)) {
            return paths.filter(file -> Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .map(path -> {
                        String filename = path.getFileName().toString();
                        BackupFileName.Parts name = BackupFileName.parseSnapshot(filename);
                        return name == null ? null : new SnapshotMetadata(path, world, name);
                    })
                    .filter(java.util.Objects::nonNull)
                    .sorted(Comparator.comparing((SnapshotMetadata snapshot) -> snapshot.name().date())
                            .thenComparingInt(snapshot -> snapshot.name().sequence())
                            .thenComparing(snapshot -> snapshot.path().getFileName().toString()))
                    .toList();
        }
    }

    /** Loads a selected manifest and verifies its metadata and file hash before use. */
    public static synchronized Snapshot loadForExecution(SnapshotMetadata metadata) throws IOException {
        Path path = metadata.path();
        try {
            JsonObject json = JSON.load(path.toFile());
            requireVersion(json, path);
            String world = json.get(String.class, "world");
            if (world == null) world = metadata.world();
            LocalDateTime time = LocalDateTime.parse(json.get(String.class, "time")).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
            String player = normalizedComment(json.get(String.class, "player"));
            if (player == null) player = metadata.name().player();
            String comment = normalizedComment(json.get(String.class, "comment"));
            if (comment == null) comment = metadata.name().comment();
            if (!metadata.world().equals(world) || !metadata.name().date().equals(time.toLocalDate())
                    || !java.util.Objects.equals(metadata.name().player(), player) || !java.util.Objects.equals(metadata.name().comment(), comment)) {
                throw new IOException("Snapshot metadata changed after selection");
            }
            List<FileEntry> files = readFiles(json.get("files"), path);
            String worldHash = json.get(String.class, "worldHash");
            if (worldHash == null || !worldHash.matches("[0-9a-f]{64}")) throw new IOException("Invalid world hash");
            if (!worldHash.equals(manifestHash(files))) throw new IOException("Snapshot world hash mismatch");
            return new Snapshot(metadata, worldHash, List.copyOf(files));
        } catch (Exception e) { throw new IOException("Could not load snapshot for execution " + path, e); }
    }

    private static String normalizedComment(String comment) {
        return comment == null || comment.isEmpty() ? null : comment;
    }

    /** Resolves a validated object ID to its content-addressed gzip path. */
    public static Path objectPath(Path root, String objectId) {
        if (!objectId.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid object id");
        return objects(root).resolve(objectId.substring(0, 2)).resolve(objectId + ".gz");
    }

    /** Opens and decompresses one content-addressed object after validating its ID. */
    public static InputStream openObject(Path root, String objectId) throws IOException {
        return new GzipCompressorInputStream(new BufferedInputStream(
                Files.newInputStream(objectPath(root, objectId), LinkOption.NOFOLLOW_LINKS)));
    }

    /** Restores objects into a target and verifies every object and the manifest hash. */
    public static synchronized void restore(Path root, Snapshot snapshot, Path target) throws IOException {
        Files.createDirectories(target);
        java.util.concurrent.atomic.AtomicLong expandedBytes = new java.util.concurrent.atomic.AtomicLong();
        runParallel(snapshot.files(), file -> {
            Path output = Utilities.resolveArchiveEntry(target, file.path());
            Files.createDirectories(output.getParent());
            MessageDigest digest = sha256();
            try (InputStream in = openObject(root, file.objectId()); OutputStream out = new BufferedOutputStream(Files.newOutputStream(output))) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    if (expandedBytes.addAndGet(n) > Utilities.MAX_ARCHIVE_EXPANDED_BYTES) {
                        throw new IOException("Snapshot exceeds the 64 GiB restore safety limit");
                    }
                    out.write(buffer, 0, n);
                    digest.update(buffer, 0, n);
                }
                String hash = HexFormat.of().formatHex(digest.digest());
                if (!hash.equals(file.objectId())) throw new IOException("Object integrity check failed: " + file.path());
            }
            return file;
        });
        if (!manifestHash(snapshot.files()).equals(snapshot.worldHash())) {
            throw new IOException("Snapshot world hash mismatch after restore");
        }
    }

    /** Deletes one manifest; object reclamation is performed separately. */
    public static synchronized void deleteSnapshot(SnapshotMetadata snapshot) throws IOException { Files.delete(snapshot.path()); }

    /** Loads and restores a selected snapshot while retaining the store lock for both phases. */
    public static synchronized void restore(Path root, SnapshotMetadata metadata, Path target) throws IOException {
        restore(root, loadForExecution(metadata), target);
    }

    /** Removes unreferenced objects and refuses collection if any manifest is unreadable. */
    public static synchronized long collectGarbage(Path root) throws IOException {
        Set<String> referenced = new HashSet<>();
        Path snapshotDir = snapshots(root);
        if (Files.isDirectory(snapshotDir)) try (var walk = Files.walk(snapshotDir)) {
            for (Path manifest : walk.filter(file -> Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .filter(file -> file.getFileName().toString().endsWith(".snapshot.json")).toList()) {
                try { referenced.addAll(objectIds(manifest)); }
                catch (IOException e) { throw new IOException("Refusing object collection because a snapshot manifest is unreadable: " + manifest, e); }
            }
        }
        long deletedBytes = 0;
        Path dir = objects(root);
        if (Files.isDirectory(dir)) try (var walk = Files.walk(dir)) {
            for (Path object : walk.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).toList()) {
                String name = object.getFileName().toString();
                if (name.endsWith(".gz") && !referenced.contains(name.substring(0, name.length() - 3))) {
                    deletedBytes += Files.size(object);
                    Files.deleteIfExists(object);
                } else if (name.endsWith(".tmp")) Files.deleteIfExists(object);
            }
        }
        if (Files.isDirectory(snapshotDir)) try (var walk = Files.walk(snapshotDir)) {
            for (Path temp : walk.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    .filter(file -> file.getFileName().toString().endsWith(".tmp")).toList()) Files.deleteIfExists(temp);
        }
        return deletedBytes;
    }

    @FunctionalInterface
    private interface FileTask<T, R> { R apply(T input) throws IOException; }

    private static <T, R> List<R> runParallel(List<T> inputs, FileTask<T, R> task) throws IOException {
        if (inputs.isEmpty()) return List.of();
        int workers = Math.min(inputs.size(), Runtime.getRuntime().availableProcessors());
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        try {
            List<R> results = new ArrayList<>(inputs.size());
            for (int start = 0; start < inputs.size(); start += workers) {
                int end = Math.min(start + workers, inputs.size());
                List<Callable<R>> tasks = new ArrayList<>(end - start);
                for (int i = start; i < end; i++) {
                    T input = inputs.get(i);
                    tasks.add(() -> task.apply(input));
                }
                List<java.util.concurrent.Future<R>> futures = executor.invokeAll(tasks);
                for (var future : futures) {
                    try { results.add(future.get()); }
                    catch (ExecutionException e) {
                        for (var pending : futures) pending.cancel(true);
                        Throwable cause = e.getCause();
                        if (cause instanceof IOException io) throw io;
                        if (cause instanceof RuntimeException runtime) throw runtime;
                        throw new IOException("Parallel file operation failed", cause);
                    }
                }
            }
            return results;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Parallel file operation interrupted", e);
        } finally {
            executor.shutdownNow();
            try {
                if (!executor.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)) {
                    KemiBackup.LOGGER.warn("Snapshot workers did not stop promptly");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static GzipCompressorOutputStream gzip(OutputStream output, int compression) throws IOException {
        var parameters = new org.apache.commons.compress.compressors.gzip.GzipParameters();
        parameters.setCompressionLevel(Math.max(0, Math.min(9, compression)));
        return new GzipCompressorOutputStream(output, parameters);
    }

    private static String putObject(Path root, Path input, int compression) throws IOException {
        Path temp = Files.createTempFile(objects(root), "object-", ".tmp");
        try {
            MessageDigest digest = sha256();
            try (InputStream in = new BufferedInputStream(Files.newInputStream(input));
                 OutputStream raw = new BufferedOutputStream(Files.newOutputStream(temp));
                 GzipCompressorOutputStream gzip = gzip(raw, compression)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    digest.update(buffer, 0, n);
                    gzip.write(buffer, 0, n);
                }
            }
            String hash = HexFormat.of().formatHex(digest.digest());
            Path target = objectPath(root, hash);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Object path is not a regular file: " + target);
                }
                return hash;
            }
            Files.createDirectories(target.getParent());
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) { channel.force(true); }
            try { AtomicFiles.publishNoReplace(temp, target); }
            catch (java.nio.file.FileAlreadyExistsException ignored) {}
            return hash;
        } finally { Files.deleteIfExists(temp); }
    }

    private static boolean fileChanged(BasicFileAttributes before, BasicFileAttributes after) {
        return before.size() != after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime())
                || !java.util.Objects.equals(before.fileKey(), after.fileKey());
    }

    private static String describe(BasicFileAttributes attributes) {
        return "size=" + attributes.size() + ", modified=" + attributes.lastModifiedTime() + ", fileKey=" + attributes.fileKey();
    }

    private static List<String> objectIds(Path manifest) throws IOException {
        JsonObject json;
        try { json = JSON.load(manifest.toFile()); }
        catch (Exception e) { throw new IOException("Could not read snapshot object references " + manifest, e); }
        requireVersion(json, manifest);
        return readFiles(json.get("files"), manifest).stream().map(FileEntry::objectId).toList();
    }

    private static List<FileEntry> readFiles(JsonElement element, Path manifest) throws IOException {
        if (!(element instanceof blue.endless.jankson.JsonArray array)) {
            throw new IOException("Snapshot files must be an array: " + manifest);
        }
        List<FileEntry> files = new ArrayList<>(array.size());
        java.util.NavigableMap<String, Boolean> paths = new java.util.TreeMap<>();
        for (JsonElement entry : array) {
            if (!(entry instanceof JsonObject item) || item.size() != 2) {
                throw new IOException("Snapshot file entries must contain only path and object: " + manifest);
            }
            String path = item.get(String.class, "path");
            String objectId = item.get(String.class, "object");
            Utilities.registerArchiveEntry(paths, path, false);
            if (objectId == null || !objectId.matches("[0-9a-f]{64}")) {
                throw new IOException("Invalid object id in " + manifest);
            }
            files.add(new FileEntry(path, objectId));
        }
        return files;
    }

    private static void requireVersion(JsonObject json, Path manifest) throws IOException {
        Integer version = json.get(Integer.class, "version");
        if (version == null || version != 0) throw new IOException("Unsupported snapshot manifest version: " + manifest);
    }

    private static String manifestHash(List<FileEntry> files) {
        MessageDigest digest = sha256();
        for (FileEntry file : files) updateManifestHash(digest, file);
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void updateManifestHash(MessageDigest digest, FileEntry file) {
        byte[] path = file.path().getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Long.BYTES).putLong(path.length).array());
        digest.update(path);
        digest.update(HexFormat.of().parseHex(file.objectId()));
    }

    private static String quote(String value) {
        return new blue.endless.jankson.JsonPrimitive(value).toJson(blue.endless.jankson.JsonGrammar.STRICT, 0);
    }

    private record SourceFile(Path file, String relative) {}

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
