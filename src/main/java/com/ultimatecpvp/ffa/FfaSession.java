package com.ultimatecpvp.ffa;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.fight.BlockRollback;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.fight.PlayerSnapshot;
import com.ultimatecpvp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.time.Duration;

public class FfaSession {
    public enum State { COUNTDOWN, ACTIVE, ENDED }

    private final UltimateCpvpPractice plugin;
    private final Player player;
    private final Location center;
    private final PlayerSnapshot snapshot;
    private final BlockRollback rollback;
    private final com.ultimatecpvp.fight.LowItemMonitor lowItemMonitor = new com.ultimatecpvp.fight.LowItemMonitor();

    private State state = State.COUNTDOWN;
    private int countdownSeconds;
    private int ticks = 0;
    private int crystalsPlaced = 0;
    private int crystalsBroken = 0;
    private int anchorsDetonated = 0;
    private int totemsPopped = 0;
    private BukkitTask task;
    private boolean worldRulesAcquired = false;

    public FfaSession(UltimateCpvpPractice plugin, Player player) {
        this.plugin = plugin;
        this.player = player;
        this.center = player.getLocation().clone();
        this.snapshot = new PlayerSnapshot(plugin, player);
        double radius = plugin.getConfig().getDouble("ffa.arena-radius-blocks", 36.0);
        this.rollback = new BlockRollback(center, radius);
        this.rollback.trackPlayer(player);
        this.countdownSeconds = Math.max(1, plugin.getConfig().getInt("ffa.countdown-seconds", 3));
    }

    public void start() {
        this.worldRulesAcquired = Fight.acquireCombatWorldRules(center.getWorld(), player);
        clearNearbyMobs();
        snapshot.capture();

        Fight.resetPlayerVitals(player, true);
        equipConfiguredKit();

        this.state = State.COUNTDOWN;
        this.task = new BukkitRunnable() {
            @Override
            public void run() {
                if (state == State.ENDED || !player.isOnline() || player.isDead() || !player.isValid()) {
                    end(null);
                    return;
                }
                tick();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    public void equipConfiguredKit() {
        BotSettings settings = plugin.getPlayerSettings(player).clone();
        settings.setMirrorKitToPlayer(true);
        plugin.getKitService().giveKit(player, settings, true, true);
        resetLowItemMonitor();
    }

    public void resetLowItemMonitor() {
        BotSettings settings = plugin.getPlayerSettings(player);
        lowItemMonitor.captureBaseline(Fight.countPlayerConsumables(player), settings.isInfiniteTotems());
    }

    private void tick() {
        if (ticks % 10 == 0) {
            clearNearbyMobs();
        }

        if (state == State.COUNTDOWN) {
            if (ticks % 20 == 0) {
                if (countdownSeconds > 0) {
                    float pitch = (countdownSeconds == 1) ? 1.35f : 1.0f;
                    player.showTitle(Title.title(
                            Text.render("<yellow><bold>" + countdownSeconds + "</bold></yellow>"),
                            Text.render("<gray>FFA Sandbox starting in <aqua>" + countdownSeconds + "s</aqua>...</gray>"),
                            Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(700), Duration.ofMillis(200))
                    ));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, pitch);
                    player.sendActionBar(Text.render("<yellow>Pre-placing locked! FFA starts in <gold>" + countdownSeconds + "s</gold>...</yellow>"));
                    countdownSeconds--;
                } else {
                    this.state = State.ACTIVE;
                    Fight.resetPlayerVitals(player, false);
                    player.showTitle(Title.title(
                            Text.render("<green><bold>FFA ACTIVE!</bold></green>"),
                            Text.render("<gray>Free-For-All & Kit Sandbox Live</gray>"),
                            Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(900), Duration.ofMillis(300))
                    ));
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.65f, 1.25f);
                    Text.send(player, "<green><bold>FFA STARTED!</bold></green> <gray>Practice freely with your custom kit (no bot). All blocks reset on exit!</gray>");
                    Text.send(player,
                            "<click:run_command:'/refill'><hover:show_text:'<aqua>Refill your kit and health (/refill)</aqua>'><aqua><bold>[⚡ Refill Kit]</bold></aqua></click>"
                                    + "  <click:run_command:'/cpvp leave'><hover:show_text:'<yellow>Exit FFA and restore arena & inventory</yellow>'><yellow><bold>[« Leave FFA]</bold></yellow></click>"
                    );
                }
            }
            ticks++;
            return;
        }

        if (state == State.ACTIVE) {
            ticks++;
            if (ticks % 4 == 0 && player.isOnline()) {
                int totems = countPlayerTotems();
                String hud = String.format(
                        "<gradient:#00ff87:#60efff><bold>FFA Sandbox</bold></gradient> <dark_gray>|</dark_gray> <yellow>Totems:</yellow> <gold>%d</gold> <dark_gray>|</dark_gray> <light_purple>Crystals:</light_purple> <white>%d</white> <dark_gray>|</dark_gray> <gold>Anchors:</gold> <white>%d</white> <dark_gray>|</dark_gray> <aqua>/refill</aqua> <dark_gray>|</dark_gray> <gray>/cpvp leave</gray>",
                        totems, crystalsBroken, anchorsDetonated
                );
                player.sendActionBar(Text.render(hud));
            }
            if (ticks % com.ultimatecpvp.fight.LowItemMonitor.CHECK_INTERVAL_TICKS == 0 && player.isOnline()) {
                if (lowItemMonitor.checkAndShouldRemind(ticks, Fight.countPlayerConsumables(player))) {
                    Fight.sendLowItemRefillReminder(player);
                }
            }
        }
    }

    private int countPlayerTotems() {
        int total = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && item.getType() == Material.TOTEM_OF_UNDYING) {
                total += item.getAmount();
            }
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        if (off != null && off.getType() == Material.TOTEM_OF_UNDYING) {
            total += off.getAmount();
        }
        return total;
    }

    public void clearNearbyMobs() {
        if (center == null || center.getWorld() == null) return;
        double radius = plugin.getConfig().getDouble("ffa.arena-radius-blocks", 36.0) + 16.0;
        for (Entity entity : center.getWorld().getNearbyEntities(center, radius, radius, radius)) {
            if (Fight.isRemovableHostileMob(entity)) {
                entity.remove();
            }
        }
        if (player != null && player.isOnline() && player.getWorld().equals(center.getWorld())) {
            for (Entity entity : player.getWorld().getNearbyEntities(player.getLocation(), 32.0, 24.0, 32.0)) {
                if (Fight.isRemovableHostileMob(entity)) {
                    entity.remove();
                }
            }
        }
    }

    public void end(String message) {
        if (state == State.ENDED) return;
        this.state = State.ENDED;
        if (task != null) {
            task.cancel();
        }

        Fight.clearPlayerProjectiles(player);
        rollback.rollback();
        clearNearbyMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            Fight.releaseCombatWorldRules(center.getWorld());
        }

        // ALWAYS restore original player inventory on end/disconnect/world-change so no Super CPVP items remain!
        if (!player.isDead()) {
            snapshot.restore();
        }

        boolean inArenaWorld = player.isOnline() && !player.isDead()
                && center != null && center.getWorld() != null
                && center.getWorld().equals(player.getWorld());
        if (inArenaWorld) {
            Location refLoc = snapshot.getLocation() != null ? snapshot.getLocation() : center;
            Location safeLoc = Fight.findSafeSurfaceLocation(player.getLocation(), refLoc);
            player.setVelocity(new Vector(0, 0, 0));
            player.setFallDistance(0.0f);
            player.setFireTicks(0);
            player.teleport(safeLoc);
            player.setFallDistance(0.0f);
        }
        if (player.isOnline() && message != null && !message.isEmpty()) {
            Text.send(player, message);
        }

        plugin.getFfaManager().removeSession(player);
    }

    public void emergencyCleanupOnDeath() {
        if (state == State.ENDED) return;
        this.state = State.ENDED;
        if (task != null) task.cancel();
        rollback.rollback();
        clearNearbyMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            Fight.releaseCombatWorldRules(center.getWorld());
        }
        plugin.getFfaManager().removeSession(player);
    }

    public void recordCrystalPlaced() { crystalsPlaced++; }
    public void recordCrystalBroken() { crystalsBroken++; }
    public void recordAnchorDetonated() { anchorsDetonated++; }
    public void recordTotemPopped() { totemsPopped++; }

    public Player getPlayer() { return player; }
    public State getState() { return state; }
    public Location getCenter() { return center; }
    public BlockRollback getRollback() { return rollback; }
}
