package com.ultimatecpvp.kit;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.fight.PlayerSnapshot;
import com.ultimatecpvp.util.Text;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class KitEditorSession {
    private final UltimateCpvpPractice plugin;
    private final Map<UUID, PlayerSnapshot> activeEditorSessions = new HashMap<>();

    public KitEditorSession(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    public boolean isEditing(Player player) {
        return activeEditorSessions.containsKey(player.getUniqueId());
    }

    public void startEditing(Player player) {
        if (!beginSessionInventory(player)) {
            return;
        }
        new com.ultimatecpvp.gui.KitEditorMenu(plugin, player).open();
    }

    public boolean beginSessionInventory(Player player) {
        if (isEditing(player)) return true;

        if (plugin.getFightManager().isInFight(player)
                || plugin.getDrillManager().isInDrill(player)
                || plugin.getFfaManager().isInFfa(player)) {
            Text.send(player, "<red>Cannot open Kit Editor during an active fight, drill, or FFA session!</red>");
            return false;
        }

        PlayerSnapshot snapshot = new PlayerSnapshot(plugin, player);
        snapshot.capture();
        activeEditorSessions.put(player.getUniqueId(), snapshot);

        // Give current kit loadout with custom layout applied if any
        BotSettings settings = plugin.getPlayerSettings(player);
        boolean oldMirror = settings.isMirrorKitToPlayer();
        settings.setMirrorKitToPlayer(true);
        plugin.getKitService().giveKit(player, settings, true);
        settings.setMirrorKitToPlayer(oldMirror);
        return true;
    }

    public void refreshDefaultKit(Player player) {
        if (!isEditing(player)) return;
        BotSettings settings = plugin.getPlayerSettings(player);
        Kit.createFromSettings(settings).apply(player);
    }

    public void save(Player player) {
        if (!isEditing(player)) {
            Text.send(player, "<red>You are not in a kit editing session. Run /cpvp kit edit first.</red>");
            return;
        }

        plugin.getKitService().saveLayout(player);
        PlayerSnapshot snapshot = activeEditorSessions.remove(player.getUniqueId());
        if (snapshot != null) {
            snapshot.restore();
        }
        Text.send(player, plugin.getMessages().getString("kit-saved", "<green>Custom kit layout saved successfully!</green>"));
    }

    public void cancel(Player player) {
        if (!isEditing(player)) {
            Text.send(player, "<red>You are not in a kit editing session.</red>");
            return;
        }

        PlayerSnapshot snapshot = activeEditorSessions.remove(player.getUniqueId());
        if (snapshot != null) {
            snapshot.restore();
        }
        Text.send(player, "<yellow>Kit editing cancelled. Inventory restored.</yellow>");
    }

    public void cancelAll() {
        for (PlayerSnapshot snapshot : activeEditorSessions.values()) {
            if (snapshot != null) {
                snapshot.restore();
            }
        }
        activeEditorSessions.clear();
    }
}
