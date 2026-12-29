package com.autoxbowcart.util;

public final class SilentExecutor {

    private SilentExecutor() {
    }

    public static void execute(Runnable task) {
        try {
            task.run();
        } catch (Exception ignored) {
            // Keep failures out of player-facing chat.
        }
    }
}
