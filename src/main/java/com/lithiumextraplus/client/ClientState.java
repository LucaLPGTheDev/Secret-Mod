package com.lithiumextraplus.client;

public final class ClientState {

    private static boolean initialized;

    private ClientState() {
    }

    public static boolean isInitialized() {
        return initialized;
    }

    public static void setInitialized(boolean value) {
        initialized = value;
    }
}
