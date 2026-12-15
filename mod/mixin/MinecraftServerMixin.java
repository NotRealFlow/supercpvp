package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(targets = "net.minecraft.server.MinecraftServer", remap = false)
public class MinecraftServerMixin {
    @Inject(method = "tickServer(Ljava/util/function/BooleanSupplier;)V", at = @At("TAIL"), remap = false, require = 0)
    private void ultimatecpvp$onTickServer(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onRawServerTick(this);
    }

    @Inject(method = "stopServer()V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onStopServer(CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onServerStopping();
    }
}
