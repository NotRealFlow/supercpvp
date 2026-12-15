package com.ultimatecpvp.kit;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

public enum KitSlotCategory {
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

    public static KitSlotCategory fromMaterial(Material type) {
        if (type == null) return UNKNOWN;
        String name = type.name();
        if (type == Material.AIR || name.endsWith("_AIR")) return UNKNOWN;

        if (name.endsWith("_SWORD")) return SWORD;
        if (name.endsWith("_AXE")) return AXE;
        if (type == Material.END_CRYSTAL) return CRYSTAL;
        if (type == Material.OBSIDIAN) return OBSIDIAN;
        if (type == Material.ENCHANTED_GOLDEN_APPLE || type == Material.GOLDEN_APPLE) return GAPPLE;
        if (type == Material.ENDER_PEARL) return PEARL;
        if (type == Material.RESPAWN_ANCHOR) return ANCHOR;
        if (type == Material.GLOWSTONE) return GLOWSTONE;
        if (type == Material.EXPERIENCE_BOTTLE) return XP_BOTTLE;
        if (type == Material.TOTEM_OF_UNDYING) return TOTEM;
        if (name.contains("POTION")) return POTION;

        return UNKNOWN;
    }

    public static KitSlotCategory fromItem(ItemStack item) {
        if (item == null) return UNKNOWN;
        return fromMaterial(item.getType());
    }

    /**
     * Preserves exact CPVP item variants (Iron/Diamond/Netherite Sword, Normal vs Enchanted Golden Apple,
     * Speed vs Strength Potion, and explicit EMPTY slots) when saving in the GUI Kit Editor.
     */
    public static KitSlotCategory fromDetailedItem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || item.getType().name().endsWith("_AIR")) {
            return EMPTY;
        }
        Material type = item.getType();
        if (type == Material.IRON_SWORD) return IRON_SWORD;
        if (type == Material.DIAMOND_SWORD) return DIAMOND_SWORD;
        if (type == Material.NETHERITE_SWORD) return NETHERITE_SWORD;
        if (type.name().endsWith("_SWORD")) return SWORD;
        if (type.name().endsWith("_AXE")) return AXE;
        if (type == Material.END_CRYSTAL) return CRYSTAL;
        if (type == Material.OBSIDIAN) return OBSIDIAN;
        if (type == Material.ENCHANTED_GOLDEN_APPLE) return GAPPLE;
        if (type == Material.GOLDEN_APPLE) return GOLDEN_APPLE;
        if (type == Material.ENDER_PEARL) return PEARL;
        if (type == Material.RESPAWN_ANCHOR) return ANCHOR;
        if (type == Material.GLOWSTONE) return GLOWSTONE;
        if (type == Material.EXPERIENCE_BOTTLE) return XP_BOTTLE;
        if (type == Material.TOTEM_OF_UNDYING) return TOTEM;
        if (type.name().contains("POTION")) {
            if (item.getItemMeta() instanceof PotionMeta pm && pm.getBasePotionType() != null) {
                if (pm.getBasePotionType() == PotionType.STRONG_STRENGTH || pm.getBasePotionType() == PotionType.STRENGTH) {
                    return POTION_STRENGTH;
                }
                if (pm.getBasePotionType() == PotionType.STRONG_SWIFTNESS || pm.getBasePotionType() == PotionType.SWIFTNESS) {
                    return POTION_SPEED;
                }
            }
            return POTION;
        }
        return UNKNOWN;
    }
}
