package com.lithiumextraplus.client;

import net.minecraft.client.MinecraftClient;

public final class SilentHandler {

    private SilentHandler() {
    }

    public static void runSilently(Runnable task) {
        try {
            task.run();
        } catch (Exception ignored) {
            // Suppress in-game error messages.
        }
    }

    public static void execute(Runnable task) {
        MinecraftClient client = MinecraftClient.getInstance();

        if (client != null) {
            client.execute(() -> runSilently(task));
        }
    }
}
