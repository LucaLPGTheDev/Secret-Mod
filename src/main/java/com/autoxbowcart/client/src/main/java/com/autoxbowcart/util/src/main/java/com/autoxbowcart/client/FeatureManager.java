package com.autoxbowcart.client;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class FeatureManager {

    private static final Set<String> FEATURES = new HashSet<>();

    private FeatureManager() {
    }

    public static void register(String feature) {
        if (feature != null && !feature.isBlank()) {
            FEATURES.add(feature);
        }
    }

    public static boolean isRegistered(String feature) {
        return FEATURES.contains(feature);
    }

    public static Set<String> getRegisteredFeatures() {
        return Collections.unmodifiableSet(FEATURES);
    }

    public static void clear() {
        FEATURES.clear();
    }
}
