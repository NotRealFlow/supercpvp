package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.kit.Kit;
import com.ultimatecpvp.nms.NmsActions;
import com.ultimatecpvp.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

public class HitCrystalDrill extends DrillSession {
    private CpvpBot dummyBot;
    private int hitCrystalCombos = 0;
    private int totalCrystalsBroken = 0;
    private int meleeWindowTicks = 0;
    private float strafeDir = 1.0f;
    private int strafeTicks = 0;

    public HitCrystalDrill(UltimateCpvpPractice plugin, Player player) {
        super(plugin, player, DrillType.HIT_CRYSTAL);
    }

    @Override
    protected void setupDrill() {
        Fight.resetPlayerVitals(player, true);
        Vector dir = center.getDirection().setY(0);
        if (dir.lengthSquared() < 0.001) dir = new Vector(0, 0, 1);
        else dir.normalize();
        Location dummyLoc = Fight.findSafeSurfaceLocation(center.clone().add(dir.multiply(3.5)), center);

        BotSettings settings = createDrillSettings();
        settings.setInfiniteTotems(true);
        TierProfile profile = plugin.getTierProfile(settings.getTier());

        dummyBot = new CpvpBot("HitCrystalDummy", dummyLoc, player, settings, profile, new FightTracker());
        dummyBot.setRollback(this.rollback);
        dummyBot.setPassive(true);
        plugin.getKitService().giveKit(dummyBot.getBukkitPlayer(), settings);
        NmsActions.broadcastEquipment(dummyBot.getNmsPlayer());

        Kit kit = Kit.createFromSettings(settings);
        kit.apply(player);
        applyStandardDrillArmor(player);
        player.getInventory().setItem(0, Kit.createSword(Material.NETHERITE_SWORD, settings.getSwordSharpness()));
        player.getInventory().setItem(1, new ItemStack(Material.END_CRYSTAL, 64));
        player.getInventory().setItem(2, new ItemStack(Material.OBSIDIAN, 64));
        player.getInventory().setItem(3, new ItemStack(Material.ENDER_PEARL, 16));
    }

    @Override
    protected void tick() {
        if (meleeWindowTicks > 0) {
            meleeWindowTicks--;
        }
        if (dummyBot != null && dummyBot.getBukkitPlayer().isValid()) {
            Player botPlayer = dummyBot.getBukkitPlayer();
            botPlayer.setHealth(20.0);
            if (botPlayer.getInventory().getItemInOffHand().getType() != Material.TOTEM_OF_UNDYING) {
                botPlayer.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            }

            float[] look = dummyBot.getAim().calculateLookAngles(
                    botPlayer.getEyeLocation(),
                    player.getEyeLocation(),
                    0.95, 45.0f
            );
            NmsActions.setLook(dummyBot.getNmsPlayer(), look[0], look[1]);

            if (strafeTicks <= 0) {
                strafeDir = -strafeDir;
                strafeTicks = Math.max(8, (int) Math.round(22.0 / getIntensityMultiplier()));
            }
            strafeTicks--;
            double dist = botPlayer.getLocation().distance(player.getLocation());
            float forward = (dist > 4.2) ? 0.65f : (dist < 2.0 ? -0.35f : 0.15f);
            float strafeSpeed = (float) Math.min(1.0, 0.55 * getIntensityMultiplier());
            NmsActions.setMovement(dummyBot.getNmsPlayer(), strafeDir * strafeSpeed, forward, false, dist > 4.8);
            dummyBot.tickPhysics();
        }
    }

    public void notifyMeleeHit() {
        this.meleeWindowTicks = 26; // 1.3s window to place & detonate crystal after sprint-hit knockback
    }

    public void notifyCrystalDetonation() {
        totalCrystalsBroken++;
        if (meleeWindowTicks > 0) {
            hitCrystalCombos++;
            meleeWindowTicks = 0;
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.45f);
            Text.send(player, "<green><bold>★ HIT-CRYSTAL COMBO #" + hitCrystalCombos + "!</bold></green>");
        }
    }

    @Override
    protected double calculateScore() {
        return hitCrystalCombos;
    }

    @Override
    protected String getScoreFormatted() {
        return String.format("%d Hit-Crystal Combos (%d total crystals broken)", hitCrystalCombos, totalCrystalsBroken);
    }

    @Override
    protected String getLiveHudText() {
        String windowTag = meleeWindowTicks > 0 ? "<green><bold>CRYSTAL NOW!</bold></green>" : "<gray>Sprint-Hit -> Crystal</gray>";
        return String.format("<gold>Hit-Crystal</gold> <dark_gray>|</dark_gray> <yellow>Time:</yellow> <gold>%ds</gold> <dark_gray>|</dark_gray> <aqua>Combos:</aqua> <white>%d</white> <dark_gray>|</dark_gray> %s",
                getRemainingSeconds(), hitCrystalCombos, windowTag);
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
