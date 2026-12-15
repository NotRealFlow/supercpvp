package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts player disconnects and server-wide player removal BEFORE vanilla
 * {@code PlayerList.save(ServerPlayer)} writes player NBT to disk, ensuring any active
 * Super CPVP kit/items are stripped and the player's original survival inventory is restored first.
 */
@Mixin(targets = "net.minecraft.server.players.PlayerList", remap = false)
public class PlayerListMixin {

    @Inject(method = "remove(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onPlayerRemove(ServerPlayer player, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onPlayerDisconnect(player);
    }

    @Inject(method = "removeAll()V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onRemoveAll(CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onServerStopping();
    }
}
