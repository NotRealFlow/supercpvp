package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemFlag;

public class DrillSettingsMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private static final int[] DURATION_PRESETS = {0, 15, 30, 45, 60, 90, 120};
    private static final int[] DURATION_SLOTS = {10, 11, 12, 13, 14, 15, 16};

    public DrillSettingsMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 5, "<gradient:#00ffff:#007fff><bold>Customize Practice Drills</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        int curSecs = settings.getDrillCustomSeconds();
        Tier drillTier = settings.getDrillBotTier();
        BotSettings.DrillIntensity intensity = settings.getDrillIntensity();
        int rounds = settings.getDrillTotemRounds();
        boolean infTotems = settings.isDrillInfiniteTotems();

        // Slot 4: Info Header
        setItem(4, ItemBuilder.of(Material.COMPARATOR)
                .name("<aqua><bold>Drill Customization Studio</bold></aqua>")
                .lore(
                        "<gray>Tailor every practice drill to your exact",
                        "<gray>training goals: duration, bot tier, speed,",
                        "<gray>totem swap rounds & auto-refill totems!",
                        "",
                        "<gray>Duration: <yellow>" + (curSecs == 0 ? "Drill Default" : curSecs + "s") + "</yellow>"
                                + " <dark_gray>|</dark_gray> <gray>Bot Tier: " + drillTier.getFormattedName(),
                        "<gray>Speed: <aqua>" + intensity.getLabel() + "</aqua> <dark_gray>|</dark_gray> <gray>Swap Rounds: <gold>" + rounds + "</gold>"
                )
                .build());

        // Row 1 (Slots 10..16): Quick Duration Presets
        for (int i = 0; i < DURATION_PRESETS.length; i++) {
            final int secs = DURATION_PRESETS[i];
            boolean selected = (curSecs == secs);
            String label = secs == 0 ? "Default Length" : (secs + " Seconds");
            ItemBuilder b = ItemBuilder.of(secs == 0 ? Material.CLOCK : Material.RECOVERY_COMPASS)
                    .name((selected ? "<green><bold>✔ " : "<yellow><bold>") + label + (selected ? "</bold></green>" : "</bold></yellow>"))
                    .lore(
                            secs == 0
                                    ? "<gray>Uses each drill's standard timer (30s-60s)."
                                    : "<gray>Sets timed drills to <white>" + secs + " seconds</white>.",
                            "",
                            selected ? "<green>Currently selected</green>" : "<yellow>» Click to select</yellow>"
                    );
            if (selected) {
                b.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
            }
            setItem(DURATION_SLOTS[i], b.build(), e -> {
                settings.setDrillCustomSeconds(secs);
                saveAndRefresh();
            });
        }

        // Row 2: Drill Bot Tier (20), Intensity (21), Totem Swap Rounds (23), Auto-Refill Totems (24)
        setItem(20, ItemBuilder.of(Material.NETHERITE_SWORD)
                .name("<gold><bold>Drill Bot Tier: " + drillTier.getFormattedName() + "</bold></gold>")
                .lore(
                        "<gray>Controls the AI skill of sparring bots in",
                        "<gray><aqua>Pearl & Dodge</aqua> and <dark_purple>Hole Fight</dark_purple>.",
                        "",
                        "<green>Left-Click:</green> Next Tier",
                        "<red>Right-Click:</red> Previous Tier",
                        "<aqua>Press Q / Middle-Click:</aqua> Reset to Expert"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setDrillBotTier(Tier.EXPERT);
            } else {
                Tier[] vals = Tier.values();
                int idx = drillTier.ordinal();
                int dir = e.isRightClick() ? -1 : 1;
                Tier next;
                do {
                    idx = (idx + dir + vals.length) % vals.length;
                    next = vals[idx];
                } while (next == Tier.DUMMY);
                settings.setDrillBotTier(next);
            }
            saveAndRefresh();
        });

        setItem(21, ItemBuilder.of(Material.SUGAR)
                .name("<aqua><bold>Drill Speed / Intensity: " + intensity.getLabel() + "</bold></aqua>")
                .lore(
                        "<gray>Scales dummy strafe speed, Totem Swap",
                        "<gray>pop frequency & Double-Hand burst speed!",
                        "",
                        "<green>Left-Click:</green> Faster Intensity",
                        "<red>Right-Click:</red> Slower Intensity",
                        "<aqua>Press Q / Middle-Click:</aqua> Reset to Normal (1.0x)"
                )
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setDrillIntensity(BotSettings.DrillIntensity.NORMAL);
            } else {
                settings.setDrillIntensity(e.isRightClick() ? intensity.previous() : intensity.next());
            }
            saveAndRefresh();
        });

        setItem(23, ItemBuilder.of(Material.TOTEM_OF_UNDYING, Math.min(64, Math.max(1, rounds)))
                .name("<yellow><bold>Totem Swap Rounds: " + rounds + " Swaps</bold></yellow>")
                .lore(
                        "<gray>Number of reaction pops in the",
                        "<gray><yellow>Totem Swap</yellow> reaction drill.",
                        "",
                        "<green>Left-Click:</green> +1 Round <dark_gray>(Shift: +5)",
                        "<red>Right-Click:</red> -1 Round <dark_gray>(Shift: -5)",
                        "<aqua>Press Q / Middle-Click:</aqua> Reset to 5 Rounds"
                )
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setDrillTotemRounds(5);
            } else {
                int step = e.isShiftClick() ? 5 : 1;
                settings.setDrillTotemRounds(rounds + (e.isRightClick() ? -step : step));
            }
            saveAndRefresh();
        });

        ItemBuilder infBuilder = ItemBuilder.of(infTotems ? Material.NETHER_STAR : Material.GLASS_BOTTLE)
                .name("<light_purple><bold>Auto-Refill Player Totems: " + (infTotems ? "<green>ON</green>" : "<red>OFF</red>") + "</bold></light_purple>")
                .lore(
                        "<gray>When enabled, your inventory totems",
                        "<gray>automatically refill during drills.",
                        "",
                        "<yellow>» Click to toggle</yellow>"
                );
        if (infTotems) {
            infBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        setItem(24, infBuilder.build(), e -> {
            settings.setDrillInfiniteTotems(!infTotems);
            saveAndRefresh();
        });

        // Bottom Controls: Back to Drills (38), Reset Drill Settings (40), Quick Launch (42)
        setItem(38, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to Practice Drills</bold></yellow>")
                .lore("<gray>Return to the 7 drill modes.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new DrillMenu(plugin, player).open();
        });

        setItem(40, ItemBuilder.of(Material.REDSTONE)
                .name("<red><bold>↺ Reset Drill Settings to Default</bold></red>")
                .lore(
                        "<gray>Restores default drill timers, Expert bot,",
                        "<gray>Normal 1.0x speed, and 5 Totem Swap rounds.",
                        "",
                        "<yellow>» Click to reset drill settings</yellow>"
                )
                .build(), e -> {
            settings.resetDrillSettings();
            plugin.savePlayerSettings(player);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.1f);
            Text.send(player, "<green>Drill settings reset to defaults.</green>");
            open();
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_DRILLS);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private boolean isResetClick(ClickType type) {
        return type == ClickType.MIDDLE
                || type == ClickType.DROP
                || type == ClickType.CONTROL_DROP
                || type == ClickType.SWAP_OFFHAND;
    }

    private void saveAndRefresh() {
        plugin.savePlayerSettings(player);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.25f);
        open();
    }
}
