package com.kemis.backup.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Client-side lifecycle operations needed to leave and reopen a singleplayer world safely. */
@Environment(EnvType.CLIENT)
public final class ClientRestoreSupport {
    private ClientRestoreSupport() {}

    /** Leaves the singleplayer world on the client thread and waits until the integrated server is down. */
    public static void exitWorld(MinecraftServer server) throws Exception {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() != server) {
            if (server.isShutdown()) return;
            throw new IllegalStateException("The singleplayer server is not owned by this client");
        }
        CompletableFuture<Void> done = minecraft.submit(() ->
                minecraft.disconnectFromWorld(Component.literal("Restoring world...")));
        done.get(90, TimeUnit.SECONDS);
    }

    /** Reopens the restored world from the title screen; load failures fall back to the title screen. */
    public static void reopenWorld(String worldName) throws Exception {
        Minecraft minecraft = Minecraft.getInstance();
        CompletableFuture<Void> done = minecraft.submit(() ->
                minecraft.createWorldOpenFlows().openWorld(worldName,
                        () -> minecraft.setScreenAndShow(new TitleScreen())));
        done.get(30, TimeUnit.SECONDS);
    }

}
