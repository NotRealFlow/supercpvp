package com.ultimatecpvp.nms;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.craftbukkit.entity.CraftPlayer;

import java.util.ArrayList;
import java.util.List;

public final class NmsActions {

    private NmsActions() {}

    public static void attack(ServerPlayer bot, Entity target) {
        if (bot == null || target == null || !target.isAlive()) return;
        bot.attack(target);
        swing(bot, InteractionHand.MAIN_HAND);
    }

    private static net.minecraft.server.level.ServerLevel getServerLevel(ServerPlayer bot) {
        if (bot == null) return null;
        net.minecraft.world.level.Level lvl = ((Entity) bot).level();
        return (lvl instanceof net.minecraft.server.level.ServerLevel sl) ? sl : null;
    }

    public static void useItemOn(ServerPlayer bot, InteractionHand hand, BlockPos pos, Direction direction) {
        if (bot == null || pos == null) return;
        try {
            net.minecraft.world.level.Level lvl = ((Entity) bot).level();
            if (lvl == null) return;
            ItemStack held = bot.getItemInHand(hand);
            Vec3 hitVec = new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
            BlockHitResult hitResult = new BlockHitResult(hitVec, direction, pos, false);
            bot.gameMode.useItemOn(bot, lvl, held, hand, hitResult);
            swing(bot, hand);
        } catch (Throwable ignored) {}
    }

    public static void useItem(ServerPlayer bot, InteractionHand hand) {
        if (bot == null) return;
        try {
            net.minecraft.world.level.Level lvl = ((Entity) bot).level();
            if (lvl == null) return;
            ItemStack held = bot.getItemInHand(hand);
            bot.gameMode.useItem(bot, lvl, held, hand);
            swing(bot, hand);
        } catch (Throwable ignored) {}
    }

    public static void swing(ServerPlayer bot, InteractionHand hand) {
        if (bot == null) return;
        try {
            CraftPlayer craftPlayer = (CraftPlayer) bot.getBukkitEntity();
            if (craftPlayer != null) {
                if (hand == InteractionHand.MAIN_HAND) {
                    craftPlayer.swingMainHand();
                } else {
                    craftPlayer.swingOffHand();
                }
                return;
            }
        } catch (Throwable ignored) {}
        try {
            net.minecraft.server.level.ServerLevel srvLvl = getServerLevel(bot);
            if (srvLvl != null) {
                ClientboundAnimatePacket packet = new ClientboundAnimatePacket(bot, hand == InteractionHand.MAIN_HAND ? 0 : 3);
                for (ServerPlayer viewer : srvLvl.players()) {
                    if (viewer != bot && viewer.connection != null) {
                        viewer.connection.send(packet);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void selectSlot(ServerPlayer bot, int slot) {
        if (bot != null && slot >= 0 && slot < 9) {
            CraftPlayer craftPlayer = (CraftPlayer) bot.getBukkitEntity();
            if (craftPlayer != null) {
                craftPlayer.getInventory().setHeldItemSlot(slot);
                broadcastEquipment(bot);
            }
        }
    }

    public static void broadcastEquipment(ServerPlayer bot) {
        net.minecraft.server.level.ServerLevel srvLvl = getServerLevel(bot);
        if (bot == null || srvLvl == null) return;
        try {
            List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>();
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                slots.add(Pair.of(slot, bot.getItemBySlot(slot)));
            }
            ClientboundSetEquipmentPacket packet = new ClientboundSetEquipmentPacket(bot.getId(), slots);
            for (ServerPlayer viewer : srvLvl.players()) {
                if (viewer != bot && viewer.connection != null) {
                    viewer.connection.send(packet);
                }
            }
        } catch (Exception ignored) {}
    }

    public static void broadcastMotion(ServerPlayer bot) {
        net.minecraft.server.level.ServerLevel srvLvl = getServerLevel(bot);
        if (bot == null || srvLvl == null) return;
        try {
            ClientboundSetEntityMotionPacket packet = new ClientboundSetEntityMotionPacket(bot);
            for (ServerPlayer viewer : srvLvl.players()) {
                if (viewer != bot && viewer.connection != null) {
                    viewer.connection.send(packet);
                }
            }
        } catch (Exception ignored) {}
    }

    public static void setLook(ServerPlayer bot, float yaw, float pitch) {
        if (bot == null) return;
        bot.setYRot(yaw);
        bot.setXRot(pitch);
        bot.setYHeadRot(yaw);
        bot.yBodyRot = yaw;
    }

    public static void setMovement(ServerPlayer bot, float strafe, float forward, boolean jump, boolean sprint) {
        if (bot == null) return;
        bot.xxa = strafe;
        bot.zza = forward;
        bot.setJumping(jump);
        bot.setSprinting(sprint);
    }
}
