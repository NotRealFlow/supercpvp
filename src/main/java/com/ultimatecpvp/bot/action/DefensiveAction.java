package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.calc.DamageCalc;
import com.ultimatecpvp.nms.NmsActions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.BoundingBox;

public class DefensiveAction implements BotAction {
    private int nextSurroundReadyTick = 0;
    private Block cachedShieldBlock = null;

    @Override
    public double evaluate(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid()) return 0.0;

        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();
        Tier tier = bot.getProfile().getTier();
        boolean isHighTier = tier.isHighSkill();

        // 1. Out-of-totems safe counter-break: detonate crystal that knocks opponent back safely
        if (outOfTotems && bot.getPerception().isThreatCrystalReacted() && findSafeCounterCrystal(bot) != null) {
            return 94.0;
        }

        if (bot.getPerception().getAgeTicks() < nextSurroundReadyTick
                || bot.findHotbarSlot(Material.OBSIDIAN) < 0
                || !bukkitBot.isOnGround()) {
            return 0.0;
        }

        boolean hasDangerousCrystal = bot.getPerception().isThreatCrystalReacted() && hasDangerousCrystalNearby(bot);
        boolean crystalSpamThreat = isHighTier
                && bot.getPerception().isOpponentCrystalSpamming()
                && !bot.getPerception().isOpponentFumbleReacted()
                && !bot.getPerception().isBotBehindCover()
                && !bot.getPerception().isBotInHole();

        // 2. Out-of-totems obsidian shield against dangerous crystals / close low-HP rush
        if (outOfTotems) {
            boolean pressuredClose = (bot.getPerception().getDistance() <= 3.8 && bukkitBot.getHealth() <= 12.5);
            if ((hasDangerousCrystal || (isHighTier && pressuredClose))
                    && !bot.getPerception().isBotInHole()
                    && !bot.getPerception().isBotBehindCover()) {
                cachedShieldBlock = findNextSurroundBlock(bot);
                if (cachedShieldBlock != null) {
                    return 96.0;
                }
            }
            return 0.0;
        }

        // 3. Anti-Crystal-Spam Obsidian Cover: place 1 blast-shield block in front of feet when opponent is spamming
        if (crystalSpamThreat || (isHighTier && hasDangerousCrystal && !bot.getPerception().isBotBehindCover())) {
            cachedShieldBlock = findNextSurroundBlock(bot);
            if (cachedShieldBlock != null) {
                return 92.0;
            }
        }

        return 0.0;
    }

    @Override
    public boolean execute(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        if (bukkitBot == null || !bukkitBot.isValid()) return false;

        // 1. Check safe counter-crystal first when out of totems
        if (bot.getPerception().isBotOutOfTotems()) {
            EnderCrystal counterCrystal = findSafeCounterCrystal(bot);
            if (counterCrystal != null && counterCrystal.isValid()) {
                aimAt(bot, counterCrystal.getLocation());
                NmsActions.attack(bot.getNmsPlayer(), ((CraftEntity) counterCrystal).getHandle());
                cachedShieldBlock = null;
                return false;
            }
        }

        // 2. Place protective obsidian block (blast shield between feet & crystal/opponent)
        Block targetBlock = cachedShieldBlock != null ? cachedShieldBlock : findNextSurroundBlock(bot);
        cachedShieldBlock = null;
        if (targetBlock == null) return false;

        int obsSlot = bot.findHotbarSlot(Material.OBSIDIAN);
        if (obsSlot < 0) return false;

        PlayerInventory inv = bukkitBot.getInventory();
        inv.setHeldItemSlot(obsSlot);

        bot.recordBlockChange(targetBlock);
        Location loc = targetBlock.getLocation();
        BlockPos floorPos = new BlockPos(loc.getBlockX(), loc.getBlockY() - 1, loc.getBlockZ());
        aimAt(bot, loc.clone().add(0.5, 0.5, 0.5));
        NmsActions.useItemOn(bot.getNmsPlayer(), InteractionHand.MAIN_HAND, floorPos, Direction.UP);
        int readySlot = bot.findHotbarSlot(Material.END_CRYSTAL);
        if (readySlot < 0) readySlot = bot.findHotbarSlot(Material.NETHERITE_SWORD);
        if (readySlot < 0) readySlot = bot.findHotbarSlot(Material.DIAMOND_SWORD);
        if (readySlot >= 0) {
            inv.setHeldItemSlot(readySlot);
        }
        NmsActions.broadcastEquipment(bot.getNmsPlayer());

        // Brief cooldown so the bot places a single clean blast shield rather than spamming obsidian endlessly
        int cd = bot.getPerception().isBotOutOfTotems() ? 8 : 14;
        nextSurroundReadyTick = bot.getPerception().getAgeTicks() + cd;
        return false;
    }

    private EnderCrystal findSafeCounterCrystal(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        double botHealth = bukkitBot.getHealth() + bukkitBot.getAbsorptionAmount();

        for (EnderCrystal crystal : bot.getPerception().getNearbyThreatCrystals()) {
            if (!crystal.isValid()) continue;
            double selfDmg = DamageCalc.calculateCrystalDamage(crystal.getLocation(), bukkitBot);
            double oppDmg = DamageCalc.calculateCrystalDamage(crystal.getLocation(), opponent);
            if (selfDmg <= 3.5 && selfDmg < botHealth - 5.5 && oppDmg >= 5.0) {
                return crystal;
            }
        }
        return null;
    }

    private boolean hasDangerousCrystalNearby(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        for (EnderCrystal crystal : bot.getPerception().getNearbyThreatCrystals()) {
            if (!crystal.isValid()) continue;
            double selfDmg = DamageCalc.calculateCrystalDamage(crystal.getLocation(), bukkitBot);
            if (selfDmg >= 4.5) {
                return true;
            }
        }
        return false;
    }

    private Block findNextSurroundBlock(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        Block feet = bukkitBot.getLocation().getBlock();

        Location threatLoc = opponent.getLocation();
        for (EnderCrystal crystal : bot.getPerception().getNearbyThreatCrystals()) {
            if (crystal.isValid()) {
                threatLoc = crystal.getLocation();
                break;
            }
        }
        if (threatLoc.equals(opponent.getLocation()) && bot.getPerception().getLastOpponentCrystalLoc() != null) {
            threatLoc = bot.getPerception().getLastOpponentCrystalLoc();
        }

        int dxThreat = Integer.compare(threatLoc.getBlockX(), feet.getX());
        int dzThreat = Integer.compare(threatLoc.getBlockZ(), feet.getZ());

        int[][] offsets = new int[][]{
                {dxThreat != 0 ? dxThreat : 1, 0},
                {0, dzThreat != 0 ? dzThreat : 1},
                {1, 0},
                {-1, 0},
                {0, 1},
                {0, -1}
        };

        for (int[] off : offsets) {
            if (off[0] == 0 && off[1] == 0) continue;
            Block candidate = feet.getRelative(off[0], 0, off[1]);
            if (canPlaceObsidianAt(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean canPlaceObsidianAt(Block block) {
        if (!block.isPassable() || block.isLiquid()) return false;
        if (!block.getRelative(0, -1, 0).isSolid()) return false;

        BoundingBox box = BoundingBox.of(block);
        for (Entity e : block.getWorld().getNearbyEntities(box)) {
            if (e instanceof LivingEntity || e instanceof EnderCrystal) {
                return false;
            }
        }
        return true;
    }

    private void aimAt(CpvpBot bot, Location targetLoc) {
        float turnLimit = Math.max(70.0f, MovementController.getMaxTurnSpeed(bot.getProfile().getTier()) * 1.3f);
        float[] angles = bot.getAim().calculateLookAngles(
                bot.getBukkitPlayer().getEyeLocation(),
                targetLoc,
                bot.getEffectiveAccuracy(),
                turnLimit
        );
        NmsActions.setLook(bot.getNmsPlayer(), angles[0], angles[1]);
    }
}
