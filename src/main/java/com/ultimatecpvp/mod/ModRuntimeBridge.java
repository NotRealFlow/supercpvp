package com.ultimatecpvp.mod;

import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.drill.DrillType;

import java.util.Set;
import java.util.UUID;

/**
 * Decoupled runtime bridge implemented by {@link MojangModRuntime} for Minecraft 26.1.x and 26.x
 * across Fabric, NeoForge, and Forge. Keeps {@link UltimateCpvpModEngine} free of direct
 * {@code net.minecraft.*} class loading until a Minecraft server runtime is active.
 */
public interface ModRuntimeBridge {
    void ensureCommandsRegistered(Object rawServer);
    boolean hasActiveSessions();
    void onServerTick(Object rawServer);
    void stopAllSessions();
    void onPlayerDisconnect(Object rawPlayer);
    void onPlayerListenerDisconnect(Object rawListener);

    // Mixin combat, container, and arena rollback hooks
    boolean onContainerClick(Object rawListener, Object rawPacket);
    void onContainerClose(Object rawListener, Object rawPacket);
    boolean onUseItemOn(Object rawListener, Object rawPacket);
    boolean onUseItem(Object rawListener, Object rawPacket);
    boolean onInteract(Object rawListener, Object rawPacket);
    boolean onPlayerAction(Object rawListener, Object rawPacket);
    void onPlayerSwing(Object rawListener);
    boolean onEntityPreHurt(Object rawEntity, Object rawSource, float amount);
    boolean onTotemOrLethalCheck(Object rawEntity, Object rawSource, boolean poppedTotem);
    void onCompleteUsingItem(Object rawEntity);
    boolean onCrystalPreHurt(Object rawCrystal, Object rawSource, float amount);
    boolean onPlayerAttack(Object rawPlayer, Object rawTarget);
    void onExplosionBlocks(Object rawLevel, Object rawCenter, Object rawBlocks, boolean isFire);
    void onServerExplosionBlocks(Object rawExplosion, Object rawBlocks, boolean isFire);
    boolean onPreDestroyBlock(Object rawPlayer, Object rawLevel, Object rawPos);
    boolean onPreDestroyBlockFromGameMode(Object rawGameMode, Object rawPos);

    // Command dispatch helpers (accept raw CommandSourceStack as Object)
    boolean hasAdminPermission(Object rawSource);
    void sendSourceMessageBridge(Object rawSource, String msg);
    boolean notifyUpdateAvailable(Object rawSource, String currentVersion, String latestVersion, String url, Set<UUID> notifiedPlayers);
    boolean notifyAlphaIfNeeded(Object rawSource, String notice, Set<UUID> notifiedPlayers);
    boolean handleOpenMainMenu(Object rawSource);
    boolean handleOpenTierMenu(Object rawSource);
    boolean handleOpenLoadoutMenu(Object rawSource);
    boolean handleOpenTuningMenu(Object rawSource);
    boolean handleOpenArmorEnchantMenu(Object rawSource);
    boolean handleOpenDummyMenu(Object rawSource);
    boolean handleOpenMultiBotMenu(Object rawSource);
    boolean handleOpenDrillMenu(Object rawSource);
    boolean handleOpenDrillSettingsMenu(Object rawSource);
    boolean handleSetDummyMovement(Object rawSource, com.ultimatecpvp.bot.BotSettings.DummyMovement movement);
    boolean handleStartFight(Object rawSource, Tier tier, int count);
    boolean handleStartDrill(Object rawSource, DrillType type);
    boolean handleStartFfa(Object rawSource);
    boolean handleFfaRefill(Object rawSource);
    boolean handleRefill(Object rawSource);
    boolean handleKitAction(Object rawSource, String action);
    boolean handleGlobalReset(Object rawSource);
    boolean handleStats(Object rawSource, boolean textOnly);
    boolean handleLeaveSession(Object rawSource);
    boolean handleHelp(Object rawSource);
}
