package com.ultimatecpvp.fight;

public class FightTracker {
    public enum Result { PLAYER_WON, BOT_WON, FORFEIT, TIMEOUT }

    private long startTimeMillis = 0;
    private long endTimeMillis = 0;
    private final CombatStats playerStats = new CombatStats();
    private final CombatStats botStats = new CombatStats();
    private Result result = Result.FORFEIT;

    public FightTracker() {}

    public void startActiveTimer() {
        this.startTimeMillis = System.currentTimeMillis();
    }

    public void finish(Result result) {
        this.result = result;
        this.endTimeMillis = System.currentTimeMillis();
    }

    public int getDurationSeconds() {
        if (startTimeMillis <= 0) return 0;
        long end = (endTimeMillis > 0) ? endTimeMillis : System.currentTimeMillis();
        return (int) ((end - startTimeMillis) / 1000L);
    }

    public CombatStats getPlayerStats() { return playerStats; }
    public CombatStats getBotStats() { return botStats; }
    public Result getResult() { return result; }

    // Convenience accessors
    public int getPlayerTotemsPopped() { return playerStats.getTotemsPopped(); }
    public int getBotTotemsPopped() { return botStats.getTotemsPopped(); }
    public double getDamageDealtToBot() { return playerStats.getDamageDealt(); }
    public double getDamageDealtToPlayer() { return botStats.getDamageDealt(); }
    public int getCrystalsPlaced() { return playerStats.getCrystalsPlaced(); }
    public int getCrystalsBroken() { return playerStats.getCrystalsBroken(); }
    public int getAnchorsDetonated() { return playerStats.getAnchorsDetonated(); }
    public double getHitAccuracyPercentage() { return playerStats.getHitAccuracyPercentage(); }
    public int getPearlsThrown() { return playerStats.getPearlsThrown(); }
    public int getGapplesEaten() { return playerStats.getGapplesEaten(); }
}
