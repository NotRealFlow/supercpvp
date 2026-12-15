package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.fight.BlockRollback;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.fight.PlayerSnapshot;
import com.ultimatecpvp.nms.NmsActions;
import com.ultimatecpvp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;

public abstract class DrillSession {
    public enum State { COUNTDOWN, ACTIVE, ENDED }

    protected final UltimateCpvpPractice plugin;
    protected final Player player;
    protected final DrillType type;
    protected final Location center;
    protected final PlayerSnapshot snapshot;
    protected final BlockRollback rollback;

    protected final int configuredSeconds;
    protected int remainingTicks;
    protected int countdownSeconds;
    protected int countdownTicks = 0;
    protected int activeTicks = 0;
    protected BukkitTask task;
    protected State state = State.COUNTDOWN;
    private boolean worldRulesAcquired = false;

    public DrillSession(UltimateCpvpPractice plugin, Player player, DrillType type) {
        this.plugin = plugin;
        this.player = player;
        this.type = type;
        this.center = player.getLocation().clone();
        this.snapshot = new PlayerSnapshot(plugin, player);
        this.rollback = new BlockRollback(center, 24.0);
        this.rollback.trackPlayer(player);

        com.ultimatecpvp.bot.BotSettings playerSettings = plugin.getPlayerSettings(player);
        int customSecs = playerSettings.getDrillCustomSeconds();
        int defaultSecs = switch (type) {
            case CRYSTAL_SPEED -> plugin.getConfig().getInt("drills.crystal-speed-seconds", type.getDefaultSeconds());
            case ANCHOR_TRAINER -> plugin.getConfig().getInt("drills.anchor-trainer-seconds", type.getDefaultSeconds());
            case PEARL_DODGE -> plugin.getConfig().getInt("drills.pearl-dodge-seconds", type.getDefaultSeconds());
            case TOTEM_SWAP -> 0;
            case HIT_CRYSTAL -> plugin.getConfig().getInt("drills.hit-crystal-seconds", type.getDefaultSeconds());
            case HOLE_FIGHT -> plugin.getConfig().getInt("drills.hole-fight-seconds", type.getDefaultSeconds());
            case DOUBLE_HAND -> plugin.getConfig().getInt("drills.double-hand-seconds", type.getDefaultSeconds());
        };
        this.configuredSeconds = (type == DrillType.TOTEM_SWAP) ? 0 : (customSecs > 0 ? customSecs : defaultSecs);
        this.remainingTicks = this.configuredSeconds * 20;
        this.countdownSeconds = Math.max(0, plugin.getConfig().getInt("drills.countdown-seconds", 3));
    }

    protected double getIntensityMultiplier() {
        return plugin.getPlayerSettings(player).getDrillIntensity().getMultiplier();
    }

    protected com.ultimatecpvp.bot.Tier getConfiguredDrillBotTier() {
        return plugin.getPlayerSettings(player).getDrillBotTier();
    }

    protected com.ultimatecpvp.bot.TierProfile getConfiguredDrillBotProfile(com.ultimatecpvp.bot.BotSettings settings) {
        return plugin.getEffectiveTierProfile(getConfiguredDrillBotTier(), settings);
    }

    protected boolean isPlayerInfiniteTotemsInDrill() {
        return plugin.getPlayerSettings(player).isDrillInfiniteTotems();
    }

    protected com.ultimatecpvp.bot.BotSettings createDrillSettings() {
        com.ultimatecpvp.bot.BotSettings s = plugin.getPlayerSettings(player).clone();
        if (s.getArmorTier() == com.ultimatecpvp.bot.BotSettings.ArmorTier.NONE) {
            s.setArmorTier(com.ultimatecpvp.bot.BotSettings.ArmorTier.NETHERITE);
        }
        s.setMirrorKitToPlayer(true);
        return s;
    }

    protected void applyStandardDrillArmor(Player target) {
        if (target == null) return;
        com.ultimatecpvp.bot.BotSettings s = createDrillSettings();
        com.ultimatecpvp.kit.Kit kit = com.ultimatecpvp.kit.Kit.createFromSettings(s);
        com.ultimatecpvp.kit.Kit.equipArmor(target.getInventory(), kit.getArmor());
        target.updateInventory();
    }

    public void start() {
        this.worldRulesAcquired = Fight.acquireCombatWorldRules(center.getWorld(), player);
        clearNearbyHostileMobs();
        snapshot.capture();
        setupDrill();

        if (countdownSeconds <= 0) {
            activateDrill();
        } else {
            this.state = State.COUNTDOWN;
        }

        this.task = new BukkitRunnable() {
            @Override
            public void run() {
                if (state == State.ENDED || !player.isOnline() || player.isDead() || !player.isValid()) {
                    DrillSession.this.cancel(null);
                    return;
                }

                if ((countdownTicks + activeTicks) % 10 == 0) {
                    clearNearbyHostileMobs();
                }

                if (state == State.COUNTDOWN) {
                    tickCountdown();
                    return;
                }

                if (state == State.ACTIVE) {
                    activeTicks++;
                    tick();
                    if (state != State.ACTIVE) {
                        return;
                    }

                    if (activeTicks % 4 == 0) {
                        String hud = getLiveHudText();
                        if (hud != null && !hud.isEmpty()) {
                            player.sendActionBar(Text.render(hud));
                        }
                    }

                    if (configuredSeconds > 0) {
                        remainingTicks--;
                        if (remainingTicks <= 0) {
                            finish();
                        }
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void tickCountdown() {
        tickPhysicsOnly();
        if (countdownTicks % 20 == 0) {
            broadcastBotEquipment();
            if (countdownSeconds > 0) {
                float pitch = (countdownSeconds == 1) ? 1.35f : 1.0f;
                player.showTitle(Title.title(
                        Text.render("<yellow><bold>" + countdownSeconds + "</bold></yellow>"),
                        Text.render("<gray>Get ready for <aqua>" + type.getTitle() + "</aqua>...</gray>"),
                        Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(700), Duration.ofMillis(200))
                ));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, pitch);
                player.sendActionBar(Text.render("<yellow>Prepare yourself! Starting in <gold>" + countdownSeconds + "s</gold>...</yellow>"));
                countdownSeconds--;
            } else {
                activateDrill();
            }
        }
        countdownTicks++;
    }

    private void activateDrill() {
        this.state = State.ACTIVE;
        onDrillActivated();
        player.showTitle(Title.title(
                Text.render("<green><bold>GO!</bold></green>"),
                Text.render("<gray>" + type.getTitle() + " active!</gray>"),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(800), Duration.ofMillis(300))
        ));
        player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.55f, 1.3f);
        Text.send(player, "<green><bold>DRILL STARTED:</bold></green> " + type.getTitle());
        Text.send(player, "<gray>" + type.getDescription() + "</gray>");
    }

    protected abstract void setupDrill();
    protected void onDrillActivated() {}
    protected void tickPhysicsOnly() {
        CpvpBot bot = getBot();
        if (bot != null && bot.getBukkitPlayer().isValid()) {
            bot.tickPhysics();
        }
    }
    protected abstract void tick();
    protected abstract double calculateScore();
    protected abstract String getScoreFormatted();
    protected abstract String getLiveHudText();
    protected abstract void cleanupDrill();

    public CpvpBot getBot() {
        return null;
    }

    protected void broadcastBotEquipment() {
        CpvpBot bot = getBot();
        if (bot != null && bot.getBukkitPlayer().isValid()) {
            NmsActions.broadcastEquipment(bot.getNmsPlayer());
        }
    }

    protected void clearNearbyHostileMobs() {
        if (center == null || center.getWorld() == null) return;
        for (Entity entity : center.getWorld().getNearbyEntities(center, 36.0, 28.0, 36.0)) {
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

    private void restoreAndTeleportToTopSurface() {
        Fight.clearPlayerProjectiles(player);
        // ALWAYS restore original inventory even when disconnecting or changing worlds so no CPVP items remain
        if (!player.isDead()) {
            snapshot.restore();
        }
        boolean inArenaWorld = player.isOnline() && !player.isDead()
                && center != null && center.getWorld() != null
                && center.getWorld().equals(player.getWorld());
        if (inArenaWorld) {
            Location refLoc = snapshot.getLocation() != null ? snapshot.getLocation() : center;
            Location safeLoc = Fight.findSafeSurfaceLocation(player.getLocation(), refLoc);
            player.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            player.setFallDistance(0.0f);
            player.setFireTicks(0);
            player.teleport(safeLoc);
            player.setFallDistance(0.0f);
        }
    }

    public void finish() {
        if (state == State.ENDED) return;
        this.state = State.ENDED;
        if (task != null) task.cancel();

        double previousBest = plugin.getStatsRepository().getDrillHighScore(player.getUniqueId(), type);

        cleanupDrill();
        rollback.rollback();
        clearNearbyHostileMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            Fight.releaseCombatWorldRules(center.getWorld());
        }
        restoreAndTeleportToTopSurface();
        plugin.getDrillManager().removeSession(player);

        double score = calculateScore();
        String formatted = getScoreFormatted();

        boolean isNewBest;
        if (type == DrillType.TOTEM_SWAP) {
            isNewBest = (score < 9000.0 && (previousBest <= 0.0 || previousBest >= 9000.0 || score < previousBest));
        } else {
            isNewBest = (score > 0.0 && score > previousBest);
        }

        if (player.isOnline()) {
            if (isNewBest) {
                player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.15f);
                Text.send(player, "<gradient:#ffd700:#ff8c00><bold>★ NEW PERSONAL BEST!</bold></gradient>");
            }
            Text.send(player, "<gradient:#00b4db:#0083b0><bold>DRILL COMPLETE!</bold></gradient>");
            Text.send(player, "<yellow>Your Score: <gold>" + formatted + "</gold></yellow>");
            sendReplayPrompt();
        }

        plugin.getStatsRepository().recordDrillScore(player.getUniqueId(), type, score);
    }

    public void fail(String reason) {
        if (state == State.ENDED) return;
        this.state = State.ENDED;
        if (task != null) task.cancel();

        cleanupDrill();
        rollback.rollback();
        clearNearbyHostileMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            Fight.releaseCombatWorldRules(center.getWorld());
        }
        restoreAndTeleportToTopSurface();
        if (player.isOnline() && !player.isDead()) {
            player.showTitle(Title.title(
                    Text.render("<red><bold>DRILL ENDED</bold></red>"),
                    Text.render("<gray>Better luck next attempt!</gray>"),
                    Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1200), Duration.ofMillis(300))
            ));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 0.9f);
            if (reason != null && !reason.isEmpty()) {
                Text.send(player, reason);
            }
            sendReplayPrompt();
        }
        plugin.getDrillManager().removeSession(player);
    }

    public void cancel() {
        cancel("<yellow>Drill cancelled.</yellow>");
    }

    public void cancel(String reason) {
        if (state == State.ENDED) return;
        this.state = State.ENDED;
        if (task != null) task.cancel();

        cleanupDrill();
        rollback.rollback();
        clearNearbyHostileMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            Fight.releaseCombatWorldRules(center.getWorld());
        }
        restoreAndTeleportToTopSurface();
        if (player.isOnline() && !player.isDead()) {
            if (reason != null && !reason.isEmpty()) {
                Text.send(player, reason);
            }
        }
        plugin.getDrillManager().removeSession(player);
    }

    public void emergencyCleanupOnDeath() {
        if (state == State.ENDED) return;
        this.state = State.ENDED;
        if (task != null) task.cancel();

        cleanupDrill();
        rollback.rollback();
        clearNearbyHostileMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            Fight.releaseCombatWorldRules(center.getWorld());
        }
        plugin.getDrillManager().removeSession(player);
    }

    private void sendReplayPrompt() {
        String cmdKey = switch (type) {
            case CRYSTAL_SPEED -> "crystal";
            case ANCHOR_TRAINER -> "anchor";
            case PEARL_DODGE -> "pearl";
            case TOTEM_SWAP -> "totem";
            case HIT_CRYSTAL -> "hitcrystal";
            case HOLE_FIGHT -> "hole";
            case DOUBLE_HAND -> "doublehand";
        };
        Text.send(player,
                "<click:run_command:'/cpvp drill " + cmdKey + "'><hover:show_text:'<green>Click to retry this drill</green>'><green><bold>[↻ Retry Drill]</bold></green></click>"
                        + "  <click:run_command:'/cpvp drill'><hover:show_text:'<yellow>Open Practice Drills menu</yellow>'><yellow><bold>[★ All Drills]</bold></yellow></click>"
                        + "  <click:run_command:'/cpvp'><hover:show_text:'<aqua>Open Main Menu</aqua>'><aqua><bold>[☰ Main Menu]</bold></aqua></click>"
        );
    }

    public Player getPlayer() { return player; }
    public DrillType getType() { return type; }
    public BlockRollback getRollback() { return rollback; }
    public Location getCenter() { return center; }
    public State getState() { return state; }
    public int getRemainingSeconds() { return Math.max(0, (remainingTicks + 19) / 20); }
}
