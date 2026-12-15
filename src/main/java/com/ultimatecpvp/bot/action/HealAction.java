package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.nms.NmsActions;
import net.minecraft.world.InteractionHand;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;

public class HealAction implements BotAction {
    private boolean currentlyEating = false;

    @Override
    public double evaluate(CpvpBot bot) {
        if (!bot.getNmsPlayer().isUsingItem()) {
            currentlyEating = false;
        }
        if (!bot.getSettings().isEnableGapples()) return 0.0;
        if (bot.findHotbarSlot(Material.ENCHANTED_GOLDEN_APPLE) < 0 && bot.findHotbarSlot(Material.GOLDEN_APPLE) < 0) {
            return 0.0;
        }

        Player bukkitBot = bot.getBukkitPlayer();
        double distance = bot.getPerception().getDistance();
        double health = bukkitBot.getHealth();
        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();
        Tier tier = bot.getProfile().getTier();

        // Conservative survival mode when out of totems: eat when low & behind cover or distanced, unless opponent is open/low
        if (outOfTotems) {
            if (tier == Tier.BEGINNER) {
                return (health <= 8.0 && distance >= 5.5 && bukkitBot.getAbsorptionAmount() <= 2.0) ? 55.0 : 0.0;
            }
            if (bot.getPerception().isOpponentNoTotemReacted() && distance < 4.5) {
                return 0.0;
            }
            if (health <= 13.5 && (distance >= 3.4 || (bot.getPerception().isBotBehindCover() && distance >= 2.8))
                    && bukkitBot.getAbsorptionAmount() <= 4.0) {
                return 88.0;
            }
            return 0.0;
        }

        // Never eat if opponent is visibly fumbling - attack and punish their mistake instead!
        if (tier != Tier.BEGINNER && bot.getPerception().isOpponentFumbleReacted()) {
            return 0.0;
        }

        boolean isHighTier = (tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM);
        boolean behindCover = bot.getPerception().isBotBehindCover();
        double minSafeDist = isHighTier ? (behindCover ? 3.0 : 4.2) : (behindCover ? 3.6 : 4.8);

        // Never attempt to eat while exposed in close combat range
        // Eating in close range gets you crystal-bombed or popped instantly
        if (distance < minSafeDist) {
            return 0.0;
        }

        double absorption = bukkitBot.getAbsorptionAmount();
        if (tier != Tier.BEGINNER && (bot.getPerception().isBotCautionResetActive()
                || bot.getPerception().getPearlDecision() == com.ultimatecpvp.bot.brain.Perception.PearlResponse.HOLD_AND_HEAL)) {
            if (health <= 15.0 && absorption <= 4.0) {
                return 86.0;
            }
            return 0.0;
        }

        // If the bot already has absorption hearts from previous gapple, do not eat
        if (absorption > 1.0) {
            return 0.0;
        }

        // High-tier bots proactively maintain absorption & health at mid-range or behind obsidian cover
        if (isHighTier) {
            if (health <= 12.0 && (distance >= 4.4 || behindCover)) {
                return 70.0;
            }
            return 0.0;
        }

        // True Beginner: rarely eats gapples unless genuinely low & safely far away
        if (tier == Tier.BEGINNER) {
            return (health <= 7.0 && distance >= 6.5) ? 30.0 : 0.0;
        }

        // Moderate tiers eat when safe
        if (health <= 10.0 && distance >= 5.0) {
            return 35.0;
        }

        return 0.0;
    }

    @Override
    public boolean execute(CpvpBot bot) {
        PlayerInventory inv = bot.getBukkitPlayer().getInventory();

        int appleSlot = bot.findHotbarSlot(Material.ENCHANTED_GOLDEN_APPLE);
        if (appleSlot < 0) {
            appleSlot = bot.findHotbarSlot(Material.GOLDEN_APPLE);
        }
        if (appleSlot < 0) {
            currentlyEating = false;
            return false;
        }

        // Interrupt eating if opponent suddenly rushed in within 3.5 blocks
        if (currentlyEating && bot.getPerception().getDistance() < 3.5) {
            bot.getNmsPlayer().stopUsingItem();
            currentlyEating = false;
            return false;
        }

        inv.setHeldItemSlot(appleSlot);

        if (!currentlyEating) {
            bot.getNmsPlayer().startUsingItem(InteractionHand.MAIN_HAND);
            currentlyEating = true;
            return true;
        }

        if (bot.getNmsPlayer().isUsingItem()) {
            return true; // Still eating
        }

        // Finished eating (stats recorded via PlayerItemConsumeEvent in FightManager)
        currentlyEating = false;

        // Immediately switch back to sword or crystal
        int swordSlot = bot.findHotbarSlot(Material.NETHERITE_SWORD);
        if (swordSlot < 0) swordSlot = bot.findHotbarSlot(Material.DIAMOND_SWORD);
        if (swordSlot >= 0) {
            inv.setHeldItemSlot(swordSlot);
        }
        NmsActions.broadcastEquipment(bot.getNmsPlayer());

        return false;
    }
}
