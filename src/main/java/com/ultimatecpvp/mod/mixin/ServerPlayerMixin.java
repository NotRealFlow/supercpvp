package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Targets {@code net.minecraft.world.entity.player.Player} because {@code attack(Entity)}
 * is declared on {@code Player} (not overridden on {@code ServerPlayer} in vanilla 26.3).
 */
@Mixin(targets = "net.minecraft.world.entity.player.Player", remap = false)
public class ServerPlayerMixin {

    @Inject(method = "attack(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onAttack(Entity target, CallbackInfo ci) {
        if (UltimateCpvpModEngine.getInstance().onPlayerAttack(this, target)) {
            ci.cancel();
        }
    }
}
