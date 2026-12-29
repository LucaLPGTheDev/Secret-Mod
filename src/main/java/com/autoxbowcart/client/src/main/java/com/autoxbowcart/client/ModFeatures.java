package com.autoxbowcart.client;

public final class ModFeatures {

    private static boolean enabled = true;

    private ModFeatures() {
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static void toggle() {
        enabled = !enabled;
    }
}
