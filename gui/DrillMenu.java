package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.util.ItemBuilder;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;

public class DrillMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private static final int[] DRILL_SLOTS = {10, 12, 14, 16, 20, 22, 24};

    public DrillMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 5, "<gradient:#00ffff:#007fff><bold>CPVP Practice Drills</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        int countdown = plugin.getConfig().getInt("drills.countdown-seconds", 3);
        int customSecs = settings.getDrillCustomSeconds();

        setItem(4, ItemBuilder.of(Material.CLOCK)
                .name("<aqua><bold>Drill Arena Info & Settings</bold></aqua>")
                .lore(
                        "<gray>Train specific CPVP mechanics without ELO risk.",
                        "<gray>Bot Tier: " + settings.getDrillBotTier().getFormattedName()
                                + " <dark_gray>|</dark_gray> <gray>Speed: <aqua>" + settings.getDrillIntensity().getLabel() + "</aqua>",
                        "<gray>Pre-start Timer: <aqua>" + countdown + "s</aqua> <dark_gray>(Blocks & health restore on exit)</dark_gray>",
                        "",
                        "<yellow>Tip: Right-Click any drill (or click Customize below) to tune!</yellow>"
                )
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            new DrillSettingsMenu(plugin, player).open();
        });

        DrillType[] types = DrillType.values();
        for (int i = 0; i < types.length && i < DRILL_SLOTS.length; i++) {
            DrillType type = types[i];
            double pb = plugin.getStatsRepository().getDrillHighScore(player.getUniqueId(), type);
            int effectiveSecs = customSecs > 0 ? customSecs : type.getDefaultSeconds();
            String durationText = type.getDefaultSeconds() > 0
                    ? effectiveSecs + " seconds" + (customSecs > 0 ? " <gold>(Custom)</gold>" : "")
                    : settings.getDrillTotemRounds() + " Reaction Swaps";

            setItem(DRILL_SLOTS[i], ItemBuilder.of(getDrillIcon(type))
                    .name(getDrillColor(type) + "<bold>" + type.getTitle() + "</bold>")
                    .lore(
                            "<gray>" + type.getDescription(),
                            "",
                            "<gray>Length: <white>" + durationText + "</white>",
                            "<gray>Speed: <aqua>" + settings.getDrillIntensity().getLabel() + "</aqua>"
                                    + " <dark_gray>|</dark_gray> <gray>Bot: " + settings.getDrillBotTier().getFormattedName(),
                            "<gray>Personal Best: " + formatPersonalBest(type, pb),
                            "",
                            "<green>» Left-Click to start this drill!</green>",
                            "<yellow>» Right-Click to customize drill settings!</yellow>"
                    )
                    .flags(ItemFlag.HIDE_ATTRIBUTES)
                    .build(), e -> {
                if (e.isRightClick()) {
                    player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                    new DrillSettingsMenu(plugin, player).open();
                } else {
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.3f);
                    player.closeInventory();
                    plugin.getDrillManager().startDrill(player, type);
                }
            });
        }

        setItem(39, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to Main Menu</bold></yellow>")
                .lore("<gray>Return to the hub.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new MainMenu(plugin, player).open();
        });

        setItem(41, ItemBuilder.of(Material.COMPARATOR)
                .name("<aqua><bold>⚙ Customize Drill Settings</bold></aqua>")
                .lore(
                        "<gray>Customize drill duration, sparring bot tier,",
                        "<gray>speed intensity, and Totem Swap rounds!",
                        "",
                        "<green>» Click to open Drill Customizer</green>"
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            new DrillSettingsMenu(plugin, player).open();
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_DRILLS);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    public static String formatPersonalBest(DrillType type, double pb) {
        if (pb <= 0.0 || (type == DrillType.TOTEM_SWAP && pb >= 9000.0)) {
            return "<dark_gray>No record yet</dark_gray>";
        }
        return switch (type) {
            case CRYSTAL_SPEED -> String.format("<gold>%.0f crystals</gold>", pb);
            case ANCHOR_TRAINER -> String.format("<gold>%.0f detonations</gold>", pb);
            case PEARL_DODGE -> String.format("<gold>%.0f pts</gold>", pb);
            case TOTEM_SWAP -> String.format("<gold>%.0f ms avg</gold>", pb);
            case HIT_CRYSTAL -> String.format("<gold>%.0f combos</gold>", pb);
            case HOLE_FIGHT -> String.format("<gold>%.0f pts</gold>", pb);
            case DOUBLE_HAND -> String.format("<gold>%.0f waves</gold>", pb);
        };
    }

    public static Material getDrillIcon(DrillType type) {
        return switch (type) {
            case CRYSTAL_SPEED -> Material.END_CRYSTAL;
            case ANCHOR_TRAINER -> Material.RESPAWN_ANCHOR;
            case PEARL_DODGE -> Material.ENDER_PEARL;
            case TOTEM_SWAP -> Material.TOTEM_OF_UNDYING;
            case HIT_CRYSTAL -> Material.NETHERITE_SWORD;
            case HOLE_FIGHT -> Material.OBSIDIAN;
            case DOUBLE_HAND -> Material.SHIELD;
        };
    }

    private String getDrillColor(DrillType type) {
        return switch (type) {
            case CRYSTAL_SPEED -> "<red>";
            case ANCHOR_TRAINER -> "<gold>";
            case PEARL_DODGE -> "<light_purple>";
            case TOTEM_SWAP -> "<yellow>";
            case HIT_CRYSTAL -> "<aqua>";
            case HOLE_FIGHT -> "<dark_purple>";
            case DOUBLE_HAND -> "<green>";
        };
    }
}
