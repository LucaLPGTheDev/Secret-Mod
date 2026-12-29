package com.autoxbowcart.util;

import java.util.logging.Logger;

public final class ModLogger {

    private static final Logger LOGGER =
            Logger.getLogger("Auto Cart XBow");

    private ModLogger() {
    }

    public static void info(String message) {
        // Intentionally silent.
    }

    public static void error(String message, Throwable error) {
        // Intentionally silent.
    }
}
