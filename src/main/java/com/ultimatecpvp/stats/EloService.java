package com.ultimatecpvp.stats;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.Tier;
import org.bukkit.entity.Player;

public class EloService {
    private final UltimateCpvpPractice plugin;

    public EloService(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    public int calculateAndApply(Player player, Tier tier, int botRating, boolean playerWon) {
        PlayerProfile profile = plugin.getPlayerProfile(player);
        int currentElo = profile.getElo(tier);

        // K-factor
        int kFactor = (currentElo >= plugin.getConfig().getInt("elo.high-rating-threshold", 2000))
                ? plugin.getConfig().getInt("elo.k-factor-high", 16)
                : plugin.getConfig().getInt("elo.k-factor-standard", 32);

        // Expected score
        double expectedScore = 1.0 / (1.0 + Math.pow(10.0, (botRating - currentElo) / 400.0));
        double actualScore = playerWon ? 1.0 : 0.0;

        int delta = (int) Math.round(kFactor * (actualScore - expectedScore));
        int newElo = Math.max(100, currentElo + delta);

        profile.setElo(tier, newElo);
        if (playerWon) {
            profile.addWin(tier);
        } else {
            profile.addLoss(tier);
        }
        profile.recordStreakOutcome(playerWon);

        plugin.getStatsRepository().saveTierRating(
                player.getUniqueId(),
                tier,
                newElo,
                profile.getWins(tier),
                profile.getLosses(tier)
        );
        plugin.getStatsRepository().saveStreaks(
                player.getUniqueId(),
                profile.getCurrentStreak(),
                profile.getBestStreak()
        );

        return delta;
    }
}
