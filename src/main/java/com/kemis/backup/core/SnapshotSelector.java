package com.kemis.backup.core;

import com.kemis.backup.core.store.SnapshotStore.SnapshotMetadata;

import java.util.List;
import java.util.Objects;

/** Resolves latest, exact, and partially specified snapshot selectors consistently. */
public final class SnapshotSelector {
    private SnapshotSelector() {}

    /** Describes whether a selector resolved to one snapshot. */
    public enum Status { FOUND, MISSING, AMBIGUOUS }

    /** Carries the resolution status and the unique match when one exists. */
    public record Result(Status status, SnapshotMetadata snapshot) {
        public static Result missing() { return new Result(Status.MISSING, null); }
        public static Result ambiguous() { return new Result(Status.AMBIGUOUS, null); }
        public static Result found(SnapshotMetadata snapshot) { return new Result(Status.FOUND, snapshot); }
    }

    /** Resolves a selector, preferring exact names before partial filename metadata. */
    public static Result resolve(List<SnapshotMetadata> snapshots, String selector) {
        if (selector.equals("latest")) {
            return snapshots.isEmpty() ? Result.missing() : Result.found(snapshots.get(snapshots.size() - 1));
        }
        List<SnapshotMetadata> exact = snapshots.stream()
                .filter(snapshot -> snapshot.path().getFileName().toString().equals(selector)
                        || snapshot.selector().equals(selector))
                .toList();
        if (!exact.isEmpty()) return unique(exact);
        BackupFileName.Parts parts = BackupFileName.parse(selector);
        if (parts == null) return Result.missing();
        return unique(snapshots.stream()
                .filter(snapshot -> snapshot.name().date().equals(parts.date()))
                .filter(snapshot -> snapshot.name().sequence() == parts.sequence())
                .filter(snapshot -> parts.player() == null || Objects.equals(snapshot.name().player(), parts.player()))
                .filter(snapshot -> parts.comment() == null || Objects.equals(snapshot.name().comment(), parts.comment()))
                .toList());
    }

    private static Result unique(List<SnapshotMetadata> matches) {
        if (matches.isEmpty()) return Result.missing();
        return matches.size() == 1 ? Result.found(matches.get(0)) : Result.ambiguous();
    }
}
