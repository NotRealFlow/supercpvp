package com.ultimatecpvp.ffa;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.fight.PlayerSnapshot;
import com.ultimatecpvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.EnderCrystal;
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
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class FfaManager implements Listener {
    private final UltimateCpvpPractice plugin;
    private final Map<UUID, FfaSession> activeSessions = new HashMap<>();

    public FfaManager(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    public boolean isInFfa(Player player) {
        return player != null && activeSessions.containsKey(player.getUniqueId());
    }

    public FfaSession getSession(Player player) {
        return player != null ? activeSessions.get(player.getUniqueId()) : null;
    }

    public boolean startFfa(Player player) {
        if (isInFfa(player) || plugin.getFightManager().isInFight(player) || plugin.getDrillManager().isInDrill(player)) {
            Text.send(player, "<red>You are already in an active fight, drill, or FFA session!</red>");
            return false;
        }
        if (plugin.getKitEditorSession().isEditing(player)) {
            Text.send(player, "<red>Finish or cancel your Kit Editor session first (/cpvp kit save or cancel).</red>");
            return false;
        }
        if (player.getWorld() != null && plugin.getConfig().getStringList("fight.disable-in-worlds").contains(player.getWorld().getName())) {
            Text.send(player, "<red>CPVP Practice modes are disabled in this world.</red>");
            return false;
        }

        FfaSession session = new FfaSession(plugin, player);
        activeSessions.put(player.getUniqueId(), session);
        session.start();
        return true;
    }

    public void refillKit(Player player) {
        FfaSession session = getSession(player);
        if (session == null || session.getState() != FfaSession.State.ACTIVE) {
            Text.send(player, "<red>You must be in an active FFA session to refill your kit!</red>");
            return;
        }
        Fight.resetPlayerVitals(player, false);
        session.equipConfiguredKit();
        player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_NETHERITE, 0.8f, 1.25f);
        Text.send(player, "<green>Your custom FFA kit & health have been refilled!</green>");
    }

    public void removeSession(Player player) {
        if (player != null) {
            activeSessions.remove(player.getUniqueId());
        }
    }

    public void stopAll() {
        for (FfaSession session : new ArrayList<>(activeSessions.values())) {
            session.end(null);
        }
        activeSessions.clear();
    }

    private boolean hasTotemEquipped(Player p) {
        ItemStack main = p.getInventory().getItemInMainHand();
        ItemStack off = p.getInventory().getItemInOffHand();
        return (main != null && main.getType() == Material.TOTEM_OF_UNDYING)
                || (off != null && off.getType() == Material.TOTEM_OF_UNDYING);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        FfaSession session = getSession(victim);
        if (session == null) return;

        // Block all damage during 3-second pre-start countdown
        if (session.getState() == FfaSession.State.COUNTDOWN) {
            event.setCancelled(true);
            return;
        }
        if (session.getState() != FfaSession.State.ACTIVE) return;

        double finalDamage = event.getFinalDamage();
        if (victim.getHealth() - finalDamage <= 0.0 && !hasTotemEquipped(victim)) {
            event.setCancelled(true);
            victim.setHealth(20.0);
            Bukkit.getScheduler().runTask(plugin, () ->
                    session.end("<yellow>FFA session ended (lethal damage taken). Arena & inventory restored!</yellow>"));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onResurrect(EntityResurrectEvent event) {
        if (event.isCancelled()) return;
        if (event.getEntity() instanceof Player p) {
            FfaSession session = getSession(p);
            if (session != null && session.getState() == FfaSession.State.ACTIVE) {
                session.recordTotemPopped();
                if (plugin.getPlayerSettings(p).isInfiniteTotems()) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (p.isValid() && isInFfa(p)) {
                            p.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
                        }
                    });
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        FfaSession session = getSession(event.getPlayer());
        if (session != null) {
            if (session.getState() == FfaSession.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            session.getRollback().recordReplacedState(event.getBlock(), event.getBlockReplacedState());
            return;
        }
        for (FfaSession active : activeSessions.values()) {
            if (active.getRollback().isInArena(event.getBlock().getLocation())) {
                active.getRollback().recordReplacedState(event.getBlock(), event.getBlockReplacedState());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        FfaSession session = getSession(event.getPlayer());
        if (session != null) {
            if (session.getState() == FfaSession.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            session.getRollback().recordBlock(event.getBlock());
            return;
        }
        for (FfaSession active : activeSessions.values()) {
            if (active.getRollback().isInArena(event.getBlock().getLocation())) {
                active.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (event.getPlayer() != null) {
            FfaSession session = getSession(event.getPlayer());
            if (session != null) {
                if (session.getState() == FfaSession.State.COUNTDOWN) {
                    event.setCancelled(true);
                    return;
                }
                session.getRollback().trackEntity(event.getEntity());
                if (event.getEntity() instanceof EnderCrystal) {
                    session.recordCrystalPlaced();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrystalBreak(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof EnderCrystal && event.getDamager() instanceof Player p) {
            FfaSession session = getSession(p);
            if (session != null) {
                if (session.getState() == FfaSession.State.COUNTDOWN) {
                    event.setCancelled(true);
                    return;
                }
                session.recordCrystalBroken();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        FfaSession session = getSession(p);
        if (session != null && session.getState() == FfaSession.State.COUNTDOWN) {
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                    || event.getAction() == Action.RIGHT_CLICK_AIR
                    || event.getAction() == Action.LEFT_CLICK_BLOCK) {
                event.setCancelled(true);
                return;
            }
        }

        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
            if (event.getClickedBlock().getType() == Material.RESPAWN_ANCHOR) {
                if (session != null) {
                    session.getRollback().recordBlock(event.getClickedBlock());
                    if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
                            && event.getClickedBlock().getWorld().getEnvironment() != org.bukkit.World.Environment.NETHER) {
                        ItemStack hand = event.getItem();
                        boolean holdingGlowstone = (hand != null && hand.getType() == Material.GLOWSTONE);
                        if (event.getClickedBlock().getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor ra
                                && ra.getCharges() > 0 && (!holdingGlowstone || ra.getCharges() == 4)) {
                            session.recordAnchorDetonated();
                        }
                    }
                } else {
                    for (FfaSession active : activeSessions.values()) {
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
            FfaSession session = getSession(p);
            if (session != null && session.getState() == FfaSession.State.COUNTDOWN) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        FfaSession session = getSession(event.getPlayer());
        if (session != null && session.getState() == FfaSession.State.COUNTDOWN) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        FfaSession session = getSession(event.getPlayer());
        if (session != null) {
            if (session.getState() == FfaSession.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            session.getRollback().recordBlock(event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getLocation())) {
                session.getRollback().recordBlocks(event.blockList());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getBlock().getLocation())) {
                session.getRollback().recordBlock(event.getBlock());
                session.getRollback().recordBlocks(event.blockList());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockIgnite(BlockIgniteEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getBlock().getLocation())) {
                session.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getBlock().getLocation())) {
                session.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockSpread(BlockSpreadEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getBlock().getLocation())) {
                session.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getToBlock().getLocation())) {
                session.getRollback().recordBlock(event.getToBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockForm(BlockFormEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getBlock().getLocation())) {
                session.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFade(BlockFadeEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getBlock().getLocation())) {
                session.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        for (FfaSession session : activeSessions.values()) {
            if (session.getRollback().isInArena(event.getBlock().getLocation())) {
                session.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntitySpawn(EntitySpawnEvent event) {
        Entity entity = event.getEntity();
        if (Fight.isRemovableHostileMob(entity)) {
            for (FfaSession session : activeSessions.values()) {
                if (session.getCenter() != null && session.getCenter().getWorld() != null
                        && session.getCenter().getWorld().equals(entity.getWorld())) {
                    double radius = plugin.getConfig().getDouble("ffa.arena-radius-blocks", 36.0) + 16.0;
                    if (session.getCenter().distanceSquared(event.getLocation()) <= radius * radius) {
                        event.setCancelled(true);
                        return;
                    }
                }
                Player fp = session.getPlayer();
                if (fp != null && fp.isOnline() && fp.getWorld().equals(entity.getWorld())) {
                    if (fp.getLocation().distanceSquared(event.getLocation()) <= 32.0 * 32.0) {
                        event.setCancelled(true);
                        return;
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        FfaSession session = getSession(p);
        if (session != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            session.emergencyCleanupOnDeath();
            Text.send(p, "<red>FFA ended due to death. Your inventory will restore on respawn.</red>");
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (PlayerSnapshot.hasSnapshot(plugin, p)
                && !isInFfa(p)
                && !plugin.getFightManager().isInFight(p)
                && !plugin.getDrillManager().isInDrill(p)
                && !plugin.getKitEditorSession().isEditing(p)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && PlayerSnapshot.hasSnapshot(plugin, p)) {
                    PlayerSnapshot.restoreIfPresent(plugin, p);
                    p.teleport(Fight.findSafeSurfaceLocation(p.getLocation()));
                    p.setFallDistance(0.0f);
                }
            }, 1L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        FfaSession session = activeSessions.remove(event.getPlayer().getUniqueId());
        if (session != null) {
            session.end(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        FfaSession session = activeSessions.remove(event.getPlayer().getUniqueId());
        if (session != null) {
            session.end("<yellow>You left the arena world. Super CPVP items removed and your original inventory has been restored!</yellow>");
        }
    }
}
