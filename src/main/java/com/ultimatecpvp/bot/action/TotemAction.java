package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

public class TotemAction implements BotAction {
    private int retotemTimer = -1;

    @Override
    public double evaluate(CpvpBot bot) {
        if (!bot.canBotUseTotems()) return 0.0;
        if (!bot.getPerception().isBotHasTotemInOffhand()) {
            if (bot.hasDummyInfiniteTotems() || bot.getPerception().getBotInventoryTotemCount() > 0) {
                return 100.0; // Highest priority
            }
        }
        return 0.0;
    }

    @Override
    public boolean execute(CpvpBot bot) {
        if (!bot.canBotUseTotems() || bot.getPerception().isBotHasTotemInOffhand()) {
            retotemTimer = -1;
            return false;
        }

        // Initialize delay timer if not set
        if (retotemTimer < 0) {
            int delay;
            Integer customDelay = bot.getEffectiveCustomRetotemTicks();
            if (customDelay != null) {
                delay = customDelay;
            } else {
                delay = bot.getTimer().getRetotemDelayTicks(
                        bot.getProfile().getRetotemMinTicks(),
                        bot.getProfile().getRetotemMaxTicks()
                );
            }
            // Simulate occasional slow human panic fumble on standard lower tiers (never on exact Custom/Dummy/Hacker delays)
            if (customDelay == null && !bot.isHackerMode() && !bot.isDummyMode()
                    && bot.getTimer().rollMistake(bot.getProfile().getMistakeChance() * 0.5)) {
                delay += 4;
            }
            retotemTimer = delay;
        }

        if (retotemTimer > 0) {
            retotemTimer--;
            return true;
        }

        // Timer expired -> swap totem into offhand
        PlayerInventory inv = bot.getBukkitPlayer().getInventory();
        if (bot.hasDummyInfiniteTotems()) {
            inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        } else {
            // Find and consume from main inventory slots (0..35) only — never scan armor/offhand slots!
            for (int i = 0; i < 36; i++) {
                ItemStack item = inv.getItem(i);
                if (item != null && item.getType() == Material.TOTEM_OF_UNDYING) {
                    item.setAmount(item.getAmount() - 1);
                    if (item.getAmount() <= 0) {
                        inv.setItem(i, null);
                    }
                    inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
                    break;
                }
            }
        }

        // Double-hand totem during caution resets or critically low HP, UNLESS opponent is fumbling or bot is a dummy
        boolean isHighTier = !bot.isDummyMode() && bot.getProfile().getTier().isHighSkill();
        if (isHighTier && (bot.getPerception().isBotCriticallyLowHealth() || bot.getPerception().isBotCautionResetActive())) {
            if (!bot.getPerception().isOpponentFumbling()) {
                int totemSlot = bot.findHotbarSlot(Material.TOTEM_OF_UNDYING);
                if (totemSlot < 0) {
                    int targetHotbar = bot.findHotbarSlot(Material.AIR);
                    if (targetHotbar < 0) {
                        targetHotbar = bot.findHotbarSlot(Material.EXPERIENCE_BOTTLE);
                    }
                    if (targetHotbar >= 0) {
                        org.bukkit.inventory.PlayerInventory playerInv = bot.getBukkitPlayer().getInventory();
                        for (int i = 9; i < 36; i++) {
                            org.bukkit.inventory.ItemStack candidate = playerInv.getItem(i);
                            if (candidate != null && candidate.getType() == Material.TOTEM_OF_UNDYING) {
                                org.bukkit.inventory.ItemStack displaced = playerInv.getItem(targetHotbar);
                                playerInv.setItem(targetHotbar, candidate);
                                playerInv.setItem(i, displaced);
                                totemSlot = targetHotbar;
                                break;
                            }
                        }
                    }
                }
                if (totemSlot >= 0) {
                    bot.getBukkitPlayer().getInventory().setHeldItemSlot(totemSlot);
                }
            }
        }

        com.ultimatecpvp.nms.NmsActions.broadcastEquipment(bot.getNmsPlayer());
        retotemTimer = -1;
        return false;
    }
}
