package com.lithiumextraplus.client;

public final class ClientSettings {

    private static boolean silentMode = true;
    private static boolean enabled = true;

    private ClientSettings() {}

    public static boolean isSilentMode() {
        return silentMode;
    }

    public static void setSilentMode(boolean value) {
        silentMode = value;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }
}
