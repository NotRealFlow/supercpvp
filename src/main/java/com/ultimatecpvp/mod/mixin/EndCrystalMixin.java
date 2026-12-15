package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.entity.boss.enderdragon.EndCrystal", remap = false)
public class EndCrystalMixin {

    @Inject(method = "hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onCrystalHurtServer(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (UltimateCpvpModEngine.getInstance().onCrystalPreHurt(this, source, amount)) {
            cir.setReturnValue(false);
        }
    }
}
