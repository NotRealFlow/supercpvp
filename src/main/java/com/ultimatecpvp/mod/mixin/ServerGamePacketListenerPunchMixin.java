package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.network.ServerGamePacketListenerImpl", remap = false)
public class ServerGamePacketListenerPunchMixin {

    @Inject(method = "handlePunch(Lnet/minecraft/network/protocol/game/ServerboundPunchPacket;)V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onPunch(ServerboundPunchPacket packet, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onPlayerSwing(this);
    }
}
