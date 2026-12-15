package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.stats.PlayerProfile;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;

import java.util.ArrayList;
import java.util.List;

public class TierMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private static final int[] STANDARD_TIER_SLOTS = {10, 11, 12, 13, 14, 15, 16};

    public TierMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 5, "<gradient:#ffaa00:#ff4500><bold>Select Bot Difficulty Tier</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        PlayerProfile profile = plugin.getPlayerProfile(player);
        Tier selected = settings.getTier();

        setItem(4, ItemBuilder.of(Material.COMPASS)
                .name("<gold><bold>Difficulty Selection Guide</bold></gold>")
                .lore(
                        "<gray>Current Tier: " + selected.getFormattedName()
                                + " <dark_gray>|</dark_gray> <gray>Mode: <gold>1v" + settings.getBotCount() + "</gold>",
                        "<gray>Left-Click a tier to select it.",
                        "<green>Right-Click or Shift-Click to select & duel immediately!"
                )
                .build());

        // Row 1 (Slots 10..16): The 7 Ranked Tiers (Beginner -> Competitive -> Hacker)
        Tier[] standardTiers = {
                Tier.BEGINNER, Tier.NOVICE, Tier.INTERMEDIATE,
                Tier.ADVANCED, Tier.EXPERT, Tier.COMPETITIVE, Tier.HACKER
        };
        for (int i = 0; i < standardTiers.length; i++) {
            Tier tier = standardTiers[i];
            TierProfile tp = plugin.getTierProfile(tier);
            boolean isSelected = (tier == selected);

            int elo = profile.getElo(tier);
            int wins = profile.getWins(tier);
            int losses = profile.getLosses(tier);

            List<String> lore = new ArrayList<>();
            lore.add("<dark_gray>" + tp.getDescription());
            lore.add("");
            lore.add("<gray>Bot Rating: <yellow>" + tp.getBotRating() + "</yellow> <dark_gray>|</dark_gray> <gray>Your ELO: <aqua>" + elo + "</aqua>");
            lore.add("<gray>Record vs Tier: <green>" + wins + "W</green> <dark_gray>/</dark_gray> <red>" + losses + "L</red>");
            lore.add("");
            lore.add("<gold><bold>Combat Profile:</bold></gold>");
            lore.add(" <dark_gray>•</dark_gray> <gray>Reaction Delay: <white>" + tp.getReactionMinMs() + "-" + tp.getReactionMaxMs() + "ms</white>");
            lore.add(" <dark_gray>•</dark_gray> <gray>Click Speed: <white>" + tp.getCps() + " CPS</white> <dark_gray>|</dark_gray> <gray>Aim: <white>" + (int) Math.round(tp.getAimAccuracy() * 100) + "%</white>");
            lore.add(" <dark_gray>•</dark_gray> <gray>Crystal Pace: <white>" + tp.getCrystalSpeedTicks() + "t</white> <dark_gray>|</dark_gray> <gray>Retotem: <white>" + tp.getRetotemMinTicks() + "-" + tp.getRetotemMaxTicks() + "t</white>");
            lore.add(" <dark_gray>•</dark_gray> <gray>Anchors: " + boolTag(tp.isUseAnchors()) + " <dark_gray>|</dark_gray> <gray>Pearls: " + boolTag(tp.isUsePearls()));
            lore.add(" <dark_gray>•</dark_gray> <gray>Behavior: <white>" + getPlaystyleNote(tier) + "</white>");
            lore.add("");
            if (isSelected) {
                lore.add("<green><bold>✔ CURRENTLY SELECTED</bold></green>");
            } else {
                lore.add("<yellow>» Left-Click to select</yellow>");
            }
            lore.add("<aqua>» Right / Shift-Click to fight now!</aqua>");

            ItemBuilder builder = ItemBuilder.of(getTierMaterial(tier))
                    .name((isSelected ? "<green><bold>★ </bold></green>" : "") + tier.getFormattedName() + " <dark_gray>(" + tp.getBotRating() + ")</dark_gray>")
                    .lore(lore)
                    .flags(ItemFlag.HIDE_ATTRIBUTES);

            if (isSelected) {
                builder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
            }

            setItem(STANDARD_TIER_SLOTS[i], builder.build(), e -> {
                settings.setTier(tier);
                plugin.savePlayerSettings(player);
                if (e.isRightClick() || e.isShiftClick()) {
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                    player.closeInventory();
                    plugin.getFightManager().startFight(player, tier);
                } else {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f);
                    Text.send(player, "<gray>Bot difficulty set to " + tier.getFormattedName() + "<gray>.");
                    open();
                }
            });
        }

        // Row 2: Custom Bot Card (Slot 20), Dummy Bot Card (Slot 22) & 1vX Multi-Bot Selector (Slot 24)
        TierProfile customTp = plugin.getEffectiveTierProfile(Tier.CUSTOM, settings);
        boolean customSelected = (selected == Tier.CUSTOM);
        ItemBuilder customBuilder = ItemBuilder.of(Material.COMPARATOR)
                .name((customSelected ? "<green><bold>★ </bold></green>" : "") + Tier.CUSTOM.getFormattedName() + " <dark_gray>(Standalone AI)</dark_gray>")
                .lore(
                        "<gray>Fight your own custom-designed bot!",
                        "<gray>Does not modify any standard tier.",
                        "",
                        "<gold><bold>Current Custom Bot Stats:</bold></gold>",
                        " <dark_gray>•</dark_gray> <gray>Reaction: <white>" + customTp.getReactionMinMs() + "ms</white> <dark_gray>|</dark_gray> <gray>CPS: <white>" + customTp.getCps() + "</white>",
                        " <dark_gray>•</dark_gray> <gray>Aim: <white>" + (int) Math.round(customTp.getAimAccuracy() * 100) + "%</white> <dark_gray>|</dark_gray> <gray>Crystal: <white>" + customTp.getCrystalSpeedTicks() + "t</white>",
                        " <dark_gray>•</dark_gray> <gray>Retotem: <white>" + customTp.getRetotemMinTicks() + "t</white> <dark_gray>|</dark_gray> <gray>Dummy Mode: <white>"
                                + (settings.isCustomBotDummyMode() ? "ON" : "Off") + "</white>",
                        "",
                        customSelected ? "<green><bold>✔ CURRENTLY SELECTED</bold></green>" : "<yellow>» Left-Click to select Custom Bot</yellow>",
                        "<light_purple>» Press Q / Middle-Click to open Custom Bot Studio</light_purple>",
                        "<aqua>» Right / Shift-Click to fight Custom Bot now!</aqua>"
                );
        if (customSelected) {
            customBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        setItem(20, customBuilder.build(), e -> {
            if (TuningMenu.isResetClick(e.getClick())) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                new TuningMenu(plugin, player).open();
                return;
            }
            settings.setTier(Tier.CUSTOM);
            plugin.savePlayerSettings(player);
            if (e.isRightClick() || e.isShiftClick()) {
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                player.closeInventory();
                plugin.getFightManager().startFight(player, Tier.CUSTOM);
            } else {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f);
                Text.send(player, "<gray>Bot opponent set to " + Tier.CUSTOM.getFormattedName() + "<gray>.");
                open();
            }
        });

        boolean dummySelected = (selected == Tier.DUMMY);
        ItemBuilder dummyBuilder = ItemBuilder.of(Material.ARMOR_STAND)
                .name((dummySelected ? "<green><bold>★ </bold></green>" : "") + Tier.DUMMY.getFormattedName() + " <dark_gray>(Practice Target)</dark_gray>")
                .lore(
                        "<gray>Passive customizable practice target!",
                        "<gray>Stand still, wander mindlessly, strafe or",
                        "<gray>bunny-hop with custom totem & retotem speed.",
                        "",
                        "<gold><bold>Current Dummy Settings:</bold></gold>",
                        " <dark_gray>•</dark_gray> <gray>Movement: <aqua>" + settings.getDummyMovement().getLabel() + "</aqua>",
                        " <dark_gray>•</dark_gray> <gray>Totems: <yellow>" + settings.getDummyTotemMode().getLabel() + "</yellow> <dark_gray>(" + settings.getDummyRetotemTicks() + "t)</dark_gray>",
                        " <dark_gray>•</dark_gray> <gray>Hole: " + boolTag(settings.isDummySpawnInHole()) + " <dark_gray>|</dark_gray> <gray>Anti-KB: " + boolTag(settings.isDummyNoKnockback()),
                        "",
                        dummySelected ? "<green><bold>✔ CURRENTLY SELECTED</bold></green>" : "<yellow>» Left-Click to select Dummy Bot</yellow>",
                        "<white>» Press Q / Middle-Click to open Dummy Bot Studio</white>",
                        "<aqua>» Right / Shift-Click to spawn Dummy Bot now!</aqua>"
                );
        if (dummySelected) {
            dummyBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        setItem(22, dummyBuilder.build(), e -> {
            if (TuningMenu.isResetClick(e.getClick())) {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                new DummyMenu(plugin, player).open();
                return;
            }
            settings.setTier(Tier.DUMMY);
            plugin.savePlayerSettings(player);
            if (e.isRightClick() || e.isShiftClick()) {
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                player.closeInventory();
                plugin.getFightManager().startFight(player, Tier.DUMMY);
            } else {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f);
                Text.send(player, "<gray>Bot opponent set to " + Tier.DUMMY.getFormattedName() + "<gray>.");
                open();
            }
        });

        setItem(24, ItemBuilder.of(Material.WITHER_SKELETON_SKULL, Math.max(1, settings.getBotCount()))
                .name("<gold><bold>⚔ 1vX Multi-Bot Mode: 1v" + settings.getBotCount() + "</bold></gold>")
                .lore(
                        "<gray>Fight 1 to 5 bots at the same time!",
                        "<gray>Current Count: <yellow>" + settings.getBotCount() + " Bot" + (settings.getBotCount() == 1 ? "" : "s") + "</yellow>",
                        "",
                        "<green>Left-Click:</green> Open 1vX Multi-Bot Menu",
                        "<yellow>Right-Click:</yellow> Cycle 1v1 -> 1v5"
                )
                .build(), e -> {
            if (e.isRightClick()) {
                int next = (settings.getBotCount() % 5) + 1;
                settings.setBotCount(next);
                plugin.savePlayerSettings(player);
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.35f);
                open();
            } else {
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                new MultiBotMenu(plugin, player).open();
            }
        });

        // Bottom Controls
        setItem(39, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to Main Menu</bold></yellow>")
                .lore("<gray>Return to the hub.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new MainMenu(plugin, player).open();
        });

        setItem(41, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<green><bold>▶ Start 1v" + settings.getBotCount() + " (" + selected.getDisplayName() + ")</bold></green>")
                .lore("<gray>Launch a duel with the selected tier.")
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
            player.closeInventory();
            plugin.getFightManager().startFight(player, null);
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_TIERS);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private String getPlaystyleNote(Tier tier) {
        return switch (tier) {
            case BEGINNER -> "Learning basics, rare fumbles & pauses";
            case NOVICE -> "Shield breaking & melee pressure";
            case INTERMEDIATE -> "Uses Swiftness/Strength II & anchors";
            case ADVANCED -> "S-tap spacing, foot crystals & pearls";
            case EXPERT -> "I-frame timing, fast retotem & surrounds";
            case COMPETITIVE -> "Relentless pearls, chains & box defense";
            case HACKER -> "Auto-totem, 0t crystal aura, speed, no-KB & killaura";
            case CUSTOM -> "Powered by your Custom Bot Studio settings";
            case DUMMY -> "Passive target: Stand Still, Wander, Strafe or Bunny-Hop";
        };
    }

    private Material getTierMaterial(Tier tier) {
        return switch (tier) {
            case BEGINNER -> Material.LIME_CONCRETE;
            case NOVICE -> Material.YELLOW_CONCRETE;
            case INTERMEDIATE -> Material.ORANGE_CONCRETE;
            case ADVANCED -> Material.LIGHT_BLUE_CONCRETE;
            case EXPERT -> Material.PURPLE_CONCRETE;
            case COMPETITIVE -> Material.RED_CONCRETE;
            case HACKER -> Material.CRYING_OBSIDIAN;
            case CUSTOM -> Material.COMPARATOR;
            case DUMMY -> Material.ARMOR_STAND;
        };
    }

    private String boolTag(boolean b) {
        return b ? "<green>Yes</green>" : "<red>No</red>";
    }
}
