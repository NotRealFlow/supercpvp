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
import org.bukkit.inventory.ItemFlag;

/**
 * Interactive 6-row Dummy Bot Studio GUI (1:1 with Mod MojangModRuntime.openDummyMenu).
 * Lets players configure movement (Stand Still, Mindless Wander, Circle Strafe, Bunny-Hop),
 * totem usage & exact retotem tick speed, auto-heal, gapples, obsidian hole spawn,
 * Speed Boost, Anti-KB, 1-click presets, and Custom Bot Studio integration.
 */
public class DummyMenu extends Menu {

    private final UltimateCpvpPractice plugin;

    public DummyMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 6, "<gradient:#ffffff:#00e5ff><bold>🎯 Dummy Bot Studio</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings s = plugin.getPlayerSettings(player);
        BotSettings.DummyMovement move = s.getDummyMovement();
        BotSettings.DummyTotemMode totMode = s.getDummyTotemMode();
        int retotem = s.getDummyRetotemTicks();

        // Slot 4: Overview Header
        setItem(4, ItemBuilder.of(Material.ARMOR_STAND)
                .name("<white><bold>🎯 Dummy Bot Configuration</bold></white>")
                .lore(
                        "<gray>Build a passive practice target that <white>never fights back</white>!",
                        "<gray>Perfect for testing crystal combos, anchor timing,",
                        "<gray>double-pops, hit-crystal rhythm & damage numbers.",
                        "",
                        "<gray>Movement: <aqua>" + move.getLabel() + "</aqua>",
                        "<gray>Totems: <yellow>" + totMode.getLabel() + "</yellow> <dark_gray>|</dark_gray> <gray>Retotem: <gold>" + retotem + "t</gold>",
                        "<gray>Custom Bot Dummy Mode: " + (s.isCustomBotDummyMode() ? "<green>ON</green>" : "<red>OFF</red>")
                )
                .build());

        // ================= ROW 1 (Slots 10..16): CORE DUMMY SETTINGS =================
        // 10: Movement Mode
        setItem(10, ItemBuilder.of(getMoveIcon(move))
                .name("<aqua><bold>Movement: " + move.getLabel() + "</bold></aqua>")
                .lore(
                        "<gray>" + move.getDescription(),
                        "",
                        "<gray>Modes:",
                        modeLine(move, BotSettings.DummyMovement.STAND_STILL),
                        modeLine(move, BotSettings.DummyMovement.WANDER),
                        modeLine(move, BotSettings.DummyMovement.STRAFE),
                        modeLine(move, BotSettings.DummyMovement.BUNNY_HOP),
                        "",
                        "<green>Left-Click:</green> Next Mode <dark_gray>|</dark_gray> <red>Right-Click:</red> Previous",
                        "<aqua>Press Q / Middle-Click:</aqua> Reset to Stand Still"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            if (TuningMenu.isResetClick(e.getClick())) {
                s.setDummyMovement(BotSettings.DummyMovement.STAND_STILL);
            } else {
                s.setDummyMovement(e.isRightClick() ? move.previous() : move.next());
            }
            saveAndRefresh();
        });

        // 11: Totem Usage Mode
        setItem(11, ItemBuilder.of(totMode == BotSettings.DummyTotemMode.NONE ? Material.BARRIER
                        : (totMode == BotSettings.DummyTotemMode.INFINITE ? Material.NETHER_STAR : Material.TOTEM_OF_UNDYING))
                .name("<gold><bold>Totems: " + totMode.getLabel() + "</bold></gold>")
                .lore(
                        "<gray>" + totMode.getDescription(),
                        "",
                        "<gray>Modes:",
                        totemModeLine(totMode, BotSettings.DummyTotemMode.NONE),
                        totemModeLine(totMode, BotSettings.DummyTotemMode.USE_LOADOUT),
                        totemModeLine(totMode, BotSettings.DummyTotemMode.INFINITE),
                        "",
                        "<green>Left-Click:</green> Next Mode <dark_gray>|</dark_gray> <red>Right-Click:</red> Previous",
                        "<aqua>Press Q / Middle-Click:</aqua> Reset to Infinite"
                )
                .build(), e -> {
            if (TuningMenu.isResetClick(e.getClick())) {
                s.setDummyTotemMode(BotSettings.DummyTotemMode.INFINITE);
            } else {
                s.setDummyTotemMode(e.isRightClick() ? totMode.previous() : totMode.next());
            }
            saveAndRefresh();
        });

        // 12: Retotem Speed (0..60 ticks)
        String speedDesc = retotem == 0 ? "<red>0 ticks (Instant Auto-Totem)</red>"
                : (retotem <= 3 ? "<gold>" + retotem + " ticks (Competitive Speed)</gold>"
                : (retotem <= 10 ? "<yellow>" + retotem + " ticks (Human Speed)</yellow>"
                : "<green>" + retotem + " ticks (Slow / Easy Double-Pop)</green>"));
        setItem(12, ItemBuilder.of(Material.CLOCK)
                .name("<yellow><bold>Retotem Speed: " + retotem + " ticks</bold></yellow>")
                .lore(
                        "<gray>Exact delay after popping before the dummy",
                        "<gray>equips a new totem into its offhand.",
                        "<gray>Current: " + speedDesc + " <dark_gray>(" + (retotem * 50) + "ms)</dark_gray>",
                        "",
                        "<green>Left-Click:</green> +1 tick <dark_gray>(Shift: +5)</dark_gray>",
                        "<red>Right-Click:</red> -1 tick <dark_gray>(Shift: -5)</dark_gray>",
                        "<aqua>Press Q / Middle-Click:</aqua> Reset to 4 ticks"
                )
                .build(), e -> {
            if (TuningMenu.isResetClick(e.getClick())) {
                s.setDummyRetotemTicks(4);
            } else {
                int step = e.isShiftClick() ? 5 : 1;
                s.setDummyRetotemTicks(retotem + (e.isRightClick() ? -step : step));
            }
            saveAndRefresh();
        });

        // 13: Look at Player
        setItem(13, toggleCard(
                s.isDummyLookAtPlayer() ? Material.ENDER_EYE : Material.ENDER_PEARL,
                "Look at Player", s.isDummyLookAtPlayer(),
                "<gray>Dummy smoothly turns its head to face you."
        ), e -> {
            s.setDummyLookAtPlayer(!s.isDummyLookAtPlayer());
            saveAndRefresh();
        });

        // 14: Auto-Heal (2s out of combat)
        setItem(14, toggleCard(
                s.isDummyAutoHeal() ? Material.GLISTERING_MELON_SLICE : Material.MELON_SLICE,
                "Auto-Heal (2s Idle)", s.isDummyAutoHeal(),
                "<gray>Restores dummy to full HP after 2 seconds",
                "<gray>without taking damage — ideal for burst testing!"
        ), e -> {
            s.setDummyAutoHeal(!s.isDummyAutoHeal());
            saveAndRefresh();
        });

        // 15: Eat Gapples
        setItem(15, toggleCard(
                s.isDummyEatGapples() ? Material.ENCHANTED_GOLDEN_APPLE : Material.APPLE,
                "Eat Golden Apples", s.isDummyEatGapples(),
                "<gray>Dummy eats Enchanted Gapples when low HP",
                "<gray>so you can test damage vs Resistance & Absorption."
        ), e -> {
            s.setDummyEatGapples(!s.isDummyEatGapples());
            saveAndRefresh();
        });

        // 16: Spawn in 1x1 Obsidian Hole
        setItem(16, toggleCard(
                s.isDummySpawnInHole() ? Material.OBSIDIAN : Material.COBBLESTONE,
                "Spawn in 1x1 Obsidian Hole", s.isDummySpawnInHole(),
                "<gray>Builds a 1x1 obsidian hole around the dummy",
                "<gray>for anchor & hole-crystal practice (auto-rolls back!)."
        ), e -> {
            s.setDummySpawnInHole(!s.isDummySpawnInHole());
            saveAndRefresh();
        });

        // ================= ROW 2 (Slots 20, 22, 24): PHYSICS & CUSTOM STUDIO INTEGRATION =================
        // 20: Dummy Speed Boost
        setItem(20, toggleCard(
                s.isDummySpeedBoost() ? Material.SUGAR : Material.GUNPOWDER,
                "Dummy Speed Boost", s.isDummySpeedBoost(),
                "<gray>Gives the moving dummy Speed II acceleration",
                "<gray>for fast moving-target tracking practice."
        ), e -> {
            s.setDummySpeedBoost(!s.isDummySpeedBoost());
            saveAndRefresh();
        });

        // 22: Dummy Anti-Knockback
        setItem(22, toggleCard(
                s.isDummyNoKnockback() ? Material.ANVIL : Material.FEATHER,
                "Dummy Anti-Knockback", s.isDummyNoKnockback(),
                "<gray>Keeps the dummy planted in place so your",
                "<gray>crystals & swords don't launch it across the arena."
        ), e -> {
            s.setDummyNoKnockback(!s.isDummyNoKnockback());
            saveAndRefresh();
        });

        // 24: Custom Bot Studio Integration
        int customRet = s.getCustomRetotemDelayTicks() != null ? s.getCustomRetotemDelayTicks() : 3;
        setItem(24, ItemBuilder.of(Material.COMPARATOR)
                .name("<light_purple><bold>⚙ Custom Bot Studio Sync</bold></light_purple>")
                .lore(
                        "<gray>Integrates directly with <light_purple>Custom Bot Studio</light_purple>:",
                        " <dark_gray>•</dark_gray> <gray>Custom Retotem: <white>" + customRet + "t</white>",
                        " <dark_gray>•</dark_gray> <gray>Custom Speed Boost: " + boolTag(s.isCustomSpeedBoost()),
                        " <dark_gray>•</dark_gray> <gray>Custom Anti-KB: " + boolTag(s.isCustomNoKnockback()),
                        " <dark_gray>•</dark_gray> <gray>Custom Bot Dummy Mode: " + boolTag(s.isCustomBotDummyMode()),
                        "",
                        "<green>Left-Click:</green> Import Retotem, Speed & Anti-KB from Custom Studio",
                        "<yellow>Right-Click:</yellow> Open Custom Bot Studio",
                        "<aqua>Shift-Click:</aqua> Toggle Dummy Mode on Custom Bot (" + (s.isCustomBotDummyMode() ? "ON" : "OFF") + ")"
                )
                .build(), e -> {
            if (e.isShiftClick()) {
                s.setCustomBotDummyMode(!s.isCustomBotDummyMode());
                plugin.savePlayerSettings(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.3f);
                Text.send(player, "<light_purple>Custom Bot Dummy Mode:</light_purple> " + boolTag(s.isCustomBotDummyMode()));
                open();
            } else if (e.isRightClick()) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                new TuningMenu(plugin, player).open();
            } else {
                s.syncDummyFromCustomStudio();
                plugin.savePlayerSettings(player);
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
                Text.send(player, "<green>Synced Retotem (" + s.getDummyRetotemTicks() + "t), Speed Boost & Anti-KB from Custom Bot Studio!</green>");
                open();
            }
        });

        // ================= ROW 3 (Slots 29, 30, 32, 33): 1-CLICK DUMMY PRESETS =================
        setItem(29, ItemBuilder.of(Material.HAY_BLOCK)
                .name("<gold><bold>★ Preset: Pure Punching Bag</bold></gold>")
                .lore(
                        "<gray>Stand Still, <light_purple>Infinite Totems</light_purple>, <yellow>2t Retotem</yellow>,",
                        "<gray>Look at Player ON, <green>Anti-KB ON</green>.",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .build(), e -> {
            s.applyDummyPunchingBagPreset();
            applyPreset("Pure Punching Bag");
        });

        setItem(30, ItemBuilder.of(Material.LEATHER_BOOTS)
                .name("<aqua><bold>★ Preset: Mindless Moving Target</bold></aqua>")
                .lore(
                        "<gray><aqua>Mindless Wander</aqua>, <light_purple>Infinite Totems</light_purple>, <yellow>6t Retotem</yellow>,",
                        "<gray>Look OFF, Normal Knockback.",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            s.applyDummyMindlessTargetPreset();
            applyPreset("Mindless Moving Target");
        });

        setItem(32, ItemBuilder.of(Material.IRON_SWORD)
                .name("<red><bold>★ Preset: No-Totem Damage Tester</bold></red>")
                .lore(
                        "<gray>Stand Still, <red>No Totems</red>, <green>Auto-Heal (2s) ON</green>,",
                        "<gray><green>Anti-KB ON</green> — test crystal/sword damage cleanly!",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            s.applyDummyDamageTesterPreset();
            applyPreset("No-Totem Damage Tester");
        });

        setItem(33, ItemBuilder.of(Material.RESPAWN_ANCHOR)
                .name("<dark_purple><bold>★ Preset: Hole Anchor Dummy</bold></dark_purple>")
                .lore(
                        "<gray>Stand Still inside a <dark_purple>1x1 Obsidian Hole</dark_purple>,",
                        "<gray><light_purple>Infinite Totems</light_purple>, <yellow>4t Retotem</yellow>, <green>Anti-KB ON</green>.",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .build(), e -> {
            s.applyDummyHoleAnchorPreset();
            applyPreset("Hole Anchor Dummy");
        });

        // ================= BOTTOM BAR (Slots 47, 49, 51) =================
        setItem(47, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to Main Menu</bold></yellow>")
                .lore("<gray>Return to the hub.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new MainMenu(plugin, player).open();
        });

        setItem(49, ItemBuilder.of(Material.REDSTONE)
                .name("<red><bold>↺ Reset Dummy Settings</bold></red>")
                .lore(
                        "<gray>Restores Dummy Bot settings to defaults",
                        "<gray>(Stand Still, Infinite Totems, 4t Retotem).",
                        "",
                        "<yellow>» Click to reset</yellow>"
                )
                .build(), e -> {
            s.resetDummySettings();
            plugin.savePlayerSettings(player);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.0f);
            Text.send(player, "<green>Dummy Bot settings reset to default.</green>");
            open();
        });

        setItem(51, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<green><bold>▶ Spawn & Practice on Dummy Bot!</bold></green>")
                .lore(
                        "<gray>Selects <white><bold>🎯 Dummy Bot</bold></white> and launches a",
                        "<gray>1v" + s.getBotCount() + " practice session immediately!",
                        "",
                        "<green><bold>» Click to spawn Dummy Bot now!</bold></green>"
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
            player.closeInventory();
            plugin.getFightManager().startFight(player, Tier.DUMMY);
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_DUMMY);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private org.bukkit.inventory.ItemStack toggleCard(Material mat, String title, boolean enabled, String... descLines) {
        String[] lore = new String[descLines.length + 2];
        System.arraycopy(descLines, 0, lore, 0, descLines.length);
        lore[descLines.length] = "";
        lore[descLines.length + 1] = "<yellow>» Click to toggle</yellow>";
        ItemBuilder b = ItemBuilder.of(mat)
                .name("<white><bold>" + title + ": " + boolTag(enabled) + "</bold></white>")
                .lore(lore)
                .flags(ItemFlag.HIDE_ATTRIBUTES);
        if (enabled) {
            b.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        return b.build();
    }

    private static Material getMoveIcon(BotSettings.DummyMovement m) {
        return switch (m) {
            case STAND_STILL -> Material.ARMOR_STAND;
            case WANDER -> Material.LEATHER_BOOTS;
            case STRAFE -> Material.FEATHER;
            case BUNNY_HOP -> Material.RABBIT_FOOT;
        };
    }

    private static String modeLine(BotSettings.DummyMovement current, BotSettings.DummyMovement option) {
        return (current == option ? " <green>▸ " : " <dark_gray>• <gray>") + option.getLabel()
                + (current == option ? " (Active)</green>" : "</gray>");
    }

    private static String totemModeLine(BotSettings.DummyTotemMode current, BotSettings.DummyTotemMode option) {
        return (current == option ? " <green>▸ " : " <dark_gray>• <gray>") + option.getLabel()
                + (current == option ? " (Active)</green>" : "</gray>");
    }

    private static String boolTag(boolean val) {
        return val ? "<green>ON</green>" : "<red>OFF</red>";
    }

    private void applyPreset(String name) {
        plugin.savePlayerSettings(player);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
        Text.send(player, "<green>Loaded Dummy Bot preset: <white><bold>" + name + "</bold></white><green>.");
        open();
    }

    private void saveAndRefresh() {
        plugin.savePlayerSettings(player);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.55f, 1.25f);
        open();
    }
}
