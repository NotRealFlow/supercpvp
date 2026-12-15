package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.kit.Kit;
import com.ultimatecpvp.nms.NmsActions;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class HoleFightDrill extends DrillSession {
    private CpvpBot holeBot;
    private int botPops = 0;
    private int playerPops = 0;

    public HoleFightDrill(UltimateCpvpPractice plugin, Player player) {
        super(plugin, player, DrillType.HOLE_FIGHT);
    }

    @Override
    protected void setupDrill() {
        Fight.resetPlayerVitals(player, true);

        // Build a 3x3 obsidian hole/pit enclosure around center so both fighters are in close-quarters hole combat
        Block baseBlock = center.getBlock();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Block floor = baseBlock.getRelative(dx, -1, dz);
                rollback.recordBlock(floor);
                floor.setType(Material.OBSIDIAN);

                boolean isPerimeter = (Math.abs(dx) == 2 || Math.abs(dz) == 2);
                if (isPerimeter) {
                    for (int dy = 0; dy <= 1; dy++) {
                        Block wall = baseBlock.getRelative(dx, dy, dz);
                        rollback.recordBlock(wall);
                        wall.setType(Material.OBSIDIAN);
                    }
                }
            }
        }

        Location playerSpot = baseBlock.getLocation().add(-0.5, 0.05, 0.5);
        playerSpot.setYaw(-90.0f);
        playerSpot.setPitch(10.0f);
        player.teleport(playerSpot);

        Location botSpot = baseBlock.getLocation().add(1.5, 0.05, 0.5);
        botSpot.setYaw(90.0f);
        botSpot.setPitch(10.0f);

        BotSettings settings = createDrillSettings();
        Tier drillTier = getConfiguredDrillBotTier();
        settings.setTier(drillTier);
        settings.setInfiniteTotems(true);
        TierProfile profile = getConfiguredDrillBotProfile(settings);

        holeBot = new CpvpBot("HoleFightBot", botSpot, player, settings, profile, new FightTracker());
        holeBot.setRollback(this.rollback);
        plugin.getKitService().giveKit(holeBot.getBukkitPlayer(), settings);
        NmsActions.broadcastEquipment(holeBot.getNmsPlayer());

        // Give player full CPVP kit + armor + extra totems
        plugin.getKitService().giveKit(player, settings, true);
        applyStandardDrillArmor(player);
        if (player.getInventory().getItemInOffHand().getType() != Material.TOTEM_OF_UNDYING) {
            player.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        }
    }

    @Override
    protected void tick() {
        if (holeBot != null && holeBot.getBukkitPlayer().isValid()) {
            holeBot.tick();
        }
    }

    public void recordBotPop() {
        botPops++;
    }

    public void recordPlayerPop() {
        playerPops++;
    }

    @Override
    protected double calculateScore() {
        return Math.max(0, (botPops * 15) - (playerPops * 5) + 10);
    }

    @Override
    protected String getScoreFormatted() {
        return String.format("%.0f pts (%d Bot Pops | %d Your Pops)", calculateScore(), botPops, playerPops);
    }

    @Override
    protected String getLiveHudText() {
        return String.format("<gold>Hole Fight</gold> <dark_gray>|</dark_gray> <yellow>Time:</yellow> <gold>%ds</gold> <dark_gray>|</dark_gray> <green>Bot Pops:</green> <white>%d</white> <dark_gray>|</dark_gray> <red>Your Pops:</red> <white>%d</white>",
                getRemainingSeconds(), botPops, playerPops);
    }

    @Override
    public CpvpBot getBot() {
        return holeBot;
    }

    @Override
    protected void cleanupDrill() {
        if (holeBot != null) {
            holeBot.destroy();
            holeBot = null;
        }
    }
}
