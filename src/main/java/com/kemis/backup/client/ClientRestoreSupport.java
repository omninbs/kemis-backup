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
        CompletableFuture<Void> done = minecraft.submit(() -> disconnect(minecraft));
        done.get(90, TimeUnit.SECONDS);
    }

    /** Reopens the restored world from the title screen; load failures fall back to the title screen. */
    public static void reopenWorld(String worldName) throws Exception {
        Minecraft minecraft = Minecraft.getInstance();
        CompletableFuture<Void> done = minecraft.submit(() -> reopen(minecraft, worldName));
        done.get(30, TimeUnit.SECONDS);
    }

    private static void disconnect(Minecraft minecraft) {
//? if >=1.21.9 {
        minecraft.disconnectFromWorld(Component.literal("Restoring world..."));
//?} else {
        /*minecraft.disconnect();
        *///?}
    }

    private static void reopen(Minecraft minecraft, String worldName) {
        minecraft.createWorldOpenFlows().openWorld(worldName, () -> showTitle(minecraft));
    }

    private static void showTitle(Minecraft minecraft) {
//? if >=1.21.9 {
        minecraft.setScreenAndShow(new TitleScreen());
//?} else {
        /*minecraft.setScreen(new TitleScreen());
        *///?}
    }
}
