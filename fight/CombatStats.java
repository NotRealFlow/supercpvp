package com.ultimatecpvp.fight;

public class CombatStats {
    private double damageDealt = 0.0;
    private double damageTaken = 0.0;
    private int totemsPopped = 0;
    private int crystalsPlaced = 0;
    private int crystalsBroken = 0;
    private int anchorsDetonated = 0;
    private int meleeSwings = 0;
    private int meleeHits = 0;
    private int pearlsThrown = 0;
    private int gapplesEaten = 0;

    public void recordDamageDealt(double dmg) { this.damageDealt += dmg; }
    public void recordDamageTaken(double dmg) { this.damageTaken += dmg; }
    public void recordTotemPop() { this.totemsPopped++; }
    public void recordCrystalPlaced() { this.crystalsPlaced++; }
    public void recordCrystalBroken() { this.crystalsBroken++; }
    public void recordAnchorDetonated() { this.anchorsDetonated++; }
    public void recordMeleeSwing() { this.meleeSwings++; }
    public void recordMeleeHit() { this.meleeHits++; }
    public void recordPearlThrown() { this.pearlsThrown++; }
    public void recordGappleEaten() { this.gapplesEaten++; }

    public double getHitAccuracyPercentage() {
        if (meleeSwings <= 0) return 0.0;
        return Math.min(100.0, ((double) meleeHits / meleeSwings) * 100.0);
    }

    public double getDamageDealt() { return damageDealt; }
    public double getDamageTaken() { return damageTaken; }
    public int getTotemsPopped() { return totemsPopped; }
    public int getCrystalsPlaced() { return crystalsPlaced; }
    public int getCrystalsBroken() { return crystalsBroken; }
    public int getAnchorsDetonated() { return anchorsDetonated; }
    public int getMeleeSwings() { return meleeSwings; }
    public int getMeleeHits() { return meleeHits; }
    public int getPearlsThrown() { return pearlsThrown; }
    public int getGapplesEaten() { return gapplesEaten; }
}
