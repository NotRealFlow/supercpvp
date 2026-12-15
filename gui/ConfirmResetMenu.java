package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/**
 * Confirmation GUI before executing a Global Reset to flagship defaults.
 * Prevents accidental resets of custom kit layouts, armor enchants, and Custom Bot Studio tuning.
 */
public class ConfirmResetMenu extends Menu {

    private final UltimateCpvpPractice plugin;

    public ConfirmResetMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 3, "<red><bold>⚠ Confirm Global Reset?</bold></red>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        // Slot 11: Confirm Global Reset
        setItem(11, ItemBuilder.of(Material.LIME_CONCRETE)
                .name("<green><bold>✔ YES, RESET EVERYTHING</bold></green>")
                .lore(
                        "<gray>Restores all of your settings & kits to",
                        "<gray>Super CPVP Practice flagship defaults:",
                        " <dark_gray>•</dark_gray> <gray>Bot Tier (Intermediate), 1v1 Mode & Standard Meta Loadout</gray>",
                        " <dark_gray>•</dark_gray> <gray>Diamond/Netherite Armor Enchants</gray>",
                        " <dark_gray>•</dark_gray> <gray>Personal Kit & Inventory Layout</gray>",
                        " <dark_gray>•</dark_gray> <gray>Custom Bot Studio & Drill Customizations</gray>",
                        "",
                        "<green><bold>» Click to confirm Global Reset!</bold></green>"
                )
                .build(), e -> {
            plugin.resetPlayerToFlagship(player);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
            Text.send(player, "<green><bold>✔ GLOBAL RESET COMPLETE!</bold></green> <gray>All kit layouts, enchants, bot settings, custom AI, and drills have been restored to flagship defaults!</gray>");
            new MainMenu(plugin, player).open();
        });

        // Slot 13: Warning summary
        setItem(13, ItemBuilder.of(Material.TNT)
                .name("<red><bold>⚠ Are you sure?</bold></red>")
                .lore(
                        "<gray>This will reset your saved kit layout,",
                        "<gray>loadout presets, armor enchants, Custom Bot",
                        "<gray>Studio sliders, and drill settings.",
                        "",
                        "<green>✔ Your ELO, Win Streaks & Drill PBs are SAFE",
                        "<green>  and will NOT be erased!</green>"
                )
                .build());

        // Slot 15: Cancel & Go Back
        setItem(15, ItemBuilder.of(Material.RED_CONCRETE)
                .name("<red><bold>✖ CANCEL (Go Back)</bold></red>")
                .lore(
                        "<gray>Keep all of your current settings,",
                        "<gray>custom kit layout, and tuning.",
                        "",
                        "<yellow>» Click to return to the Main Menu</yellow>"
                )
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new MainMenu(plugin, player).open();
        });

        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }
}
