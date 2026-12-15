package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.util.ItemBuilder;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;

/**
 * Shared 1-click Quick-Navigation top bar (slots 0..3 and 5..8, preserving slot 4 for the page header)
 * so players can switch between every core studio in a single click without returning to the Main Menu.
 */
public final class MenuNav {
    public static final String TAB_TIERS = "tiers";
    public static final String TAB_MULTIBOT = "multibot";
    public static final String TAB_LOADOUT = "loadout";
    public static final String TAB_CUSTOM = "custom";
    public static final String TAB_DUMMY = "dummy";
    public static final String TAB_DRILLS = "drills";
    public static final String TAB_KIT = "kit";
    public static final String TAB_NONE = "";

    private MenuNav() {}

    public static void applyQuickNavBar(Menu menu, UltimateCpvpPractice plugin, Player player, String activeTab) {
        addTab(menu, player, 0, Material.COMPASS, "<gold><bold>« Hub</bold></gold>",
                "<gray>Return to the Main Menu.</gray>", false,
                () -> new MainMenu(plugin, player).open());

        addTab(menu, player, 1, Material.IRON_SWORD, "<gold><bold>Tiers</bold></gold>",
                "<gray>Switch Bot Difficulty Tier.</gray>", TAB_TIERS.equals(activeTab),
                () -> new TierMenu(plugin, player).open());

        addTab(menu, player, 2, Material.WITHER_SKELETON_SKULL, "<gold><bold>1vX Multi</bold></gold>",
                "<gray>Configure 1v1..1v5 Multi-Bot.</gray>", TAB_MULTIBOT.equals(activeTab),
                () -> new MultiBotMenu(plugin, player).open());

        addTab(menu, player, 3, Material.TOTEM_OF_UNDYING, "<aqua><bold>Loadout</bold></aqua>",
                "<gray>Totems, gear & 1-click presets.</gray>", TAB_LOADOUT.equals(activeTab),
                () -> new LoadoutMenu(plugin, player).open());

        addTab(menu, player, 5, Material.REPEATER, "<light_purple><bold>Custom AI</bold></light_purple>",
                "<gray>Tune your standalone Custom Bot.</gray>", TAB_CUSTOM.equals(activeTab),
                () -> new TuningMenu(plugin, player).open());

        addTab(menu, player, 6, Material.ARMOR_STAND, "<white><bold>Dummy Bot</bold></white>",
                "<gray>Configure Dummy movement & totems.</gray>", TAB_DUMMY.equals(activeTab),
                () -> new DummyMenu(plugin, player).open());

        addTab(menu, player, 7, Material.RESPAWN_ANCHOR, "<aqua><bold>Drills</bold></aqua>",
                "<gray>7 customizable practice drills.</gray>", TAB_DRILLS.equals(activeTab),
                () -> new DrillMenu(plugin, player).open());

        addTab(menu, player, 8, Material.ENDER_CHEST, "<yellow><bold>Kit Editor</bold></yellow>",
                "<gray>Edit full 36-slot inventory & armor.</gray>", TAB_KIT.equals(activeTab),
                () -> plugin.getKitEditorSession().startEditing(player));
    }

    private static void addTab(Menu menu, Player player, int slot, Material icon, String title,
                               String desc, boolean active, Runnable openAction) {
        ItemBuilder b = ItemBuilder.of(icon)
                .name((active ? "<green><bold>▸ </bold></green>" : "") + title)
                .lore(
                        desc,
                        "",
                        active ? "<green><bold>✔ Viewing Now</bold></green>" : "<yellow>» Click to switch</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES);
        if (active) {
            b.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        menu.setItem(slot, b.build(), active ? null : e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.55f, 1.25f);
            openAction.run();
        });
    }
}
