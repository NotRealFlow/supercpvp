package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.server.level.ServerPlayerGameMode", remap = false)
public class ServerPlayerGameModeMixin {

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onDestroyBlock(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (UltimateCpvpModEngine.getInstance().onPreDestroyBlockFromGameMode(this, pos)) {
            cir.setReturnValue(false);
        }
    }
}
