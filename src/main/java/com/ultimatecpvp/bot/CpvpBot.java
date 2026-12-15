package com.ultimatecpvp.bot;

import com.ultimatecpvp.bot.brain.Aim;
import com.ultimatecpvp.bot.brain.BotBrain;
import com.ultimatecpvp.bot.brain.HumanizedTimer;
import com.ultimatecpvp.bot.brain.Perception;
import com.ultimatecpvp.fight.BlockRollback;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.nms.FakePlayerFactory;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

public class CpvpBot {
    private final ServerPlayer nmsPlayer;
    private final Player bukkitPlayer;
    private final Player opponent;
    private final BotSettings settings;
    private final TierProfile profile;

    private final Perception perception;
    private final Aim aim;
    private final HumanizedTimer timer;
    private final BotBrain brain;
    private final FightTracker tracker;
    private BlockRollback rollback;
    private List<CpvpBot> teammateBots = Collections.emptyList();

    private boolean active = true;
    private boolean passive = false;
    private boolean loggedError = false;
    private int physicsTicks = 0;
    private int lastDamageTick = -1000;
    private Location arenaCenter;

    public CpvpBot(String name, Location spawnLoc, Player opponent, BotSettings settings, TierProfile profile, FightTracker tracker) {
        this.opponent = opponent;
        this.settings = settings;
        this.profile = profile;
        this.tracker = tracker;
        this.arenaCenter = spawnLoc != null ? spawnLoc.clone() : null;

        this.nmsPlayer = FakePlayerFactory.createFakePlayer(name, spawnLoc, profile);
        this.bukkitPlayer = (Player) nmsPlayer.getBukkitEntity();
        if (nmsPlayer.connection instanceof com.ultimatecpvp.nms.FakePacketListener fpl) {
            fpl.markFakeClientLoaded();
        }
        com.ultimatecpvp.nms.FakePacketListener.clearSpawnInvulnerability(nmsPlayer);

        this.perception = new Perception(bukkitPlayer, opponent);
        this.aim = new Aim();
        this.timer = new HumanizedTimer();
        this.brain = new BotBrain(this);
    }

    public void tick() {
        tickPhysics();
        tickBrain();
    }

    public void tickPhysics() {
        if (!active || !bukkitPlayer.isValid()) return;
        try {
            physicsTicks++;
            if (physicsTicks <= 2) {
                if (nmsPlayer.connection instanceof com.ultimatecpvp.nms.FakePacketListener fpl) {
                    fpl.markFakeClientLoaded();
                }
                com.ultimatecpvp.nms.FakePacketListener.clearSpawnInvulnerability(nmsPlayer);
            }
            boolean wasJustHurt = nmsPlayer.hurtTime >= 8;
            if (wasJustHurt) {
                lastDamageTick = physicsTicks;
            }
            double preX = bukkitPlayer.getVelocity().getX();
            double preZ = bukkitPlayer.getVelocity().getZ();

            // Re-apply vanilla melee knockback captured from ClientboundSetEntityMotionPacket
            // (vanilla Player.causeExtraKnockback sends that packet to the target and resets deltaMovement)
            boolean appliedMeleeKb = false;
            if (nmsPlayer.connection instanceof com.ultimatecpvp.nms.FakePacketListener fpl) {
                net.minecraft.world.phys.Vec3 pendingKb = fpl.consumePendingKnockbackMotion();
                if (pendingKb != null && !hasNoKnockback()) {
                    net.minecraft.world.phys.Vec3 curVel = nmsPlayer.getDeltaMovement();
                    if (pendingKb.distanceToSqr(curVel) > 1.0e-5) {
                        nmsPlayer.setDeltaMovement(pendingKb);
                        if (pendingKb.y > 0.05) {
                            nmsPlayer.setOnGround(false);
                        }
                        nmsPlayer.zza = 0.0f;
                        nmsPlayer.setSprinting(false);
                        appliedMeleeKb = true;
                        wasJustHurt = true;
                        lastDamageTick = physicsTicks;
                    }
                }
            }

            nmsPlayer.doTick();

            // Anti-KB / Velocity cheat for Hacker tier (or Custom/Dummy Bot with No-KB enabled)
            if (hasNoKnockback() && (wasJustHurt || nmsPlayer.hurtTime >= 7)) {
                Vector cur = bukkitPlayer.getVelocity();
                bukkitPlayer.setVelocity(new Vector(preX * 0.15, Math.min(cur.getY(), 0.08), preZ * 0.15));
            }

            if (appliedMeleeKb || wasJustHurt || nmsPlayer.hurtTime >= 8) {
                lastDamageTick = physicsTicks;
                com.ultimatecpvp.nms.NmsActions.broadcastMotion(nmsPlayer);
            }
            // Ensure all viewers always see bot armor & held items after entity tracker initialization
            if (physicsTicks == 1 || physicsTicks == 4 || physicsTicks % 20 == 0) {
                com.ultimatecpvp.nms.NmsActions.broadcastEquipment(nmsPlayer);
            }
        } catch (Exception e) {
            if (!loggedError) {
                loggedError = true;
                Bukkit.getLogger().log(Level.WARNING, "Error in bot NMS physics tick: " + e.getMessage(), e);
            }
        }
    }

    public void tickBrain() {
        if (!active || passive || !bukkitPlayer.isValid() || opponent == null || !opponent.isValid()) return;

        // Instant 0-tick Auto-Totem (Hacker or Dummy with 0t retotem) & Speed boost
        if (isInstantAutoTotem()) {
            instantHackerAutoTotem();
        }
        if (hasSpeedCheat() && physicsTicks % 30 == 1) {
            bukkitPlayer.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, isHackerMode() ? 2 : 1, false, false));
            if (isHackerMode() && settings.isEnablePotions()) {
                bukkitPlayer.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 80, 1, false, false));
            }
        }

        // Update perception of environment
        perception.update(this);

        // Tick AI brain
        brain.tick();

        if (isInstantAutoTotem()) {
            instantHackerAutoTotem();
        }
    }

    public void instantHackerAutoTotem() {
        if (!active || bukkitPlayer == null || !bukkitPlayer.isValid() || !canBotUseTotems()) return;
        PlayerInventory inv = bukkitPlayer.getInventory();
        ItemStack offhand = inv.getItemInOffHand();
        if (offhand != null && offhand.getType() == Material.TOTEM_OF_UNDYING) {
            return;
        }
        if (hasDummyInfiniteTotems()) {
            inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            com.ultimatecpvp.nms.NmsActions.broadcastEquipment(nmsPlayer);
            return;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack item = inv.getItem(i);
            if (item != null && item.getType() == Material.TOTEM_OF_UNDYING) {
                if (item.getAmount() > 1) {
                    item.setAmount(item.getAmount() - 1);
                } else {
                    inv.setItem(i, null);
                }
                inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
                com.ultimatecpvp.nms.NmsActions.broadcastEquipment(nmsPlayer);
                break;
            }
        }
    }

    public void popTotem() {
        if (tracker != null) {
            tracker.getBotStats().recordTotemPop();
        }
        if (isInstantAutoTotem()) {
            instantHackerAutoTotem();
        }
        com.ultimatecpvp.nms.NmsActions.broadcastEquipment(nmsPlayer);
    }

    public void applyKnockback(Vector velocity) {
        if (bukkitPlayer != null && velocity != null && nmsPlayer != null) {
            if (hasNoKnockback()) {
                return;
            }
            bukkitPlayer.setVelocity(velocity);
            com.ultimatecpvp.nms.NmsActions.broadcastMotion(nmsPlayer);
        }
    }

    public void destroy() {
        this.active = false;
        FakePlayerFactory.despawn(nmsPlayer);
    }

    public int findHotbarSlot(Material material) {
        ItemStack[] contents = bukkitPlayer.getInventory().getContents();
        for (int i = 0; i < 9; i++) {
            if (contents[i] != null && contents[i].getType() == material) {
                return i;
            }
        }
        return -1;
    }

    public ServerPlayer getNmsPlayer() { return nmsPlayer; }
    public Player getBukkitPlayer() { return bukkitPlayer; }
    public Player getOpponent() { return opponent; }
    public BotSettings getSettings() { return settings; }
    public TierProfile getProfile() { return profile; }
    public Perception getPerception() { return perception; }
    public Aim getAim() { return aim; }
    public HumanizedTimer getTimer() { return timer; }
    public BotBrain getBrain() { return brain; }
    public FightTracker getTracker() { return tracker; }
    public BlockRollback getRollback() { return rollback; }
    public void setRollback(BlockRollback rollback) { this.rollback = rollback; }
    public void recordBlockChange(Block block) {
        if (rollback != null && block != null) {
            rollback.recordBlock(block);
        }
    }
    public boolean isActive() { return active; }
    public boolean isPassive() { return passive; }
    public void setPassive(boolean passive) { this.passive = passive; }
    public List<CpvpBot> getTeammateBots() { return teammateBots; }
    public void setTeammateBots(List<CpvpBot> teammateBots) {
        this.teammateBots = teammateBots != null ? teammateBots : Collections.emptyList();
    }

    public int getPhysicsTicks() { return physicsTicks; }
    public int getLastDamageTick() { return lastDamageTick; }
    public Location getArenaCenter() { return arenaCenter; }
    public void setArenaCenter(Location arenaCenter) {
        this.arenaCenter = arenaCenter != null ? arenaCenter.clone() : null;
    }

    public boolean isDummyMode() {
        return profile.getTier() == Tier.DUMMY
                || (profile.getTier() == Tier.CUSTOM && settings.isCustomBotDummyMode());
    }

    public boolean canBotUseTotems() {
        return !isDummyMode() || settings.getDummyTotemMode() != BotSettings.DummyTotemMode.NONE;
    }

    public boolean hasDummyInfiniteTotems() {
        if (isDummyMode()) {
            return switch (settings.getDummyTotemMode()) {
                case INFINITE -> true;
                case NONE -> false;
                case USE_LOADOUT -> settings.isInfiniteTotems();
            };
        }
        return settings.isInfiniteTotems();
    }

    public boolean isInstantAutoTotem() {
        return isHackerMode()
                || (isDummyMode() && canBotUseTotems() && settings.getDummyRetotemTicks() == 0);
    }

    public boolean isHackerMode() {
        return profile.getTier() == Tier.HACKER;
    }

    public boolean hasSpeedCheat() {
        return profile.getTier() == Tier.HACKER
                || (profile.getTier() == Tier.CUSTOM && settings.isCustomSpeedBoost())
                || (isDummyMode() && settings.isDummySpeedBoost());
    }

    public boolean hasNoKnockback() {
        return profile.getTier() == Tier.HACKER
                || (profile.getTier() == Tier.CUSTOM && settings.isCustomNoKnockback())
                || (isDummyMode() && settings.isDummyNoKnockback());
    }

    public double getEffectiveAccuracy() {
        if (profile.getTier() == Tier.HACKER) return 1.0;
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomAccuracy() != null) {
            return settings.getCustomAccuracy();
        }
        return profile.getAimAccuracy();
    }

    public int getEffectiveCrystalSpeedTicks() {
        if (profile.getTier() == Tier.HACKER) return 0;
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomCrystalSpeedTicks() != null) {
            return settings.getCustomCrystalSpeedTicks();
        }
        return profile.getCrystalSpeedTicks();
    }

    public Integer getEffectiveCustomRetotemTicks() {
        if (isDummyMode()) return settings.getDummyRetotemTicks();
        if (profile.getTier() == Tier.HACKER) return 0;
        if (profile.getTier() == Tier.CUSTOM) {
            return settings.getCustomRetotemDelayTicks();
        }
        return null;
    }

    public int getEffectiveCps() {
        if (profile.getTier() == Tier.HACKER) return 20;
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomCps() != null) {
            return settings.getCustomCps();
        }
        return profile.getCps();
    }

    public Integer getEffectiveCustomReactionMs() {
        if (profile.getTier() == Tier.HACKER) return 0;
        if (profile.getTier() == Tier.CUSTOM) {
            return settings.getCustomReactionMs();
        }
        return null;
    }
}
