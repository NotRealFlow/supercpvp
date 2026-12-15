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
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemFlag;

public class TuningMenu extends Menu {

    private final UltimateCpvpPractice plugin;

    public TuningMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 6, "<gradient:#da70d6:#9932cc><bold>Custom Bot Studio & HUD</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        TierProfile baseCustom = plugin.getTierProfile(Tier.CUSTOM);

        setItem(4, ItemBuilder.of(Material.COMPARATOR)
                .name("<light_purple><bold>Standalone Custom Bot Studio</bold></light_purple>")
                .lore(
                        "<gray>Build your own <light_purple><bold>⚙ Custom Bot</bold></light_purple> without modifying",
                        "<gray>any standard difficulty tier (<green>Beginner</green>..<dark_red>Hacker</dark_red>)!",
                        "",
                        "<green>Left-Click:</green> Increase <dark_gray>|</dark_gray> <red>Right-Click:</red> Decrease <dark_gray>(Shift = Big Step)</dark_gray>",
                        "<aqua>Reset a Stat:</aqua> Click the <yellow>↺ Reset button below it</yellow>, or press <white>Q / F / Middle-Click</white>!"
                )
                .build());

        // ================= ROW 1 (Slots 10..14): THE 5 CUSTOM BOT AI DIALS =================
        // 1. Reaction Delay (Slot 10) + Reset Button (Slot 19)
        int defaultReaction = (baseCustom.getReactionMinMs() + baseCustom.getReactionMaxMs()) / 2;
        int curReaction = settings.getCustomReactionMs() != null ? settings.getCustomReactionMs() : defaultReaction;
        setItem(10, ItemBuilder.of(Material.CLOCK)
                .name("<yellow><bold>Reaction Delay: " + curReaction + "ms</bold></yellow>")
                .lore(
                        statusLine(settings.getCustomReactionMs() != null, defaultReaction + "ms"),
                        "<gray>Controls stimulus reaction latency before",
                        "<gray>breaking shields, dodging crystals & chasing.",
                        "",
                        "<green>Left-Click:</green> +25ms <dark_gray>(Shift: +100ms)",
                        "<red>Right-Click:</red> -25ms <dark_gray>(Shift: -100ms)",
                        "<aqua>Middle-Click / Press Q / F:</aqua> Reset to Default (" + defaultReaction + "ms)"
                )
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setCustomReactionMs(null);
            } else {
                int step = e.isShiftClick() ? 100 : 25;
                int next = clampInt(curReaction + (e.isRightClick() ? -step : step), 0, 1000);
                settings.setCustomReactionMs(next);
            }
            saveAndRefresh();
        });
        setResetDialButton(19, "Reaction Delay", settings.getCustomReactionMs() != null, defaultReaction + "ms", () -> {
            settings.setCustomReactionMs(null);
            saveAndRefresh();
        });

        // 2. Click Speed CPS (Slot 11) + Reset Button (Slot 20)
        int defaultCps = baseCustom.getCps();
        int curCps = settings.getCustomCps() != null ? settings.getCustomCps() : defaultCps;
        setItem(11, ItemBuilder.of(Material.BLAZE_ROD)
                .name("<gold><bold>Click Speed: " + curCps + " CPS</bold></gold>")
                .lore(
                        statusLine(settings.getCustomCps() != null, defaultCps + " CPS"),
                        "<gray>Limits maximum actions per second",
                        "<gray>for crystal breaks & melee pressure.",
                        "",
                        "<green>Left-Click:</green> +1 CPS <dark_gray>(Shift: +3)",
                        "<red>Right-Click:</red> -1 CPS <dark_gray>(Shift: -3)",
                        "<aqua>Middle-Click / Press Q / F:</aqua> Reset to Default (" + defaultCps + " CPS)"
                )
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setCustomCps(null);
            } else {
                int step = e.isShiftClick() ? 3 : 1;
                int next = clampInt(curCps + (e.isRightClick() ? -step : step), 1, 20);
                settings.setCustomCps(next);
            }
            saveAndRefresh();
        });
        setResetDialButton(20, "Click Speed", settings.getCustomCps() != null, defaultCps + " CPS", () -> {
            settings.setCustomCps(null);
            saveAndRefresh();
        });

        // 3. Aim Accuracy (Slot 12) + Reset Button (Slot 21)
        double defaultAcc = baseCustom.getAimAccuracy();
        double curAcc = settings.getCustomAccuracy() != null ? settings.getCustomAccuracy() : defaultAcc;
        int curAccPct = (int) Math.round(curAcc * 100.0);
        int defaultAccPct = (int) Math.round(defaultAcc * 100.0);
        setItem(12, ItemBuilder.of(Material.TARGET)
                .name("<red><bold>Aim Accuracy: " + curAccPct + "%</bold></red>")
                .lore(
                        statusLine(settings.getCustomAccuracy() != null, defaultAccPct + "%"),
                        "<gray>Controls head tracking precision and",
                        "<gray>human micro-drift amplitude.",
                        "",
                        "<green>Left-Click:</green> +5% <dark_gray>(Shift: +15%)",
                        "<red>Right-Click:</red> -5% <dark_gray>(Shift: -15%)",
                        "<aqua>Middle-Click / Press Q / F:</aqua> Reset to Default (" + defaultAccPct + "%)"
                )
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setCustomAccuracy(null);
            } else {
                double step = e.isShiftClick() ? 0.15 : 0.05;
                double next = Math.round(Math.max(0.10, Math.min(1.0, curAcc + (e.isRightClick() ? -step : step))) * 100.0) / 100.0;
                settings.setCustomAccuracy(next);
            }
            saveAndRefresh();
        });
        setResetDialButton(21, "Aim Accuracy", settings.getCustomAccuracy() != null, defaultAccPct + "%", () -> {
            settings.setCustomAccuracy(null);
            saveAndRefresh();
        });

        // 4. Crystal Interval (Slot 13) + Reset Button (Slot 22)
        int defaultCrystalTicks = baseCustom.getCrystalSpeedTicks();
        int curCrystalTicks = settings.getCustomCrystalSpeedTicks() != null
                ? settings.getCustomCrystalSpeedTicks() : defaultCrystalTicks;
        setItem(13, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<aqua><bold>Crystal Interval: " + curCrystalTicks + " ticks</bold></aqua>")
                .lore(
                        statusLine(settings.getCustomCrystalSpeedTicks() != null, defaultCrystalTicks + " ticks"),
                        "<gray>Ticks between crystal place/break cycles.",
                        "<dark_gray>(0 ticks = instant zero-tick detonations)",
                        "",
                        "<green>Left-Click:</green> +1 tick <dark_gray>(Shift: +3)",
                        "<red>Right-Click:</red> -1 tick <dark_gray>(Shift: -3)",
                        "<aqua>Middle-Click / Press Q / F:</aqua> Reset to Default (" + defaultCrystalTicks + " ticks)"
                )
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setCustomCrystalSpeedTicks(null);
            } else {
                int step = e.isShiftClick() ? 3 : 1;
                int next = clampInt(curCrystalTicks + (e.isRightClick() ? -step : step), 0, 40);
                settings.setCustomCrystalSpeedTicks(next);
            }
            saveAndRefresh();
        });
        setResetDialButton(22, "Crystal Interval", settings.getCustomCrystalSpeedTicks() != null, defaultCrystalTicks + " ticks", () -> {
            settings.setCustomCrystalSpeedTicks(null);
            saveAndRefresh();
        });

        // 5. Retotem Delay (Slot 14) + Reset Button (Slot 23)
        int defaultRetotem = (baseCustom.getRetotemMinTicks() + baseCustom.getRetotemMaxTicks()) / 2;
        int curRetotem = settings.getCustomRetotemDelayTicks() != null
                ? settings.getCustomRetotemDelayTicks() : defaultRetotem;
        setItem(14, ItemBuilder.of(Material.TOTEM_OF_UNDYING)
                .name("<gold><bold>Retotem Delay: " + curRetotem + " ticks</bold></gold>")
                .lore(
                        statusLine(settings.getCustomRetotemDelayTicks() != null, defaultRetotem + " ticks"),
                        "<gray>Ticks after popping before the Custom Bot",
                        "<gray>swaps a fresh totem into its offhand.",
                        "",
                        "<green>Left-Click:</green> +1 tick <dark_gray>(Shift: +3)",
                        "<red>Right-Click:</red> -1 tick <dark_gray>(Shift: -3)",
                        "<aqua>Middle-Click / Press Q / F:</aqua> Reset to Default (" + defaultRetotem + " ticks)"
                )
                .build(), e -> {
            if (isResetClick(e.getClick())) {
                settings.setCustomRetotemDelayTicks(null);
            } else {
                int step = e.isShiftClick() ? 3 : 1;
                int next = clampInt(curRetotem + (e.isRightClick() ? -step : step), 0, 40);
                settings.setCustomRetotemDelayTicks(next);
            }
            saveAndRefresh();
        });
        setResetDialButton(23, "Retotem Delay", settings.getCustomRetotemDelayTicks() != null, defaultRetotem + " ticks", () -> {
            settings.setCustomRetotemDelayTicks(null);
            saveAndRefresh();
        });

        // Slot 16 & 25: Select Custom Bot Tier Card
        boolean customSelected = (settings.getTier() == Tier.CUSTOM);
        ItemBuilder customBotCard = ItemBuilder.of(Material.COMMAND_BLOCK)
                .name((customSelected ? "<green><bold>★ " : "") + "<light_purple><bold>⚙ Custom Bot Mode</bold></light_purple>" + (customSelected ? "</bold></green>" : ""))
                .lore(
                        "<gray>Your Custom Bot is a standalone opponent!",
                        "<gray>Standard tiers (<green>Beginner</green>..<dark_red>Hacker</dark_red>) stay 100%",
                        "<gray>pure and unmodified when you fight them.",
                        "",
                        customSelected
                                ? "<green><bold>✔ ACTIVE OPPONENT: CUSTOM BOT</bold></green>"
                                : "<yellow>» Click to set active opponent to Custom Bot</yellow>"
                );
        if (customSelected) {
            customBotCard.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        setItem(16, customBotCard.build(), e -> {
            settings.setTier(Tier.CUSTOM);
            saveAndRefresh();
        });

        // ================= ROW 3 (Slots 28, 30, 32, 34): EXTRA MODULES, DUMMY STUDIO & COMBAT HUD =================
        boolean speedBoost = settings.isCustomSpeedBoost();
        ItemBuilder speedBuilder = ItemBuilder.of(speedBoost ? Material.SUGAR : Material.GUNPOWDER)
                .name("<aqua><bold>Custom Bot Speed Boost: " + (speedBoost ? "<green>ON</green>" : "<red>OFF</red>") + "</bold></aqua>")
                .lore(
                        "<gray>Gives your Custom Bot extra movement",
                        "<gray>speed and aggressive strafe acceleration.",
                        "",
                        "<yellow>» Click to toggle</yellow>"
                );
        if (speedBoost) speedBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        setItem(28, speedBuilder.build(), e -> {
            settings.setCustomSpeedBoost(!speedBoost);
            saveAndRefresh();
        });

        boolean noKb = settings.isCustomNoKnockback();
        ItemBuilder kbBuilder = ItemBuilder.of(noKb ? Material.ANVIL : Material.FEATHER)
                .name("<red><bold>Custom Bot Anti-Knockback: " + (noKb ? "<green>ON</green>" : "<red>OFF</red>") + "</bold></red>")
                .lore(
                        "<gray>Gives your Custom Bot Hacker-style velocity",
                        "<gray>reduction so it barely takes knockback.",
                        "",
                        "<yellow>» Click to toggle</yellow>"
                );
        if (noKb) kbBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        setItem(30, kbBuilder.build(), e -> {
            settings.setCustomNoKnockback(!noKb);
            saveAndRefresh();
        });

        boolean customDummy = settings.isCustomBotDummyMode();
        ItemBuilder dummyLinkBuilder = ItemBuilder.of(Material.ARMOR_STAND)
                .name("<white><bold>🎯 Dummy Bot Mode: " + (customDummy ? "<green>ON</green>" : "<red>OFF</red>") + "</bold></white>")
                .lore(
                        "<gray>Turn your <light_purple>Custom Bot</light_purple> into a passive Dummy,",
                        "<gray>or open the dedicated <white>Dummy Bot Studio</white>!",
                        "<gray>Movement: <aqua>" + settings.getDummyMovement().getLabel() + "</aqua> <dark_gray>|</dark_gray> <gray>Totems: <yellow>" + settings.getDummyTotemMode().getLabel() + "</yellow>",
                        "",
                        "<green>Left-Click:</green> Open Dummy Bot Studio",
                        "<yellow>Right-Click:</yellow> Toggle Dummy Mode on Custom Bot"
                );
        if (customDummy) dummyLinkBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        setItem(32, dummyLinkBuilder.build(), e -> {
            if (e.isRightClick()) {
                settings.setCustomBotDummyMode(!customDummy);
                saveAndRefresh();
            } else {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                new DummyMenu(plugin, player).open();
            }
        });

        boolean hudEnabled = settings.isEnableCombatHud();
        ItemBuilder hudBuilder = ItemBuilder.of(hudEnabled ? Material.SPYGLASS : Material.TINTED_GLASS)
                .name("<aqua><bold>Live Combat HUD: " + (hudEnabled ? "<green>ON</green>" : "<red>OFF</red>") + "</bold></aqua>")
                .lore(
                        "<gray>Shows a clean live ActionBar HUD during",
                        "<gray>duels with bot HP, totems left & match time.",
                        "",
                        "<yellow>» Click to toggle</yellow>"
                );
        if (hudEnabled) {
            hudBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        setItem(34, hudBuilder.build(), e -> {
            settings.setEnableCombatHud(!settings.isEnableCombatHud());
            saveAndRefresh();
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
                .name("<red><bold>↺ Reset All Custom Bot Dials</bold></red>")
                .lore(
                        "<gray>Resets all 5 Custom Bot AI dials, Speed Boost,",
                        "<gray>and Anti-KB back to Custom Bot defaults.",
                        "",
                        "<yellow>» Click to reset all Custom Bot settings</yellow>"
                )
                .build(), e -> {
            settings.resetCustomTuning();
            plugin.savePlayerSettings(player);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.0f);
            Text.send(player, "<green>Reset all Custom Bot tuning settings to default.</green>");
            open();
        });

        setItem(51, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<green><bold>▶ Fight Custom Bot Now!</bold></green>")
                .lore(
                        "<gray>Selects <light_purple>⚙ Custom Bot</light_purple> and immediately",
                        "<gray>starts a fight against your custom AI!",
                        "",
                        "<green><bold>» Click to duel your Custom Bot!</bold></green>"
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
            player.closeInventory();
            plugin.getFightManager().startFight(player, Tier.CUSTOM);
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_CUSTOM);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private void setResetDialButton(int slot, String statName, boolean isModified, String defaultVal, Runnable resetAction) {
        Material mat = isModified ? Material.ORANGE_DYE : Material.LIME_DYE;
        String title = isModified
                ? "<gold><bold>↺ Reset " + statName + " to Default</bold></gold>"
                : "<green><bold>✔ " + statName + ": Default (" + defaultVal + ")</bold></green>";
        setItem(slot, ItemBuilder.of(mat)
                .name(title)
                .lore(
                        "<gray>Default Value: <white>" + defaultVal + "</white>",
                        "",
                        isModified
                                ? "<yellow>» Click to reset " + statName + " to " + defaultVal + "!</yellow>"
                                : "<dark_gray>Already at default value.</dark_gray>"
                )
                .build(), e -> resetAction.run());
    }

    public static boolean isResetClick(ClickType click) {
        return click == ClickType.MIDDLE
                || click == ClickType.DROP
                || click == ClickType.CONTROL_DROP
                || click == ClickType.SWAP_OFFHAND
                || click == ClickType.DOUBLE_CLICK
                || click == ClickType.CREATIVE;
    }

    private String statusLine(boolean overridden, String defaultLabel) {
        return overridden
                ? "<gold>Status: CUSTOM TUNED</gold> <dark_gray>(Default: " + defaultLabel + ")</dark_gray>"
                : "<green>Status: DEFAULT (" + defaultLabel + ")</green>";
    }

    private int clampInt(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    private void saveAndRefresh() {
        plugin.savePlayerSettings(player);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.3f);
        open();
    }
}
