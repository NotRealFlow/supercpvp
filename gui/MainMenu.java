package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.command.CpvpCommand;
import com.ultimatecpvp.stats.PlayerProfile;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.SkullMeta;

public class MainMenu extends Menu {

    private final UltimateCpvpPractice plugin;

    public MainMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 5, "<gradient:#ff4500:#ff8c00><bold>Super CPVP Practice</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        PlayerProfile profile = plugin.getPlayerProfile(player);
        Tier selectedTier = settings.getTier();
        TierProfile tierProfile = plugin.getEffectiveTierProfile(selectedTier, settings);

        int elo = profile.getElo(selectedTier);
        int wins = profile.getWins(selectedTier);
        int losses = profile.getLosses(selectedTier);
        String totemLabel = settings.isInfiniteTotems() ? "Infinite" : String.valueOf(settings.getTotemsCount());
        int botCount = settings.getBotCount();
        boolean ranked = (botCount == 1 && selectedTier.isRanked());

        // Slot 4: Player Summary Badge
        setItem(4, ItemBuilder.of(Material.PLAYER_HEAD)
                .name("<gold><bold>" + player.getName() + "</bold></gold> <dark_gray>•</dark_gray> <gray>Fighter Card</gray>")
                .lore(
                        "<gray>Selected Tier: " + selectedTier.getFormattedName() + " <dark_gray>(" + tierProfile.getBotRating() + " Rating)</dark_gray>",
                        "<gray>Fight Mode: <gold><bold>1v" + botCount + "</bold></gold>",
                        "<gray>Tier ELO: <yellow>" + elo + "</yellow> <dark_gray>(" + wins + "W / " + losses + "L)</dark_gray>",
                        "<gray>Win Streak: <green>" + profile.getCurrentStreak() + "</green> <dark_gray>(Best: " + profile.getBestStreak() + ")</dark_gray>",
                        "<gray>Queue Mode: " + (ranked ? "<green>Ranked Eligible" : "<gold>Custom / Unranked") + "</green>",
                        "",
                        "<yellow>Click to inspect full stats & streaks!</yellow>"
                )
                .custom(meta -> {
                    if (meta instanceof SkullMeta skull) {
                        skull.setOwningPlayer(player);
                    }
                })
                .build(), e -> {
            clickSound();
            new MyStatsMenu(plugin, player).open();
        });

        // ================= ROW 1 (Slots 11, 13, 15): PRIMARY PLAY MODES =================
        // Slot 11: Select Bot Tier
        setItem(11, ItemBuilder.of(getTierIcon(selectedTier))
                .name("<gold><bold>Bot Difficulty Tier</bold></gold>")
                .lore(
                        "<gray>Current: " + selectedTier.getFormattedName(),
                        "<gray>Bot Rating: <yellow>" + tierProfile.getBotRating() + "</yellow>",
                        "<dark_gray>" + tierProfile.getDescription(),
                        "",
                        "<gray>Includes <green>Beginner</green>..<red>Competitive</red>,",
                        "<gray><dark_red><bold>⚡ HACKER</bold></dark_red>, <light_purple><bold>⚙ Custom Bot</bold></light_purple> & <white><bold>🎯 Dummy Bot</bold></white>!",
                        "",
                        "<yellow>» Left-Click to switch bot difficulty!</yellow>",
                        "<green>» Right-Click to duel current tier now!</green>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            if (e.isRightClick() || e.isShiftClick()) {
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                player.closeInventory();
                plugin.getFightManager().startFight(player, null);
            } else {
                clickSound();
                new TierMenu(plugin, player).open();
            }
        });

        // Slot 13: Start Fight
        setItem(13, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<green><bold>▶ START 1v" + botCount + " DUEL</bold></green>")
                .lore(
                        "<gray>Opponent: <yellow>" + botCount + "x</yellow> " + selectedTier.getFormattedName(),
                        "<gray>Mode: " + (ranked ? "<green>Ranked (Affects ELO)" : "<gold>Unranked (" + (botCount > 1 ? "1v" + botCount : selectedTier.getDisplayName()) + ")"),
                        "<gray>Armor: <aqua>" + settings.getArmorTier().name() + "</aqua> <dark_gray>|</dark_gray> <gray>Sword: <aqua>" + settings.getSwordTier().name() + " S" + settings.getSwordSharpness(),
                        "<gray>Totems: <yellow>" + totemLabel + "</yellow> <dark_gray>|</dark_gray> <gray>Potions: " + boolTag(settings.isEnablePotions()),
                        "",
                        "<green><bold>» Click to start fighting right now!</bold></green>"
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
            player.closeInventory();
            plugin.getFightManager().startFight(player, null);
        });

        // Slot 15: Dummy Bot Studio
        setItem(15, ItemBuilder.of(Material.ARMOR_STAND)
                .name("<white><bold>🎯 Dummy Bot Studio</bold></white>")
                .lore(
                        "<gray>Configure a customizable passive <white>Dummy Bot</white>!",
                        "<gray>Movement: <aqua>" + settings.getDummyMovement().getLabel() + "</aqua>",
                        "<gray>Totems: <yellow>" + settings.getDummyTotemMode().getLabel() + "</yellow> <dark_gray>(" + settings.getDummyRetotemTicks() + "t)</dark_gray>",
                        "<gray>Supports <aqua>/refill</aqua> during fights!",
                        "",
                        "<yellow>» Left-Click to configure Dummy Bot</yellow>",
                        "<green>» Right-Click to spawn Dummy Bot now!</green>"
                )
                .build(), e -> {
            if (e.isRightClick() || e.isShiftClick()) {
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                player.closeInventory();
                plugin.getFightManager().startFight(player, Tier.DUMMY);
            } else {
                clickSound();
                new DummyMenu(plugin, player).open();
            }
        });

        // ================= ROW 2 (Slots 19, 21, 23, 25): CUSTOMIZATION & STUDIOS =================
        // Slot 19: 1vX Multi-Bot Mode
        setItem(19, ItemBuilder.of(Material.WITHER_SKELETON_SKULL, Math.max(1, botCount))
                .name("<gold><bold>⚔ 1vX Multi-Bot Mode (1v" + botCount + ")</bold></gold>")
                .lore(
                        "<gray>Fight <yellow>1 to 5 bots simultaneously</yellow>!",
                        "<gray>Practice 1v2, 1v3, 1v4 & 1v5 outplays",
                        "<gray>against coordinated multi-bot squads.",
                        "",
                        "<gray>Current Count: <gold><bold>1v" + botCount + "</bold></gold>",
                        "",
                        "<yellow>» Click to configure 1vX Multi-Bot fights!</yellow>"
                )
                .build(), e -> {
            clickSound();
            new MultiBotMenu(plugin, player).open();
        });

        // Slot 21: Custom Bot Studio & HUD
        setItem(21, ItemBuilder.of(Material.REPEATER)
                .name("<light_purple><bold>⚙ Custom Bot Studio & HUD</bold></light_purple>")
                .lore(
                        "<gray>Build your own standalone <light_purple>⚙ Custom Bot</light_purple>!",
                        "<gray>Tune reaction ms, CPS, aim, crystal speed,",
                        "<gray>retotem delay, Speed Boost & Anti-KB",
                        "<gray>without modifying standard tiers!",
                        "<gray>Supports <aqua>/refill</aqua> during Custom Bot fights!",
                        "",
                        "<gray>Live Combat HUD: " + (settings.isEnableCombatHud() ? "<green>ON" : "<red>OFF"),
                        "",
                        "<yellow>» Click to open Custom Bot Studio!</yellow>"
                )
                .build(), e -> {
            clickSound();
            new TuningMenu(plugin, player).open();
        });

        // Slot 23: Loadout & Presets
        setItem(23, ItemBuilder.of(Material.TOTEM_OF_UNDYING)
                .name("<aqua><bold>Bot Loadout & Presets</bold></aqua>")
                .lore(
                        "<gray>Totems: <yellow>" + totemLabel + "</yellow> <dark_gray>|</dark_gray> <gray>Gear: <aqua>" + settings.getArmorTier().name() + "</aqua>",
                        "<gray>Crystals: " + boolTag(settings.isEnableCrystals()) + " <dark_gray>|</dark_gray> <gray>Anchors: " + boolTag(settings.isEnableAnchors()),
                        "<gray>Pearls: " + boolTag(settings.isEnablePearls()) + " <dark_gray>|</dark_gray> <gray>Gapples: " + boolTag(settings.isEnableGapples()),
                        "<gray>Potions: " + boolTag(settings.isEnablePotions()) + " <dark_gray>|</dark_gray> <gray>Mirror Kit: " + boolTag(settings.isMirrorKitToPlayer()),
                        "",
                        "<yellow>» Click to edit gear or load 1-click presets!</yellow>"
                )
                .build(), e -> {
            clickSound();
            new LoadoutMenu(plugin, player).open();
        });

        // Slot 25: Kit & Inventory Editor GUI
        setItem(25, ItemBuilder.of(Material.ENDER_CHEST)
                .name("<yellow><bold>Personal Kit & Inventory Editor</bold></yellow>")
                .lore(
                        "<gray>Opens the interactive <gold>CPVP Kit Studio GUI</gold>!",
                        "<gray>Edit your full 36-slot inventory, hotbar & offhand:",
                        " <dark_gray>•</dark_gray> <white>Crystals, Pearls, Totems, Obsidian</white>",
                        " <dark_gray>•</dark_gray> <white>Respawn Anchors & Glowstone</white>",
                        " <dark_gray>•</dark_gray> <white>Normal & Enchanted Golden Apples</white>",
                        " <dark_gray>•</dark_gray> <white>Iron, Diamond & Netherite Swords</white>",
                        " <dark_gray>•</dark_gray> <aqua>Diamond & Netherite Armor Enchants!</aqua>",
                        "",
                        "<yellow>» Click to open Kit & Inventory GUI!</yellow>"
                )
                .build(), e -> {
            clickSound();
            plugin.getKitEditorSession().startEditing(player);
        });

        // ================= ROW 3 (Slots 28, 30, 32, 34): DRILLS, FFA, ENCHANTS & STATS =================
        // Slot 28: Practice Drills
        int countdown = plugin.getConfig().getInt("drills.countdown-seconds", 3);
        setItem(28, ItemBuilder.of(Material.RESPAWN_ANCHOR)
                .name("<gold><bold>Practice Drills (7 Customizable Modes)</bold></gold>")
                .lore(
                        "<gray>Focused micro-skill training arenas:",
                        " <dark_gray>•</dark_gray> <red>Crystal Speed</red> <dark_gray>&</dark_gray> <aqua>Hit-Crystal Combo</aqua>",
                        " <dark_gray>•</dark_gray> <gold>Anchor Trainer</gold> <dark_gray>&</dark_gray> <dark_purple>Hole Fight</dark_purple>",
                        " <dark_gray>•</dark_gray> <light_purple>Pearl & Dodge</light_purple> <dark_gray>&</dark_gray> <green>Double-Hand</green>",
                        " <dark_gray>•</dark_gray> <yellow>Totem Swap</yellow> <dark_gray>(" + settings.getDrillTotemRounds() + " Swaps)</dark_gray>",
                        "<gray>Speed: <aqua>" + settings.getDrillIntensity().getLabel() + "</aqua> <dark_gray>|</dark_gray> <gray>Timer: <aqua>" + countdown + "s</aqua>",
                        "",
                        "<yellow>» Click to pick or customize drills!</yellow>"
                )
                .build(), e -> {
            clickSound();
            new DrillMenu(plugin, player).open();
        });

        // Slot 30: Free-For-All (FFA) & Sandbox Mode
        int ffaCountdown = plugin.getConfig().getInt("ffa.countdown-seconds", 3);
        setItem(30, ItemBuilder.of(Material.BEACON)
                .name("<gradient:#00ff87:#60efff><bold>▶ FREE-FOR-ALL (FFA) SANDBOX</bold></gradient>")
                .lore(
                        "<gray>Test out your custom kit & CPVP skills freely",
                        "<gray>without a bot! Fight other FFA players or",
                        "<gray>practice crystals, anchors, and pearl movement.",
                        "",
                        "<gray>Pre-start Timer: <aqua>" + ffaCountdown + "s</aqua> <dark_gray>(Pre-placing locked)</dark_gray>",
                        "<gray>Instant Refills: <aqua>/refill</aqua> anytime in FFA!",
                        "<gray>Arena Reset: <green>All blocks & inventory restore on exit</green>",
                        "",
                        "<green><bold>» Click to enter FFA Sandbox!</bold></green>"
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.25f);
            player.closeInventory();
            plugin.getFfaManager().startFfa(player);
        });

        // Slot 32: Direct 1-Click Armor Enchant Studio
        setItem(32, ItemBuilder.of(Material.ENCHANTING_TABLE)
                .name("<light_purple><bold>✦ Armor Enchant Studio</bold></light_purple>")
                .lore(
                        "<gray>Direct 1-click access to armor enchants:",
                        " <dark_gray>•</dark_gray> <aqua>Diamond</aqua> <dark_gray>/</dark_gray> <dark_purple>Netherite</dark_purple> <gray>toggle</gray>",
                        " <dark_gray>•</dark_gray> <gray>Protection IV vs <gold>Blast Protection IV</gold> per piece</gray>",
                        " <dark_gray>•</dark_gray> <gray>Swift Sneak III, Feather Falling IV, Thorns & more</gray>",
                        "",
                        "<yellow>» Click to open Armor Enchant Studio!</yellow>"
                )
                .build(), e -> {
            clickSound();
            new ArmorEnchantMenu(plugin, player, false).open();
        });

        // Slot 34: My Stats
        setItem(34, ItemBuilder.of(Material.NETHERITE_SWORD)
                .name("<green><bold>My Stats & ELO History</bold></green>")
                .lore(
                        "<gray>Check your ELO rating & W/L across all tiers,",
                        "<gray>win streaks, and drill Personal Bests.",
                        "",
                        "<gray>Tip: You can quick-launch tiers & drills inside!",
                        "",
                        "<yellow>» Click to view your profile!</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            clickSound();
            new MyStatsMenu(plugin, player).open();
        });

        // ================= ROW 4 (Slots 38, 40, 42): UTILITY BAR =================
        // Slot 38: Global Reset to Flagship Settings
        setItem(38, ItemBuilder.of(Material.TNT)
                .name("<red><bold>↺ Global Reset (Flagship Settings)</bold></red>")
                .lore(
                        "<gray>Resets <white><bold>EVERYTHING</bold></white> back to flagship defaults:",
                        " <dark_gray>•</dark_gray> <gray>Bot Tier, 1v1 Mode & Standard Meta Loadout</gray>",
                        " <dark_gray>•</dark_gray> <gray>Diamond/Netherite Armor Enchants</gray>",
                        " <dark_gray>•</dark_gray> <gray>Personal Kit & Inventory Layout</gray>",
                        " <dark_gray>•</dark_gray> <gray>Custom Bot Studio & Drill Customizations</gray>",
                        "",
                        "<yellow>» Click to open Global Reset confirmation!</yellow>"
                )
                .build(), e -> {
            clickSound();
            new ConfirmResetMenu(plugin, player).open();
        });

        // Slot 40: Close
        setItem(40, ItemBuilder.of(Material.BARRIER)
                .name("<red><bold>✖ Close Menu</bold></red>")
                .lore("<gray>Exit the CPVP Practice hub.")
                .build(), e -> {
            clickSound();
            player.closeInventory();
        });

        // Slot 42: Commands & Quick Guide
        setItem(42, ItemBuilder.of(Material.BOOK)
                .name("<aqua><bold>Commands & Quick Guide</bold></aqua>")
                .lore(
                        "<gray>Prints clickable menu shortcuts & commands in chat:",
                        " <dark_gray>•</dark_gray> <white>/cpvp tiers|loadout|custom|dummy|enchants</white>",
                        " <dark_gray>•</dark_gray> <white>/cpvp fight [tier] [count]</white> <dark_gray>&</dark_gray> <white>/cpvp 1vx</white>",
                        " <dark_gray>•</dark_gray> <white>/refill</white> <dark_gray>(FFA / Dummy / Custom fights)</dark_gray>",
                        " <dark_gray>•</dark_gray> <white>/cpvp drill [name|settings]</white> <dark_gray>&</dark_gray> <white>/cpvp kit</white>",
                        "",
                        "<yellow>» Click to print clickable guide in chat!</yellow>"
                )
                .build(), e -> {
            clickSound();
            player.closeInventory();
            CpvpCommand.sendHelp(player);
        });

        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private Material getTierIcon(Tier tier) {
        return switch (tier) {
            case BEGINNER -> Material.WOODEN_SWORD;
            case NOVICE -> Material.STONE_SWORD;
            case INTERMEDIATE -> Material.IRON_SWORD;
            case ADVANCED -> Material.DIAMOND_SWORD;
            case EXPERT -> Material.NETHERITE_SWORD;
            case COMPETITIVE -> Material.DRAGON_HEAD;
            case HACKER -> Material.CRYING_OBSIDIAN;
            case CUSTOM -> Material.COMPARATOR;
            case DUMMY -> Material.ARMOR_STAND;
        };
    }

    private String boolTag(boolean val) {
        return val ? "<green>ON</green>" : "<red>OFF</red>";
    }

    private void clickSound() {
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
    }
}
