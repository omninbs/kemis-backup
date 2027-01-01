package com.kemis.backup.core.store;

import com.kemis.backup.AtomicFiles;
import com.kemis.backup.core.BackupFileName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

/** Allocates monotonically increasing daily snapshot numbers for one world. */
final class SnapshotSequence {
    private final Path directory;

    SnapshotSequence(Path directory) {
        this.directory = directory;
    }

    /** Allocates the next number, preserving the greatest number already published. */
    int next(LocalDate date) throws IOException {
        Path counterFile = directory.resolve(".sequence");
        Map<LocalDate, Integer> counters = readCounters(counterFile);
        int maximum = Math.max(counters.getOrDefault(date, -1), maximumFromSnapshots(date));
        if (maximum == Integer.MAX_VALUE) throw new IOException("Snapshot sequence exhausted for " + date);

        int next = maximum + 1;
        counters.put(date, next);
        String content = counters.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(java.util.stream.Collectors.joining("\n", "", "\n"));
        AtomicFiles.writeString(counterFile, content);
        return next;
    }

    private static Map<LocalDate, Integer> readCounters(Path file) throws IOException {
        Map<LocalDate, Integer> counters = new TreeMap<>();
        if (!Files.isRegularFile(file)) return counters;
        for (String line : Files.readAllLines(file)) {
            int separator = line.indexOf('=');
            try {
                if (separator <= 0 || separator != line.lastIndexOf('=')) throw new IllegalArgumentException();
                LocalDate date = LocalDate.parse(line.substring(0, separator));
                int sequence = Integer.parseInt(line.substring(separator + 1));
                if (sequence < 0 || counters.putIfAbsent(date, sequence) != null) throw new IllegalArgumentException();
            } catch (RuntimeException e) {
                throw new IOException("Invalid snapshot sequence counter: " + file, e);
            }
        }
        return counters;
    }

    private int maximumFromSnapshots(LocalDate date) throws IOException {
        int maximum = -1;
        try (var paths = Files.list(directory)) {
            var iterator = paths.iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
                BackupFileName.Parts parts = BackupFileName.parseSnapshot(path.getFileName().toString());
                if (parts != null && parts.date().equals(date)) maximum = Math.max(maximum, parts.sequence());
            }
        }
        return maximum;
    }

}
