package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.nms.NmsActions;
import net.minecraft.world.InteractionHand;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

public class PotionAction implements BotAction {
    private int nextSplashReadyTick = 20;
    private int pendingPotionSlot = -1;
    private PotionEffectType pendingEffect = null;

    @Override
    public double evaluate(CpvpBot bot) {
        if (bot.getPerception().getAgeTicks() < nextSplashReadyTick) {
            return 0.0;
        }
        if (!bot.getSettings().isEnablePotions()) return 0.0;

        Tier tier = bot.getProfile().getTier();
        if (tier == Tier.BEGINNER || tier == Tier.NOVICE) return 0.0;

        Player bukkitBot = bot.getBukkitPlayer();
        if (bukkitBot == null || !bukkitBot.isValid()) return 0.0;

        // Avoid splashing mid-air or while drowning
        if (!bukkitBot.isOnGround() || bukkitBot.isInWater()) return 0.0;

        // If out of totems, only splash if safely distanced
        double dist = bot.getPerception().getDistance();
        if (bot.getPerception().isBotOutOfTotems() && dist < 4.5) return 0.0;

        // Do not pause to pot while opponent is openly fumbling nearby
        if (bot.getPerception().isOpponentFumbleReacted() && dist < 4.5) return 0.0;

        // Need Speed II (Intermediate+) or Strength II (Advanced+)
        boolean missingSpeed = !bukkitBot.hasPotionEffect(PotionEffectType.SPEED);
        boolean missingStrength = tier.isHighSkill()
                && !bukkitBot.hasPotionEffect(PotionEffectType.STRENGTH);

        PotionEffectType needed = missingSpeed ? PotionEffectType.SPEED : (missingStrength ? PotionEffectType.STRENGTH : null);
        if (needed == null) return 0.0;

        if (findSplashPotionSlot(bukkitBot.getInventory(), needed) < 0) return 0.0;

        // Early fight buff or safe mid-fight re-buff
        boolean initialBuff = bot.getPerception().getAgeTicks() < 80;
        if (initialBuff && dist >= 3.2) {
            return 89.0;
        }
        if (dist >= 4.2) {
            return 68.0;
        }
        return 0.0;
    }

    @Override
    public boolean execute(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        if (bukkitBot == null || !bukkitBot.isValid()) {
            reset();
            return false;
        }

        PlayerInventory inv = bukkitBot.getInventory();

        // Step 1: Prepare & look down at feet with potion selected
        if (pendingEffect == null) {
            Tier tier = bot.getProfile().getTier();
            PotionEffectType needed = !bukkitBot.hasPotionEffect(PotionEffectType.SPEED)
                    ? PotionEffectType.SPEED
                    : ((tier != Tier.INTERMEDIATE && !bukkitBot.hasPotionEffect(PotionEffectType.STRENGTH)) ? PotionEffectType.STRENGTH : null);
            if (needed == null) {
                reset();
                return false;
            }
            int slot = findSplashPotionSlot(inv, needed);
            if (slot < 0) {
                reset();
                return false;
            }

            // If in storage slots (9..35), swap with hotbar slot 8 cleanly
            if (slot >= 9) {
                ItemStack potionItem = inv.getItem(slot);
                ItemStack existingHotbar = inv.getItem(8);
                inv.setItem(8, potionItem);
                inv.setItem(slot, existingHotbar);
                slot = 8;
            }

            inv.setHeldItemSlot(slot);
            NmsActions.setLook(bot.getNmsPlayer(), bukkitBot.getLocation().getYaw(), 84.0f);
            NmsActions.broadcastEquipment(bot.getNmsPlayer());

            pendingPotionSlot = slot;
            pendingEffect = needed;
            return true;
        }

        // Step 2: Splash potion straight down and return to combat weapon
        if (pendingPotionSlot >= 0 && pendingPotionSlot < 9) {
            inv.setHeldItemSlot(pendingPotionSlot);
            NmsActions.setLook(bot.getNmsPlayer(), bukkitBot.getLocation().getYaw(), 85.0f);
            NmsActions.useItem(bot.getNmsPlayer(), InteractionHand.MAIN_HAND);
        }

        nextSplashReadyTick = bot.getPerception().getAgeTicks() + 50; // Prevent re-splashing same effect before potion lands
        reset();

        // Switch back to End Crystal first on higher tiers (fallback to sword)
        Tier tier = bot.getProfile().getTier();
        int readySlot = tier.isHighSkill()
                ? bot.findHotbarSlot(Material.END_CRYSTAL) : -1;
        if (readySlot < 0) {
            for (int i = 0; i < 9; i++) {
                ItemStack item = inv.getItem(i);
                if (item != null && item.getType().name().endsWith("_SWORD")) {
                    readySlot = i;
                    break;
                }
            }
        }
        if (readySlot >= 0) {
            inv.setHeldItemSlot(readySlot);
        }
        NmsActions.broadcastEquipment(bot.getNmsPlayer());
        return false;
    }

    private int findSplashPotionSlot(PlayerInventory inv, PotionEffectType desiredType) {
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < Math.min(36, contents.length); i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() != Material.SPLASH_POTION) continue;
            if (item.getItemMeta() instanceof PotionMeta pm) {
                if (pm.hasBasePotionType()) {
                    PotionType base = pm.getBasePotionType();
                    if (base != null) {
                        if (desiredType.equals(base.getEffectType())) {
                            return i;
                        }
                        for (PotionEffect eff : base.getPotionEffects()) {
                            if (eff.getType().equals(desiredType)) {
                                return i;
                            }
                        }
                    }
                }
                for (PotionEffect eff : pm.getCustomEffects()) {
                    if (eff.getType().equals(desiredType)) {
                        return i;
                    }
                }
            }
        }
        return -1;
    }

    private void reset() {
        pendingPotionSlot = -1;
        pendingEffect = null;
    }
}
