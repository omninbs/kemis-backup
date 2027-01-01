package com.kemis.backup;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Publishes small state files through a durable same-directory replacement. */
public final class AtomicFiles {
    private AtomicFiles() {}

    /** Replaces a file after flushing its contents and using an atomic move when available. */
    public static void writeString(Path target, String content) throws IOException {
        Path absolute = target.toAbsolutePath().normalize();
        Path temporary = temporary(absolute, content);
        try {
            moveReplacing(temporary, absolute);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Publishes a new file without replacing an existing target. */
    public static void writeStringNoReplace(Path target, String content) throws IOException {
        Path absolute = target.toAbsolutePath().normalize();
        Path temporary = temporary(absolute, content);
        try {
            publishNoReplace(temporary, absolute);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Publishes a prepared same-directory file without replacing an existing target. */
    public static void publishNoReplace(Path source, Path target) throws IOException {
        try {
            Files.createLink(target, source);
            Files.delete(source);
        } catch (UnsupportedOperationException e) {
            throw new IOException("Atomic no-replace publication requires hard-link support", e);
        } catch (java.nio.file.FileSystemException e) {
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new java.nio.file.FileAlreadyExistsException(target.toString());
            }
            throw e;
        }
    }

    private static Path temporary(Path target, String content) throws IOException {
        Path parent = target.getParent();
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".kemis-", ".tmp");
        try {
            Files.writeString(temporary, content);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            return temporary;
        } catch (IOException | RuntimeException e) {
            try { Files.deleteIfExists(temporary); }
            catch (IOException ignored) {}
            throw e;
        }
    }

    private static void moveReplacing(Path temporary, Path target) throws IOException {
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
