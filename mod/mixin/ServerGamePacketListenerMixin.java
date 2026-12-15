package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.network.ServerGamePacketListenerImpl", remap = false)
public class ServerGamePacketListenerMixin {

    @Inject(method = "handleContainerClick(Lnet/minecraft/network/protocol/game/ServerboundContainerClickPacket;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (UltimateCpvpModEngine.getInstance().onContainerClick(this, packet)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerClose(Lnet/minecraft/network/protocol/game/ServerboundContainerClosePacket;)V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onContainerClose(ServerboundContainerClosePacket packet, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onContainerClose(this, packet);
    }

    @Inject(method = "handleUseItemOn(Lnet/minecraft/network/protocol/game/ServerboundUseItemOnPacket;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onUseItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (UltimateCpvpModEngine.getInstance().onUseItemOn(this, packet)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleUseItem(Lnet/minecraft/network/protocol/game/ServerboundUseItemPacket;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onUseItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (UltimateCpvpModEngine.getInstance().onUseItem(this, packet)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleInteract(Lnet/minecraft/network/protocol/game/ServerboundInteractPacket;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onInteract(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (UltimateCpvpModEngine.getInstance().onInteract(this, packet)) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerAction(Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void ultimatecpvp$onPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (UltimateCpvpModEngine.getInstance().onPlayerAction(this, packet)) {
            ci.cancel();
        }
    }

    @Inject(method = "onDisconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onDisconnect(net.minecraft.network.DisconnectionDetails details, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onPlayerListenerDisconnect(this);
    }
}
