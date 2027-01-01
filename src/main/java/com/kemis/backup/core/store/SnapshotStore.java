package com.kemis.backup.core.store;

import blue.endless.jankson.Jankson;
import blue.endless.jankson.JsonElement;
import blue.endless.jankson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.kemis.backup.KemiBackup;
import com.kemis.backup.core.BackupFileName;
import com.kemis.backup.Utilities;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Stores immutable file objects and atomically published snapshot manifests. */
public final class SnapshotStore {
    private static final Jankson JSON = Jankson.builder().build();
    private static final int BUFFER_SIZE = 128 * 1024;

    private SnapshotStore() {}

    public record FileEntry(String path, String objectId) {}
    public record SnapshotMetadata(Path path, String world, LocalDateTime time, int sequence, String player, String comment) {}
    public record Snapshot(SnapshotMetadata metadata, String worldHash, List<FileEntry> files) {}

    public static Path snapshots(Path root) { return root.resolve("snapshots"); }
    public static Path snapshots(Path root, String world) { return snapshots(root).resolve(worldKey(world)); }
    public static Path objects(Path root) { return root.resolve("objects"); }

    private static String worldKey(String world) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(world.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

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
            files = walk.filter(file -> Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .filter(file -> !Utilities.isBlacklisted(file, com.kemis.backup.KemiConfigStore.INSTANCE.get()))
                    .toList();
        }
        List<FileEntry> entries = runParallel(files, file -> {
            String relative = world.relativize(file).toString().replace('\\', '/');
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
                ObjectRef object = putObject(root, staged, compression);
                return new FileEntry(relative, object.objectId());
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
        atomicWrite(target, manifest.toString());
        return new Snapshot(new SnapshotMetadata(target, worldName, time, sequence, player, comment), worldHash, List.copyOf(entries));
    }

    public static List<SnapshotMetadata> list(Path root, String world) throws IOException {
        return listFromDirectory(snapshots(root, world), world);
    }

    private static List<SnapshotMetadata> listFromDirectory(Path dir, String worldFallback) throws IOException {
        List<SnapshotMetadata> result = new ArrayList<>();
        if (!Files.isDirectory(dir)) return result;
        List<Path> manifests;
        try (var stream = Files.list(dir)) {
            manifests = stream.filter(file -> Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .filter(file -> file.getFileName().toString().endsWith(".snapshot.json")).toList();
        }
        for (Path path : manifests) {
            try {
                SnapshotMetadata metadata = readMetadata(path, worldFallback);
                if (worldFallback == null || worldFallback.equals(metadata.world())) result.add(metadata);
            } catch (IOException e) {
                KemiBackup.LOGGER.warn("Ignoring invalid snapshot manifest {}: {}", path, e.getMessage());
            }
        }
        result.sort(Comparator.comparing((SnapshotMetadata snapshot) -> snapshot.time().toLocalDate())
                .thenComparingInt(SnapshotMetadata::sequence)
                .thenComparing(snapshot -> snapshot.path().getFileName().toString()));
        return result;
    }

    public static SnapshotMetadata readMetadata(Path path, String worldFallback) throws IOException {
        String world = null, time = null, player = null, comment = null;
        Integer version = null;
        Set<String> metadataFields = new HashSet<>();
        try (JsonReader reader = new JsonReader(Files.newBufferedReader(path))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if (!metadataFields.add(name)) throw new IOException("Duplicate snapshot metadata field: " + name);
                if (name.equals("version")) version = reader.nextInt();
                else if (name.equals("world")) world = readString(reader, name);
                else if (name.equals("time")) time = readString(reader, name);
                else if (name.equals("player")) player = readString(reader, name);
                else if (name.equals("comment")) comment = reader.peek() == JsonToken.NULL ? readNull(reader) : readString(reader, name);
                else reader.skipValue();
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Unexpected data after snapshot manifest");
        } catch (Exception e) { throw new IOException("Could not read snapshot metadata " + path, e); }
        if (version == null || version != 0) throw new IOException("Unsupported snapshot manifest version: " + path);
        if (world == null) world = worldFallback;
        if (world == null || time == null) throw new IOException("Snapshot metadata is incomplete: " + path);
        BackupFileName.Parts name = BackupFileName.parseSnapshot(path.getFileName().toString());
        if (name == null) throw new IOException("Invalid snapshot filename: " + path);
        if (player == null || player.isEmpty()) player = name.player();
        if (comment == null || comment.isEmpty()) comment = name.comment();
        try {
            LocalDateTime snapshotTime = LocalDateTime.parse(time).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
            if (!snapshotTime.toLocalDate().equals(name.date())) {
                throw new IOException("Snapshot date does not match its filename: " + path);
            }
            return new SnapshotMetadata(path, world, snapshotTime, name.sequence(),
                    normalizedComment(player), normalizedComment(comment));
        }
        catch (RuntimeException e) { throw new IOException("Could not parse snapshot metadata " + path, e); }
    }

    private static String readString(JsonReader reader, String name) throws IOException {
        if (reader.peek() != JsonToken.STRING) throw new IOException("Snapshot metadata field must be a string: " + name);
        return reader.nextString();
    }

    private static String readNull(JsonReader reader) throws IOException {
        reader.nextNull();
        return null;
    }

    public static synchronized Snapshot loadForExecution(SnapshotMetadata metadata) throws IOException {
        Path path = metadata.path();
        try {
            JsonObject json = JSON.load(path.toFile());
            Integer version = json.get(Integer.class, "version");
            if (version == null || version != 0) throw new IOException("Unsupported snapshot manifest version");
            String world = json.get(String.class, "world");
            if (world == null) world = metadata.world();
            LocalDateTime time = LocalDateTime.parse(json.get(String.class, "time")).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
            String player = normalizedComment(json.get(String.class, "player"));
            if (player == null) player = metadata.player();
            String comment = normalizedComment(json.get(String.class, "comment"));
            if (comment == null) comment = metadata.comment();
            if (!metadata.world().equals(world) || !metadata.time().equals(time)
                    || !java.util.Objects.equals(metadata.player(), player) || !java.util.Objects.equals(metadata.comment(), comment)) {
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

    public static Path objectPath(Path root, String objectId) {
        if (!objectId.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid object id");
        return objects(root).resolve(objectId.substring(0, 2)).resolve(objectId + ".gz");
    }

    public static InputStream openObject(Path root, String objectId) throws IOException {
        return new GzipCompressorInputStream(new BufferedInputStream(Files.newInputStream(objectPath(root, objectId))));
    }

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

    public static synchronized void deleteSnapshot(Path root, SnapshotMetadata snapshot) throws IOException { Files.delete(snapshot.path()); }

    public static synchronized <T> T withSnapshot(Path root, SnapshotMetadata metadata, SnapshotOperation<T> operation) throws IOException {
        return operation.apply(loadForExecution(metadata));
    }

    @FunctionalInterface
    public interface SnapshotOperation<T> { T apply(Snapshot snapshot) throws IOException; }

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
            for (Path object : walk.filter(Files::isRegularFile).toList()) {
                String name = object.getFileName().toString();
                if (name.endsWith(".gz") && !referenced.contains(name.substring(0, name.length() - 3))) {
                    deletedBytes += Files.size(object);
                    Files.deleteIfExists(object);
                } else if (name.endsWith(".tmp")) Files.deleteIfExists(object);
            }
        }
        if (Files.isDirectory(snapshotDir)) try (var walk = Files.walk(snapshotDir)) {
            for (Path temp : walk.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".tmp")).toList()) Files.deleteIfExists(temp);
        }
        return deletedBytes;
    }

    public static long physicalSize(Path root, List<SnapshotMetadata> snapshots) throws IOException {
        Set<String> hashes = new HashSet<>();
        for (SnapshotMetadata snapshot : snapshots) hashes.addAll(objectIds(snapshot.path()));
        long size = 0;
        for (String hash : hashes) {
            Path object = objectPath(root, hash);
            if (Files.exists(object)) size += Files.size(object);
        }
        return size;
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

    private record ObjectRef(String objectId) {}

    private static ObjectRef putObject(Path root, Path input, int compression) throws IOException {
        String hash = HexFormat.of().formatHex(fileHash(input));
        Path target = objectPath(root, hash);
        if (Files.exists(target)) return new ObjectRef(hash);
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(objects(root), "object-", ".tmp");
        try {
            MessageDigest compressedContentHash = sha256();
            try (InputStream in = new BufferedInputStream(Files.newInputStream(input));
                 OutputStream raw = new BufferedOutputStream(Files.newOutputStream(temp));
                 GzipCompressorOutputStream gzip = gzip(raw, compression)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    compressedContentHash.update(buffer, 0, n);
                    gzip.write(buffer, 0, n);
                }
            }
            String storedHash = HexFormat.of().formatHex(compressedContentHash.digest());
            if (!storedHash.equals(hash)) {
                BasicFileAttributes current = Files.readAttributes(input, BasicFileAttributes.class);
                throw new IOException("File content changed while storing object: " + input + " firstHash=" + hash
                        + " storedHash=" + storedHash + " after=" + describe(current));
            }
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) { channel.force(true); }
            try { publishNoReplace(temp, target); }
            catch (java.nio.file.FileAlreadyExistsException ignored) {}
            return new ObjectRef(hash);
        } finally { Files.deleteIfExists(temp); }
    }

    private static boolean fileChanged(BasicFileAttributes before, BasicFileAttributes after) {
        return before.size() != after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime())
                || !java.util.Objects.equals(before.fileKey(), after.fileKey());
    }

    private static String describe(BasicFileAttributes attributes) {
        return "size=" + attributes.size() + ", modified=" + attributes.lastModifiedTime() + ", fileKey=" + attributes.fileKey();
    }

    private static byte[] fileHash(Path input) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = new BufferedInputStream(Files.newInputStream(input))) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int n;
            while ((n = in.read(buffer)) >= 0) digest.update(buffer, 0, n);
        }
        return digest.digest();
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

    private static void atomicWrite(Path target, String content) throws IOException {
        Path temp = Files.createTempFile(target.getParent(), ".snapshot-", ".tmp");
        try {
            Files.writeString(temp, content);
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) { channel.force(true); }
            publishNoReplace(temp, target);
        } finally { Files.deleteIfExists(temp); }
    }

    private static void publishNoReplace(Path source, Path target) throws IOException {
        try {
            Files.createLink(target, source);
            Files.delete(source);
        } catch (java.nio.file.FileAlreadyExistsException e) {
            throw e;
        } catch (UnsupportedOperationException e) {
            throw new IOException("Atomic no-replace publication requires hard-link support", e);
        } catch (java.nio.file.FileSystemException e) {
            if (Files.exists(target)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
            throw e;
        }
    }

    private static String quote(String value) {
        return new blue.endless.jankson.JsonPrimitive(value).toJson(blue.endless.jankson.JsonGrammar.STRICT, 0);
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
