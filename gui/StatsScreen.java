package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.fight.CombatStats;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.stats.PlayerProfile;
import com.ultimatecpvp.util.ItemBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;

public class StatsScreen extends Menu {

    private final UltimateCpvpPractice plugin;
    private final FightTracker tracker;
    private final TierProfile profile;
    private final int eloChange;

    public StatsScreen(UltimateCpvpPractice plugin, Player player, FightTracker tracker, TierProfile profile, int eloChange) {
        super(player, 4, "<gradient:#ff4500:#ff8c00><bold>Post-Fight Combat Stats</bold></gradient>");
        this.plugin = plugin;
        this.tracker = tracker;
        this.profile = profile;
        this.eloChange = eloChange;
    }

    public static void open(UltimateCpvpPractice plugin, Player player, FightTracker tracker, TierProfile profile, int eloChange) {
        new StatsScreen(plugin, player, tracker, profile, eloChange).open();
    }

    public static void open(Player player, FightTracker tracker, TierProfile profile, int eloChange) {
        open(UltimateCpvpPractice.getInstance(), player, tracker, profile, eloChange);
    }

    @Override
    public void build() {
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);

        FightTracker.Result result = tracker.getResult();
        PlayerProfile playerProfile = plugin.getPlayerProfile(player);
        int currentElo = playerProfile.getElo(profile.getTier());
        int currentStreak = playerProfile.getCurrentStreak();
        int bestStreak = playerProfile.getBestStreak();

        String eloSign = eloChange > 0 ? "<green>+" + eloChange + "</green>"
                : (eloChange < 0 ? "<red>" + eloChange + "</red>" : "<gray>0</gray>");

        Material bannerMat = switch (result) {
            case PLAYER_WON -> Material.EMERALD_BLOCK;
            case BOT_WON -> Material.REDSTONE_BLOCK;
            case FORFEIT, TIMEOUT -> Material.YELLOW_CONCRETE;
        };

        String titleText = switch (result) {
            case PLAYER_WON -> "<green><bold>✔ VICTORY!</bold></green>";
            case BOT_WON -> "<red><bold>✖ DEFEAT</bold></red>";
            case FORFEIT -> "<yellow><bold>⚑ FORFEIT</bold></yellow>";
            case TIMEOUT -> "<gold><bold>⏱ TIME EXPIRED</bold></gold>";
        };

        // Slot 4: Result Banner
        setItem(4, ItemBuilder.of(bannerMat)
                .name(titleText + " <dark_gray>•</dark_gray> " + profile.getTier().getFormattedName())
                .lore(
                        "<gray>Opponent: " + profile.getName(),
                        "<gray>Duration: <yellow>" + formatDuration(tracker.getDurationSeconds()) + "</yellow>",
                        "<gray>ELO Change: " + eloSign + " <dark_gray>(New ELO: <aqua>" + currentElo + "</aqua>)</dark_gray>",
                        "<gray>Win Streak: <green>" + currentStreak + "</green> <dark_gray>(Best: <gold>" + bestStreak + "</gold>)</dark_gray>"
                )
                .build());

        CombatStats pStats = tracker.getPlayerStats();
        CombatStats bStats = tracker.getBotStats();

        // Slot 11: Totems & Healing
        setItem(11, ItemBuilder.of(Material.TOTEM_OF_UNDYING)
                .name("<gold><bold>Totems & Survival</bold></gold>")
                .lore(
                        "<gray>Bot Totems Popped: <green>" + bStats.getTotemsPopped() + "</green>",
                        "<gray>Your Totems Popped: <red>" + pStats.getTotemsPopped() + "</red>",
                        "<gray>Gapples Eaten: <yellow>" + pStats.getGapplesEaten() + "</yellow>",
                        "<gray>Bot Gapples Eaten: <white>" + bStats.getGapplesEaten() + "</white>"
                )
                .build());

        // Slot 13: Damage & Accuracy
        setItem(13, ItemBuilder.of(Material.NETHERITE_SWORD)
                .name("<red><bold>Damage & Sword Accuracy</bold></red>")
                .lore(
                        "<gray>Damage Dealt: <green>" + String.format("%.1f HP", pStats.getDamageDealt()) + "</green>",
                        "<gray>Damage Taken: <red>" + String.format("%.1f HP", bStats.getDamageDealt()) + "</red>",
                        "<gray>Melee Hit Accuracy: <aqua>" + String.format("%.1f%%", pStats.getHitAccuracyPercentage()) + "</aqua>",
                        "<gray>Bot Melee Accuracy: <white>" + String.format("%.1f%%", bStats.getHitAccuracyPercentage()) + "</white>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build());

        // Slot 15: Explosives & Pearls
        setItem(15, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<light_purple><bold>Crystals, Anchors & Pearls</bold></light_purple>")
                .lore(
                        "<gray>Crystals Placed: <white>" + pStats.getCrystalsPlaced() + "</white> <dark_gray>|</dark_gray> <gray>Broken: <white>" + pStats.getCrystalsBroken() + "</white>",
                        "<gray>Anchors Detonated: <gold>" + pStats.getAnchorsDetonated() + "</gold>",
                        "<gray>Pearls Thrown: <dark_aqua>" + pStats.getPearlsThrown() + "</dark_aqua> <dark_gray>(Bot: " + bStats.getPearlsThrown() + ")</dark_gray>"
                )
                .build());

        // Slot 29: Instant Rematch
        setItem(29, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<green><bold>↻ Rematch Bot</bold></green>")
                .lore(
                        "<gray>Queue another fight immediately",
                        "<gray>against " + profile.getTier().getFormattedName() + "<gray>."
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
            player.closeInventory();
            Bukkit.getScheduler().runTask(plugin, () -> plugin.getFightManager().startFight(player, profile.getTier()));
        });

        // Slot 31: Main Menu
        setItem(31, ItemBuilder.of(Material.COMPASS)
                .name("<gold><bold>☰ Main Menu</bold></gold>")
                .lore("<gray>Change tier, edit loadout or start drills.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.1f);
            new MainMenu(plugin, player).open();
        });

        // Slot 33: Close
        setItem(33, ItemBuilder.of(Material.BARRIER)
                .name("<red><bold>✖ Close</bold></red>")
                .lore("<gray>Dismiss combat summary.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            player.closeInventory();
        });

        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private String formatDuration(int seconds) {
        int mins = seconds / 60;
        int secs = seconds % 60;
        return mins > 0 ? String.format("%dm %02ds", mins, secs) : secs + "s";
    }
}
