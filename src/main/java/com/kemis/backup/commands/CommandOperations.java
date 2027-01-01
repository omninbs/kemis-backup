package com.kemis.backup.commands;

import com.kemis.backup.Globals;
import com.kemis.backup.KemiLogger;
import net.minecraft.commands.CommandSourceStack;

/** Acquires global operations for commands and reports shared refusal feedback. */
public final class CommandOperations {
    private static final KemiLogger LOG = new KemiLogger();
    private static final String BUSY_MESSAGE = "A task is already in progress.";

    private CommandOperations() {}

    /** Claims an operation or sends the shared busy response to the source. */
    public static boolean begin(CommandSourceStack source, Globals.Operation operation) {
        if (Globals.INSTANCE.begin(operation)) return true;
        denyBusy(source);
        return false;
    }

    /** Sends the standard refusal for an already active operation. */
    public static void denyBusy(CommandSourceStack source) {
        LOG.sendDenied(source, BUSY_MESSAGE);
    }
}
