package com.ultimatecpvp.nms;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

public class FakePacketListener extends ServerGamePacketListenerImpl {

    /**
     * Captures server-sent knockback motion packets targeting this fake player.
     * In vanilla Minecraft {@code Player.causeExtraKnockback}, melee attacks compute the
     * target's knockback velocity, send {@code ClientboundSetEntityMotionPacket} to the
     * target's connection, and then immediately reset {@code target.setDeltaMovement(oldVel)}
     * assuming a real client will apply the packet. Because fake bots have no real client,
     * we capture that exact vanilla velocity here and apply it on the bot's next physics tick.
     */
    private volatile Vec3 pendingKnockbackMotion = null;

    public FakePacketListener(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
        super(server, connection, player, cookie);
        markFakeClientLoaded();
        clearSpawnInvulnerability(player);
    }

    public Vec3 consumePendingKnockbackMotion() {
        Vec3 motion = this.pendingKnockbackMotion;
        this.pendingKnockbackMotion = null;
        return motion;
    }

    private void captureMotionPacket(Packet<?> packet) {
        if (!(packet instanceof ClientboundSetEntityMotionPacket motionPkt)) {
            return;
        }
        try {
            if (this.player != null && motionPkt.id() == ((Entity) this.player).getId()) {
                Vec3 vec = motionPkt.movement();
                if (vec != null) {
                    this.pendingKnockbackMotion = vec;
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * In Minecraft 26.1.x and 26.x, {@code ServerPlayer.isInvulnerableTo(ServerLevel, DamageSource)}
     * returns {@code true} whenever {@code !this.connection.hasClientLoaded()}.
     * Because fake bots only run {@code doTick()} and never receive client load packets,
     * returning {@code true} here (and zeroing {@code clientLoadedTimeoutTimer}) is essential
     * so End Crystals, Respawn Anchors, and melee attacks deal full damage to bots.
     */
    public boolean hasClientLoaded() {
        return true;
    }

    public final void markFakeClientLoaded() {
        try {
            for (Field f : ServerGamePacketListenerImpl.class.getDeclaredFields()) {
                int mods = f.getModifiers();
                if (Modifier.isStatic(mods) || Modifier.isFinal(mods)) continue;
                String name = f.getName();
                try {
                    if (f.getType() == int.class && (name.equals("clientLoadedTimeoutTimer") || name.contains("clientLoaded"))) {
                        f.setAccessible(true);
                        f.setInt(this, 0);
                    } else if (f.getType() == boolean.class && name.equals("waitingForRespawn")) {
                        f.setAccessible(true);
                        f.setBoolean(this, false);
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    public static void clearSpawnInvulnerability(ServerPlayer player) {
        if (player == null) return;
        try {
            java.lang.reflect.Method m = player.getClass().getMethod("setClientLoaded", boolean.class);
            m.setAccessible(true);
            m.invoke(player, true);
        } catch (Throwable ignored) {}
        try {
            Class<?> c = player.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    int mods = f.getModifiers();
                    if (Modifier.isStatic(mods) || Modifier.isFinal(mods)) continue;
                    String name = f.getName().toLowerCase();
                    try {
                        if (f.getType() == int.class && (name.contains("invuln") || name.equals("damagecooldowntime")
                                || name.equals("clientloadedtimeouttimer"))) {
                            f.setAccessible(true);
                            f.setInt(player, 0);
                        } else if (f.getType() == boolean.class && (name.equals("invulnerable")
                                || name.equals("permanentlyinvulnerable"))) {
                            f.setAccessible(true);
                            f.setBoolean(player, false);
                        } else if (f.getType() == boolean.class && name.equals("clientloaded")) {
                            f.setAccessible(true);
                            f.setBoolean(player, true);
                        }
                    } catch (Throwable ignored) {}
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void send(Packet<?> packet) {
        // Capture self-targeted motion packets (e.g., vanilla melee knockback) before dropping
        captureMotionPacket(packet);
    }

    @Override
    public void send(Packet<?> packet, ChannelFutureListener listener) {
        // Capture self-targeted motion packets before dropping cleanly without passing null to Netty listeners
        captureMotionPacket(packet);
    }

    @Override
    public void onDisconnect(DisconnectionDetails details) {
        // Suppress disconnection handling for fake player
    }
}
