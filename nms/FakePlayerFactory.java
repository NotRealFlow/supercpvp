package com.ultimatecpvp.nms;

import com.mojang.authlib.GameProfile;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.util.Text;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

public final class FakePlayerFactory {
    private static final String TEAM_NAME = "ucp_bot_team";

    private FakePlayerFactory() {}

    public static ServerPlayer createFakePlayer(String rawName, Location location, TierProfile profile) {
        ServerLevel level = ((CraftWorld) location.getWorld()).getHandle();
        ServerPlayer fakePlayer = createNmsFakePlayer(
                level, rawName,
                location.getX(), location.getY(), location.getZ(),
                location.getYaw(), location.getPitch()
        );

        // Scoreboard team with per-tier color above head (avoid duplicating tier name when entity name already states tier/role)
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            String teamId = TEAM_NAME;
            if (profile != null && profile.getTier() != null) {
                String tName = "scp_" + profile.getTier().name().toLowerCase();
                teamId = tName.length() > 16 ? tName.substring(0, 16) : tName;
            }
            Team team = board.getTeam(teamId);
            if (team == null) {
                team = board.registerNewTeam(teamId);
            }
            team.setAllowFriendlyFire(true);
            team.prefix(net.kyori.adventure.text.Component.empty());
            if (profile != null && profile.getTier() != null) {
                net.kyori.adventure.text.format.NamedTextColor color = switch (profile.getTier()) {
                    case BEGINNER -> net.kyori.adventure.text.format.NamedTextColor.GREEN;
                    case NOVICE -> net.kyori.adventure.text.format.NamedTextColor.YELLOW;
                    case INTERMEDIATE -> net.kyori.adventure.text.format.NamedTextColor.GOLD;
                    case ADVANCED -> net.kyori.adventure.text.format.NamedTextColor.AQUA;
                    case EXPERT -> net.kyori.adventure.text.format.NamedTextColor.DARK_PURPLE;
                    case COMPETITIVE -> net.kyori.adventure.text.format.NamedTextColor.RED;
                    case HACKER -> net.kyori.adventure.text.format.NamedTextColor.DARK_RED;
                    case CUSTOM -> net.kyori.adventure.text.format.NamedTextColor.LIGHT_PURPLE;
                    case DUMMY -> net.kyori.adventure.text.format.NamedTextColor.WHITE;
                };
                team.color(color);
            }
            team.addEntry(fakePlayer.getScoreboardName());
        } catch (Throwable ignored) {}

        return fakePlayer;
    }

    public static ServerPlayer createNmsFakePlayer(ServerLevel level, String rawName,
                                                   double x, double y, double z, float yaw, float pitch) {
        MinecraftServer server = level.getServer();

        // Ensure valid 16-character alphanumeric Minecraft name
        String safeName = rawName.replaceAll("[^A-Za-z0-9_]", "");
        if (safeName.isEmpty()) safeName = "PracticeBot";
        if (safeName.length() > 16) safeName = safeName.substring(0, 16);

        UUID uuid = UUID.randomUUID();
        GameProfile gameProfile = new GameProfile(uuid, safeName);
        ClientInformation clientInformation = ClientInformation.createDefault();

        ServerPlayer fakePlayer = new ServerPlayer(server, level, gameProfile, clientInformation);

        FakeConnection connection = new FakeConnection();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(gameProfile, false);
        FakePacketListener packetListener = new FakePacketListener(server, connection, fakePlayer, cookie);
        fakePlayer.connection = packetListener;

        fakePlayer.setPos(x, y, z);
        fakePlayer.setYRot(yaw);
        fakePlayer.setXRot(pitch);
        fakePlayer.setYHeadRot(yaw);
        fakePlayer.yBodyRot = yaw;

        // Send Player Info packet to all viewers in world before adding so clients render the fake player
        ClientboundPlayerInfoUpdatePacket infoPacket = new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(
                        ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED
                ),
                List.of(fakePlayer)
        );

        for (ServerPlayer viewer : level.players()) {
            if (viewer != fakePlayer && viewer.connection != null) {
                viewer.connection.send(infoPacket);
            }
        }

        level.addNewPlayer(fakePlayer);
        fakePlayer.setGameMode(GameType.SURVIVAL);
        packetListener.markFakeClientLoaded();
        FakePacketListener.clearSpawnInvulnerability(fakePlayer);
        return fakePlayer;
    }

    public static void despawn(ServerPlayer fakePlayer) {
        if (fakePlayer == null) return;
        try {
            if (((Entity) fakePlayer).isRemoved()) return;
        } catch (Throwable ignored) {}

        // 1. Dismount and clear any in-flight ender pearls owned by the fake bot (reflective for Paper 26.2/26.3 compat)
        try {
            ((Entity) fakePlayer).unRide();
        } catch (Throwable ignored) {}
        try {
            java.lang.reflect.Method pearlsMethod = fakePlayer.getClass().getMethod("getEnderPearls");
            Object res = pearlsMethod.invoke(fakePlayer);
            if (res instanceof java.util.Collection<?> col && !col.isEmpty()) {
                for (Object obj : new java.util.ArrayList<>(col)) {
                    if (obj instanceof Entity pearl && !pearl.isRemoved()) {
                        pearl.setRemoved(Entity.RemovalReason.UNLOADED_WITH_PLAYER);
                    }
                }
            }
        } catch (Throwable ignored) {}

        // 2. Remove entity & tracked waypoint FIRST before PlayerInfo removal
        net.minecraft.world.level.Level rawLvl = ((Entity) fakePlayer).level();
        if (rawLvl instanceof ServerLevel srvLvl) {
            try {
                srvLvl.removePlayerImmediately(fakePlayer, Entity.RemovalReason.DISCARDED);
            } catch (Throwable ignored) {}
        }

        // 3. Remove from scoreboard team (if running under Bukkit/Paper)
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team entryTeam = board.getEntryTeam(fakePlayer.getScoreboardName());
            if (entryTeam != null) {
                entryTeam.removeEntry(fakePlayer.getScoreboardName());
            }
        } catch (Throwable ignored) {}

        // 4. Send Player Info remove packet AFTER entity removal
        if (rawLvl instanceof ServerLevel srvLvl) {
            ClientboundPlayerInfoRemovePacket removePacket = new ClientboundPlayerInfoRemovePacket(List.of(fakePlayer.getUUID()));
            for (ServerPlayer viewer : new java.util.ArrayList<>(srvLvl.players())) {
                if (viewer != fakePlayer && viewer.connection != null) {
                    viewer.connection.send(removePacket);
                }
            }
        }
    }
}
