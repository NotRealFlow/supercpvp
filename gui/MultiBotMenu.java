package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;

public class MultiBotMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private static final int[] COUNT_SLOTS = {11, 12, 13, 14, 15};

    public MultiBotMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 5, "<gradient:#ff0055:#ff9900><bold>1vX Multi-Bot Arena</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        int currentCount = settings.getBotCount();
        Tier tier = settings.getTier();
        TierProfile tp = plugin.getEffectiveTierProfile(tier, settings);
        String totemLabel = settings.isInfiniteTotems() ? "Infinite" : String.valueOf(settings.getTotemsCount());

        // Slot 4: Info Header
        setItem(4, ItemBuilder.of(Material.WITHER_SKELETON_SKULL)
                .name("<gold><bold>1vX Multi-Bot Gauntlet Mode</bold></gold>")
                .lore(
                        "<gray>Fight up to <red><bold>5 bots simultaneously</bold></red> in one arena!",
                        "<gray>Bots spread out in an arc, flank from multiple",
                        "<gray>angles, and avoid friendly-fire crystal pops.",
                        "",
                        "<gray>Current Setup: <gold><bold>1v" + currentCount + "</bold></gold> vs " + tier.getFormattedName(),
                        "<gray>Totems per Bot: <yellow>" + totemLabel + "</yellow>"
                )
                .build());

        // Row 1 (Slots 11..15): 1v1, 1v2, 1v3, 1v4, 1v5 Cards
        String[] titles = {
                "1v1 Standard Duel",
                "1v2 Twin Assault",
                "1v3 Triple Threat",
                "1v4 Quad Gank",
                "1v5 Five-Bot Gauntlet"
        };
        Material[] mats = {
                Material.IRON_SWORD,
                Material.DIAMOND_SWORD,
                Material.NETHERITE_SWORD,
                Material.END_CRYSTAL,
                Material.DRAGON_HEAD
        };

        for (int i = 0; i < 5; i++) {
            final int count = i + 1;
            boolean selected = (currentCount == count);
            ItemBuilder b = ItemBuilder.of(mats[i], count)
                    .name((selected ? "<green><bold>★ " : "<gold><bold>") + titles[i] + (selected ? "</bold></green>" : "</bold></gold>"))
                    .lore(
                            "<gray>Spawns <yellow>" + count + "</yellow> " + tier.getFormattedName() + " <gray>bot" + (count == 1 ? "" : "s") + " at once.",
                            count == 1
                                    ? "<green>Ranked ELO eligible (on standard tiers).</green>"
                                    : "<aqua>Unranked multi-bot survival & clutch training!</aqua>",
                            "",
                            selected ? "<green><bold>✔ CURRENTLY SELECTED</bold></green>" : "<yellow>» Left-Click to select 1v" + count + "</yellow>",
                            "<aqua>» Right / Shift-Click to start 1v" + count + " now!</aqua>"
                    )
                    .flags(ItemFlag.HIDE_ATTRIBUTES);
            if (selected) {
                b.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
            }

            setItem(COUNT_SLOTS[i], b.build(), e -> {
                settings.setBotCount(count);
                plugin.savePlayerSettings(player);
                if (e.isRightClick() || e.isShiftClick()) {
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                    player.closeInventory();
                    plugin.getFightManager().startFight(player, null, count);
                } else {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.35f);
                    Text.send(player, "<gray>Bot fight mode set to <gold><bold>1v" + count + "</bold></gold>.");
                    open();
                }
            });
        }

        // Row 2: Quick Tier Cyc (Slot 20), Totems per Bot (Slot 22), Custom Bot Studio (Slot 24)
        setItem(20, ItemBuilder.of(Material.COMPASS)
                .name("<gold><bold>Bot Tier: " + tier.getFormattedName() + "</bold></gold>")
                .lore(
                        "<gray>Rating: <yellow>" + tp.getBotRating() + "</yellow> <dark_gray>|</dark_gray> <gray>CPS: <white>" + tp.getCps() + "</white>",
                        "<dark_gray>" + tp.getDescription(),
                        "",
                        "<green>Left-Click:</green> Next Tier",
                        "<red>Right-Click:</red> Open Full Tier Menu"
                )
                .build(), e -> {
            if (e.isRightClick()) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                new TierMenu(plugin, player).open();
            } else {
                Tier[] vals = Tier.values();
                Tier next = vals[(tier.ordinal() + 1) % vals.length];
                settings.setTier(next);
                plugin.savePlayerSettings(player);
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.3f);
                open();
            }
        });

        setItem(22, ItemBuilder.of(Material.TOTEM_OF_UNDYING)
                .name("<yellow><bold>Totems Per Bot: " + totemLabel + "</bold></yellow>")
                .lore(
                        "<gray>Tip: Lower totems per bot (e.g. 4-8) makes",
                        "<gray>1v3 and 1v4 fights fast-paced & winnable!",
                        "",
                        "<green>Left-Click:</green> +2 Totems <dark_gray>(Shift: +8)",
                        "<red>Right-Click:</red> -2 Totems <dark_gray>(Shift: -8)",
                        "<aqua>Press Q (Drop):</aqua> Toggle Infinite Totems"
                )
                .build(), e -> {
            if (e.getClick() == org.bukkit.event.inventory.ClickType.DROP
                    || e.getClick() == org.bukkit.event.inventory.ClickType.CONTROL_DROP
                    || e.getClick() == org.bukkit.event.inventory.ClickType.MIDDLE) {
                settings.setInfiniteTotems(!settings.isInfiniteTotems());
            } else {
                settings.setInfiniteTotems(false);
                int step = e.isShiftClick() ? 8 : 2;
                settings.setTotemsCount(settings.getTotemsCount() + (e.isRightClick() ? -step : step));
            }
            plugin.savePlayerSettings(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            open();
        });

        setItem(24, ItemBuilder.of(Material.REPEATER)
                .name("<light_purple><bold>⚙ Custom Bot Studio</bold></light_purple>")
                .lore(
                        "<gray>Design your own custom AI bot and",
                        "<gray>fight a squad of Custom Bots in 1vX!",
                        "",
                        "<yellow>» Click to open Custom Bot Studio</yellow>"
                )
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            new TuningMenu(plugin, player).open();
        });

        // Bottom Controls
        setItem(38, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to Main Menu</bold></yellow>")
                .lore("<gray>Return to the CPVP hub.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new MainMenu(plugin, player).open();
        });

        setItem(40, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<green><bold>▶ START 1v" + currentCount + " FIGHT NOW</bold></green>")
                .lore(
                        "<gray>Opponent: <yellow>" + currentCount + "x</yellow> " + tier.getFormattedName(),
                        "<gray>Totems per Bot: <yellow>" + totemLabel + "</yellow>",
                        "",
                        "<green><bold>» Click to launch battle!</bold></green>"
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f);
            player.closeInventory();
            plugin.getFightManager().startFight(player, null);
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_MULTIBOT);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }
}
