package com.kemis.backup;

import com.kemis.backup.commands.CommandAccess;
import com.kemis.backup.commands.create.StartBackupCommand;
import com.kemis.backup.commands.manage.DeleteCommand;
import com.kemis.backup.commands.manage.ListBackupsCommand;
import com.kemis.backup.commands.manage.WhitelistCommand;
import com.kemis.backup.commands.restore.RestoreBackupCommand;
import com.kemis.backup.core.restore.PendingRestoreFailure;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class KemiBackup implements ModInitializer {
    public static final String MOD_ID = "kemis_backup";
    public static final String MOD_NAME = "Kemi's Backup";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        KemiConfigStore.INSTANCE.load();

        // Lifecycle events
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            Globals.INSTANCE.resetQueueExecutor();
            LOGGER.info("[{}] SERVER_STARTING - executor reset", MOD_NAME);
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            Globals.INSTANCE.shutdownQueueExecutor();
            LOGGER.info("[{}] SERVER_STOPPED - backup queue closed", MOD_NAME);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var player = handler.player;
            PendingRestoreFailure.reportTo(server, player);
            var cfg = KemiConfigStore.INSTANCE.get();
            if (cfg.cacheName(player.getUUID(), player.getScoreboardName())) KemiConfigStore.INSTANCE.save();
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(StartBackupCommand.attachDefault(Commands.literal("backup")
                                .requires(CommandAccess.requirement()))
                        .then(StartBackupCommand.register())
                        .then(WhitelistCommand.register())
                        .then(RestoreBackupCommand.register())
                        .then(ListBackupsCommand.register())
                        .then(DeleteCommand.register())
                )
        );

        LOGGER.info("{} loaded.", MOD_NAME);
    }
}
