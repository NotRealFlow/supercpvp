package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.kit.Kit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class AnchorDrill extends DrillSession {
    private CpvpBot dummyBot;
    private int anchorDetonations = 0;

    public AnchorDrill(UltimateCpvpPractice plugin, Player player) {
        super(plugin, player, DrillType.ANCHOR_TRAINER);
    }

    @Override
    protected void setupDrill() {
        com.ultimatecpvp.fight.Fight.resetPlayerVitals(player, true);
        org.bukkit.util.Vector dir = center.getDirection().setY(0);
        if (dir.lengthSquared() < 0.001) dir = new org.bukkit.util.Vector(0, 0, 1);
        else dir.normalize();
        Location holeLoc = center.clone().add(dir.multiply(3.0));

        // Create obsidian hole (1x1 surrounded by obsidian)
        Block floor = holeLoc.getBlock().getRelative(0, -1, 0);
        rollback.recordBlock(floor);
        floor.setType(Material.OBSIDIAN);

        Block[] walls = new Block[]{
                holeLoc.getBlock().getRelative(1, 0, 0),
                holeLoc.getBlock().getRelative(-1, 0, 0),
                holeLoc.getBlock().getRelative(0, 0, 1),
                holeLoc.getBlock().getRelative(0, 0, -1)
        };
        for (Block b : walls) {
            rollback.recordBlock(b);
            b.setType(Material.OBSIDIAN);
        }

        BotSettings settings = createDrillSettings();
        settings.setInfiniteTotems(true);
        TierProfile profile = plugin.getTierProfile(settings.getTier());

        dummyBot = new CpvpBot("AnchorDummy", holeLoc.getBlock().getLocation().add(0.5, 0, 0.5), player, settings, profile, new FightTracker());
        dummyBot.setRollback(this.rollback);
        dummyBot.setPassive(true);
        plugin.getKitService().giveKit(dummyBot.getBukkitPlayer(), settings);
        com.ultimatecpvp.nms.NmsActions.broadcastEquipment(dummyBot.getNmsPlayer());

        // Give player anchor loadout + full armor
        Kit kit = Kit.createFromSettings(settings);
        kit.apply(player);
        applyStandardDrillArmor(player);
        player.getInventory().setItem(0, new ItemStack(Material.RESPAWN_ANCHOR, 64));
        player.getInventory().setItem(1, new ItemStack(Material.GLOWSTONE, 64));
        player.getInventory().setItem(2, Kit.createSword(Material.NETHERITE_SWORD, settings.getSwordSharpness()));
    }

    @Override
    protected void tick() {
        if (dummyBot != null && dummyBot.getBukkitPlayer().isValid()) {
            dummyBot.getBukkitPlayer().setHealth(20.0);
            if (dummyBot.getBukkitPlayer().getInventory().getItemInOffHand().getType() != Material.TOTEM_OF_UNDYING) {
                dummyBot.getBukkitPlayer().getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            }
            dummyBot.tickPhysics();
        }
    }

    public void recordDetonation() {
        anchorDetonations++;
    }

    @Override
    protected double calculateScore() {
        return anchorDetonations;
    }

    @Override
    protected String getScoreFormatted() {
        return anchorDetonations + " successful anchor detonations";
    }

    @Override
    protected String getLiveHudText() {
        return String.format("<dark_purple>Anchor Trainer</dark_purple> <dark_gray>|</dark_gray> <yellow>Time:</yellow> <gold>%ds</gold> <dark_gray>|</dark_gray> <aqua>Detonations:</aqua> <white>%d</white>",
                getRemainingSeconds(), anchorDetonations);
    }

    @Override
    public CpvpBot getBot() {
        return dummyBot;
    }

    @Override
    protected void cleanupDrill() {
        if (dummyBot != null) {
            dummyBot.destroy();
            dummyBot = null;
        }
    }
}
