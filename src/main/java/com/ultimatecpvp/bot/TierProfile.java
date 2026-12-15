package com.ultimatecpvp.bot;

public class TierProfile {
    private final Tier tier;
    private final String name;
    private final String description;
    private final int botRating;
    private final int reactionMinMs;
    private final int reactionMaxMs;
    private final int cps;
    private final int crystalSpeedTicks;
    private final double aimAccuracy;
    private final boolean useAnchors;
    private final boolean usePearls;
    private final int retotemMinTicks;
    private final int retotemMaxTicks;
    private final double mistakeChance;
    private final double strafeFrequency;

    public TierProfile(Tier tier, String name, String description, int botRating,
                       int reactionMinMs, int reactionMaxMs, int cps, int crystalSpeedTicks,
                       double aimAccuracy, boolean useAnchors, boolean usePearls,
                       int retotemMinTicks, int retotemMaxTicks, double mistakeChance,
                       double strafeFrequency) {
        this.tier = tier;
        this.name = name;
        this.description = description;
        this.botRating = botRating;
        this.reactionMinMs = reactionMinMs;
        this.reactionMaxMs = reactionMaxMs;
        this.cps = cps;
        this.crystalSpeedTicks = crystalSpeedTicks;
        this.aimAccuracy = aimAccuracy;
        this.useAnchors = useAnchors;
        this.usePearls = usePearls;
        this.retotemMinTicks = retotemMinTicks;
        this.retotemMaxTicks = retotemMaxTicks;
        this.mistakeChance = mistakeChance;
        this.strafeFrequency = strafeFrequency;
    }

    public Tier getTier() { return tier; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public int getBotRating() { return botRating; }
    public int getReactionMinMs() { return reactionMinMs; }
    public int getReactionMaxMs() { return reactionMaxMs; }
    public int getCps() { return cps; }
    public int getCrystalSpeedTicks() { return crystalSpeedTicks; }
    public double getAimAccuracy() { return aimAccuracy; }
    public boolean isUseAnchors() { return useAnchors; }
    public boolean isUsePearls() { return usePearls; }
    public int getRetotemMinTicks() { return retotemMinTicks; }
    public int getRetotemMaxTicks() { return retotemMaxTicks; }
    public double getMistakeChance() { return mistakeChance; }
    public double getStrafeFrequency() { return strafeFrequency; }
}
