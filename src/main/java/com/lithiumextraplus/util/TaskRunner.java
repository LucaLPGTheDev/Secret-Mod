package com.lithiumextraplus.util;

public final class TaskRunner {

    private TaskRunner() {}

    public static boolean run(Runnable task) {
        try {
            task.run();
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
