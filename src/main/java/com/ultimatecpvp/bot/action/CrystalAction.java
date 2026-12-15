package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.brain.Perception;
import com.ultimatecpvp.bot.calc.DamageCalc;
import com.ultimatecpvp.bot.calc.PlacementFinder;
import com.ultimatecpvp.nms.NmsActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

import java.util.List;

public class CrystalAction implements BotAction {
    private int breakCooldownTicks = 0;
    private int nextBeginnerCrystalTick = 0;
    private EnderCrystal pendingCrystalToBreak = null;
    private Location pendingCrystalBase = null;
    private PlacementFinder.Candidate cachedCandidate = null;
    private PlacementFinder.Candidate shortCachedCandidate = null;
    private int shortCachedTick = -100;
    private Location shortCachedBotLoc = null;
    private Location shortCachedOppLoc = null;

    @Override
    public double evaluate(CpvpBot bot) {
        if (!bot.getSettings().isEnableCrystals()) return 0.0;
        if (bot.findHotbarSlot(Material.END_CRYSTAL) < 0) return 0.0;

        // Clear stale pending break if crystal was already destroyed externally so we never stall
        if (pendingCrystalToBreak != null && !pendingCrystalToBreak.isValid()) {
            pendingCrystalToBreak = null;
            breakCooldownTicks = 0;
            bot.getPerception().clearPendingSelfCrystalLoc();
        }

        // Continue any multi-tick crystal chain / scheduled break without interruption
        if (pendingCrystalBase != null || breakCooldownTicks > 0) {
            return 97.0;
        }

        double distance = bot.getPerception().getDistance();
        double maxEvalDist = bot.isHackerMode() ? 8.2 : 7.2;
        if (distance > maxEvalDist) {
            cachedCandidate = null;
            return 0.0;
        }

        Tier tier = bot.getProfile().getTier();
        if (tier == Tier.BEGINNER && bot.getPerception().getAgeTicks() < nextBeginnerCrystalTick) {
            cachedCandidate = null;
            return 0.0;
        }
        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();
        boolean cautionReset = !bot.isHackerMode() && bot.getPerception().isBotCautionResetActive();

        // Pre-verify that at least one valid, safe crystal placement/detonation exists
        cachedCandidate = selectBestCandidate(bot);
        if (cachedCandidate == null) {
            return 0.0;
        }

        // Conservative mode when out of totems: keep crystaling conservatively with strict safety caps!
        if (outOfTotems) {
            if (tier != Tier.BEGINNER && bot.getPerception().isOpponentNoTotemReacted() && distance <= 5.2) {
                return 92.0;
            }
            if (tier != Tier.BEGINNER && bot.getBukkitPlayer().getHealth() >= 12.0) {
                return 83.0; // Outscores melee (80) when a safe crystal trade is available!
            }
            return tier == Tier.BEGINNER ? 34.0 : 58.0; // Low HP: prioritize Heal/Defensive/Escape first, but still crystal if clear
        }

        // Slow-down / defensive reset window after fast totem pops or self-error pops
        if (cautionReset) {
            return tier == Tier.BEGINNER ? 28.0 : 64.0;
        }

        // Fumble Punish: If opponent has no totem (after human reaction latency), lethal crystal strike! (Novice+)
        if (tier != Tier.BEGINNER && bot.getPerception().isOpponentNoTotemReacted() && distance <= 5.5) {
            return 98.0;
        }

        // Pop-Push Follow-up Window: Opponent just popped a totem (< 2s ago), chain crystal for double-pop! (Novice+)
        if (tier != Tier.BEGINNER && bot.getPerception().getOpponentRecentlyPoppedTicks() > 0 && distance <= 5.5) {
            return 96.0;
        }

        // If opponent is eating, looking away, or airborne after blast, punish! (Novice+ crystal punish; Beginner stays sword-focused)
        if (tier != Tier.BEGINNER && bot.getPerception().isOpponentFumbleReacted() && distance <= 5.2) {
            return 94.0;
        }

        // Shield disabled follow-up (Novice+)
        if (tier != Tier.BEGINNER && bot.getPerception().getOpponentShieldBrokenTicks() > 0 && distance <= 5.5) {
            return 90.0;
        }

        // Anti-crystal-spam pre-break: prioritize detonating an existing threat crystal right next to opponent (Novice+)
        if (tier != Tier.BEGINNER && bot.getPerception().isOpponentCrystalSpamming() && cachedCandidate.getExistingCrystal() != null) {
            return 91.0;
        }

        if (tier == Tier.BEGINNER) {
            if (distance > 5.2) return 0.0;
            return 34.0;
        } else if (tier == Tier.NOVICE) {
            if (distance > 6.5) return 8.0;
            return 58.0;
        } else if (tier == Tier.INTERMEDIATE) {
            if (distance > 7.0) return 10.0;
            return 72.0;
        } else {
            // Advanced, Expert, Competitive: high crystal priority
            if (distance > 7.0) return 10.0;
            return 83.0;
        }
    }

    @Override
    public boolean execute(CpvpBot bot) {
        // Step 2 of sequential obsidian -> crystal placement across ticks
        if (pendingCrystalBase != null) {
            Location baseLoc = pendingCrystalBase;
            pendingCrystalBase = null;
            return placeAndScheduleBreak(bot, baseLoc);
        }

        if (breakCooldownTicks > 0) {
            breakCooldownTicks--;
            if (breakCooldownTicks == 0) {
                if (pendingCrystalToBreak != null && pendingCrystalToBreak.isValid()) {
                    if (!isBreakSafeForSelf(bot, pendingCrystalToBreak.getLocation())) {
                        // Safety abort: stepping/canceling break prevents popping our own totem
                        pendingCrystalToBreak = null;
                        bot.getPerception().clearPendingSelfCrystalLoc();
                        if (bot.getProfile().getTier() == Tier.BEGINNER) {
                            nextBeginnerCrystalTick = bot.getPerception().getAgeTicks() + 30;
                        }
                        return false;
                    }
                    if (!shouldHoldForImmunityFrames(bot, pendingCrystalToBreak.getLocation())) {
                        breakCrystal(bot, pendingCrystalToBreak);
                        pendingCrystalToBreak = null;
                    } else {
                        breakCooldownTicks = 1;
                    }
                } else if (bot.getOpponent() != null && bot.getOpponent().isValid()) {
                    for (org.bukkit.entity.Entity e : bot.getBukkitPlayer().getWorld().getNearbyEntities(bot.getOpponent().getLocation(), 3.5, 3.5, 3.5)) {
                        if (e instanceof EnderCrystal crystal && crystal.isValid() && isBreakSafeForSelf(bot, crystal.getLocation())) {
                            breakCrystal(bot, crystal);
                            break;
                        }
                    }
                }
            }
            return breakCooldownTicks > 0;
        }

        // Mistake check (lower tiers only; Competitive has virtually zero mistake rate)
        if (bot.getTimer().rollMistake(bot.getProfile().getMistakeChance())) {
            cachedCandidate = null;
            if (bot.getProfile().getTier() == Tier.BEGINNER) {
                nextBeginnerCrystalTick = bot.getPerception().getAgeTicks() + 25;
            }
            breakCooldownTicks = 2;
            return false;
        }

        PlacementFinder.Candidate best = cachedCandidate != null ? cachedCandidate : selectBestCandidate(bot);
        cachedCandidate = null;
        if (best == null) return false;

        // If crystal already exists on best candidate, verify self-safety & break it immediately
        if (best.getExistingCrystal() != null && best.getExistingCrystal().isValid()) {
            if (!isBreakSafeForSelf(bot, best.getExistingCrystal().getLocation())) {
                return false;
            }
            breakCrystal(bot, best.getExistingCrystal());
            return false;
        }

        PlayerInventory inv = bot.getBukkitPlayer().getInventory();
        Location baseLoc = best.getBaseBlock().getLocation();
        bot.getPerception().setPendingSelfCrystalLoc(baseLoc.clone().add(0.5, 1.0, 0.5));

        // 1. Place obsidian if required, then wait 1 tick before switching to End Crystal (0-tick same-tick on HACKER!)
        if (best.isNeedsObsidian()) {
            int obsSlot = bot.findHotbarSlot(Material.OBSIDIAN);
            if (obsSlot >= 0) {
                inv.setHeldItemSlot(obsSlot);
                bot.recordBlockChange(baseLoc.getBlock());
                BlockPos floorPos = new BlockPos(baseLoc.getBlockX(), baseLoc.getBlockY() - 1, baseLoc.getBlockZ());
                aimAt(bot, baseLoc.clone().add(0.5, 0.5, 0.5));
                NmsActions.useItemOn(bot.getNmsPlayer(), InteractionHand.MAIN_HAND, floorPos, Direction.UP);
                NmsActions.broadcastEquipment(bot.getNmsPlayer());
                if (bot.isHackerMode()) {
                    return placeAndScheduleBreak(bot, baseLoc);
                }
                this.pendingCrystalBase = baseLoc;
                return true;
            }
            bot.getPerception().clearPendingSelfCrystalLoc();
            return false;
        }

        // 2. Base block is already obsidian/bedrock -> place crystal immediately
        return placeAndScheduleBreak(bot, baseLoc);
    }

    private PlacementFinder.Candidate selectBestCandidate(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid()) return null;

        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();
        boolean cautionReset = bot.getPerception().isBotCautionResetActive();
        Tier tier = bot.getProfile().getTier();
        if (tier == Tier.DUMMY) return null;

        // 2-tick candidate cache when neither bot nor opponent moved > 0.25 blocks
        int curTick = bot.getPerception().getAgeTicks();
        Location curBotLoc = bukkitBot.getLocation();
        Location curOppLoc = opponent.getLocation();
        if (shortCachedCandidate != null
                && (curTick - shortCachedTick) <= 1
                && shortCachedBotLoc != null && shortCachedOppLoc != null
                && shortCachedBotLoc.getWorld() == curBotLoc.getWorld()
                && shortCachedOppLoc.getWorld() == curOppLoc.getWorld()
                && curBotLoc.distanceSquared(shortCachedBotLoc) <= 0.0625
                && curOppLoc.distanceSquared(shortCachedOppLoc) <= 0.0625) {
            PlacementFinder.Candidate cc = shortCachedCandidate;
            boolean stillValid;
            if (cc.getExistingCrystal() != null) {
                stillValid = cc.getExistingCrystal().isValid();
            } else {
                Material baseMat = cc.getBaseBlock().getType();
                boolean baseOk = cc.isNeedsObsidian()
                        ? (cc.getBaseBlock().isPassable() && !cc.getBaseBlock().isLiquid())
                        : (baseMat == Material.OBSIDIAN || baseMat == Material.BEDROCK);
                stillValid = baseOk && cc.getBaseBlock().getRelative(0, 1, 0).isPassable();
            }
            if (stillValid) {
                double botEffHp = bukkitBot.getHealth() + bukkitBot.getAbsorptionAmount();
                double oppEffHp = opponent.getHealth() + opponent.getAbsorptionAmount();
                if (passesSafetyFilter(bukkitBot, cc, botEffHp, oppEffHp, outOfTotems, cautionReset, tier.isHighSkill(), bot)) {
                    return cc;
                }
            }
        }

        double selfWeight;
        if (outOfTotems) {
            selfWeight = 2.6;
        } else if (cautionReset) {
            selfWeight = 2.2;
        } else {
            selfWeight = switch (tier) {
                case BEGINNER -> 2.2;
                case NOVICE -> 1.5;
                case INTERMEDIATE -> 1.35;
                case ADVANCED -> 1.20;
                case EXPERT, CUSTOM -> 1.15;
                case COMPETITIVE -> 1.05;
                case HACKER -> 0.85;
                case DUMMY -> 2.0;
            };
        }

        boolean allowLethalTrade = !outOfTotems && !cautionReset && bot.getPerception().isOpponentHasNoTotem();

        Location predictedTarget = null;
        if (tier.isHighSkill()) {
            Vector vel = opponent.getVelocity().clone();
            if (vel.lengthSquared() > 0.002) {
                double dyPredict = opponent.isOnGround() ? 0.0 : Math.max(-1.4, vel.getY() * 2.5 - 0.15);
                predictedTarget = curOppLoc.clone().add(vel.getX() * 2.6, dyPredict, vel.getZ() * 2.6);
            }
        }

        double maxReach = bot.isHackerMode() ? 5.25 : PlacementFinder.MAX_REACH;
        List<PlacementFinder.Candidate> rawCandidates = PlacementFinder.findCrystalPlacements(
                bukkitBot,
                opponent,
                predictedTarget,
                selfWeight,
                allowLethalTrade,
                maxReach
        );
        if (rawCandidates.isEmpty()) {
            shortCachedCandidate = null;
            return null;
        }

        double botEffectiveHp = bukkitBot.getHealth() + bukkitBot.getAbsorptionAmount();
        double oppEffectiveHp = opponent.getHealth() + opponent.getAbsorptionAmount();
        boolean obsAvailable = bot.findHotbarSlot(Material.OBSIDIAN) >= 0;
        boolean isHighTier = tier.isHighSkill();

        PlacementFinder.Candidate chosen = null;
        // Pass 1: Existing crystals in range that meet safety filters
        for (PlacementFinder.Candidate c : rawCandidates) {
            if (c.getExistingCrystal() == null || !c.getExistingCrystal().isValid()) continue;
            if (!passesSafetyFilter(bukkitBot, c, botEffectiveHp, oppEffectiveHp, outOfTotems, cautionReset, isHighTier, bot)) {
                continue;
            }
            if (c.getTargetDamage() >= 5.0) {
                chosen = c;
                break;
            }
        }

        // Pass 2: Best new crystal placement (obsidian + crystal or existing obsidian)
        if (chosen == null) {
            for (PlacementFinder.Candidate c : rawCandidates) {
                if (c.isNeedsObsidian() && !obsAvailable) {
                    continue;
                }
                if (!passesSafetyFilter(bukkitBot, c, botEffectiveHp, oppEffectiveHp, outOfTotems, cautionReset, isHighTier, bot)) {
                    continue;
                }
                double minTargetDmg = outOfTotems ? 5.0 : 3.5;
                if (c.getTargetDamage() >= minTargetDmg) {
                    chosen = c;
                    break;
                }
            }
        }
        shortCachedCandidate = chosen;
        shortCachedTick = curTick;
        shortCachedBotLoc = curBotLoc;
        shortCachedOppLoc = curOppLoc;
        return chosen;
    }

    private boolean passesSafetyFilter(Player bukkitBot, PlacementFinder.Candidate c,
                                       double botEffectiveHp, double oppEffectiveHp,
                                       boolean outOfTotems, boolean cautionReset, boolean isHighTier, CpvpBot bot) {
        double selfDmg = c.getSelfDamage();
        double targetDmg = c.getTargetDamage();
        double rawSelfDmg = c.getRawSelfDamage();

        boolean hasSafeIFrames = Perception.hasSafeExplosionIFrames(
                bukkitBot.getNoDamageTicks(), bukkitBot.getLastDamage(), rawSelfDmg);
        boolean lethalFinisher = bot.getPerception().isOpponentHasNoTotem() && targetDmg >= oppEffectiveHp;

        if (outOfTotems) {
            double maxSelf = botEffectiveHp >= 13.0 ? 6.5 : 4.2;
            double safetyBuffer = 5.0;
            if (!hasSafeIFrames && (selfDmg > maxSelf || selfDmg >= (botEffectiveHp - safetyBuffer))) {
                return false;
            }
            return lethalFinisher || targetDmg >= selfDmg * 1.15;
        }

        if (cautionReset && !hasSafeIFrames && !lethalFinisher) {
            if (selfDmg > 4.0 || selfDmg >= (botEffectiveHp - 4.5) || targetDmg < selfDmg * 1.35) {
                return false;
            }
        }

        // Prevent self-popping totems unless shielded by hurt i-frames or executing a totemless finisher
        if (!hasSafeIFrames && !lethalFinisher) {
            if (selfDmg >= (botEffectiveHp - 2.5)) {
                return false;
            }
            if (isHighTier && !bot.isHackerMode() && selfDmg > 5.5 && targetDmg < (selfDmg * 1.15)) {
                return false;
            }
        }

        // 1vX Teammate Friendly-Fire Awareness: do not lethally blow up a low-HP teammate bot
        if (!bot.getTeammateBots().isEmpty() && !lethalFinisher) {
            for (CpvpBot mate : bot.getTeammateBots()) {
                if (mate == null || mate == bot || !mate.isActive() || !mate.getBukkitPlayer().isValid()) continue;
                Player mPlayer = mate.getBukkitPlayer();
                double mateHp = mPlayer.getHealth() + mPlayer.getAbsorptionAmount();
                double mateDmg = DamageCalc.calculateCrystalDamage(c.getCrystalLoc(), mPlayer);
                if (mateDmg >= (mateHp - 2.0) && mateDmg > 6.0) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isBreakSafeForSelf(CpvpBot bot, Location crystalLoc) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid() || crystalLoc.getWorld() == null) return false;

        DamageCalc.DamageProfile botProf = DamageCalc.DamageProfile.capture(bukkitBot);
        DamageCalc.DamageResult selfRes = DamageCalc.calculateDamageFast(
                crystalLoc.getWorld(), crystalLoc, crystalLoc.distance(bukkitBot.getLocation()), botProf, DamageCalc.CRYSTAL_RADIUS);
        double selfDmg = selfRes.finalDamage;
        double rawSelfDmg = selfRes.rawDamage;
        double targetDmg = DamageCalc.calculateCrystalDamage(crystalLoc, opponent);
        double botEffectiveHp = bukkitBot.getHealth() + bukkitBot.getAbsorptionAmount();
        double oppEffectiveHp = opponent.getHealth() + opponent.getAbsorptionAmount();

        if (Perception.hasSafeExplosionIFrames(bukkitBot.getNoDamageTicks(), bukkitBot.getLastDamage(), rawSelfDmg)) {
            return true;
        }
        if (bot.getPerception().isOpponentHasNoTotem() && targetDmg >= oppEffectiveHp) {
            return true;
        }
        if (bot.getPerception().isBotOutOfTotems()) {
            return selfDmg < (botEffectiveHp - 4.5) && selfDmg <= 6.8;
        }
        if (bot.getPerception().isBotCautionResetActive()) {
            return selfDmg <= 4.5 && selfDmg < (botEffectiveHp - 4.0);
        }
        return selfDmg < (botEffectiveHp - 2.5);
    }

    private boolean placeAndScheduleBreak(CpvpBot bot, Location baseLoc) {
        int crystalSlot = bot.findHotbarSlot(Material.END_CRYSTAL);
        if (crystalSlot < 0) {
            bot.getPerception().clearPendingSelfCrystalLoc();
            return false;
        }

        PlayerInventory inv = bot.getBukkitPlayer().getInventory();
        inv.setHeldItemSlot(crystalSlot);
        BlockPos basePos = new BlockPos(baseLoc.getBlockX(), baseLoc.getBlockY(), baseLoc.getBlockZ());
        aimAt(bot, baseLoc.clone().add(0.5, 1.0, 0.5));
        NmsActions.useItemOn(bot.getNmsPlayer(), InteractionHand.MAIN_HAND, basePos, Direction.UP);
        NmsActions.broadcastEquipment(bot.getNmsPlayer());

        int speedTicks = bot.getEffectiveCrystalSpeedTicks();
        if (!bot.isHackerMode() && bot.getProfile().getTier() != Tier.CUSTOM) {
            speedTicks = Math.max(2, speedTicks);
        }
        if (!bot.isHackerMode() && bot.getPerception().isBotCautionResetActive()) {
            speedTicks = Math.max(speedTicks + 2, 3);
        }

        Location targetBreakLoc = baseLoc.clone().add(0.5, 1.0, 0.5);
        bot.getPerception().setPendingSelfCrystalLoc(targetBreakLoc);

        if (speedTicks <= 0) {
            boolean broken = false;
            for (org.bukkit.entity.Entity e : bot.getBukkitPlayer().getWorld().getNearbyEntities(targetBreakLoc, 1.5, 1.5, 1.5)) {
                if (e instanceof EnderCrystal crystal && crystal.isValid()) {
                    if (!isBreakSafeForSelf(bot, crystal.getLocation())) {
                        bot.getPerception().clearPendingSelfCrystalLoc();
                        return false;
                    }
                    breakCrystal(bot, crystal);
                    broken = true;
                    break;
                }
            }
            if (!broken) {
                breakCooldownTicks = 1;
                return true;
            }
            return false;
        } else {
            for (org.bukkit.entity.Entity e : bot.getBukkitPlayer().getWorld().getNearbyEntities(targetBreakLoc, 1.5, 1.5, 1.5)) {
                if (e instanceof EnderCrystal crystal && crystal.isValid()) {
                    pendingCrystalToBreak = crystal;
                    breakCooldownTicks = speedTicks;
                    return true;
                }
            }
        }
        bot.getPerception().clearPendingSelfCrystalLoc();
        return false;
    }

    private boolean shouldHoldForImmunityFrames(CpvpBot bot, Location crystalLoc) {
        Tier tier = bot.getProfile().getTier();
        if (tier != Tier.EXPERT && tier != Tier.COMPETITIVE) return false;
        var opponent = bot.getOpponent();
        if (opponent == null || !opponent.isValid()) return false;
        // Vanilla i-frames are ONLY active while damageCooldownTime > 10 (ticks 20 -> 11).
        // Release at <= 11 so the detonation lands on the exact first vulnerable tick!
        if (bot.getPerception().isOpponentHasNoTotem() || opponent.getNoDamageTicks() <= 11) return false;
        double rawEstDmg = DamageCalc.calculateRawCrystalDamage(crystalLoc, opponent);
        return rawEstDmg <= opponent.getLastDamage() + 0.5;
    }

    private void breakCrystal(CpvpBot bot, EnderCrystal crystal) {
        bot.getPerception().notifyBotTriggeredBlast(crystal.getLocation());
        if (bot.getProfile().getTier() == Tier.BEGINNER) {
            nextBeginnerCrystalTick = bot.getPerception().getAgeTicks() + 45;
        }
        aimAt(bot, crystal.getLocation());
        NmsActions.attack(bot.getNmsPlayer(), ((CraftEntity) crystal).getHandle());
    }

    private void aimAt(CpvpBot bot, Location targetLoc) {
        float turnLimit = Math.max(75.0f, MovementController.getMaxTurnSpeed(bot.getProfile().getTier()) * 1.4f);
        float[] angles = bot.getAim().calculateLookAngles(
                bot.getBukkitPlayer().getEyeLocation(),
                targetLoc,
                bot.getEffectiveAccuracy(),
                turnLimit
        );
        NmsActions.setLook(bot.getNmsPlayer(), angles[0], angles[1]);
    }
}
