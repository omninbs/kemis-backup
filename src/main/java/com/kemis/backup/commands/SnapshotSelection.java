package com.kemis.backup.commands;

import com.kemis.backup.KemiLogger;
import com.kemis.backup.core.SnapshotSelector;
import net.minecraft.commands.CommandSourceStack;

/** Reports the shared command response for an unresolved snapshot selector. */
public final class SnapshotSelection {
    private static final KemiLogger LOG = new KemiLogger();

    private SnapshotSelection() {}

    /** Returns whether the result is usable and reports its common failure responses. */
    public static boolean isFound(CommandSourceStack source, SnapshotSelector.Result selection) {
        return switch (selection.status()) {
            case FOUND -> true;
            case AMBIGUOUS -> {
                LOG.sendError(source, "Several snapshots match. Use the exact selector shown by /backup list.");
                yield false;
            }
            case MISSING -> {
                LOG.sendInfo(source, "Snapshot not found. Try /backup list");
                yield false;
            }
        };
    }
}
