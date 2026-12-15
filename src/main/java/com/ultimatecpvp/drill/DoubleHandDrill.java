package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.util.Text;
import org.bukkit.EntityEffect;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class DoubleHandDrill extends DrillSession {
    private int wavesSurvived = 0;
    private int ticksUntilNextBurst = 55;
    private int secondBlastCountdown = -1;

    public DoubleHandDrill(UltimateCpvpPractice plugin, Player player) {
        super(plugin, player, DrillType.DOUBLE_HAND);
    }

    @Override
    protected void setupDrill() {
        Fight.resetPlayerVitals(player, true);
        player.getInventory().clear();
        applyStandardDrillArmor(player);

        // Fill offhand, hotbar, and storage with totems + gapples so player can practice mainhand + offhand double-handing
        player.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        player.getInventory().setItem(0, new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 64));
        for (int i = 1; i < 36; i++) {
            player.getInventory().setItem(i, new ItemStack(Material.TOTEM_OF_UNDYING));
        }
    }

    @Override
    protected void onDrillActivated() {
        Text.send(player, "<gold><bold>Double-Hand Survival:</bold></gold> <gray>Every few seconds a rapid <red>Double-Blast</red> will strike!</gray>");
        Text.send(player, "<yellow>Hold a Totem in your <white>Main Hand</white> + <white>Offhand</white> (or instant-swap in <white>5 ticks</white>) to survive both hits!</yellow>");
    }

    @Override
    protected void tick() {
        // Refill empty storage slots with totems so the player never runs out during the 45s drill
        if (activeTicks % 20 == 0) {
            for (int i = 9; i < 36; i++) {
                ItemStack cur = player.getInventory().getItem(i);
                if (cur == null || cur.getType().isAir()) {
                    player.getInventory().setItem(i, new ItemStack(Material.TOTEM_OF_UNDYING));
                }
            }
        }

        if (secondBlastCountdown >= 0) {
            secondBlastCountdown--;
            if (secondBlastCountdown == 0) {
                secondBlastCountdown = -1;
                if (!consumeEquippedTotem()) {
                    fail("<red><bold>DOUBLE-POPPED!</bold></red> <gray>You didn't have a second totem ready in your mainhand or offhand for the follow-up blast!</gray>");
                    return;
                }
                wavesSurvived++;
                playPopEffects();
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
                Text.send(player, "<green><bold>✔ Wave #" + wavesSurvived + " Survived!</bold></green> <gray>Re-equip your offhand & mainhand totems!</gray>");
                int baseWait = Math.max(28, 65 - (wavesSurvived * 4));
                ticksUntilNextBurst = Math.max(18, (int) Math.round(baseWait / getIntensityMultiplier()));
            }
            return;
        }

        ticksUntilNextBurst--;
        if (ticksUntilNextBurst == 15) {
            player.playSound(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.9f, 1.4f);
            Text.send(player, "<red><bold>⚠ INCOMING DOUBLE-BLAST!</bold></red> <yellow>Double-hand your totems now!</yellow>");
        } else if (ticksUntilNextBurst <= 0) {
            // Blast 1 of the double-blast burst
            if (!consumeEquippedTotem()) {
                fail("<red><bold>ELIMINATED!</bold></red> <gray>You had no totem equipped when the first blast hit!</gray>");
                return;
            }
            playPopEffects();
            secondBlastCountdown = Math.max(3, (int) Math.round(5.0 / getIntensityMultiplier()));
        }
    }

    private boolean consumeEquippedTotem() {
        ItemStack off = player.getInventory().getItemInOffHand();
        if (off != null && off.getType() == Material.TOTEM_OF_UNDYING) {
            player.getInventory().setItemInOffHand(null);
            return true;
        }
        ItemStack main = player.getInventory().getItemInMainHand();
        if (main != null && main.getType() == Material.TOTEM_OF_UNDYING) {
            player.getInventory().setItemInMainHand(null);
            return true;
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private void playPopEffects() {
        com.ultimatecpvp.util.VersionCompat.playTotemEffect(player);
        player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.1f);
        player.playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 0.9f, 1.05f);
        com.ultimatecpvp.util.VersionCompat.spawnExplosionParticle(player.getLocation().add(0, 1.0, 0));
    }

    @Override
    protected double calculateScore() {
        return wavesSurvived;
    }

    @Override
    protected String getScoreFormatted() {
        return wavesSurvived + " double-blast waves survived";
    }

    @Override
    protected String getLiveHudText() {
        boolean hasOff = player.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
        boolean hasMain = player.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING;
        String status = (hasOff && hasMain)
                ? "<green><bold>DOUBLE-HAND READY</bold></green>"
                : (hasOff || hasMain ? "<yellow>1 TOTEM HELD</yellow>" : "<red><bold>NO TOTEM HELD!</bold></red>");
        return String.format("<red>Double-Hand</red> <dark_gray>|</dark_gray> <yellow>Time:</yellow> <gold>%ds</gold> <dark_gray>|</dark_gray> <aqua>Waves:</aqua> <white>%d</white> <dark_gray>|</dark_gray> %s",
                getRemainingSeconds(), wavesSurvived, status);
    }

    @Override
    protected void cleanupDrill() {}
}
