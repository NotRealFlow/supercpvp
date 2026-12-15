package com.ultimatecpvp.mod.neoforge;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.neoforged.fml.common.Mod;

@Mod("supercpvp")
public class UltimateCpvpNeoForgeMod {
    public UltimateCpvpNeoForgeMod() {
        UltimateCpvpModEngine.getInstance().initializeNeoForge();
    }
}
