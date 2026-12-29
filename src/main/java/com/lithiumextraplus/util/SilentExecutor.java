package com.lithiumextraplus.util;

public final class SilentExecutor {

    private SilentExecutor() {}

    public static void execute(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException ignored) {
            // No player-facing error message.
        }
    }
}
