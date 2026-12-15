package com.ultimatecpvp.drill;

public enum DrillType {
    CRYSTAL_SPEED("Crystal Speed", "Place and break crystals as fast as possible against a strafing dummy.", 30),
    ANCHOR_TRAINER("Anchor Trainer", "Practice charging and detonating anchors against an obsidian hole.", 45),
    PEARL_DODGE("Pearl & Dodge", "Survive against relentless crystal attacks using pearl escapes and dodging.", 60),
    TOTEM_SWAP("Totem Swap", "Reaction speed drill: swap new totems to offhand instantly when popped.", 0),
    HIT_CRYSTAL("Hit-Crystal Combo", "Sprint-hit knockback into airborne crystal detonation in 45s.", 45),
    HOLE_FIGHT("Hole Fight & Surround", "Close-quarters 1v1 hole defense, surround & anchor counterplay.", 60),
    DOUBLE_HAND("Double-Hand Survival", "Survive rapid double-blast bursts using offhand + mainhand totems.", 45);

    private final String title;
    private final String description;
    private final int defaultSeconds;

    DrillType(String title, String description, int defaultSeconds) {
        this.title = title;
        this.description = description;
        this.defaultSeconds = defaultSeconds;
    }

    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public int getDefaultSeconds() { return defaultSeconds; }
}
