package com.ultimatecpvp.mod.fabric;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.fabricmc.api.ModInitializer;

public class UltimateCpvpFabricMod implements ModInitializer {
    @Override
    public void onInitialize() {
        UltimateCpvpModEngine.getInstance().initializeFabric();
    }
}
