package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.stats.PlayerProfile;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.SkullMeta;

public class MyStatsMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private static final int[] TIER_SLOTS = {10, 11, 12, 13, 14, 15, 16};
    private static final int[] DRILL_SLOTS = {28, 29, 30, 31, 32, 33, 34};

    public MyStatsMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 5, "<gradient:#55ff55:#00aa00><bold>My Stats & ELO History</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        PlayerProfile profile = plugin.getPlayerProfile(player);
        BotSettings settings = plugin.getPlayerSettings(player);
        Tier selectedTier = settings.getTier();

        int totalWins = 0;
        int totalLosses = 0;
        for (Tier t : Tier.values()) {
            totalWins += profile.getWins(t);
            totalLosses += profile.getLosses(t);
        }
        int totalFights = totalWins + totalLosses;
        double overallWinRate = totalFights > 0 ? (totalWins * 100.0 / totalFights) : 0.0;

        // Slot 4: Profile Overview Head
        setItem(4, ItemBuilder.of(Material.PLAYER_HEAD)
                .name("<gold><bold>" + player.getName() + "</bold></gold> <dark_gray>•</dark_gray> <gray>Career Overview</gray>")
                .lore(
                        "<gray>Selected Tier: " + selectedTier.getFormattedName(),
                        "<gray>Total Record: <green>" + totalWins + "W</green> <dark_gray>/</dark_gray> <red>" + totalLosses + "L</red> <dark_gray>(" + String.format("%.1f%%", overallWinRate) + ")</dark_gray>",
                        "<gray>Current Win Streak: <green><bold>" + profile.getCurrentStreak() + "</bold></green>",
                        "<gray>Best Win Streak: <gold><bold>" + profile.getBestStreak() + "</bold></gold>"
                )
                .custom(meta -> {
                    if (meta instanceof SkullMeta skull) {
                        skull.setOwningPlayer(player);
                    }
                })
                .build());

        // Row 1: Tier ELO Cards (Clickable to select or duel)
        Tier[] tiers = {
                Tier.BEGINNER, Tier.NOVICE, Tier.INTERMEDIATE,
                Tier.ADVANCED, Tier.EXPERT, Tier.COMPETITIVE, Tier.HACKER
        };
        for (int i = 0; i < tiers.length && i < TIER_SLOTS.length; i++) {
            Tier tier = tiers[i];
            TierProfile tp = plugin.getTierProfile(tier);
            int elo = profile.getElo(tier);
            int wins = profile.getWins(tier);
            int losses = profile.getLosses(tier);
            int fights = wins + losses;
            double wr = fights > 0 ? (wins * 100.0 / fights) : 0.0;
            boolean active = (tier == selectedTier);

            ItemBuilder builder = ItemBuilder.of(getTierMedal(tier))
                    .name((active ? "<green><bold>★ " : "") + tier.getFormattedName() + (active ? "</bold></green>" : ""))
                    .lore(
                            "<gray>Bot Rating: <yellow>" + tp.getBotRating() + "</yellow>",
                            "<gray>Your ELO: <aqua><bold>" + elo + "</bold></aqua>",
                            "<gray>Record: <green>" + wins + "W</green> <dark_gray>/</dark_gray> <red>" + losses + "L</red> <dark_gray>(" + String.format("%.1f%%", wr) + ")</dark_gray>",
                            "",
                            active ? "<green>✔ Active Tier</green>" : "<yellow>» Left-Click to select tier</yellow>",
                            "<aqua>» Right / Shift-Click to fight now!</aqua>"
                    )
                    .flags(ItemFlag.HIDE_ATTRIBUTES);

            if (active) {
                builder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
            }

            setItem(TIER_SLOTS[i], builder.build(), e -> {
                settings.setTier(tier);
                plugin.savePlayerSettings(player);
                if (e.isRightClick() || e.isShiftClick()) {
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                    player.closeInventory();
                    plugin.getFightManager().startFight(player, null);
                } else {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f);
                    Text.send(player, "<gray>Active bot difficulty set to " + tier.getFormattedName() + "<gray>.");
                    open();
                }
            });
        }

        // Row 3: Drill Personal Bests (Clickable to launch drill)
        DrillType[] drills = DrillType.values();
        for (int i = 0; i < drills.length && i < DRILL_SLOTS.length; i++) {
            DrillType type = drills[i];
            double pb = plugin.getStatsRepository().getDrillHighScore(player.getUniqueId(), type);

            setItem(DRILL_SLOTS[i], ItemBuilder.of(DrillMenu.getDrillIcon(type))
                    .name("<aqua><bold>" + type.getTitle() + " PB</bold></aqua>")
                    .lore(
                            "<gray>Personal Best: " + DrillMenu.formatPersonalBest(type, pb),
                            "<dark_gray>" + type.getDescription(),
                            "",
                            "<green>» Click to start this drill!</green>"
                    )
                    .flags(ItemFlag.HIDE_ATTRIBUTES)
                    .build(), e -> {
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.3f);
                player.closeInventory();
                plugin.getDrillManager().startDrill(player, type);
            });
        }

        // Slot 40: Back
        setItem(40, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to Main Menu</bold></yellow>")
                .lore("<gray>Return to the hub.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new MainMenu(plugin, player).open();
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_NONE);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private Material getTierMedal(Tier tier) {
        return switch (tier) {
            case BEGINNER -> Material.COAL;
            case NOVICE -> Material.COPPER_INGOT;
            case INTERMEDIATE -> Material.IRON_INGOT;
            case ADVANCED -> Material.GOLD_INGOT;
            case EXPERT -> Material.DIAMOND;
            case COMPETITIVE -> Material.NETHERITE_INGOT;
            case HACKER -> Material.NETHER_STAR;
            case CUSTOM -> Material.COMPARATOR;
            case DUMMY -> Material.ARMOR_STAND;
        };
    }
}
