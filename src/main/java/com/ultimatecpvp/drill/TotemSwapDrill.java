package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.util.Text;
import org.bukkit.EntityEffect;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class TotemSwapDrill extends DrillSession {
    private final Random random = new Random();
    private final List<Long> swapTimesMs = new ArrayList<>();

    private int round = 0;
    private final int totalRounds;

    private boolean waitingForSwap = false;
    private long popTimeMillis = 0;
    private int delayBeforePop = 60;

    public TotemSwapDrill(UltimateCpvpPractice plugin, Player player) {
        super(plugin, player, DrillType.TOTEM_SWAP);
        this.totalRounds = Math.max(1, plugin.getPlayerSettings(player).getDrillTotemRounds());
    }

    @Override
    protected void setupDrill() {
        com.ultimatecpvp.fight.Fight.resetPlayerVitals(player, true);
        player.getInventory().clear();
        applyStandardDrillArmor(player);
        player.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        for (int i = 0; i < 36; i++) {
            player.getInventory().setItem(i, new ItemStack(Material.TOTEM_OF_UNDYING));
        }
    }

    @Override
    protected void onDrillActivated() {
        scheduleNextPop();
        Text.send(player, "<yellow>Totem Swap Trainer: Swap a new totem to your offhand as fast as possible when it pops!</yellow>");
    }

    private void scheduleNextPop() {
        waitingForSwap = false;
        int rawDelay = 40 + random.nextInt(80);
        delayBeforePop = Math.max(12, (int) Math.round(rawDelay / getIntensityMultiplier()));
    }

    @Override
    protected void tick() {
        if (!waitingForSwap) {
            delayBeforePop--;
            if (delayBeforePop <= 0) {
                triggerPop();
            }
        } else {
            // Check if player has swapped totem into offhand
            ItemStack offhand = player.getInventory().getItemInOffHand();
            if (offhand != null && offhand.getType() == Material.TOTEM_OF_UNDYING) {
                long elapsed = System.currentTimeMillis() - popTimeMillis;
                swapTimesMs.add(elapsed);
                round++;

                Text.send(player, String.format("<green>Round %d/%d: <gold>%d ms</gold></green>", round, totalRounds, elapsed));
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.5f);

                if (round >= totalRounds) {
                    finish();
                } else {
                    scheduleNextPop();
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void triggerPop() {
        waitingForSwap = true;
        popTimeMillis = System.currentTimeMillis();

        player.getInventory().setItemInOffHand(null);
        com.ultimatecpvp.util.VersionCompat.playTotemEffect(player);
        player.playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);
        Text.send(player, "<red><bold>POP! SWAP NOW!</bold></red>");
    }

    @Override
    protected double calculateScore() {
        if (swapTimesMs.isEmpty()) return 9999.0;
        long sum = 0;
        for (long t : swapTimesMs) sum += t;
        return (double) sum / swapTimesMs.size(); // Lower average ms is better score
    }

    @Override
    protected String getScoreFormatted() {
        if (swapTimesMs.isEmpty()) return "0 ms";
        long fastest = Long.MAX_VALUE;
        long sum = 0;
        for (long t : swapTimesMs) {
            sum += t;
            if (t < fastest) fastest = t;
        }
        long avg = sum / swapTimesMs.size();
        return String.format("Average: %d ms | Fastest: %d ms", avg, fastest);
    }

    @Override
    protected String getLiveHudText() {
        String prompt = waitingForSwap ? "<red><bold>SWAP TO OFFHAND!</bold></red>" : "<gray>Watch your offhand...</gray>";
        return String.format("<gold>Totem Swap</gold> <dark_gray>|</dark_gray> <yellow>Round:</yellow> <white>%d/%d</white> <dark_gray>|</dark_gray> %s",
                Math.min(totalRounds, round + 1), totalRounds, prompt);
    }

    @Override
    protected void cleanupDrill() {}
}
