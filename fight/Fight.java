package com.ultimatecpvp.fight;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.gui.StatsScreen;
import com.ultimatecpvp.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class Fight {
    public enum State { COUNTDOWN, ACTIVE, ENDED }

    private static final class WorldCombatRuleState {
        int activeSessions = 0;
        org.bukkit.Difficulty previousDifficulty = null;
        Boolean previousPvp = null;
    }

    private static final Map<UUID, WorldCombatRuleState> ACTIVE_WORLD_RULE_STATES = new HashMap<>();

    private final UltimateCpvpPractice plugin;
    private final Player player;
    private final BotSettings settings;
    private final TierProfile profile;
    private final Location arenaCenter;
    private final int initialBotCount;

    private final PlayerSnapshot snapshot;
    private final BlockRollback rollback;
    private final FightTracker tracker;

    private final List<CpvpBot> bots = new ArrayList<>();
    private final LowItemMonitor lowItemMonitor = new LowItemMonitor();
    private State state = State.COUNTDOWN;
    private int countdownSeconds = 5;
    private int durationTicks = 0;
    private BukkitTask task;
    private boolean worldRulesAcquired = false;

    public Fight(UltimateCpvpPractice plugin, Player player, BotSettings settings, TierProfile profile) {
        this.plugin = plugin;
        this.player = player;
        this.settings = settings.clone();
        this.profile = profile;
        this.arenaCenter = player.getLocation().clone();
        this.initialBotCount = Math.max(1, Math.min(5, this.settings.getBotCount()));

        this.snapshot = new PlayerSnapshot(plugin, player);
        this.rollback = new BlockRollback(arenaCenter, plugin.getConfig().getDouble("fight.arena-radius-blocks", 28.0));
        this.rollback.trackPlayer(player);
        this.tracker = new FightTracker();
        this.countdownSeconds = Math.max(1, plugin.getConfig().getInt("fight.countdown-seconds", 5));
    }

    /**
     * Ensures world difficulty and PvP gamerule allow Crystal/Anchor/Melee combat while any
     * CPVP practice session (Fight, Drill, or FFA) is active in the world. Reference-counted
     * per world so original settings are restored once the last session in that world ends.
     */
    public static boolean acquireCombatWorldRules(World world, Player notifyPlayer) {
        if (world == null) return false;
        WorldCombatRuleState state = ACTIVE_WORLD_RULE_STATES.computeIfAbsent(world.getUID(), k -> new WorldCombatRuleState());
        state.activeSessions++;
        if (state.activeSessions == 1) {
            try {
                if (!com.ultimatecpvp.util.VersionCompat.isWorldPvpEnabled(world)) {
                    state.previousPvp = Boolean.FALSE;
                    com.ultimatecpvp.util.VersionCompat.setWorldPvpEnabled(world, true);
                    if (notifyPlayer != null) {
                        Text.send(notifyPlayer, "<yellow>World PvP gamerule temporarily enabled for CPVP practice (will restore on exit).</yellow>");
                    }
                }
            } catch (Throwable ignored) {}
            try {
                if (world.getDifficulty() == org.bukkit.Difficulty.PEACEFUL) {
                    state.previousDifficulty = org.bukkit.Difficulty.PEACEFUL;
                    world.setDifficulty(org.bukkit.Difficulty.HARD);
                    if (notifyPlayer != null) {
                        Text.send(notifyPlayer, "<yellow>World difficulty temporarily raised from Peaceful to Hard so crystals and anchors deal damage.</yellow>");
                    }
                }
            } catch (Throwable ignored) {}
        }
        return true;
    }

    public static void releaseCombatWorldRules(World world) {
        if (world == null) return;
        WorldCombatRuleState state = ACTIVE_WORLD_RULE_STATES.get(world.getUID());
        if (state == null) return;
        state.activeSessions--;
        if (state.activeSessions <= 0) {
            ACTIVE_WORLD_RULE_STATES.remove(world.getUID());
            if (state.previousDifficulty != null) {
                try {
                    world.setDifficulty(state.previousDifficulty);
                } catch (Throwable ignored) {}
            }
            if (state.previousPvp != null) {
                try {
                    com.ultimatecpvp.util.VersionCompat.setWorldPvpEnabled(world, state.previousPvp);
                } catch (Throwable ignored) {}
            }
        }
    }

    public static org.bukkit.Difficulty ensureNonPeacefulDifficulty(World world, Player notifyPlayer) {
        if (world == null) return null;
        try {
            if (!com.ultimatecpvp.util.VersionCompat.isWorldPvpEnabled(world) && notifyPlayer != null) {
                Text.send(notifyPlayer, "<yellow><bold>Notice:</bold> World PvP gamerule is disabled! Enable PvP so crystals and melee deal damage.</yellow>");
            }
        } catch (Throwable ignored) {}
        if (world.getDifficulty() == org.bukkit.Difficulty.PEACEFUL) {
            world.setDifficulty(org.bukkit.Difficulty.HARD);
            if (notifyPlayer != null) {
                Text.send(notifyPlayer, "<yellow>World difficulty temporarily raised from Peaceful to Hard so crystals and anchors deal damage.</yellow>");
            }
            return org.bukkit.Difficulty.PEACEFUL;
        }
        return null;
    }

    public static void restoreDifficultyIfChanged(World world, org.bukkit.Difficulty previous) {
        if (world != null && previous != null) {
            try {
                world.setDifficulty(previous);
            } catch (Throwable ignored) {}
        }
    }

    public void start() {
        this.worldRulesAcquired = acquireCombatWorldRules(arenaCenter.getWorld(), player);

        // Clear all nearby mobs before starting
        clearNearbyMobs();

        // 1. Snapshot player state and save to disk
        snapshot.capture();

        // 2. Restore player vitals to max health & max food and apply kit
        resetPlayerVitals(player, true);
        plugin.getKitService().giveKit(player, settings, true);

        // 3. Spawn 1 or multiple bots (1vX) in a clean arc facing the player
        double spawnDist = plugin.getConfig().getDouble("fight.spawn-distance-blocks", 8.0);
        org.bukkit.util.Vector baseDir = arenaCenter.getDirection().setY(0);
        if (baseDir.lengthSquared() < 0.001) {
            baseDir = new org.bukkit.util.Vector(0, 0, 1);
        } else {
            baseDir.normalize();
        }

        String configuredName = plugin.getConfig().getString("bot.name", "auto");
        boolean useConfiguredCustomName = configuredName != null
                && !configuredName.isBlank()
                && !configuredName.equalsIgnoreCase("auto")
                && !configuredName.equalsIgnoreCase("CPVPBot");

        bots.clear();
        BotSettings botKitSettings = settings.createBotKitSettingsForTier(profile.getTier());
        boolean isDummySession = profile.getTier() == com.ultimatecpvp.bot.Tier.DUMMY
                || (profile.getTier() == com.ultimatecpvp.bot.Tier.CUSTOM && settings.isCustomBotDummyMode());
        double arcSpanDeg = initialBotCount <= 1 ? 0.0 : Math.min(140.0, (initialBotCount - 1) * 36.0);
        for (int i = 0; i < initialBotCount; i++) {
            double angleDeg = initialBotCount <= 1 ? 0.0 : (-arcSpanDeg / 2.0 + (arcSpanDeg * i / (initialBotCount - 1)));
            double rad = Math.toRadians(angleDeg);
            double rx = baseDir.getX() * Math.cos(rad) - baseDir.getZ() * Math.sin(rad);
            double rz = baseDir.getX() * Math.sin(rad) + baseDir.getZ() * Math.cos(rad);
            org.bukkit.util.Vector spawnVec = new org.bukkit.util.Vector(rx, 0, rz).normalize().multiply(spawnDist);

            Location botSpawn = findSafeSurfaceLocation(arenaCenter.clone().add(spawnVec), arenaCenter);
            if (isDummySession && settings.isDummySpawnInHole()) {
                botSpawn = buildDummyObsidianHole(botSpawn);
            }
            org.bukkit.util.Vector lookToPlayer = arenaCenter.toVector().subtract(botSpawn.toVector());
            if (lookToPlayer.lengthSquared() > 0.001) {
                botSpawn.setDirection(lookToPlayer.normalize());
            }

            String botName = useConfiguredCustomName
                    ? (initialBotCount == 1 ? configuredName : (configuredName + "_" + (i + 1)))
                    : profile.getTier().getBotEntityName(i + 1, initialBotCount);
            CpvpBot spawned = new CpvpBot(botName, botSpawn, player, settings, profile, tracker);
            spawned.setArenaCenter(arenaCenter);
            spawned.setRollback(this.rollback);
            this.rollback.trackPlayer(spawned.getBukkitPlayer());
            resetPlayerVitals(spawned.getBukkitPlayer(), true);
            plugin.getKitService().giveKit(spawned.getBukkitPlayer(), botKitSettings, false);
            com.ultimatecpvp.nms.NmsActions.broadcastEquipment(spawned.getNmsPlayer());
            bots.add(spawned);
        }

        for (CpvpBot b : bots) {
            b.setTeammateBots(bots);
        }

        // 4. Start countdown loop
        this.task = new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void tick() {
        // Continuous physics for all active bots on all ticks
        for (CpvpBot b : bots) {
            if (b.isActive()) {
                b.tickPhysics();
            }
        }

        // Periodically kill any mobs entering arena
        if (durationTicks % 10 == 0) {
            clearNearbyMobs();
        }

        if (state == State.COUNTDOWN) {
            if (durationTicks % 20 == 0) {
                for (CpvpBot b : bots) {
                    if (b.isActive()) {
                        com.ultimatecpvp.nms.NmsActions.broadcastEquipment(b.getNmsPlayer());
                    }
                }
                if (countdownSeconds > 0) {
                    String sub = initialBotCount > 1
                            ? "<gray>1v" + initialBotCount + " Multi-Bot Fight starting soon...</gray>"
                            : "<gray>Fight starting soon...</gray>";
                    player.showTitle(Title.title(
                            Text.render("<yellow>" + countdownSeconds + "</yellow>"),
                            Text.render(sub),
                            Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(700), Duration.ofMillis(200))
                    ));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.0f);
                    countdownSeconds--;
                } else {
                    state = State.ACTIVE;
                    resetPlayerVitals(player, false);
                    for (CpvpBot b : bots) {
                        if (b.isActive()) {
                            resetPlayerVitals(b.getBukkitPlayer(), false);
                            com.ultimatecpvp.nms.NmsActions.broadcastEquipment(b.getNmsPlayer());
                        }
                    }
                    tracker.startActiveTimer();
                    String sub = initialBotCount > 1
                            ? "<gold>Defeat all " + initialBotCount + " " + profile.getTier().getDisplayName() + " bots!</gold>"
                            : "<gray>Defeat the bot!</gray>";
                    player.showTitle(Title.title(
                            Text.render("<green><bold>FIGHT!</bold></green>"),
                            Text.render(sub),
                            Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1000), Duration.ofMillis(300))
                    ));
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1.2f);
                    Text.send(player, plugin.getMessages().getString("fight-started", "<green><bold>FIGHT STARTED!</bold></green> Defeat the bot!"));
                    if (isRefillAllowedForTier(profile.getTier())) {
                        resetLowItemMonitor();
                        Text.send(player, "<gray>Tip: Use </gray><click:run_command:'/refill'><hover:show_text:'<aqua>Refill your kit, totems & health</aqua>'><aqua><bold>[⚡ /refill]</bold></aqua></click><gray> anytime during this " + profile.getTier().getDisplayName() + " fight!</gray>");
                    }
                }
            }
            durationTicks++;
            return;
        }

        if (state == State.ACTIVE) {
            durationTicks++;

            // Tick all active bot brains
            for (CpvpBot b : bots) {
                if (b.isActive()) {
                    b.tickBrain();
                }
            }

            // Update live Combat HUD every 4 ticks if enabled
            if (durationTicks % 4 == 0 && settings.isEnableCombatHud() && player.isOnline()) {
                sendCombatHud();
            }

            // Check low kit items every 10 ticks during refill-eligible fights (Dummy & Custom only)
            if (durationTicks % LowItemMonitor.CHECK_INTERVAL_TICKS == 0 && isRefillAllowed() && player.isOnline()) {
                if (lowItemMonitor.checkAndShouldRemind(durationTicks, countPlayerConsumables(player))) {
                    sendLowItemRefillReminder(player);
                }
            }

            // Check max duration timeout
            int maxDuration = plugin.getConfig().getInt("fight.max-fight-duration-seconds", 600);
            if (durationTicks >= maxDuration * 20) {
                end(FightTracker.Result.TIMEOUT);
            }
        }
    }

    private void sendCombatHud() {
        CpvpBot primary = getClosestAliveBot();
        if (primary == null) return;
        Player bukkitBot = primary.getBukkitPlayer();
        double hp = Math.max(0.0, bukkitBot.getHealth());
        double abs = bukkitBot.getAbsorptionAmount();
        String hpColor = hp > 14.0 ? "<green>" : (hp > 8.0 ? "<yellow>" : "<red>");
        String absText = abs > 0.5 ? String.format(" <gold>+%.0f🛡</gold>", abs) : "";

        int secs = tracker.getDurationSeconds();
        String timeStr = String.format("%d:%02d", secs / 60, secs % 60);

        if (primary.isDummyMode()) {
            String totemText;
            if (!primary.canBotUseTotems()) {
                totemText = "<red>OFF</red>";
            } else if (primary.hasDummyInfiniteTotems()) {
                totemText = "<light_purple>∞</light_purple> <dark_gray>(" + settings.getDummyRetotemTicks() + "t)</dark_gray>";
            } else {
                int tCount = primary.getPerception().getBotInventoryTotemCount()
                        + (primary.getPerception().isBotHasTotemInOffhand() ? 1 : 0);
                totemText = "<gold>" + tCount + "</gold> <dark_gray>(" + settings.getDummyRetotemTicks() + "t)</dark_gray>";
            }
            int pops = tracker.getBotStats().getTotemsPopped();
            String prefix = initialBotCount > 1
                    ? "<white><bold>🎯 1v" + initialBotCount + " Dummy</bold></white> <gray>(" + getAliveBotCount() + "/" + initialBotCount + ")</gray>"
                    : "<white><bold>🎯 DummyBot</bold></white>";
            String hud = String.format(
                    "%s <dark_gray>|</dark_gray> %s%.1f❤%s <dark_gray>|</dark_gray> <gray>Pops:</gray> <yellow>%d</yellow> <dark_gray>|</dark_gray> <gray>Totems:</gray> %s <dark_gray>|</dark_gray> <aqua>%s</aqua>",
                    prefix, hpColor, hp, absText, pops, totemText, settings.getDummyMovement().getLabel()
            );
            player.sendActionBar(Text.render(hud));
            return;
        }

        if (initialBotCount > 1) {
            int alive = getAliveBotCount();
            int totalTotems = 0;
            for (CpvpBot b : bots) {
                if (b.isActive()) {
                    totalTotems += b.getPerception().getBotInventoryTotemCount()
                            + (b.getPerception().isBotHasTotemInOffhand() ? 1 : 0);
                }
            }
            String totemText = settings.isInfiniteTotems() ? "<light_purple>∞</light_purple>" : "<gold>" + totalTotems + "</gold>";
            String hud = String.format(
                    "<gold><bold>1v%d</bold></gold> <gray>(<green>%d</green>/%d Alive)</gray> <dark_gray>|</dark_gray> <gray>Target:</gray> %s%.1f❤%s <dark_gray>|</dark_gray> <gray>Totems:</gray> %s <dark_gray>|</dark_gray> <aqua>%s</aqua>",
                    initialBotCount, alive, initialBotCount, hpColor, hp, absText, totemText, timeStr
            );
            player.sendActionBar(Text.render(hud));
            return;
        }

        int totalBotTotems = primary.getPerception().getBotInventoryTotemCount()
                + (primary.getPerception().isBotHasTotemInOffhand() ? 1 : 0);
        String totemText = settings.isInfiniteTotems() ? "<light_purple>∞</light_purple>" : "<gold>" + totalBotTotems + "</gold>";

        String hud = String.format(
                "%s <dark_gray>|</dark_gray> %s%.1f❤%s <dark_gray>|</dark_gray> <gray>Bot Totems:</gray> %s <dark_gray>|</dark_gray> <aqua>%s</aqua>",
                profile.getName(), hpColor, hp, absText, totemText, timeStr
        );
        player.sendActionBar(Text.render(hud));
    }

    private CpvpBot getClosestAliveBot() {
        CpvpBot closest = null;
        double bestDist = Double.MAX_VALUE;
        for (CpvpBot b : bots) {
            if (b != null && b.isActive() && b.getBukkitPlayer().isValid()) {
                double d = player != null && player.getWorld().equals(b.getBukkitPlayer().getWorld())
                        ? b.getBukkitPlayer().getLocation().distanceSquared(player.getLocation())
                        : 0.0;
                if (d < bestDist) {
                    bestDist = d;
                    closest = b;
                }
            }
        }
        return closest;
    }

    public int getAliveBotCount() {
        int count = 0;
        for (CpvpBot b : bots) {
            if (b != null && b.isActive() && b.getBukkitPlayer().isValid()) {
                count++;
            }
        }
        return count;
    }

    public CpvpBot getMatchingBot(Player botPlayer) {
        if (botPlayer == null) return null;
        for (CpvpBot b : bots) {
            if (b != null && b.isActive() && b.getBukkitPlayer().equals(botPlayer)) {
                return b;
            }
        }
        return null;
    }

    /**
     * Eliminates a single bot in the fight. Returns true if all bots have now been defeated.
     */
    public boolean eliminateBot(CpvpBot defeatedBot) {
        if (defeatedBot != null && defeatedBot.isActive()) {
            clearPlayerProjectiles(defeatedBot.getBukkitPlayer());
            defeatedBot.destroy();
        }
        int remaining = getAliveBotCount();
        if (remaining > 0 && player.isOnline()) {
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.4f);
            Text.send(player, String.format("<green><bold>✔ BOT ELIMINATED!</bold></green> <gray>(<yellow>%d</yellow> bot%s remaining!)</gray>",
                    remaining, remaining == 1 ? "" : "s"));
            return false;
        }
        return true;
    }

    public static boolean isRemovableHostileMob(Entity entity) {
        if (entity == null || entity instanceof Player || entity instanceof EnderCrystal
                || entity instanceof org.bukkit.entity.ArmorStand) {
            return false;
        }
        // Remove all and every mob (hostile, passive, neutral, ambient, slimes, golems, animals, etc.)
        return entity instanceof org.bukkit.entity.Mob || entity instanceof LivingEntity;
    }

    public void clearNearbyMobs() {
        if (arenaCenter == null || arenaCenter.getWorld() == null) return;
        double radius = plugin.getConfig().getDouble("fight.arena-radius-blocks", 28.0) + 16.0;
        for (Entity entity : arenaCenter.getWorld().getNearbyEntities(arenaCenter, radius, radius, radius)) {
            if (isRemovableHostileMob(entity)) {
                entity.remove();
            }
        }
        if (player != null && player.isOnline() && player.getWorld().equals(arenaCenter.getWorld())) {
            for (Entity entity : player.getWorld().getNearbyEntities(player.getLocation(), 32.0, 24.0, 32.0)) {
                if (isRemovableHostileMob(entity)) {
                    entity.remove();
                }
            }
        }
    }

    public static void clearPlayerProjectiles(Player p) {
        if (p == null || p.getWorld() == null) return;
        for (org.bukkit.entity.Projectile e : p.getWorld().getEntitiesByClass(org.bukkit.entity.Projectile.class)) {
            if (p.equals(e.getShooter())) {
                e.remove();
            }
        }
    }

    public static void resetPlayerVitals(Player p, boolean clearEffects) {
        if (p == null || !p.isValid()) return;
        double maxHealth = com.ultimatecpvp.util.VersionCompat.getMaxHealth(p);
        p.setHealth(maxHealth);
        p.setAbsorptionAmount(0.0);
        p.setFoodLevel(20);
        p.setSaturation(20.0f);
        p.setExhaustion(0.0f);
        p.setFireTicks(0);
        p.setFallDistance(0.0f);
        if (clearEffects) {
            for (PotionEffect effect : p.getActivePotionEffects()) {
                p.removePotionEffect(effect.getType());
            }
        }
    }

    public static Location findSafeSurfaceLocation(Location loc) {
        return findSafeSurfaceLocation(loc, null);
    }

    public static Location findSafeSurfaceLocation(Location loc, Location referenceSurface) {
        if (loc == null || loc.getWorld() == null) return loc;
        World world = loc.getWorld();
        float yaw = loc.getYaw();
        float pitch = loc.getPitch();

        int baseX = loc.getBlockX();
        int baseZ = loc.getBlockZ();
        int minY = world.getMinHeight() + 1;
        int maxY = world.getMaxHeight() - 3;

        // Ensure we never leave a player in an underground hole below their starting surface Y
        int targetFloorY = loc.getBlockY();
        if (referenceSurface != null && referenceSurface.getWorld() != null && referenceSurface.getWorld().equals(world)) {
            targetFloorY = Math.max(targetFloorY, referenceSurface.getBlockY());
        }
        targetFloorY = Math.max(minY, Math.min(maxY, targetFloorY));

        // 1. In open-sky worlds, check the true top surface first so players are always brought out of holes/walls
        if (world.getEnvironment() != World.Environment.NETHER) {
            for (int r = 0; r <= 4; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                        int cx = baseX + dx;
                        int cz = baseZ + dz;
                        int highestSolidY = world.getHighestBlockYAt(cx, cz, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES);
                        int standY = highestSolidY + 1;
                        if (standY >= minY && standY <= maxY && isSafeStandingSpot(world, cx, standY, cz)) {
                            return new Location(world, cx + 0.5, standY + 0.05, cz + 0.5, yaw, pitch);
                        }
                    }
                }
            }
        }

        // 2. Scan upward from targetFloorY (and spiral outward 0..4 blocks) for indoor/Nether arenas
        for (int r = 0; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    int cx = baseX + dx;
                    int cz = baseZ + dz;
                    for (int y = targetFloorY; y <= Math.min(targetFloorY + 45, maxY); y++) {
                        if (isSafeStandingSpot(world, cx, y, cz)) {
                            return new Location(world, cx + 0.5, y + 0.05, cz + 0.5, yaw, pitch);
                        }
                    }
                }
            }
        }

        // 3. If referenceSurface was provided, check around referenceSurface
        if (referenceSurface != null && referenceSurface.getWorld() != null && referenceSurface.getWorld().equals(world)) {
            int refX = referenceSurface.getBlockX();
            int refY = Math.max(minY, Math.min(maxY, referenceSurface.getBlockY()));
            int refZ = referenceSurface.getBlockZ();
            int refTopY = world.getHighestBlockYAt(refX, refZ, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
            if (world.getEnvironment() != World.Environment.NETHER && isSafeStandingSpot(world, refX, refTopY, refZ)) {
                return new Location(world, refX + 0.5, refTopY + 0.05, refZ + 0.5, yaw, pitch);
            }
            if (isSafeStandingSpot(world, refX, refY, refZ)) {
                return new Location(world, refX + 0.5, refY + 0.05, refZ + 0.5, yaw, pitch);
            }
        }

        // 4. Final fallback: highest block Y + 1 centered
        int highestY = world.getHighestBlockYAt(baseX, baseZ);
        if (highestY > minY) {
            return new Location(world, baseX + 0.5, highestY + 1.05, baseZ + 0.5, yaw, pitch);
        }
        return new Location(world, baseX + 0.5, targetFloorY + 0.05, baseZ + 0.5, yaw, pitch);
    }

    private static boolean isSafeStandingSpot(World world, int x, int y, int z) {
        Block ground = world.getBlockAt(x, y - 1, z);
        Block feet = world.getBlockAt(x, y, z);
        Block head = world.getBlockAt(x, y + 1, z);
        if (!ground.getType().isSolid() || ground.isLiquid()) return false;
        String groundName = ground.getType().name();
        if (groundName.equals("MAGMA_BLOCK") || groundName.equals("CACTUS") || groundName.contains("CAMPFIRE")) {
            return false;
        }
        return feet.isPassable() && !feet.isLiquid() && !feet.getType().isOccluding()
                && head.isPassable() && !head.isLiquid() && !head.getType().isOccluding();
    }

    private Location buildDummyObsidianHole(Location loc) {
        if (loc == null || loc.getWorld() == null) return loc;
        World world = loc.getWorld();
        int bx = loc.getBlockX();
        int by = loc.getBlockY();
        int bz = loc.getBlockZ();

        Block floor = world.getBlockAt(bx, by - 1, bz);
        this.rollback.recordBlockAlways(floor);
        floor.setType(org.bukkit.Material.OBSIDIAN, false);

        for (int dy = 0; dy <= 2; dy++) {
            Block interior = world.getBlockAt(bx, by + dy, bz);
            this.rollback.recordBlockAlways(interior);
            if (!interior.getType().isAir()) {
                interior.setType(org.bukkit.Material.AIR, false);
            }
        }
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            Block wall = world.getBlockAt(bx + d[0], by, bz + d[1]);
            this.rollback.recordBlockAlways(wall);
            wall.setType(org.bukkit.Material.OBSIDIAN, false);
        }
        return new Location(world, bx + 0.5, by + 0.05, bz + 0.5, loc.getYaw(), loc.getPitch());
    }

    public void end(FightTracker.Result result) {
        if (state == State.ENDED) return;
        this.state = State.ENDED;

        if (task != null) {
            task.cancel();
        }

        tracker.finish(result);

        // Clean up all bots
        for (CpvpBot b : bots) {
            if (b != null) {
                clearPlayerProjectiles(b.getBukkitPlayer());
                b.destroy();
            }
        }

        // Remove any in-flight pearls/projectiles so they never land after teleport
        clearPlayerProjectiles(player);

        // Rollback arena terrain first so original surface exists before surface teleport
        if (plugin.getConfig().getBoolean("fight.enable-block-rollback", true)) {
            rollback.rollback();
            Text.send(player, plugin.getMessages().getString("terrain-restored", "<gray>Arena blocks rolled back.</gray>"));
            // Follow-up 1-tick sweep in case a crystal/anchor explosion or block physics resolved on the ending tick
            if (plugin.isEnabled()) {
                org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> rollback.rollback());
            }
        }

        // Restore player snapshot (ALWAYS restore on leave/disconnect/world-change so no CPVP items remain)
        if (plugin.getConfig().getBoolean("fight.enable-inventory-restore", true)) {
            snapshot.restore();
            if (player.isOnline()) {
                Text.send(player, plugin.getMessages().getString("inventory-restored", "<gray>Inventory restored.</gray>"));
            }
        }

        boolean inArenaWorld = player.isOnline()
                && arenaCenter != null && arenaCenter.getWorld() != null
                && arenaCenter.getWorld().equals(player.getWorld());

        // Teleport player safely to the top surface only if still in the arena world (never yank across worlds)
        if (inArenaWorld && !player.isDead()) {
            Location refLoc = snapshot.getLocation() != null ? snapshot.getLocation() : arenaCenter;
            Location safeLoc = findSafeSurfaceLocation(player.getLocation(), refLoc);
            player.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            player.setFallDistance(0.0f);
            player.setFireTicks(0);
            player.teleport(safeLoc);
            player.setFallDistance(0.0f);
        }

        // Final mob purge & world combat rules restore
        clearNearbyMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            releaseCombatWorldRules(arenaCenter.getWorld());
        }

        // Send victory or defeat message
        String modeLabel = initialBotCount > 1 ? ("1v" + initialBotCount + " " + profile.getName()) : profile.getName();
        if (result == FightTracker.Result.PLAYER_WON) {
            String msg = plugin.getMessages().getString("fight-won", "<green><bold>VICTORY!</bold></green> You defeated the <tier> bot!")
                    .replace("<tier>", modeLabel);
            Text.send(player, msg);
        } else if (result == FightTracker.Result.BOT_WON) {
            String msg = plugin.getMessages().getString("fight-lost", "<red><bold>DEFEAT!</bold></red> You were slain by the <tier> bot!")
                    .replace("<tier>", modeLabel);
            Text.send(player, msg);
        }

        // Update ELO if 1v1 against a standard ranked tier (Custom Bot and 1vX are unranked)
        int eloChange = 0;
        if (initialBotCount == 1 && profile.getTier().isRanked()
                && (result == FightTracker.Result.PLAYER_WON || result == FightTracker.Result.BOT_WON)) {
            eloChange = plugin.getEloService().calculateAndApply(player, profile.getTier(), profile.getBotRating(), result == FightTracker.Result.PLAYER_WON);
        }

        // Save fight history
        plugin.getStatsRepository().recordFight(player.getUniqueId(), profile.getTier(), result, tracker);

        // Open Post-Fight Stats GUI only if player is still online in the arena world
        if (inArenaWorld && !player.isDead()) {
            StatsScreen.open(plugin, player, tracker, profile, eloChange);
        }

        // Remove from fight manager
        plugin.getFightManager().removeFight(player);
    }

    public void emergencyCleanupOnDeath() {
        if (state == State.ENDED) return;
        this.state = State.ENDED;
        if (task != null) task.cancel();
        for (CpvpBot b : bots) {
            if (b != null) b.destroy();
        }
        boolean doRollback = plugin.getConfig().getBoolean("fight.enable-block-rollback", true);
        clearNearbyMobs();
        if (worldRulesAcquired) {
            worldRulesAcquired = false;
            releaseCombatWorldRules(arenaCenter.getWorld());
        }
        if (doRollback && plugin.isEnabled()) {
            // Keep fight registered for the remainder of this tick so the killing explosion's
            // EntityExplodeEvent/BlockExplodeEvent (which runs AFTER hurtEntities/PlayerDeathEvent)
            // is still captured, then roll back everything cleanly on the next tick.
            rollback.rollback(false);
            org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> {
                rollback.rollback(true);
                plugin.getFightManager().removeFight(player);
            });
        } else {
            if (doRollback) {
                rollback.rollback(true);
            }
            plugin.getFightManager().removeFight(player);
        }
    }

    public static Map<LowItemMonitor.TrackedItem, Integer> countPlayerConsumables(Player p) {
        Map<LowItemMonitor.TrackedItem, Integer> counts = new java.util.EnumMap<>(LowItemMonitor.TrackedItem.class);
        if (p == null) return counts;
        for (org.bukkit.inventory.ItemStack item : p.getInventory().getStorageContents()) {
            addTrackedConsumable(counts, item);
        }
        addTrackedConsumable(counts, p.getInventory().getItemInOffHand());
        return counts;
    }

    private static void addTrackedConsumable(Map<LowItemMonitor.TrackedItem, Integer> counts, org.bukkit.inventory.ItemStack item) {
        if (item == null || item.getType().isAir() || item.getAmount() <= 0) return;
        LowItemMonitor.TrackedItem tracked = switch (item.getType()) {
            case END_CRYSTAL -> LowItemMonitor.TrackedItem.END_CRYSTAL;
            case OBSIDIAN -> LowItemMonitor.TrackedItem.OBSIDIAN;
            case ENDER_PEARL -> LowItemMonitor.TrackedItem.ENDER_PEARL;
            case GOLDEN_APPLE -> LowItemMonitor.TrackedItem.GOLDEN_APPLE;
            case ENCHANTED_GOLDEN_APPLE -> LowItemMonitor.TrackedItem.ENCHANTED_GOLDEN_APPLE;
            case RESPAWN_ANCHOR -> LowItemMonitor.TrackedItem.RESPAWN_ANCHOR;
            case GLOWSTONE -> LowItemMonitor.TrackedItem.GLOWSTONE;
            case EXPERIENCE_BOTTLE -> LowItemMonitor.TrackedItem.EXPERIENCE_BOTTLE;
            case TOTEM_OF_UNDYING -> LowItemMonitor.TrackedItem.TOTEM;
            case SPLASH_POTION -> LowItemMonitor.TrackedItem.SPLASH_POTION;
            default -> null;
        };
        if (tracked != null) {
            counts.merge(tracked, item.getAmount(), Integer::sum);
        }
    }

    public static void sendLowItemRefillReminder(Player player) {
        if (player == null || !player.isOnline()) return;
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.45f, 1.35f);
        Text.send(player,
                "<dark_gray>▸</dark_gray> <yellow>Looks like your running low on items! Type </yellow>"
                        + "<click:run_command:'/refill'><hover:show_text:'<aqua>Click to run /refill</aqua>'><aqua><bold>/refill</bold></aqua></click>"
                        + "<yellow> to get a restock!</yellow>");
    }

    public void resetLowItemMonitor() {
        lowItemMonitor.captureBaseline(countPlayerConsumables(player), settings.isInfiniteTotems());
    }

    public static boolean isRefillAllowedForTier(com.ultimatecpvp.bot.Tier tier) {
        return tier == com.ultimatecpvp.bot.Tier.DUMMY || tier == com.ultimatecpvp.bot.Tier.CUSTOM;
    }

    public boolean isRefillAllowed() {
        return state == State.ACTIVE && profile != null && isRefillAllowedForTier(profile.getTier());
    }

    public Player getPlayer() { return player; }
    public TierProfile getProfile() { return profile; }
    public CpvpBot getBot() {
        CpvpBot alive = getClosestAliveBot();
        return alive != null ? alive : (bots.isEmpty() ? null : bots.get(0));
    }
    public List<CpvpBot> getBots() { return bots; }
    public int getInitialBotCount() { return initialBotCount; }
    public BlockRollback getRollback() { return rollback; }
    public FightTracker getTracker() { return tracker; }
    public State getState() { return state; }
    public Location getArenaCenter() { return arenaCenter; }
}
