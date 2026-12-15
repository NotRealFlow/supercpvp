package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(targets = "net.minecraft.world.level.ServerExplosion", remap = false)
public class ServerExplosionMixin {

    @Inject(method = "interactWithBlocks(Ljava/util/List;)V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onInteractWithBlocks(List<BlockPos> blocks, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onServerExplosionBlocks(this, blocks, false);
    }

    @Inject(method = "createFire(Ljava/util/List;)V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onCreateFire(List<BlockPos> blocks, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onServerExplosionBlocks(this, blocks, true);
    }
}
