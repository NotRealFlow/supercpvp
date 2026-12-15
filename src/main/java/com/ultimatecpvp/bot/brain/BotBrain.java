package com.ultimatecpvp.bot.brain;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.action.*;

import java.util.ArrayList;
import java.util.List;

public class BotBrain {
    private final CpvpBot bot;
    private final List<BotAction> actions = new ArrayList<>();
    private final TotemAction totemAction = new TotemAction();
    private final HealAction healAction = new HealAction();
    private final MovementController movementController = new MovementController();
    private BotAction currentAction = null;
    private BotAction lastChosenAction = null;
    private int actionCooldownTicks = 0;
    private boolean dummyEating = false;

    public BotBrain(CpvpBot bot) {
        this.bot = bot;
        actions.add(totemAction);
        actions.add(new DefensiveAction());
        actions.add(new PotionAction());
        actions.add(healAction);
        actions.add(new PearlAction());
        actions.add(new AnchorAction());
        actions.add(new CrystalAction());
        actions.add(new MeleeAction());
    }

    public MovementController getMovementController() {
        return movementController;
    }

    public void tick() {
        if (bot.isDummyMode()) {
            tickDummyMode();
            return;
        }

        // Continuous movement physics
        movementController.tick(bot);

        // Ongoing multi-tick action (like eating, obsidian->crystal, or anchor cycle)
        if (currentAction != null) {
            // Emergency interrupt: if offhand totem popped while eating/placing, immediately yield to TotemAction
            BotAction totemAction = actions.get(0);
            if (currentAction != totemAction && totemAction.evaluate(bot) >= 100.0) {
                if (bot.getNmsPlayer().isUsingItem()) {
                    bot.getNmsPlayer().stopUsingItem();
                }
                currentAction = null;
                actionCooldownTicks = 0;
            } else {
                boolean stillRunning = currentAction.execute(bot);
                if (!stillRunning) {
                    currentAction = null;
                    applyActionCooldown();
                } else {
                    return;
                }
            }
        }

        // Action cooldown (respects CPS and reaction timing)
        if (actionCooldownTicks > 0) {
            actionCooldownTicks--;
            return;
        }

        // Evaluate all actions with hysteresis to prevent 1-tick indecisive flickering
        BotAction bestAction = null;
        double highestScore = 0.0;

        for (BotAction action : actions) {
            double score = action.evaluate(bot);
            if (score > 0.0 && action == lastChosenAction && score < 95.0) {
                score += 6.0; // Commitment bonus for continuing the current combat rhythm
            }
            if (score > highestScore) {
                highestScore = score;
                bestAction = action;
            }
        }

        if (bestAction != null && highestScore > 0.0) {
            lastChosenAction = bestAction;
            boolean executing = bestAction.execute(bot);
            if (executing) {
                this.currentAction = bestAction;
            } else {
                applyActionCooldown();
            }
        }
    }

    private void applyActionCooldown() {
        if (bot.isHackerMode()) {
            this.actionCooldownTicks = 0;
            return;
        }
        int targetCps = bot.getEffectiveCps();
        long intervalMs = bot.getTimer().getNextClickDelayMs(targetCps);
        int baseTicks = Math.max(0, (int) Math.round(intervalMs / 50.0) - 1);
        if (bot.getPerception().isBotCautionResetActive()) {
            baseTicks += 2;
        }
        this.actionCooldownTicks = baseTicks;
    }

    private void tickDummyMode() {
        movementController.tickDummy(bot);

        var settings = bot.getSettings();
        org.bukkit.entity.Player bukkitBot = bot.getBukkitPlayer();

        // Optional Auto-Heal: regenerate back to full HP after 2 seconds (40 ticks) without taking damage
        if (settings.isDummyAutoHeal() && (bot.getPhysicsTicks() - bot.getLastDamageTick()) >= 40) {
            double maxHp = com.ultimatecpvp.util.VersionCompat.getMaxHealth(bukkitBot);
            if (bukkitBot.getHealth() < maxHp) {
                bukkitBot.setHealth(maxHp);
                bukkitBot.setFireTicks(0);
            }
        }

        // Totem management (honors NONE / USE_LOADOUT / INFINITE and exact dummyRetotemTicks)
        if (bot.canBotUseTotems() && totemAction.evaluate(bot) >= 100.0) {
            if (bot.getNmsPlayer().isUsingItem()) {
                bot.getNmsPlayer().stopUsingItem();
                dummyEating = false;
            }
            totemAction.execute(bot);
            return;
        }

        // Optional Gapple Eating for testing burst damage through resistance/absorption
        if (settings.isDummyEatGapples() && settings.isEnableGapples()) {
            if (dummyEating) {
                if (!bot.getNmsPlayer().isUsingItem()) {
                    dummyEating = false;
                    int swordSlot = bot.findHotbarSlot(org.bukkit.Material.NETHERITE_SWORD);
                    if (swordSlot < 0) swordSlot = bot.findHotbarSlot(org.bukkit.Material.DIAMOND_SWORD);
                    if (swordSlot >= 0) bukkitBot.getInventory().setHeldItemSlot(swordSlot);
                    com.ultimatecpvp.nms.NmsActions.broadcastEquipment(bot.getNmsPlayer());
                }
            } else if (bukkitBot.getHealth() <= 12.0 && bukkitBot.getAbsorptionAmount() <= 2.0) {
                int appleSlot = bot.findHotbarSlot(org.bukkit.Material.ENCHANTED_GOLDEN_APPLE);
                if (appleSlot < 0) appleSlot = bot.findHotbarSlot(org.bukkit.Material.GOLDEN_APPLE);
                if (appleSlot >= 0) {
                    bukkitBot.getInventory().setHeldItemSlot(appleSlot);
                    bot.getNmsPlayer().startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
                    com.ultimatecpvp.nms.NmsActions.broadcastEquipment(bot.getNmsPlayer());
                    dummyEating = true;
                }
            }
        }
    }
}
