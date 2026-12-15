package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.nms.NmsActions;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

public class MeleeAction implements BotAction {
    private boolean preparingCrit = false;
    private int critTimeoutTicks = 0;
    private int nextHitCrystalTick = 0;
    private int nextMeleeTick = 0;

    @Override
    public double evaluate(CpvpBot bot) {
        double dist = bot.getPerception().getDistance();
        Tier tier = bot.getProfile().getTier();
        double maxReach = (tier == Tier.HACKER) ? 4.35 : 3.8;
        if (dist > maxReach) return 0.0;

        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();
        int ageTicks = bot.getPerception().getAgeTicks();

        boolean shieldUp = (tier == Tier.HACKER && bot.getOpponent() != null && bot.getOpponent().isBlocking())
                || bot.getPerception().isOpponentShieldReacted();
        if (shieldUp && bot.getSettings().isEnableAxe() && findAxeSlot(bot) >= 0) {
            return outOfTotems ? 88.0 : 94.0; // Break shield with axe
        }

        // Never choose sword while attack meter is still recharging (prevents stalling crystals/anchors)
        float attackCooldown = bot.getNmsPlayer().getAttackStrengthScale(0.5f);
        float threshold = getCooldownThreshold(tier);
        if (attackCooldown < threshold) {
            return 0.0;
        }

        // Hacker KillAura: weave full-damage 4.3-block killaura hits whenever attack meter is ready
        if (tier == Tier.HACKER && ageTicks >= nextMeleeTick) {
            return 86.0;
        }

        boolean noTotem = bot.getPerception().isOpponentNoTotemReacted();
        boolean eatingFumble = bot.getPerception().isOpponentEating() && bot.getPerception().isOpponentFumbleReacted();
        boolean crystalsReady = bot.getSettings().isEnableCrystals() && bot.findHotbarSlot(Material.END_CRYSTAL) >= 0;

        // When out of totems, take guaranteed sword punishes when open, otherwise let crystals lead at 83.0
        if (outOfTotems) {
            if (tier != Tier.BEGINNER && (noTotem || eatingFumble) && dist <= 3.5) {
                return 93.0;
            }
            if (dist <= 3.5 && ageTicks >= nextMeleeTick) {
                return crystalsReady ? 65.0 : 80.0;
            }
            return 0.0;
        }

        // Fumble Punish: If opponent has NO totem in hand within close range, lethal finish! (Novice+)
        if (tier != Tier.BEGINNER && noTotem && dist <= 3.3) {
            return 92.0;
        }

        // Punish opponent caught eating right next to the bot (Novice+)
        if (tier != Tier.BEGINNER && eatingFumble && dist <= 3.2) {
            return 88.0;
        }

        // Follow-up pressure immediately after breaking opponent's shield
        if (bot.getPerception().getOpponentShieldBrokenTicks() > 0 && dist <= 3.2 && ageTicks >= nextMeleeTick) {
            return 85.0;
        }

        // Post-swing cooldown between casual sword swings so the bot favors crystals/anchors as its primary weapon
        if (ageTicks < nextMeleeTick) {
            return 0.0;
        }

        // Tier-specific melee evaluation (balanced situational weapon rather than constant sword rushing)
        if (tier == Tier.BEGINNER) {
            if (dist <= 3.5) return 86.0;
            return 45.0;
        } else if (tier == Tier.NOVICE) {
            if (dist <= 3.4) return crystalsReady ? 72.0 : 84.0;
            return 35.0;
        } else if (tier == Tier.INTERMEDIATE) {
            if (dist <= 3.1) return crystalsReady ? 64.0 : 80.0;
            return 28.0;
        } else if (tier == Tier.ADVANCED) {
            if (dist <= 2.9) return crystalsReady ? 54.0 : 76.0;
            return 20.0;
        } else {
            // Competitive & Expert: timed Hit-Crystal combo setup every ~2.75s, low casual sword priority
            if (crystalsReady && ageTicks >= nextHitCrystalTick && dist <= 2.9
                    && bot.getOpponent().isOnGround()
                    && !bot.getPerception().isOpponentInHole()
                    && !bot.getPerception().isBotCautionResetActive()) {
                return 84.0;
            }
            if (bot.getPerception().isOpponentLowHealth() && dist <= 2.8) {
                return 76.0;
            }
            if (dist <= 2.7) {
                return crystalsReady ? 46.0 : 78.0;
            }
            return 0.0;
        }
    }

    private float getCooldownThreshold(Tier tier) {
        return switch (tier) {
            case BEGINNER -> 0.65f;
            case NOVICE -> 0.78f;
            case INTERMEDIATE -> 0.88f;
            default -> 0.94f;
        };
    }

    @Override
    public boolean execute(CpvpBot bot) {
        Player opponent = bot.getOpponent();
        if (opponent == null || !opponent.isValid()) return false;

        PlayerInventory inv = bot.getBukkitPlayer().getInventory();
        Tier tier = bot.getProfile().getTier();

        boolean breakingShield = false;
        boolean oppShield = (tier == Tier.HACKER && opponent.isBlocking()) || bot.getPerception().isOpponentShieldReacted();
        if (oppShield && bot.getSettings().isEnableAxe()) {
            int axeSlot = findAxeSlot(bot);
            if (axeSlot >= 0) {
                inv.setHeldItemSlot(axeSlot);
                NmsActions.broadcastEquipment(bot.getNmsPlayer());
                breakingShield = true;
            }
        } else {
            int swordSlot = findSwordSlot(bot);
            if (swordSlot >= 0) {
                inv.setHeldItemSlot(swordSlot);
                NmsActions.broadcastEquipment(bot.getNmsPlayer());
            }
        }

        aimAt(bot, opponent.getEyeLocation().subtract(0, 0.2, 0));

        // Never stall BotBrain holding sword while weapon recharges
        float attackCooldown = bot.getNmsPlayer().getAttackStrengthScale(0.5f);
        float threshold = breakingShield ? 0.60f : getCooldownThreshold(tier);
        if (attackCooldown < threshold) {
            preparingCrit = false;
            return false;
        }

        // Jump crit only when pure meleeing (not when crystals are ready for fast hit-crystal chains)
        boolean crystalsPreferred = bot.getSettings().isEnableCrystals() && bot.findHotbarSlot(Material.END_CRYSTAL) >= 0;
        boolean allowJumpCrit = (tier != Tier.BEGINNER && tier != Tier.NOVICE && !bot.getPerception().isBotOutOfTotems())
                && (!crystalsPreferred || bot.getPerception().isOpponentNoTotemReacted());
        if (allowJumpCrit && !breakingShield) {
            if (!preparingCrit && bot.getBukkitPlayer().isOnGround() && bot.getPerception().getDistance() <= 3.0) {
                bot.getNmsPlayer().setJumping(true);
                preparingCrit = true;
                critTimeoutTicks = 0;
                return true;
            }

            if (preparingCrit) {
                critTimeoutTicks++;
                if (bot.getBukkitPlayer().getVelocity().getY() > 0.0 && critTimeoutTicks < 4) {
                    return true;
                }
                preparingCrit = false;
            }
        } else {
            preparingCrit = false;
        }

        // Execute attack (actual hits are recorded by FightManager.onEntityDamageByEntity)
        if (bot.getTracker() != null) {
            bot.getTracker().getBotStats().recordMeleeSwing();
        }

        // Simulate realistic human missed swings on lower tiers
        double whiffChance = (tier == Tier.BEGINNER)
                ? bot.getProfile().getMistakeChance() * 0.85
                : bot.getProfile().getMistakeChance() * 0.6;
        if (bot.getTimer().rollMistake(whiffChance)) {
            NmsActions.swing(bot.getNmsPlayer(), net.minecraft.world.InteractionHand.MAIN_HAND);
            if (tier == Tier.BEGINNER) {
                nextMeleeTick = bot.getPerception().getAgeTicks() + 18;
            }
            return false;
        }

        NmsActions.attack(bot.getNmsPlayer(), ((CraftPlayer) opponent).getHandle());
        if (breakingShield) {
            bot.getPerception().notifyOpponentShieldBroken();
        }
        int ageTicks = bot.getPerception().getAgeTicks();
        nextHitCrystalTick = ageTicks + (tier == Tier.HACKER ? 18 : 55);
        nextMeleeTick = ageTicks + (tier == Tier.HACKER ? 10 : (tier == Tier.BEGINNER ? 24 : (tier.isHighSkill() ? 24 : 12)));

        // Authentic W-tap sprint reset for Intermediate+ (2 ticks on Advanced+, 3 ticks on Intermediate/Novice)
        if (tier != Tier.BEGINNER && bot.getBrain() != null) {
            int resetTicks = (tier == Tier.INTERMEDIATE || tier == Tier.NOVICE) ? 3 : 2;
            bot.getBrain().getMovementController().triggerSprintReset(resetTicks);
        }
        return false;
    }

    private int findSwordSlot(CpvpBot bot) {
        ItemStack[] items = bot.getBukkitPlayer().getInventory().getContents();
        for (int i = 0; i < 9; i++) {
            if (items[i] != null && items[i].getType().name().endsWith("_SWORD")) {
                return i;
            }
        }
        return -1;
    }

    private int findAxeSlot(CpvpBot bot) {
        ItemStack[] items = bot.getBukkitPlayer().getInventory().getContents();
        for (int i = 0; i < 9; i++) {
            if (items[i] != null && items[i].getType().name().endsWith("_AXE")) {
                return i;
            }
        }
        return -1;
    }

    private void aimAt(CpvpBot bot, Location targetLoc) {
        float maxTurn = MovementController.getMaxTurnSpeed(bot.getProfile().getTier());
        float[] angles = bot.getAim().calculateLookAngles(
                bot.getBukkitPlayer().getEyeLocation(),
                targetLoc,
                bot.getEffectiveAccuracy(),
                maxTurn
        );
        NmsActions.setLook(bot.getNmsPlayer(), angles[0], angles[1]);
    }
}
