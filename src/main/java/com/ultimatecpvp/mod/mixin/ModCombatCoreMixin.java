package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.entity.LivingEntity", remap = false)
public class ModCombatCoreMixin {

    @Inject(method = "checkTotemDeathProtection(Lnet/minecraft/world/damagesource/DamageSource;)Z", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onCheckTotemDeathProtection(DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if (UltimateCpvpModEngine.getInstance().onTotemOrLethalCheck(this, source, cir.getReturnValueZ())) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "completeUsingItem()V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onCompleteUsingItem(CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onCompleteUsingItem(this);
    }
}
