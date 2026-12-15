package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.kit.Kit;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionType;

public class KitEditorMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private boolean transitioningSubmenu = false;

    public KitEditorMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 6, "<gradient:#ff4500:#ff8c00><bold>CPVP Kit & Inventory Editor</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void open() {
        if (!plugin.getKitEditorSession().isEditing(player)) {
            if (!plugin.getKitEditorSession().beginSessionInventory(player)) {
                return;
            }
        }
        // Suppress handleClose during internal self-refreshes (sharpness, offhand, armor toggles)
        // because player.openInventory() synchronously closes the previous Menu inventory first.
        this.transitioningSubmenu = true;
        try {
            super.open();
        } finally {
            this.transitioningSubmenu = false;
        }
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        int sharp = settings.getSwordSharpness();

        // Info Header (Slot 4)
        setItem(4, ItemBuilder.of(Material.ENDER_CHEST)
                .name("<gold><bold>Interactive Kit & Inventory Editor</bold></gold>")
                .lore(
                        "<gray>1. Click any <aqua>CPVP Palette Item</aqua> below to grab it",
                        "<gray>   (or <yellow>Shift-Click</yellow> to add straight to your inventory).",
                        "<gray>2. Freely drag & arrange items in your <white>Hotbar & Inventory</white> below!",
                        "<gray>3. Customize <aqua>Diamond / Netherite Armor Enchants</aqua> in Row 4.",
                        "<gray>4. Click <green><bold>✔ Save Kit & Exit</bold></green> (or close menu) to save!"
                )
                .build());

        // ================= ROW 1: CORE CPVP ITEMS PALETTE (Slots 10..16) =================
        // 1. End Crystals
        addPaletteItem(10, new ItemStack(Material.END_CRYSTAL, 64),
                "<light_purple><bold>End Crystals (x64)</bold></light_purple>",
                "<gray>Primary CPVP explosive.");

        // 2. Obsidian
        addPaletteItem(11, new ItemStack(Material.OBSIDIAN, 64),
                "<dark_purple><bold>Obsidian (x64)</bold></dark_purple>",
                "<gray>Crystal base & blast-shield surround block.");

        // 3. Respawn Anchors
        addPaletteItem(12, new ItemStack(Material.RESPAWN_ANCHOR, 64),
                "<gold><bold>Respawn Anchors (x64)</bold></gold>",
                "<gray>Overworld high-damage anchor explosive.");

        // 4. Glowstone Blocks
        addPaletteItem(13, new ItemStack(Material.GLOWSTONE, 64),
                "<yellow><bold>Glowstone Blocks (x64)</bold></yellow>",
                "<gray>Used to charge Respawn Anchors.");

        // 5. Ender Pearls
        addPaletteItem(14, new ItemStack(Material.ENDER_PEARL, 16),
                "<dark_aqua><bold>Ender Pearls (x16)</bold></dark_aqua>",
                "<gray>Essential for aggressive gap-closing & escapes.");

        // 6. Totem of Undying
        addPaletteItem(15, new ItemStack(Material.TOTEM_OF_UNDYING, 1),
                "<yellow><bold>Totem of Undying</bold></yellow>",
                "<gray>Click to grab or use <gold>Fill Totems</gold> below.");

        // 7. Normal Golden Apples
        addPaletteItem(16, new ItemStack(Material.GOLDEN_APPLE, 64),
                "<yellow><bold>Normal Golden Apples (x64)</bold></yellow>",
                "<gray>Standard Golden Apples for absorption & regen.");

        // ================= ROW 2: SWORDS, GAPPLES & UTILITY PALETTE (Slots 19..25) =================
        // 8. Enchanted Golden Apples
        addPaletteItem(19, new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 64),
                "<light_purple><bold>Enchanted Golden Apples (x64)</bold></light_purple>",
                "<gray>God Apples with Resistance, Fire Res & Regen II.");

        // 9. Iron Sword
        addPaletteItem(20, Kit.createSword(Material.IRON_SWORD, sharp),
                "<white><bold>Iron Sword (Sharpness " + sharp + ")</bold></white>",
                "<gray>Unbreakable Iron Sword with your Sharpness level.");

        // 10. Diamond Sword
        addPaletteItem(21, Kit.createSword(Material.DIAMOND_SWORD, sharp),
                "<aqua><bold>Diamond Sword (Sharpness " + sharp + ")</bold></aqua>",
                "<gray>Unbreakable Diamond Sword with your Sharpness level.");

        // 11. Netherite Sword
        addPaletteItem(22, Kit.createSword(Material.NETHERITE_SWORD, sharp),
                "<dark_purple><bold>Netherite Sword (Sharpness " + sharp + ")</bold></dark_purple>",
                "<gray>Unbreakable Netherite Sword with your Sharpness level.");

        // 12. Shield-Break Axe
        addPaletteItem(23, Kit.createItemForCategory(com.ultimatecpvp.kit.KitSlotCategory.AXE, settings),
                "<gold><bold>Netherite Axe (Eff V)</bold></gold>",
                "<gray>Disables opponent shields on hit.");

        // 13. XP Bottles
        addPaletteItem(24, new ItemStack(Material.EXPERIENCE_BOTTLE, 64),
                "<green><bold>Bottles o' Enchanting (x64)</bold></green>",
                "<gray>Mends armor durability mid-fight.");

        // 14. Combat Splash Potions (Left-click Speed II, Right-click Strength II)
        ItemStack speedPot = Kit.createSplashPotion(PotionType.STRONG_SWIFTNESS);
        ItemStack displayPot = ItemBuilder.of(speedPot.clone())
                .name("<aqua><bold>Splash Potions (Speed II / Strength II)</bold></aqua>")
                .lore(
                        "<gray>Grab combat splash potions for your inventory:",
                        "<green>Left-Click:</green> Splash Speed II",
                        "<red>Right-Click:</red> Splash Strength II",
                        "<yellow>Shift-Click:</yellow> Add directly to inventory"
                )
                .flags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_ATTRIBUTES)
                .build();
        setItem(25, displayPot, e -> {
            ItemStack pot = Kit.createSplashPotion(e.isRightClick() ? PotionType.STRONG_STRENGTH : PotionType.STRONG_SWIFTNESS);
            givePaletteItem(e, pot);
        });

        // ================= ROW 3: DIAMOND & NETHERITE ARMOR & ENCHANTMENTS (Slots 28..34) =================
        BotSettings.ArmorTier aTier = (settings.getArmorTier() == BotSettings.ArmorTier.DIAMOND
                || settings.getArmorTier() == BotSettings.ArmorTier.NETHERITE)
                ? settings.getArmorTier()
                : BotSettings.ArmorTier.NETHERITE;

        // Slot 28: Toggle Armor Tier (Diamond <-> Netherite)
        setItem(28, ItemBuilder.of(aTier == BotSettings.ArmorTier.DIAMOND ? Material.DIAMOND : Material.NETHERITE_INGOT)
                .name("<aqua><bold>Armor Tier: " + aTier.name() + "</bold></aqua>")
                .lore(
                        "<gray>Switch between <aqua>DIAMOND</aqua> and <dark_purple>NETHERITE</dark_purple> armor.",
                        "",
                        "<yellow>» Click to switch tier</yellow>"
                )
                .build(), e -> {
            settings.setArmorTier(aTier == BotSettings.ArmorTier.DIAMOND
                    ? BotSettings.ArmorTier.NETHERITE
                    : BotSettings.ArmorTier.DIAMOND);
            syncArmorAndRefresh(settings);
        });

        // Slots 29, 30, 31, 32: Helmet, Chestplate, Leggings, Boots quick protection toggle + open ArmorEnchantMenu on right-click
        setItem(29, buildQuickArmorIcon(aTier, "HELMET", "Helmet", settings.isBlastProtHelmet(), settings), e -> {
            if (e.isRightClick()) {
                openArmorEnchantStudio();
            } else {
                settings.setBlastProtHelmet(!settings.isBlastProtHelmet());
                syncArmorAndRefresh(settings);
            }
        });

        setItem(30, buildQuickArmorIcon(aTier, "CHESTPLATE", "Chestplate", settings.isBlastProtChestplate(), settings), e -> {
            if (e.isRightClick()) {
                openArmorEnchantStudio();
            } else {
                settings.setBlastProtChestplate(!settings.isBlastProtChestplate());
                syncArmorAndRefresh(settings);
            }
        });

        setItem(31, buildQuickArmorIcon(aTier, "LEGGINGS", "Leggings", settings.isBlastProtLeggings(), settings), e -> {
            if (e.isRightClick()) {
                openArmorEnchantStudio();
            } else {
                settings.setBlastProtLeggings(!settings.isBlastProtLeggings());
                syncArmorAndRefresh(settings);
            }
        });

        setItem(32, buildQuickArmorIcon(aTier, "BOOTS", "Boots", settings.isBlastProtBoots(), settings), e -> {
            if (e.isRightClick()) {
                openArmorEnchantStudio();
            } else {
                settings.setBlastProtBoots(!settings.isBlastProtBoots());
                syncArmorAndRefresh(settings);
            }
        });

        // Slot 33: Full Armor Enchantment Customizer GUI Button
        setItem(33, ItemBuilder.of(Material.ENCHANTING_TABLE)
                .name("<light_purple><bold>✦ Customize Armor Enchantments</bold></light_purple>")
                .lore(
                        "<gray>Configure Protection IV vs Blast Protection IV,",
                        "<gray>Unbreaking III, Mending, Feather Falling IV,",
                        "<gray>Depth Strider III, Swift Sneak III & Thorns III",
                        "<gray>for <aqua>Diamond</aqua> & <dark_purple>Netherite</dark_purple> armor!",
                        "",
                        "<green>» Click to open Armor Enchantment Studio</green>"
                )
                .build(), e -> openArmorEnchantStudio());

        // Slot 34: Sword Sharpness Level Adjuster
        setItem(34, ItemBuilder.of(Material.ENCHANTED_BOOK)
                .name("<gold><bold>Sword Sharpness: Level " + sharp + "</bold></gold>")
                .lore(
                        "<gray>Adjust Sharpness <white>(0 - 5)</white> on Iron,",
                        "<gray>Diamond & Netherite swords.",
                        "",
                        "<green>Left-Click:</green> +1  <dark_gray>|</dark_gray>  <red>Right-Click:</red> -1"
                )
                .build(), e -> {
            int next = e.isRightClick() ? (sharp <= 0 ? 5 : sharp - 1) : (sharp >= 5 ? 0 : sharp + 1);
            settings.setSwordSharpness(next);
            plugin.savePlayerSettings(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            open();
        });

        // ================= ROW 5: BOTTOM ACTION CONTROLS =================
        // Slot 45: Cancel & Exit
        setItem(45, ItemBuilder.of(Material.RED_TERRACOTTA)
                .name("<red><bold>✖ Cancel & Discard</bold></red>")
                .lore(
                        "<gray>Discard unsaved changes and restore",
                        "<gray>your original survival inventory."
                )
                .build(), e -> {
            transitioningSubmenu = true;
            player.setItemOnCursor(null);
            player.closeInventory();
            plugin.getKitEditorSession().cancel(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 0.8f);
        });

        // Slot 47: Reset to Default Kit
        setItem(47, ItemBuilder.of(Material.CLOCK)
                .name("<yellow><bold>↺ Reset to Default Kit</bold></yellow>")
                .lore(
                        "<gray>Resets your inventory & hotbar to the",
                        "<gray>standard CPVP meta layout."
                )
                .build(), e -> {
            player.setItemOnCursor(null);
            plugin.getKitService().resetLayout(player);
            plugin.getKitEditorSession().refreshDefaultKit(player);
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.0f);
            Text.send(player, "<yellow>Kit reset to default layout.</yellow>");
        });

        // Slot 48: Fill Empty Slots with Totems
        setItem(48, ItemBuilder.of(Material.TOTEM_OF_UNDYING)
                .name("<gold><bold>⚡ Fill Empty Slots with Totems</bold></gold>")
                .lore(
                        "<gray>Instantly fills every empty slot in your",
                        "<gray>inventory, hotbar & offhand with Totems!"
                )
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS)
                .build(), e -> {
            for (int i = 0; i < 36; i++) {
                ItemStack cur = player.getInventory().getItem(i);
                if (cur == null || cur.getType().isAir()) {
                    player.getInventory().setItem(i, new ItemStack(Material.TOTEM_OF_UNDYING));
                }
            }
            ItemStack off = player.getInventory().getItemInOffHand();
            if (off == null || off.getType().isAir()) {
                player.getInventory().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            }
            player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_GOLD, 0.8f, 1.3f);
        });

        // Slot 50: Offhand Totem / Gapple / Pearl Quick Toggle
        ItemStack currentOffhand = player.getInventory().getItemInOffHand();
        Material offMat = (currentOffhand != null && !currentOffhand.getType().isAir())
                ? currentOffhand.getType()
                : Material.TOTEM_OF_UNDYING;
        setItem(50, ItemBuilder.of(offMat)
                .name("<aqua><bold>Offhand Slot: " + formatMaterial(offMat) + "</bold></aqua>")
                .lore(
                        "<gray>Click to cycle your Offhand item between:",
                        "<yellow>• Totem of Undying</yellow>",
                        "<light_purple>• Enchanted Golden Apple</light_purple>",
                        "<yellow>• Normal Golden Apple</yellow>",
                        "<light_purple>• End Crystal</light_purple>",
                        "<gray>Or drop any item onto this button to set offhand!"
                )
                .build(), e -> {
            ItemStack cursor = e.getCursor();
            if (cursor != null && !cursor.getType().isAir()) {
                player.getInventory().setItemInOffHand(cursor.clone());
                player.setItemOnCursor(null);
            } else {
                ItemStack nextOff = switch (offMat) {
                    case TOTEM_OF_UNDYING -> new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 64);
                    case ENCHANTED_GOLDEN_APPLE -> new ItemStack(Material.GOLDEN_APPLE, 64);
                    case GOLDEN_APPLE -> new ItemStack(Material.END_CRYSTAL, 64);
                    default -> new ItemStack(Material.TOTEM_OF_UNDYING, 1);
                };
                player.getInventory().setItemInOffHand(nextOff);
            }
            player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.7f, 1.2f);
            open();
        });

        // Slot 51: Trash / Clear Cursor or Clear Inventory
        setItem(51, ItemBuilder.of(Material.LAVA_BUCKET)
                .name("<red><bold>🗑 Trash / Clear Item</bold></red>")
                .lore(
                        "<gray>• Click with an item on your cursor to <red>delete it</red>.",
                        "<gray>• <yellow>Shift-Right-Click</yellow> with empty cursor to clear all",
                        "<gray>  inventory slots so you can build from scratch!"
                )
                .build(), e -> {
            ItemStack cursor = e.getCursor();
            if (cursor != null && !cursor.getType().isAir()) {
                player.setItemOnCursor(null);
                player.playSound(player.getLocation(), Sound.BLOCK_LAVA_EXTINGUISH, 0.5f, 1.4f);
            } else if (e.isShiftClick() && e.isRightClick()) {
                for (int i = 0; i < 36; i++) {
                    player.getInventory().setItem(i, null);
                }
                player.playSound(player.getLocation(), Sound.ITEM_BUCKET_EMPTY_LAVA, 0.6f, 1.1f);
            }
        });

        // Slot 53: Save Kit & Exit
        setItem(53, ItemBuilder.of(Material.LIME_TERRACOTTA)
                .name("<green><bold>✔ Save Kit & Exit</bold></green>")
                .lore(
                        "<gray>Saves your exact 36-slot inventory, hotbar,",
                        "<gray>offhand, and Diamond/Netherite armor enchants!",
                        "",
                        "<green>» Click to save and return</green>"
                )
                .build(), e -> {
            transitioningSubmenu = true;
            player.setItemOnCursor(null);
            player.closeInventory();
            plugin.getKitEditorSession().save(player);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.3f);
        });

        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private void addPaletteItem(int slot, ItemStack functionalItem, String displayName, String description) {
        ItemStack display = ItemBuilder.of(functionalItem.clone())
                .name(displayName)
                .lore(
                        description,
                        "",
                        "<green>» Click:</green> <gray>Pick up on cursor to place in any slot</gray>",
                        "<yellow>» Shift-Click:</yellow> <gray>Add directly to your inventory</gray>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build();
        setItem(slot, display, e -> givePaletteItem(e, functionalItem.clone()));
    }

    private void givePaletteItem(InventoryClickEvent e, ItemStack cleanItem) {
        if (e.isShiftClick()) {
            player.getInventory().addItem(cleanItem);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.5f, 1.3f);
        } else {
            player.setItemOnCursor(cleanItem);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.25f);
        }
    }

    private ItemStack buildQuickArmorIcon(BotSettings.ArmorTier tier, String slotType, String label,
                                          boolean blastProt, BotSettings settings) {
        ItemStack piece = Kit.createArmorPiece(tier, slotType, settings);
        String protName = blastProt ? "<gold>Blast Protection IV</gold>" : "<aqua>Protection IV</aqua>";
        return ItemBuilder.of(piece)
                .name("<white><bold>" + tier.name() + " " + label + "</bold></white>")
                .lore(
                        "<gray>Primary: " + protName,
                        "<gray>Unbreaking III: " + (settings.isArmorUnbreaking() ? "<green>ON</green>" : "<red>OFF</red>")
                                + " <dark_gray>|</dark_gray> <gray>Mending: " + (settings.isArmorMending() ? "<green>ON</green>" : "<red>OFF</red>"),
                        "",
                        "<green>Left-Click:</green> <gray>Toggle Prot IV / Blast Prot IV</gray>",
                        "<yellow>Right-Click:</yellow> <gray>Open full Armor Enchant Studio</gray>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build();
    }

    private void openArmorEnchantStudio() {
        transitioningSubmenu = true;
        player.setItemOnCursor(null);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        new ArmorEnchantMenu(plugin, player, true).open();
    }

    private void syncArmorAndRefresh(BotSettings settings) {
        plugin.savePlayerSettings(player);
        Kit kit = Kit.createFromSettings(settings);
        player.getInventory().setArmorContents(kit.getArmor());
        player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_NETHERITE, 0.6f, 1.2f);
        open();
    }

    private String formatMaterial(Material mat) {
        return mat.name().replace('_', ' ');
    }

    @Override
    public void handleClick(InventoryClickEvent event) {
        int rawSlot = event.getRawSlot();
        if (rawSlot >= size) {
            // Player clicked inside their own bottom inventory (slots 54..89):
            // Allow full normal arrangement except shift-clicking items up into the top GUI
            if (event.isShiftClick()) {
                event.setCancelled(true);
                ItemStack clicked = event.getCurrentItem();
                if (clicked != null && !clicked.getType().isAir()) {
                    // Shift-clicking an item in the player's own inventory deletes it cleanly (quick clear)
                    event.setCurrentItem(null);
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.4f, 1.4f);
                }
                return;
            }
            event.setCancelled(false);
            return;
        }
        // Clicked in top GUI (0..53)
        super.handleClick(event);
    }

    @Override
    public void handleDrag(InventoryDragEvent event) {
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < size) {
                event.setCancelled(true);
                return;
            }
        }
        event.setCancelled(false);
    }

    @Override
    public void handleClose(InventoryCloseEvent event) {
        if (transitioningSubmenu) {
            return;
        }
        if (plugin.getKitEditorSession().isEditing(player)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && plugin.getKitEditorSession().isEditing(player)) {
                    player.setItemOnCursor(null);
                    plugin.getKitEditorSession().save(player);
                }
            });
        }
    }
}
