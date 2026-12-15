package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.kit.Kit;
import com.ultimatecpvp.nms.NmsActions;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class CrystalSpeedDrill extends DrillSession {
    private CpvpBot dummyBot;
    private int crystalsBrokenCount = 0;
    private float strafeDir = 1.0f;
    private int strafeTicks = 0;

    public CrystalSpeedDrill(UltimateCpvpPractice plugin, Player player) {
        super(plugin, player, DrillType.CRYSTAL_SPEED);
    }

    @Override
    protected void setupDrill() {
        com.ultimatecpvp.fight.Fight.resetPlayerVitals(player, true);
        org.bukkit.util.Vector dir = center.getDirection().setY(0);
        if (dir.lengthSquared() < 0.001) dir = new org.bukkit.util.Vector(0, 0, 1);
        else dir.normalize();
        Location dummyLoc = com.ultimatecpvp.fight.Fight.findSafeSurfaceLocation(center.clone().add(dir.multiply(3.5)), center);

        BotSettings settings = createDrillSettings();
        settings.setInfiniteTotems(true);
        TierProfile profile = plugin.getTierProfile(settings.getTier());

        dummyBot = new CpvpBot("CrystalDummy", dummyLoc, player, settings, profile, new FightTracker());
        dummyBot.setRollback(this.rollback);
        dummyBot.setPassive(true);
        plugin.getKitService().giveKit(dummyBot.getBukkitPlayer(), settings);
        NmsActions.broadcastEquipment(dummyBot.getNmsPlayer());

        // Give player crystal loadout + full armor
        Kit kit = Kit.createFromSettings(settings);
        kit.apply(player);
        applyStandardDrillArmor(player);
        player.getInventory().setItem(0, Kit.createSword(Material.NETHERITE_SWORD, settings.getSwordSharpness()));
        player.getInventory().setItem(1, new ItemStack(Material.END_CRYSTAL, 64));
        player.getInventory().setItem(2, new ItemStack(Material.OBSIDIAN, 64));
    }

    @Override
    protected void tick() {
        if (dummyBot != null && dummyBot.getBukkitPlayer().isValid()) {
            dummyBot.getBukkitPlayer().setHealth(20.0);
            if (dummyBot.getBukkitPlayer().getInventory().getItemInOffHand().getType() != Material.TOTEM_OF_UNDYING) {
                dummyBot.getBukkitPlayer().getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            }
            // Keep dummy looking at player and gently strafing laterally without attacking back
            float[] look = dummyBot.getAim().calculateLookAngles(
                    dummyBot.getBukkitPlayer().getEyeLocation(),
                    player.getEyeLocation(),
                    0.95, 40.0f
            );
            NmsActions.setLook(dummyBot.getNmsPlayer(), look[0], look[1]);
            if (strafeTicks <= 0) {
                strafeDir = -strafeDir;
                strafeTicks = Math.max(8, (int) Math.round(25.0 / getIntensityMultiplier()));
            }
            strafeTicks--;
            double dist = dummyBot.getBukkitPlayer().getLocation().distance(player.getLocation());
            float forward = (dist > 5.0) ? 0.5f : (dist < 2.2 ? -0.4f : 0.0f);
            float strafeSpeed = (float) Math.min(1.0, 0.7 * getIntensityMultiplier());
            NmsActions.setMovement(dummyBot.getNmsPlayer(), strafeDir * strafeSpeed, forward, false, false);
            dummyBot.tickPhysics();
        }
    }

    public void recordCrystalBroken() {
        crystalsBrokenCount++;
    }

    @Override
    protected double calculateScore() {
        return crystalsBrokenCount;
    }

    @Override
    protected String getScoreFormatted() {
        int secs = Math.max(1, configuredSeconds);
        double cps = (double) crystalsBrokenCount / secs;
        return String.format("%d crystals broken (%.2f crystals/sec)", crystalsBrokenCount, cps);
    }

    @Override
    protected String getLiveHudText() {
        double elapsed = Math.max(0.5, activeTicks / 20.0);
        double cps = crystalsBrokenCount / elapsed;
        return String.format("<light_purple>Crystal Speed</light_purple> <dark_gray>|</dark_gray> <yellow>Time:</yellow> <gold>%ds</gold> <dark_gray>|</dark_gray> <aqua>Broken:</aqua> <white>%d</white> <gray>(%.2f/s)</gray>",
                getRemainingSeconds(), crystalsBrokenCount, cps);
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

    public CpvpBot getDummyBot() { return dummyBot; }
}
