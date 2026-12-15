package com.ultimatecpvp.stats;

import com.ultimatecpvp.bot.Tier;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PlayerProfile {
    private final UUID uuid;
    private String username;
    private final Map<Tier, Integer> tierElo = new HashMap<>();
    private final Map<Tier, Integer> tierWins = new HashMap<>();
    private final Map<Tier, Integer> tierLosses = new HashMap<>();
    private int currentStreak = 0;
    private int bestStreak = 0;

    public PlayerProfile(UUID uuid, String username) {
        this.uuid = uuid;
        this.username = username;
        for (Tier tier : Tier.values()) {
            tierElo.put(tier, 1000);
            tierWins.put(tier, 0);
            tierLosses.put(tier, 0);
        }
    }

    public UUID getUuid() { return uuid; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public int getElo(Tier tier) { return tierElo.getOrDefault(tier, 1000); }
    public void setElo(Tier tier, int elo) { tierElo.put(tier, elo); }

    public int getWins(Tier tier) { return tierWins.getOrDefault(tier, 0); }
    public void addWin(Tier tier) { tierWins.put(tier, getWins(tier) + 1); }

    public int getLosses(Tier tier) { return tierLosses.getOrDefault(tier, 0); }
    public void addLoss(Tier tier) { tierLosses.put(tier, getLosses(tier) + 1); }

    public int getCurrentStreak() { return currentStreak; }
    public void setCurrentStreak(int currentStreak) { this.currentStreak = Math.max(0, currentStreak); }
    public int getBestStreak() { return bestStreak; }
    public void setBestStreak(int bestStreak) { this.bestStreak = Math.max(0, bestStreak); }

    public void recordStreakOutcome(boolean won) {
        if (won) {
            currentStreak++;
            if (currentStreak > bestStreak) {
                bestStreak = currentStreak;
            }
        } else {
            currentStreak = 0;
        }
    }
}
