package com.ultimatecpvp.fight;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.util.Text;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class SnapshotListener implements Listener {
    private final UltimateCpvpPractice plugin;

    public SnapshotListener(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        // Restore snapshot if previous session crashed or disconnected during fight
        if (PlayerSnapshot.hasSnapshot(plugin, player)) {
            PlayerSnapshot.restoreIfPresent(plugin, player);
            Text.send(player, "<yellow>Notice: A previous combat snapshot was restored to your inventory.</yellow>");
        }

        // Preload player bot settings from SQLite
        plugin.getPlayerSettings(player);

        // Load custom kit layout
        var layout = plugin.getStatsRepository().loadKitLayout(player.getUniqueId());
        if (layout != null && !layout.isEmpty()) {
            plugin.getKitService().loadLayout(player.getUniqueId(), layout);
        }

        // Notify admins if a newer Modrinth version was detected
        if (plugin.getUpdateChecker() != null) {
            plugin.getUpdateChecker().notifyPlayerIfAvailable(player);
        }
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        // Safety net: if any snapshot still wasn't restored before quit, restore original inventory now before save
        if (PlayerSnapshot.hasSnapshot(plugin, player)) {
            PlayerSnapshot.restoreIfPresent(plugin, player);
        }
        plugin.saveAndUnloadPlayerSettings(player.getUniqueId());
    }
}
