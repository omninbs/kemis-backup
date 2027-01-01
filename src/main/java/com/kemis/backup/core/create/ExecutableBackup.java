package com.kemis.backup.core.create;

import com.kemis.backup.*;
import com.kemis.backup.Globals;
import com.kemis.backup.KemiConfigStore;
import com.kemis.backup.core.Cleanup;
import com.kemis.backup.Utilities;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;

public record ExecutableBackup(MinecraftServer server,
                               CommandSourceStack source,
                               String comment,
                               LocalDateTime startDate) implements Callable<Void> {

    public static ExecutableBackup fromCommand(CommandSourceStack source, String comment) {
        return new ExecutableBackup(source.getServer(), source, comment, LocalDateTime.now());
    }

    private final static KemiLogger log = new KemiLogger();
    private final static KemiConfigStore config = KemiConfigStore.INSTANCE;

    private String playerName() {
        return source.isPlayer() ? source.getTextName() : null;
    }

    private void announceToAll(String msg, KemiLogger.Status status) {
        try {
            Utilities.notifyPlayers(server, status, msg);
        } catch (Exception ignored) {
            // The server may be stopping; the log line below is still recorded.
        }
    }

    @Override
    public Void call() throws Exception {
        boolean backupSucceeded = false;
        try {
            Path backupRoot = Utilities.getBackupRootPath(config.get(), Utilities.getServerDirectory(server));
            announceToAll("Saving server...", KemiLogger.Status.WARNING);
            if (!saveOnServerThread("Server save", true)) {
                announceToAll("Server shutting down - skipping save phase.", KemiLogger.Status.WARNING);
            }

            announceToAll("Starting backup...", KemiLogger.Status.WARNING);

            Path world = Utilities.getWorldFolder(server);
            var snapshot = com.kemis.backup.core.store.SnapshotStore.create(
                    backupRoot, world, startDate, playerName(), comment, config.get().compression);
            log.info("Committed snapshot {} with {} files", snapshot.metadata().path().getFileName(), snapshot.files().size());

            new Cleanup(source, Utilities.getServerDirectory(server)).call();

            backupSucceeded = true;

        } catch (Throwable e) {
            log.error("Backup creation failed!", e);
            announceToAll("Backup creation failed!", KemiLogger.Status.ERROR);
            throw e;
        } finally {
            try {
                saveServerNow();
                if (backupSucceeded) announceToAll("Backup complete!", KemiLogger.Status.SUCCESS);
            } catch (Exception saveError) {
                log.error("Could not save the server after backup", saveError);
                if (backupSucceeded) announceToAll("Backup finished, but the final server save failed.", KemiLogger.Status.ERROR);
            } finally {
                Globals.INSTANCE.finish(Globals.Operation.BACKUP);
            }
        }
        return null;
    }

    private void saveServerNow() throws Exception {
        saveOnServerThread("Final server save", false);
    }

    private boolean saveOnServerThread(String operation, boolean skipIfStopped) throws Exception {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Throwable> error = new java.util.concurrent.atomic.AtomicReference<>();
        try {
            server.executeIfPossible(() -> {
                try {
                    server.getPlayerList().saveAll();
                    server.saveAllChunks(true, true, false);
                } catch (Throwable failure) {
                    error.set(failure);
                } finally {
                    done.countDown();
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            if (skipIfStopped) return false;
            throw new java.util.concurrent.CancellationException("Server stopped before " + operation);
        }
        try {
            if (!done.await(60, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new java.util.concurrent.TimeoutException("Timed out after 60s waiting for " + operation);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException("Interrupted while waiting for " + operation);
        }
        if (error.get() != null) throw new RuntimeException(operation + " failed", error.get());
        return true;
    }

}
