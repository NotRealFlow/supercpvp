package com.ultimatecpvp.bot;

public enum Tier {
    BEGINNER("Beginner", "<green>Beginner</green>"),
    NOVICE("Novice", "<yellow>Novice</yellow>"),
    INTERMEDIATE("Intermediate", "<gold>Intermediate</gold>"),
    ADVANCED("Advanced", "<aqua>Advanced</aqua>"),
    EXPERT("Expert", "<dark_purple>Expert</dark_purple>"),
    COMPETITIVE("Competitive", "<red><bold>Competitive</bold></red>"),
    HACKER("Hacker", "<dark_red><bold>⚡ HACKER</bold></dark_red>"),
    CUSTOM("Custom", "<light_purple><bold>⚙ Custom Bot</bold></light_purple>"),
    DUMMY("Dummy", "<white><bold>🎯 Dummy Bot</bold></white>");

    private final String displayName;
    private final String formattedName;

    Tier(String displayName, String formattedName) {
        this.displayName = displayName;
        this.formattedName = formattedName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getFormattedName() {
        return formattedName;
    }

    public boolean isRanked() {
        return this != CUSTOM && this != DUMMY;
    }

    public boolean isHacker() {
        return this == HACKER;
    }

    public boolean isCustom() {
        return this == CUSTOM;
    }

    public boolean isDummy() {
        return this == DUMMY;
    }

    public boolean isHighSkill() {
        return this == ADVANCED || this == EXPERT || this == COMPETITIVE || this == HACKER || this == CUSTOM;
    }

    /**
     * Returns a clean, descriptive <= 16-char Minecraft GameProfile name for this tier
     * (used identically across Paper and Fabric/NeoForge/Forge).
     */
    public String getBotEntityName(int index, int totalCount) {
        if (totalCount <= 1) {
            return switch (this) {
                case BEGINNER -> "BeginnerBot";
                case NOVICE -> "NoviceBot";
                case INTERMEDIATE -> "IntermediateBot";
                case ADVANCED -> "AdvancedBot";
                case EXPERT -> "ExpertBot";
                case COMPETITIVE -> "CompetitiveBot";
                case HACKER -> "HackerBot";
                case CUSTOM -> "CustomBot";
                case DUMMY -> "DummyBot";
            };
        }
        String base = switch (this) {
            case BEGINNER -> "BeginnerBot";
            case NOVICE -> "NoviceBot";
            case INTERMEDIATE -> "IntermedBot";
            case ADVANCED -> "AdvancedBot";
            case EXPERT -> "ExpertBot";
            case COMPETITIVE -> "Competitive";
            case HACKER -> "HackerBot";
            case CUSTOM -> "CustomBot";
            case DUMMY -> "DummyBot";
        };
        return base + "_" + Math.max(1, index);
    }

    public static Tier fromString(String name) {
        if (name == null) return INTERMEDIATE;
        try {
            return Tier.valueOf(name.toUpperCase());
        } catch (IllegalArgumentException e) {
            return INTERMEDIATE;
        }
    }
}
