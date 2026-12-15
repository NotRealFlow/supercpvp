package com.ultimatecpvp.drill;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.fight.PlayerSnapshot;
import com.ultimatecpvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class DrillManager implements Listener {
    private final UltimateCpvpPractice plugin;
    private final Map<UUID, DrillSession> activeSessions = new HashMap<>();

    public DrillManager(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    public boolean isInDrill(Player player) {
        return activeSessions.containsKey(player.getUniqueId());
    }

    public DrillSession getSession(Player player) {
        return activeSessions.get(player.getUniqueId());
    }

    public DrillSession getSessionByBot(Player botPlayer) {
        if (botPlayer == null) return null;
        for (DrillSession s : activeSessions.values()) {
            if (s.getBot() != null && s.getBot().getBukkitPlayer().equals(botPlayer)) {
                return s;
            }
        }
        return null;
    }

    public boolean startDrill(Player player, DrillType type) {
        if (isInDrill(player) || plugin.getFightManager().isInFight(player) || plugin.getFfaManager().isInFfa(player)) {
            Text.send(player, plugin.getMessages().getString("already-in-fight", "<red>You are already in a fight, drill, or FFA!</red>"));
            return false;
        }
        if (plugin.getKitEditorSession().isEditing(player)) {
            Text.send(player, "<red>Finish or cancel your Kit Editor session first (/cpvp kit save or cancel).</red>");
            return false;
        }
        if (player.getWorld() != null && plugin.getConfig().getStringList("fight.disable-in-worlds").contains(player.getWorld().getName())) {
            Text.send(player, "<red>CPVP Practice drills are disabled in this world.</red>");
            return false;
        }

        DrillSession session = switch (type) {
            case CRYSTAL_SPEED -> new CrystalSpeedDrill(plugin, player);
            case ANCHOR_TRAINER -> new AnchorDrill(plugin, player);
            case PEARL_DODGE -> new PearlDodgeDrill(plugin, player);
            case TOTEM_SWAP -> new TotemSwapDrill(plugin, player);
            case HIT_CRYSTAL -> new HitCrystalDrill(plugin, player);
            case HOLE_FIGHT -> new HoleFightDrill(plugin, player);
            case DOUBLE_HAND -> new DoubleHandDrill(plugin, player);
        };

        activeSessions.put(player.getUniqueId(), session);
        session.start();
        return true;
    }

    public void removeSession(Player player) {
        activeSessions.remove(player.getUniqueId());
    }

    public void stopAll() {
        for (DrillSession s : new ArrayList<>(activeSessions.values())) {
            s.cancel();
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
    public void onResurrect(EntityResurrectEvent event) {
        if (event.isCancelled()) return;
        if (!(event.getEntity() instanceof Player p)) return;

        DrillSession session = getSession(p);
        if (session != null && session.getState() == DrillSession.State.ACTIVE) {
            if (session instanceof PearlDodgeDrill pd) {
                pd.recordPlayerPop();
            } else if (session instanceof HoleFightDrill hf) {
                hf.recordPlayerPop();
            }
            if (session.getBot() != null) {
                session.getBot().getPerception().notifyOpponentPoppedTotem();
            }
            if (session.isPlayerInfiniteTotemsInDrill()) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isOnline()) {
                        for (int i = 9; i < 36; i++) {
                            ItemStack cur = p.getInventory().getItem(i);
                            if (cur == null || cur.getType().isAir()) {
                                p.getInventory().setItem(i, new ItemStack(Material.TOTEM_OF_UNDYING));
                                break;
                            }
                        }
                    }
                });
            }
            return;
        }

        DrillSession botSession = getSessionByBot(p);
        if (botSession != null && botSession.getState() == DrillSession.State.ACTIVE) {
            if (botSession instanceof HoleFightDrill hf) {
                hf.recordBotPop();
            }
            if (botSession.getBot() != null) {
                botSession.getBot().getPerception().notifyBotPoppedTotem();
                if (botSession.getBot().isHackerMode()) {
                    Bukkit.getScheduler().runTask(plugin, botSession.getBot()::instantHackerAutoTotem);
                }
                com.ultimatecpvp.nms.NmsActions.broadcastEquipment(botSession.getBot().getNmsPlayer());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        DrillSession session = getSession(victim);
        boolean isBotVictim = false;
        if (session == null) {
            session = getSessionByBot(victim);
            if (session != null) isBotVictim = true;
        }
        if (session == null) return;

        // Protect everyone during pre-start countdown
        if (session.getState() == DrillSession.State.COUNTDOWN) {
            event.setCancelled(true);
            return;
        }
        if (session.getState() != DrillSession.State.ACTIVE) return;

        double finalDamage = event.getFinalDamage();
        if (isBotVictim) {
            // Drill bots (Dummy / AnchorDummy / AggroBot) are immortal sparring targets; keep totems popping cleanly
            if (victim.getHealth() - finalDamage <= 0.0 && !hasTotemEquipped(victim)) {
                event.setCancelled(true);
                victim.setHealth(20.0);
                victim.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
                if (session.getBot() != null) {
                    com.ultimatecpvp.nms.NmsActions.broadcastEquipment(session.getBot().getNmsPlayer());
                }
            }
            return;
        }

        // Player victim in a drill: intercept lethal damage before actual vanilla death screen
        if (victim.getHealth() - finalDamage <= 0.0 && !hasTotemEquipped(victim)) {
            event.setCancelled(true);
            victim.setHealth(20.0);
            DrillSession finalSession = session;
            String failMsg;
            if (session instanceof PearlDodgeDrill pd) {
                int elapsed = Math.max(0, finalSession.configuredSeconds - finalSession.getRemainingSeconds());
                failMsg = String.format("<red><bold>DRILL FAILED!</bold></red> <gray>You were eliminated after <gold>%d seconds</gold> (%d pops).</gray>",
                        elapsed, pd.getTotemsPoppedByPlayer());
            } else {
                failMsg = "<red><bold>DRILL ENDED!</bold></red> <gray>You took lethal blast damage cleanly without losing items.</gray>";
            }
            Bukkit.getScheduler().runTask(plugin, () -> finalSession.fail(failMsg));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        DrillSession session = getSession(p);
        if (session != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            event.setKeepInventory(true);
            event.setKeepLevel(true);
            session.emergencyCleanupOnDeath();
            Text.send(p, "<red>Drill ended due to death. Your original inventory will restore on respawn.</red>");
            return;
        }

        DrillSession botSession = getSessionByBot(p);
        if (botSession != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            Bukkit.getScheduler().runTask(plugin, () -> botSession.cancel("<yellow>Drill target perished; drill ended cleanly.</yellow>"));
        }
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        if (PlayerSnapshot.hasSnapshot(plugin, p)
                && !isInDrill(p)
                && !plugin.getFightManager().isInFight(p)
                && !plugin.getFfaManager().isInFfa(p)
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

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrystalDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof EnderCrystal && event.getDamager() instanceof Player p) {
            DrillSession session = getSession(p);
            if (session != null) {
                if (session.getState() == DrillSession.State.COUNTDOWN) {
                    event.setCancelled(true);
                    return;
                }
                if (session.getState() == DrillSession.State.ACTIVE) {
                    if (session instanceof CrystalSpeedDrill cs) {
                        cs.recordCrystalBroken();
                    } else if (session instanceof HitCrystalDrill hc) {
                        hc.notifyCrystalDetonation();
                    }
                }
            }
            return;
        }
        if (event.getEntity() instanceof Player victim && event.getDamager() instanceof Player attacker) {
            DrillSession session = getSession(attacker);
            if (session instanceof HitCrystalDrill hc && session.getState() == DrillSession.State.ACTIVE) {
                if (hc.getBot() != null && hc.getBot().getBukkitPlayer().equals(victim)) {
                    hc.notifyMeleeHit();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        DrillSession session = getSession(event.getPlayer());
        if (session != null && session.getState() == DrillSession.State.COUNTDOWN) {
            event.setCancelled(true);
            return;
        }
        if (event.getClickedBlock() != null && event.getClickedBlock().getType() == Material.RESPAWN_ANCHOR) {
            for (DrillSession s : activeSessions.values()) {
                if (s.getRollback().isInArena(event.getClickedBlock().getLocation())) {
                    s.getRollback().recordBlock(event.getClickedBlock());
                }
            }
            if (session instanceof AnchorDrill ad
                    && session.getState() == DrillSession.State.ACTIVE
                    && event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                    && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
                    && event.getClickedBlock().getWorld().getEnvironment() != org.bukkit.World.Environment.NETHER
                    && event.getClickedBlock().getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor ra
                    && ra.getCharges() > 0) {
                ItemStack hand = event.getItem();
                boolean holdingGlow = (hand != null && hand.getType() == Material.GLOWSTONE);
                if (!holdingGlow || ra.getCharges() == 4) {
                    ad.recordDetonation();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (event.getPlayer() != null) {
            DrillSession session = getSession(event.getPlayer());
            if (session != null) {
                if (session.getState() == DrillSession.State.COUNTDOWN) {
                    event.setCancelled(true);
                    return;
                }
                session.getRollback().trackEntity(event.getEntity());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player p) {
            DrillSession session = getSession(p);
            if (session != null && session.getState() == DrillSession.State.COUNTDOWN) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getLocation())) {
                s.getRollback().recordBlocks(event.blockList());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getBlock().getLocation())) {
                s.getRollback().recordBlock(event.getBlock());
                s.getRollback().recordBlocks(event.blockList());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockIgnite(BlockIgniteEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getBlock().getLocation())) {
                s.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getBlock().getLocation())) {
                s.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockSpread(BlockSpreadEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getBlock().getLocation())) {
                s.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getToBlock().getLocation())) {
                s.getRollback().recordBlock(event.getToBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockForm(BlockFormEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getBlock().getLocation())) {
                s.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockFade(BlockFadeEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getBlock().getLocation())) {
                s.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        for (DrillSession s : activeSessions.values()) {
            if (s.getRollback().isInArena(event.getBlock().getLocation())) {
                s.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        DrillSession s = getSession(event.getPlayer());
        if (s != null) {
            if (s.getState() == DrillSession.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            s.getRollback().recordReplacedState(event.getBlock(), event.getBlockReplacedState());
            return;
        }
        DrillSession botSession = getSessionByBot(event.getPlayer());
        if (botSession != null) {
            botSession.getRollback().recordReplacedState(event.getBlock(), event.getBlockReplacedState());
            return;
        }
        for (DrillSession active : activeSessions.values()) {
            if (active.getRollback().isInArena(event.getBlock().getLocation())) {
                active.getRollback().recordReplacedState(event.getBlock(), event.getBlockReplacedState());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        DrillSession s = getSession(event.getPlayer());
        if (s != null) {
            if (s.getState() == DrillSession.State.COUNTDOWN) {
                event.setCancelled(true);
                return;
            }
            s.getRollback().recordBlock(event.getBlock());
            return;
        }
        for (DrillSession active : activeSessions.values()) {
            if (active.getRollback().isInArena(event.getBlock().getLocation())) {
                active.getRollback().recordBlock(event.getBlock());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntitySpawn(EntitySpawnEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof EnderPearl) return;
        if (Fight.isRemovableHostileMob(entity)) {
            for (DrillSession session : activeSessions.values()) {
                if (session.getCenter() != null && session.getCenter().getWorld() != null
                        && session.getCenter().getWorld().equals(entity.getWorld())) {
                    if (session.getCenter().distanceSquared(event.getLocation()) <= 30.0 * 30.0) {
                        event.setCancelled(true);
                        return;
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        DrillSession session = activeSessions.remove(event.getPlayer().getUniqueId());
        if (session != null) {
            session.cancel(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldChange(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        DrillSession session = activeSessions.remove(event.getPlayer().getUniqueId());
        if (session != null) {
            session.cancel("<yellow>You left the arena world. Super CPVP items removed and your original inventory has been restored!</yellow>");
        }
    }
}
