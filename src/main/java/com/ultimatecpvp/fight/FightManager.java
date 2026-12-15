package com.ultimatecpvp.fight;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.*;

public class FightManager implements Listener {
    private final UltimateCpvpPractice plugin;
    private final Map<UUID, Fight> activeFights = new HashMap<>();

    public FightManager(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    public boolean isInFight(Player player) {
        return activeFights.containsKey(player.getUniqueId());
    }

    public Fight getFight(Player player) {
        return activeFights.get(player.getUniqueId());
    }

    public Fight getFightByBot(Player botPlayer) {
        for (Fight f : activeFights.values()) {
            if (f.getMatchingBot(botPlayer) != null) {
                return f;
            }
        }
        return null;
    }

    public boolean startFight(Player player, Tier tier) {
        return startFight(player, tier, 0);
    }

    public boolean startFight(Player player, Tier tier, int overrideBotCount) {
        if (isInFight(player) || plugin.getDrillManager().isInDrill(player) || plugin.getFfaManager().isInFfa(player)) {
            Text.send(player, plugin.getMessages().getString("already-in-fight", "<red>You are already in a fight, drill, or FFA!</red>"));
            return false;
        }
        if (plugin.getKitEditorSession().isEditing(player)) {
            Text.send(player, "<red>Finish or cancel your Kit Editor session first (/cpvp kit save or cancel).</red>");
            return false;
        }
        if (player.getWorld() != null && plugin.getConfig().getStringList("fight.disable-in-worlds").contains(player.getWorld().getName())) {
            Text.send(player, "<red>CPVP Practice fights are disabled in this world.</red>");
            return false;
        }

        BotSettings settings = plugin.getPlayerSettings(player);
        if (tier != null) {
            settings.setTier(tier);
            plugin.savePlayerSettings(player);
        }
        if (overrideBotCount > 0) {
            settings.setBotCount(overrideBotCount);
            plugin.savePlayerSettings(player);
        }

        TierProfile profile = plugin.getEffectiveTierProfile(settings.getTier(), settings);
        Fight fight = new Fight(plugin, player, settings, profile);
        activeFights.put(player.getUniqueId(), fight);
        fight.start();
        return true;
    }

    public void removeFight(Player player) {
        activeFights.remove(player.getUniqueId());
    }

    public void stopAll() {
        for (Fight fight : new ArrayList<>(activeFights.values())) {
            fight.end(FightTracker.Result.FORFEIT);
        }
        activeFights.clear();
    }

    private boolean hasTotemEquipped(Player p) {
        ItemStack main = p.getInventory().getItemInMainHand();
        ItemStack off = p.getInventory().getItemInOffHand();
        return (main != null && main.getType() == Material.TOTEM_OF_UNDYING) ||
                (off != null && off.getType() == Material.TOTEM_OF_UNDYING);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onResurrect(EntityResurrectEvent event) {
        if (event.isCancelled()) return;

        if (event.getEntity() instanceof Player p) {
            Fight fight = getFight(p);
            if (fight != null) {
                fight.getTracker().getPlayerStats().recordTotemPop();
                for (CpvpBot b : fight.getBots()) {
                    if (b.isActive()) {
                        b.getPerception().notifyOpponentPoppedTotem();
                    }
                }
                return;
            }

            Fight botFight = getFightByBot(p);
            if (botFight != null) {
                botFight.getTracker().getBotStats().recordTotemPop();
                CpvpBot matched = botFight.getMatchingBot(p);
                if (matched != null) {
                    matched.getPerception().notifyBotPoppedTotem();
                    if (matched.isInstantAutoTotem()) {
                        Bukkit.getScheduler().runTask(plugin, matched::instantHackerAutoTotem);
                    }
                    com.ultimatecpvp.nms.NmsActions.broadcastEquipment(matched.getNmsPlayer());
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        Fight fight = getFight(victim);
        CpvpBot botVictim = null;

        if (fight == null) {
            fight = getFightByBot(victim);
            if (fight != null) {
                botVictim = fight.getMatchingBot(victim);
            }
        }

        if (fight == null) return;

        // Cancel all damage during countdown
        if (fight.getState() == Fight.State.COUNTDOWN) {
            event.setCancelled(true);
            return;
        }

        if (fight.getState() != Fight.State.ACTIVE) return;

        double finalDamage = event.getFinalDamage();
        CombatStats playerStats = fight.getTracker().getPlayerStats();
        CombatStats botStats = fight.getTracker().getBotStats();

        if (botVictim != null) {
            playerStats.recordDamageDealt(finalDamage);
            botStats.recordDamageTaken(finalDamage);

            // Instant Auto-Totem (Hacker or Dummy 0t retotem): ensure offhand totem is equipped BEFORE lethal check if totems remain
            if (botVictim.isInstantAutoTotem() && !hasTotemEquipped(victim)) {
                botVictim.instantHackerAutoTotem();
            }

            // Sync vanilla NMS knockback velocity to clients on next tick
            final CpvpBot finalBotVictim = botVictim;
            final Fight finalBotFight = fight;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (finalBotVictim.isActive()) {
                    com.ultimatecpvp.nms.NmsActions.broadcastMotion(finalBotVictim.getNmsPlayer());
                }
            });

            // Check lethal damage to bot
            if (victim.getHealth() - finalDamage <= 0.0) {
                if (!hasTotemEquipped(victim)) {
                    event.setCancelled(true);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (finalBotFight.eliminateBot(finalBotVictim)) {
                            finalBotFight.end(FightTracker.Result.PLAYER_WON);
                        }
                    });
                }
            }
        } else {
            botStats.recordDamageDealt(finalDamage);
            playerStats.recordDamageTaken(finalDamage);

            // Check lethal damage to player
            if (victim.getHealth() - finalDamage <= 0.0) {
                if (!hasTotemEquipped(victim)) {
                    event.setCancelled(true);
                    victim.setHealth(20.0);
                    Fight finalFight = fight;
                    Bukkit.getScheduler().runTask(plugin, () -> finalFight.end(FightTracker.Result.BOT_WON));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        // Track crystal breaks
        if (event.getEntity() instanceof EnderCrystal && event.getDamager() instanceof Player damager) {
            Fight fight = getFight(damager);
            if (fight != null) {
                fight.getTracker().getPlayerStats().recordCrystalBroken();
                for (CpvpBot b : fight.getBots()) {
                    if (b.isActive()) {
                        b.getPerception().notifyOpponentCrystalActivity(event.getEntity().getLocation());
                    }
                }
                return;
            }
            Fight botFight = getFightByBot(damager);
            if (botFight != null) {
                botFight.getTracker().getBotStats().recordCrystalBroken();
            }
        }

        // Track melee hits
        if (event.getEntity() instanceof Player victim && event.getDamager() instanceof Player attacker) {
            Fight fight = getFight(attacker);
            if (fight != null && fight.getMatchingBot(victim) != null) {
                fight.getTracker().getPlayerStats().recordMeleeHit();
                return;
            }

            Fight botFight = getFightByBot(attacker);
            if (botFight != null && botFight.getPlayer().equals(victim)) {
                botFight.getTracker().getBotStats().recordMeleeHit();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() == PlayerAnimationType.ARM_SWING) {
            Player p = event.getPlayer();
            Fight fight = getFight(p);
            if (fight != null && fight.getState() == Fight.State.ACTIVE) {
                ItemStack item = p.getInventory().getItemInMainHand();
                if (item != null && (item.getType().name().endsWith("_SWORD") || item.getType().name().endsWith("_AXE"))) {
                    fight.getTracker().getPlayerStats().recordMeleeSwing();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (event.getPlayer() != null) {
            Player p = event.getPlayer();
            Fight fight = getFight(p);
            if (fight != null && fight.getState() == Fight.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            if (event.getEntity() instanceof EnderCrystal) {
                if (fight != null) {
                    fight.getRollback().trackEntity(event.getEntity());
                    fight.getTracker().getPlayerStats().recordCrystalPlaced();
                    for (CpvpBot b : fight.getBots()) {
                        if (b.isActive()) {
                            b.getPerception().notifyOpponentCrystalActivity(event.getEntity().getLocation());
                        }
                    }
                    return;
                }
                Fight botFight = getFightByBot(p);
                if (botFight != null) {
                    botFight.getRollback().trackEntity(event.getEntity());
                    botFight.getTracker().getBotStats().recordCrystalPlaced();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractAnchor(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        Fight fight = getFight(p);
        if (fight != null && fight.getState() == Fight.State.COUNTDOWN) {
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                    || event.getAction() == Action.RIGHT_CLICK_AIR
                    || event.getAction() == Action.LEFT_CLICK_BLOCK) {
                event.setCancelled(true);
                return;
            }
        }

        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
            if (event.getClickedBlock().getType() == Material.RESPAWN_ANCHOR) {
                if (fight != null) {
                    fight.getRollback().recordBlock(event.getClickedBlock());
                    if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
                            && event.getClickedBlock().getWorld().getEnvironment() != org.bukkit.World.Environment.NETHER) {
                        ItemStack hand = event.getItem();
                        boolean holdingGlowstone = (hand != null && hand.getType() == Material.GLOWSTONE);
                        if (event.getClickedBlock().getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor ra
                                && ra.getCharges() > 0 && (!holdingGlowstone || ra.getCharges() == 4)) {
                            fight.getTracker().getPlayerStats().recordAnchorDetonated();
                        }
                    }
                } else {
                    for (Fight active : activeFights.values()) {
                        if (active.getRollback().isInArena(event.getClickedBlock().getLocation())) {
                            active.getRollback().recordBlock(event.getClickedBlock());
                        }
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player p) {
            Fight fight = getFight(p);
            if (fight != null && fight.getState() == Fight.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            if (event.getEntity() instanceof EnderPearl pearl) {
                if (fight != null) {
                    if (fight.getState() != Fight.State.ACTIVE) {
                        event.setCancelled(true);
                        return;
                    }
                    fight.getTracker().getPlayerStats().recordPearlThrown();
                    Location startLoc = pearl.getLocation().clone();
                    Vector vel = pearl.getVelocity().clone();
                    Location predicted = com.ultimatecpvp.bot.calc.PearlBallistics.predictPearlLanding(startLoc, vel);
                    for (CpvpBot b : fight.getBots()) {
                        if (b.isActive()) {
                            b.getPerception().notifyOpponentPearlLaunch(startLoc, vel, predicted, b);
                        }
                    }
                    return;
                }
                Fight botFight = getFightByBot(p);
                if (botFight != null) {
                    botFight.getTracker().getBotStats().recordPearlThrown();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Player p = event.getPlayer();
        Fight fight = getFight(p);
        if (fight != null && fight.getState() == Fight.State.COUNTDOWN) {
            event.setCancelled(true);
            return;
        }
        Material type = event.getItem().getType();
        if (type == Material.ENCHANTED_GOLDEN_APPLE || type == Material.GOLDEN_APPLE) {
            if (fight != null) {
                fight.getTracker().getPlayerStats().recordGappleEaten();
                return;
            }
            Fight botFight = getFightByBot(p);
            if (botFight != null) {
                botFight.getTracker().getBotStats().recordGappleEaten();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getLocation())) {
                fight.getRollback().recordBlocks(event.blockList());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
                fight.getRollback().recordBlocks(event.blockList());
            }
        }
    }

    private void recordReplacedEvent(BlockRollback rollback, BlockPlaceEvent event) {
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (org.bukkit.block.BlockState rs : multi.getReplacedBlockStates()) {
                rollback.recordReplacedState(rs.getBlock(), rs);
            }
        } else {
            rollback.recordReplacedState(event.getBlock(), event.getBlockReplacedState());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player p = event.getPlayer();
        Fight playerFight = getFight(p);
        if (playerFight != null) {
            if (playerFight.getState() == Fight.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            recordReplacedEvent(playerFight.getRollback(), event);
        }
        Fight botFight = getFightByBot(p);
        if (botFight != null) {
            recordReplacedEvent(botFight.getRollback(), event);
        }
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                recordReplacedEvent(fight.getRollback(), event);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player p = event.getPlayer();
        Fight playerFight = getFight(p);
        if (playerFight != null) {
            if (playerFight.getState() == Fight.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            playerFight.getRollback().recordBlockAlways(event.getBlock());
        }
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Player p = event.getPlayer();
        Fight fight = getFight(p);
        if (fight != null) {
            if (fight.getState() == Fight.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            fight.getRollback().recordBlockAlways(event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockIgnite(BlockIgniteEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockSpread(BlockSpreadEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getToBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getToBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockForm(BlockFormEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFade(BlockFadeEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        for (Fight fight : activeFights.values()) {
            if (fight.getRollback().isInArena(event.getBlock().getLocation())) {
                fight.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntitySpawn(EntitySpawnEvent event) {
        Entity entity = event.getEntity();
        if (Fight.isRemovableHostileMob(entity)) {
            for (Fight fight : activeFights.values()) {
                if (fight.getState() == Fight.State.ACTIVE || fight.getState() == Fight.State.COUNTDOWN) {
                    org.bukkit.Location center = fight.getArenaCenter();
                    if (center != null && center.getWorld() != null && center.getWorld().equals(entity.getWorld())) {
                        double radius = plugin.getConfig().getDouble("fight.arena-radius-blocks", 28.0) + 16.0;
                        if (center.distanceSquared(event.getLocation()) <= radius * radius) {
                            event.setCancelled(true);
                            return;
                        }
                    }
                    Player fp = fight.getPlayer();
                    if (fp != null && fp.isOnline() && fp.getWorld().equals(entity.getWorld())) {
                        if (fp.getLocation().distanceSquared(event.getLocation()) <= 32.0 * 32.0) {
                            event.setCancelled(true);
                            return;
                        }
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        Fight fight = getFight(p);
        if (fight != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            fight.emergencyCleanupOnDeath();
            Text.send(p, "<red>Fight ended due to death. Your inventory will be restored on respawn.</red>");
            return;
        }
        Fight botFight = getFightByBot(p);
        if (botFight != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            CpvpBot deadBot = botFight.getMatchingBot(p);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (botFight.eliminateBot(deadBot)) {
                    botFight.end(FightTracker.Result.PLAYER_WON);
                }
            });
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (PlayerSnapshot.hasSnapshot(plugin, p)
                && !isInFight(p)
                && !plugin.getDrillManager().isInDrill(p)
                && !plugin.getFfaManager().isInFfa(p)
                && !plugin.getKitEditorSession().isEditing(p)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && PlayerSnapshot.hasSnapshot(plugin, p)) {
                    PlayerSnapshot.restoreIfPresent(plugin, p);
                    p.teleport(Fight.findSafeSurfaceLocation(p.getLocation()));
                    p.setFallDistance(0.0f);
                    Text.send(p, "<gray>Your combat snapshot has been restored safely.</gray>");
                }
            }, 1L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Fight fight = activeFights.remove(event.getPlayer().getUniqueId());
        if (fight != null) {
            fight.end(FightTracker.Result.FORFEIT);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Fight fight = activeFights.remove(event.getPlayer().getUniqueId());
        if (fight != null) {
            fight.end(FightTracker.Result.FORFEIT);
            Text.send(event.getPlayer(), "<yellow>You left the arena world. Super CPVP items removed and your original inventory has been restored!</yellow>");
        }
    }
}
