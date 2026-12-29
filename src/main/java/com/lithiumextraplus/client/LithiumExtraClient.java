package com.lithiumextraplus.client;

import net.fabricmc.api.ClientModInitializer;

public class LithiumExtraClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        System.out.println("[LithiumExtraPlus] Client initialized!");
    }
}
