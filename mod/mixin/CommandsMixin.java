package com.ultimatecpvp.mod.mixin;

import com.ultimatecpvp.mod.UltimateCpvpModEngine;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.commands.Commands", remap = false)
public class CommandsMixin {

    @Inject(method = "<init>(Lnet/minecraft/commands/Commands$CommandSelection;Lnet/minecraft/commands/CommandBuildContext;)V",
            at = @At("RETURN"), remap = false, require = 0)
    private void ultimatecpvp$onInit(Commands.CommandSelection selection, CommandBuildContext context, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onCommandsConstructed(this);
    }

    @Inject(method = "sendCommands(Lnet/minecraft/server/level/ServerPlayer;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void ultimatecpvp$onSendCommands(ServerPlayer player, CallbackInfo ci) {
        UltimateCpvpModEngine.getInstance().onCommandsConstructed(this);
    }
}
