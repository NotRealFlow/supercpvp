package com.ultimatecpvp.kit;

import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.util.ItemBuilder;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

public class Kit {
    private final ItemStack[] armor = new ItemStack[4];
    private final ItemStack[] contents = new ItemStack[36];
    private ItemStack offhand;

    public static Kit createFromSettings(BotSettings settings) {
        Kit kit = new Kit();

        // 1. Armor (respects ArmorTier.NONE genuinely; defaults to Netherite only if null)
        BotSettings.ArmorTier aTier = settings.getArmorTier() != null
                ? settings.getArmorTier()
                : BotSettings.ArmorTier.NETHERITE;
        if (aTier != BotSettings.ArmorTier.NONE) {
            kit.armor[3] = createArmorPiece(aTier, "HELMET", settings);
            kit.armor[2] = createArmorPiece(aTier, "CHESTPLATE", settings);
            kit.armor[1] = createArmorPiece(aTier, "LEGGINGS", settings);
            kit.armor[0] = createArmorPiece(aTier, "BOOTS", settings);
        }

        // 2. Weapons
        Material swordMat = Material.valueOf(settings.getSwordTier().name() + "_SWORD");
        ItemBuilder swordBuilder = ItemBuilder.of(swordMat).unbreakable(true);
        if (settings.getSwordSharpness() > 0) {
            swordBuilder.enchant(Enchantment.SHARPNESS, settings.getSwordSharpness());
        }
        swordBuilder.enchant(Enchantment.UNBREAKING, 3);
        kit.contents[0] = swordBuilder.build();

        // End Crystals
        if (settings.isEnableCrystals()) {
            kit.contents[1] = new ItemStack(Material.END_CRYSTAL, 64);
            kit.contents[2] = new ItemStack(Material.OBSIDIAN, 64);
        }

        // Golden Apples
        if (settings.isEnableGapples()) {
            kit.contents[3] = new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 64);
        }

        // Pearls
        if (settings.isEnablePearls()) {
            kit.contents[4] = new ItemStack(Material.ENDER_PEARL, 16);
        }

        // Respawn Anchors & Glowstone
        if (settings.isEnableAnchors()) {
            kit.contents[5] = new ItemStack(Material.RESPAWN_ANCHOR, 64);
            kit.contents[6] = new ItemStack(Material.GLOWSTONE, 64);
        }

        // Axe
        if (settings.isEnableAxe()) {
            kit.contents[7] = ItemBuilder.of(Material.NETHERITE_AXE)
                    .enchant(Enchantment.EFFICIENCY, 5)
                    .enchant(Enchantment.UNBREAKING, 3)
                    .unbreakable(true).build();
        }

        // Bottles o' Enchanting
        kit.contents[8] = new ItemStack(Material.EXPERIENCE_BOTTLE, 64);

        // Combat Potions (placed in trailing inventory slots or free hotbar slots if available)
        if (settings.isEnablePotions()) {
            kit.contents[32] = createSplashPotion(PotionType.STRONG_SWIFTNESS);
            kit.contents[33] = createSplashPotion(PotionType.STRONG_SWIFTNESS);
            kit.contents[34] = createSplashPotion(PotionType.STRONG_STRENGTH);
            kit.contents[35] = createSplashPotion(PotionType.STRONG_STRENGTH);
        }

        // Totems in offhand & inventory (filling free slots 9..35)
        int totemsLeft = settings.isInfiniteTotems() ? 64 : settings.getTotemsCount();
        if (totemsLeft > 0) {
            kit.offhand = new ItemStack(Material.TOTEM_OF_UNDYING);
            totemsLeft--;
        }

        // Fill remaining inventory slots with totems (preserve slots 32..35 splash potions when infinite totems are enabled!)
        for (int i = 9; i < 36 && totemsLeft > 0; i++) {
            if (kit.contents[i] == null) {
                kit.contents[i] = new ItemStack(Material.TOTEM_OF_UNDYING);
                totemsLeft--;
            }
        }
        if (!settings.isInfiniteTotems()) {
            for (int i = 35; i >= 9 && totemsLeft > 0; i--) {
                if (kit.contents[i] == null || kit.contents[i].getType() != Material.TOTEM_OF_UNDYING) {
                    kit.contents[i] = new ItemStack(Material.TOTEM_OF_UNDYING);
                    totemsLeft--;
                }
            }
        }

        return kit;
    }

    public static ItemStack createArmorPiece(BotSettings.ArmorTier tier, String slotType, BotSettings settings) {
        if (tier == null || tier == BotSettings.ArmorTier.NONE) return null;
        Material mat = Material.valueOf(tier.name() + "_" + slotType);
        ItemBuilder builder = ItemBuilder.of(mat).unbreakable(true);

        boolean blastProt = switch (slotType) {
            case "HELMET" -> settings.isBlastProtHelmet();
            case "CHESTPLATE" -> settings.isBlastProtChestplate();
            case "LEGGINGS" -> settings.isBlastProtLeggings();
            case "BOOTS" -> settings.isBlastProtBoots();
            default -> false;
        };
        builder.enchant(blastProt ? Enchantment.BLAST_PROTECTION : Enchantment.PROTECTION, 4);

        if (settings.isArmorUnbreaking()) {
            builder.enchant(Enchantment.UNBREAKING, 3);
        }
        if (settings.isArmorMending()) {
            builder.enchant(Enchantment.MENDING, 1);
        }
        if (settings.isArmorThorns()) {
            builder.enchant(Enchantment.THORNS, 3);
        }

        if ("HELMET".equals(slotType) && settings.isHelmetAquaRespiration()) {
            builder.enchant(Enchantment.AQUA_AFFINITY, 1);
            builder.enchant(Enchantment.RESPIRATION, 3);
        } else if ("LEGGINGS".equals(slotType) && settings.isLeggingsSwiftSneak()) {
            builder.enchant(Enchantment.SWIFT_SNEAK, 3);
        } else if ("BOOTS".equals(slotType)) {
            if (settings.isBootsFeatherFalling()) {
                builder.enchant(Enchantment.FEATHER_FALLING, 4);
            }
            if (settings.isBootsDepthStrider()) {
                builder.enchant(Enchantment.DEPTH_STRIDER, 3);
            }
        }
        return builder.build();
    }

    public static ItemStack createSword(Material swordMat, int sharpnessLevel) {
        ItemBuilder builder = ItemBuilder.of(swordMat).unbreakable(true);
        if (sharpnessLevel > 0) {
            builder.enchant(Enchantment.SHARPNESS, sharpnessLevel);
        }
        builder.enchant(Enchantment.UNBREAKING, 3);
        return builder.build();
    }

    public static ItemStack createItemForCategory(KitSlotCategory category, BotSettings settings) {
        if (category == null || category == KitSlotCategory.EMPTY || category == KitSlotCategory.UNKNOWN) {
            return null;
        }
        int sharp = settings != null ? settings.getSwordSharpness() : 5;
        return switch (category) {
            case SWORD -> {
                Material mat = settings != null
                        ? Material.valueOf(settings.getSwordTier().name() + "_SWORD")
                        : Material.NETHERITE_SWORD;
                yield createSword(mat, sharp);
            }
            case IRON_SWORD -> createSword(Material.IRON_SWORD, sharp);
            case DIAMOND_SWORD -> createSword(Material.DIAMOND_SWORD, sharp);
            case NETHERITE_SWORD -> createSword(Material.NETHERITE_SWORD, sharp);
            case AXE -> ItemBuilder.of(Material.NETHERITE_AXE)
                    .enchant(Enchantment.EFFICIENCY, 5)
                    .enchant(Enchantment.UNBREAKING, 3)
                    .unbreakable(true).build();
            case CRYSTAL -> new ItemStack(Material.END_CRYSTAL, 64);
            case OBSIDIAN -> new ItemStack(Material.OBSIDIAN, 64);
            case GAPPLE -> new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 64);
            case GOLDEN_APPLE -> new ItemStack(Material.GOLDEN_APPLE, 64);
            case PEARL -> new ItemStack(Material.ENDER_PEARL, 16);
            case ANCHOR -> new ItemStack(Material.RESPAWN_ANCHOR, 64);
            case GLOWSTONE -> new ItemStack(Material.GLOWSTONE, 64);
            case XP_BOTTLE -> new ItemStack(Material.EXPERIENCE_BOTTLE, 64);
            case TOTEM -> new ItemStack(Material.TOTEM_OF_UNDYING, 1);
            case POTION, POTION_SPEED -> createSplashPotion(PotionType.STRONG_SWIFTNESS);
            case POTION_STRENGTH -> createSplashPotion(PotionType.STRONG_STRENGTH);
            default -> null;
        };
    }

    public static ItemStack createSplashPotion(PotionType type) {
        return ItemBuilder.of(Material.SPLASH_POTION).custom(meta -> {
            if (meta instanceof PotionMeta pm) {
                pm.setBasePotionType(type);
            }
        }).build();
    }

    public void apply(Player player) {
        PlayerInventory inv = player.getInventory();
        inv.clear();
        inv.setStorageContents(contents);
        equipArmor(inv, armor);
        inv.setItemInOffHand(offhand);
        player.updateInventory();
    }

    public static void equipArmor(PlayerInventory inv, ItemStack[] armorPieces) {
        if (inv == null || armorPieces == null) return;
        inv.setArmorContents(armorPieces);
        if (armorPieces.length >= 4) {
            inv.setBoots(armorPieces[0]);
            inv.setLeggings(armorPieces[1]);
            inv.setChestplate(armorPieces[2]);
            inv.setHelmet(armorPieces[3]);
        }
    }

    public ItemStack[] getArmor() { return armor; }
    public ItemStack[] getContents() { return contents; }
    public ItemStack getOffhand() { return offhand; }
}
