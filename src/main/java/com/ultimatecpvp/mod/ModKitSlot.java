package com.ultimatecpvp.mod;

/**
 * Pure zero-Bukkit kit slot category enum for modded runtimes (Fabric, NeoForge, Forge).
 * Matches {@code com.ultimatecpvp.kit.KitSlotCategory} constant names 1-to-1 so saved
 * {@code .kit.properties} layouts are fully compatible.
 */
public enum ModKitSlot {
    SWORD,
    IRON_SWORD,
    DIAMOND_SWORD,
    NETHERITE_SWORD,
    AXE,
    CRYSTAL,
    OBSIDIAN,
    GAPPLE,
    GOLDEN_APPLE,
    PEARL,
    ANCHOR,
    GLOWSTONE,
    XP_BOTTLE,
    TOTEM,
    POTION,
    POTION_SPEED,
    POTION_STRENGTH,
    EMPTY,
    UNKNOWN;

    public static final int OFFHAND_SLOT = 40;
}
