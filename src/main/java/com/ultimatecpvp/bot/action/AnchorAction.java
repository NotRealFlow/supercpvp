package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.brain.Perception;
import com.ultimatecpvp.bot.calc.DamageCalc;
import com.ultimatecpvp.nms.NmsActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.BoundingBox;

public class AnchorAction implements BotAction {
    private enum Step { PLACE, CHARGE, DETONATE, DONE }

    private Step currentStep = Step.DONE;
    private Block targetAnchorBlock = null;
    private int stepDelay = 0;
    private Block cachedCandidate = null;
    private int nextAnchorReadyTick = 0;

    @Override
    public double evaluate(CpvpBot bot) {
        if (currentStep != Step.DONE && targetAnchorBlock != null) {
            return 95.0; // Finish active anchor sequence cleanly
        }
        if (!bot.getSettings().isEnableAnchors() || !bot.getProfile().isUseAnchors()) return 0.0;
        if (bot.findHotbarSlot(Material.RESPAWN_ANCHOR) < 0 || bot.findHotbarSlot(Material.GLOWSTONE) < 0) return 0.0;
        if (bot.getPerception().getAgeTicks() < nextAnchorReadyTick) return 0.0;

        double dist = bot.getPerception().getDistance();
        if (dist > 5.4) return 0.0;

        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();
        Player bukkitBot = bot.getBukkitPlayer();
        if (outOfTotems && bukkitBot.getHealth() < 12.0) {
            return 0.0;
        }

        cachedCandidate = findBestAnchorBlock(bot);
        if (cachedCandidate == null) return 0.0;

        Tier tier = bot.getProfile().getTier();
        boolean isHighTier = tier.isHighSkill();

        if (!bot.isHackerMode() && bot.getPerception().isBotCautionResetActive()) {
            return 60.0;
        }

        // Counter-anchor crystal spammers on high tiers to break their obsidian/crystal rhythm
        if (isHighTier && bot.getPerception().isOpponentCrystalSpamming() && dist <= 5.2 && !outOfTotems) {
            return (tier == Tier.EXPERT || tier == Tier.COMPETITIVE || tier == Tier.HACKER) ? 89.0 : 85.0;
        }

        if (bot.getPerception().isOpponentInHole() && dist <= 5.0) {
            return outOfTotems ? 78.0 : 88.0;
        }

        if (bot.getPerception().getOpponentShieldBrokenTicks() > 0 && dist <= 4.8 && !outOfTotems) {
            return 87.0;
        }

        if (dist <= 4.2) {
            return outOfTotems ? 68.0 : 52.0;
        }
        return 0.0;
    }

    @Override
    public boolean execute(CpvpBot bot) {
        if (bot.getPerception().getDistance() > 5.8) {
            reset();
            return false;
        }
        if (stepDelay > 0) {
            stepDelay--;
            return true;
        }

        PlayerInventory inv = bot.getBukkitPlayer().getInventory();
        Tier tier = bot.getProfile().getTier();
        int delayBetweenSteps = (tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM) ? 0 : 1;

        if (currentStep == Step.DONE || targetAnchorBlock == null) {
            Block candidate = cachedCandidate != null ? cachedCandidate : findBestAnchorBlock(bot);
            cachedCandidate = null;
            if (candidate == null) return false;

            targetAnchorBlock = candidate;
            // If a respawn anchor is already sitting there, check if it is already charged!
            if (candidate.getType() == Material.RESPAWN_ANCHOR) {
                if (candidate.getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor ra && ra.getCharges() > 0) {
                    currentStep = Step.DETONATE;
                } else {
                    currentStep = Step.CHARGE;
                }
            } else {
                currentStep = Step.PLACE;
            }
        }

        Location loc = targetAnchorBlock.getLocation();
        BlockPos pos = new BlockPos(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        aimAt(bot, loc.clone().add(0.5, 0.5, 0.5));

        switch (currentStep) {
            case PLACE -> {
                int anchorSlot = bot.findHotbarSlot(Material.RESPAWN_ANCHOR);
                if (anchorSlot < 0) {
                    reset();
                    return false;
                }
                inv.setHeldItemSlot(anchorSlot);
                bot.recordBlockChange(targetAnchorBlock);
                Block below = targetAnchorBlock.getRelative(0, -1, 0);
                if (below.isSolid()) {
                    BlockPos belowPos = new BlockPos(below.getX(), below.getY(), below.getZ());
                    NmsActions.useItemOn(bot.getNmsPlayer(), InteractionHand.MAIN_HAND, belowPos, Direction.UP);
                } else {
                    targetAnchorBlock.setType(Material.RESPAWN_ANCHOR);
                    NmsActions.swing(bot.getNmsPlayer(), InteractionHand.MAIN_HAND);
                }
                NmsActions.broadcastEquipment(bot.getNmsPlayer());
                currentStep = Step.CHARGE;
                stepDelay = delayBetweenSteps;
                return true;
            }
            case CHARGE -> {
                if (targetAnchorBlock.getType() != Material.RESPAWN_ANCHOR) {
                    reset();
                    return false;
                }
                int glowSlot = bot.findHotbarSlot(Material.GLOWSTONE);
                if (glowSlot < 0) {
                    reset();
                    return false;
                }
                inv.setHeldItemSlot(glowSlot);
                bot.recordBlockChange(targetAnchorBlock);
                NmsActions.useItemOn(bot.getNmsPlayer(), InteractionHand.MAIN_HAND, pos, Direction.UP);
                NmsActions.broadcastEquipment(bot.getNmsPlayer());
                currentStep = Step.DETONATE;
                stepDelay = delayBetweenSteps;
                return true;
            }
            case DETONATE -> {
                if (targetAnchorBlock.getType() != Material.RESPAWN_ANCHOR) {
                    reset();
                    return false;
                }
                Location anchorCenter = loc.clone().add(0.5, 0.5, 0.5);
                double liveSelfDmg = DamageCalc.calculateAnchorDamage(anchorCenter, bot.getBukkitPlayer());
                double rawSelfDmg = DamageCalc.calculateRawAnchorDamage(anchorCenter, bot.getBukkitPlayer());
                double botEffHp = bot.getBukkitPlayer().getHealth() + bot.getBukkitPlayer().getAbsorptionAmount();
                boolean safeIFrames = Perception.hasSafeExplosionIFrames(
                        bot.getBukkitPlayer().getNoDamageTicks(),
                        bot.getBukkitPlayer().getLastDamage(),
                        rawSelfDmg);
                if (!safeIFrames && !bot.getPerception().isOpponentHasNoTotem() && liveSelfDmg >= (botEffHp - 2.5)) {
                    reset();
                    return false;
                }

                int swordSlot = bot.findHotbarSlot(Material.NETHERITE_SWORD);
                if (swordSlot < 0) swordSlot = bot.findHotbarSlot(Material.DIAMOND_SWORD);
                if (swordSlot >= 0) {
                    inv.setHeldItemSlot(swordSlot);
                }
                bot.getPerception().notifyBotTriggeredBlast(anchorCenter);
                NmsActions.useItemOn(bot.getNmsPlayer(), InteractionHand.MAIN_HAND, pos, Direction.UP);
                NmsActions.broadcastEquipment(bot.getNmsPlayer());
                if (bot.getTracker() != null) {
                    bot.getTracker().getBotStats().recordAnchorDetonated();
                }
                int cd = (tier == Tier.COMPETITIVE || tier == Tier.EXPERT) ? 6 : 12;
                nextAnchorReadyTick = bot.getPerception().getAgeTicks() + cd;
                reset();
                return false;
            }
            default -> {
                reset();
                return false;
            }
        }
    }

    private Block findBestAnchorBlock(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid()) return null;

        Location oppLoc = opponent.getLocation();
        Location botEye = bukkitBot.getEyeLocation();
        double botEffectiveHp = bukkitBot.getHealth() + bukkitBot.getAbsorptionAmount();
        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();

        Block oppFeet = oppLoc.getBlock();
        Block[] candidates = new Block[]{
                oppFeet.getRelative(0, 2, 0), // Top-of-head anchor against hole campers!
                oppFeet.getRelative(1, 0, 0),
                oppFeet.getRelative(-1, 0, 0),
                oppFeet.getRelative(0, 0, 1),
                oppFeet.getRelative(0, 0, -1),
                oppFeet.getRelative(1, 1, 0),
                oppFeet.getRelative(-1, 1, 0),
                oppFeet.getRelative(0, 1, 1),
                oppFeet.getRelative(0, 1, -1)
        };

        Block best = null;
        double bestScore = -999.0;

        for (Block b : candidates) {
            boolean existingAnchor = (b.getType() == Material.RESPAWN_ANCHOR);
            if (!existingAnchor) {
                if (!b.isPassable() || b.isLiquid() || !hasSolidSupportFace(b)) {
                    continue;
                }
                BoundingBox box = BoundingBox.of(b);
                boolean blockedByEntity = false;
                for (Entity e : b.getWorld().getNearbyEntities(box)) {
                    if (e instanceof LivingEntity || e instanceof EnderCrystal) {
                        blockedByEntity = true;
                        break;
                    }
                }
                if (blockedByEntity) continue;
            }

            Location anchorCenter = b.getLocation().add(0.5, 0.5, 0.5);
            if (anchorCenter.distance(botEye) > 4.5) continue;

            double oppDmg = DamageCalc.calculateAnchorDamage(anchorCenter, opponent);
            double selfDmg = DamageCalc.calculateAnchorDamage(anchorCenter, bukkitBot);
            double rawSelfDmg = DamageCalc.calculateRawAnchorDamage(anchorCenter, bukkitBot);

            if (outOfTotems) {
                if (selfDmg > 5.0 || selfDmg >= (botEffectiveHp - 5.5) || oppDmg < 6.0) {
                    continue;
                }
            } else {
                boolean safeIFrames = Perception.hasSafeExplosionIFrames(
                        bukkitBot.getNoDamageTicks(), bukkitBot.getLastDamage(), rawSelfDmg);
                boolean lethalWin = bot.getPerception().isOpponentHasNoTotem()
                        && oppDmg >= (opponent.getHealth() + opponent.getAbsorptionAmount());
                if (!safeIFrames && !lethalWin && selfDmg >= (botEffectiveHp - 2.5)) {
                    continue;
                }
                if (bot.getPerception().isBotCautionResetActive() && !safeIFrames && selfDmg > 4.0) {
                    continue;
                }
            }

            double score = oppDmg - (selfDmg * (outOfTotems ? 2.5 : 1.05)) + (existingAnchor ? 4.0 : 0.0);
            if (score > bestScore && oppDmg >= 4.0) {
                bestScore = score;
                best = b;
            }
        }
        return best;
    }

    private boolean hasSolidSupportFace(Block b) {
        return b.getRelative(0, -1, 0).isSolid()
                || b.getRelative(1, 0, 0).isSolid()
                || b.getRelative(-1, 0, 0).isSolid()
                || b.getRelative(0, 0, 1).isSolid()
                || b.getRelative(0, 0, -1).isSolid();
    }

    private void reset() {
        currentStep = Step.DONE;
        targetAnchorBlock = null;
        stepDelay = 0;
        cachedCandidate = null;
    }

    private void aimAt(CpvpBot bot, Location targetLoc) {
        float turnLimit = Math.max(60.0f, MovementController.getMaxTurnSpeed(bot.getProfile().getTier()) * 1.25f);
        float[] angles = bot.getAim().calculateLookAngles(
                bot.getBukkitPlayer().getEyeLocation(),
                targetLoc,
                bot.getEffectiveAccuracy(),
                turnLimit
        );
        NmsActions.setLook(bot.getNmsPlayer(), angles[0], angles[1]);
    }
}
