package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.kit.Kit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class PearlDodgeDrill extends DrillSession {
    private CpvpBot attackerBot;
    private int totemsPoppedByPlayer = 0;

    public PearlDodgeDrill(UltimateCpvpPractice plugin, Player player) {
        super(plugin, player, DrillType.PEARL_DODGE);
    }

    @Override
    protected void setupDrill() {
        com.ultimatecpvp.fight.Fight.resetPlayerVitals(player, true);
        org.bukkit.util.Vector dir = center.getDirection().setY(0);
        if (dir.lengthSquared() < 0.001) dir = new org.bukkit.util.Vector(0, 0, 1);
        else dir.normalize();
        Location botLoc = com.ultimatecpvp.fight.Fight.findSafeSurfaceLocation(center.clone().add(dir.multiply(8.0)), center);

        BotSettings settings = createDrillSettings();
        Tier drillTier = getConfiguredDrillBotTier();
        settings.setTier(drillTier);
        settings.setInfiniteTotems(true);
        TierProfile profile = getConfiguredDrillBotProfile(settings);

        attackerBot = new CpvpBot("PearlDodgeBot", botLoc, player, settings, profile, new FightTracker());
        attackerBot.setRollback(this.rollback);
        plugin.getKitService().giveKit(attackerBot.getBukkitPlayer(), settings);
        com.ultimatecpvp.nms.NmsActions.broadcastEquipment(attackerBot.getNmsPlayer());

        // Give player survival kit with full armor, pearls, gapples, and totems
        Kit kit = Kit.createFromSettings(settings);
        kit.apply(player);
        applyStandardDrillArmor(player);
        player.getInventory().setItem(0, new ItemStack(Material.ENDER_PEARL, 16));
        player.getInventory().setItem(1, new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 64));
    }

    @Override
    protected void tick() {
        if (attackerBot != null && attackerBot.getBukkitPlayer().isValid()) {
            attackerBot.getBukkitPlayer().setHealth(20.0);
            attackerBot.tick();
        }
    }

    public void recordPlayerPop() {
        totemsPoppedByPlayer++;
    }

    public int getTotemsPoppedByPlayer() {
        return totemsPoppedByPlayer;
    }

    @Override
    protected double calculateScore() {
        int survivalSeconds = Math.max(0, configuredSeconds - (remainingTicks / 20));
        return Math.max(0, survivalSeconds * 10 - (totemsPoppedByPlayer * 25));
    }

    @Override
    protected String getScoreFormatted() {
        int secondsSurvived = Math.max(0, configuredSeconds - (remainingTicks / 20));
        return String.format("%d seconds survived with %d totems popped", secondsSurvived, totemsPoppedByPlayer);
    }

    @Override
    protected String getLiveHudText() {
        return String.format("<dark_aqua>Pearl & Dodge</dark_aqua> <dark_gray>|</dark_gray> <yellow>Survive:</yellow> <gold>%ds</gold> <dark_gray>|</dark_gray> <red>Totems Popped:</red> <white>%d</white>",
                getRemainingSeconds(), totemsPoppedByPlayer);
    }

    @Override
    public CpvpBot getBot() {
        return attackerBot;
    }

    @Override
    protected void cleanupDrill() {
        if (attackerBot != null) {
            attackerBot.destroy();
            attackerBot = null;
        }
    }

    public CpvpBot getAttackerBot() { return attackerBot; }
}
