package com.ultimatecpvp.mod.forge;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraftforge.fml.common.Mod;

@Mod("supercpvp")
public class UltimateCpvpForgeMod {
    public UltimateCpvpForgeMod() {
        UltimateCpvpModEngine.getInstance().initializeForge();
    }
}
