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
        try {
            minecraft.getClass().getMethod("disconnectFromWorld", Component.class)
                    .invoke(minecraft, Component.literal("Restoring world..."));
        } catch (NoSuchMethodException e) {
            try {
                minecraft.getClass().getMethod("disconnect").invoke(minecraft);
            } catch (ReflectiveOperationException olderError) {
                throw new IllegalStateException("Could not disconnect from world", olderError);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not disconnect from world", e);
        }
    }

    private static void reopen(Minecraft minecraft, String worldName) {
        try {
            minecraft.createWorldOpenFlows().getClass().getMethod("openWorld", String.class, Runnable.class)
                    .invoke(minecraft.createWorldOpenFlows(), worldName, (Runnable) () -> showTitle(minecraft));
        } catch (NoSuchMethodException e) {
            try {
                minecraft.createWorldOpenFlows().getClass()
                        .getMethod("loadLevel", net.minecraft.client.gui.screens.Screen.class, String.class)
                        .invoke(minecraft.createWorldOpenFlows(), new TitleScreen(), worldName);
            } catch (ReflectiveOperationException olderError) {
                throw new IllegalStateException("Could not reopen world", olderError);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not reopen world", e);
        }
    }

    private static void showTitle(Minecraft minecraft) {
        try {
            minecraft.getClass().getMethod("setScreenAndShow", net.minecraft.client.gui.screens.Screen.class)
                    .invoke(minecraft, new TitleScreen());
        } catch (NoSuchMethodException e) {
            try {
                minecraft.getClass().getMethod("setScreen", net.minecraft.client.gui.screens.Screen.class)
                        .invoke(minecraft, new TitleScreen());
            } catch (ReflectiveOperationException olderError) {
                throw new IllegalStateException("Could not show title screen", olderError);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not show title screen", e);
        }
    }
}
