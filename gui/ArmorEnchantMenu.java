package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.kit.Kit;
import com.ultimatecpvp.util.ItemBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

public class ArmorEnchantMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private final boolean returnToKitEditor;
    private boolean navigatingInternally = false;

    public ArmorEnchantMenu(UltimateCpvpPractice plugin, Player player, boolean returnToKitEditor) {
        super(player, 6, "<gradient:#00e5ff:#7c4dff><bold>Diamond & Netherite Armor Enchants</bold></gradient>");
        this.plugin = plugin;
        this.returnToKitEditor = returnToKitEditor;
    }

    @Override
    public void open() {
        this.navigatingInternally = true;
        try {
            super.open();
        } finally {
            this.navigatingInternally = false;
        }
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        BotSettings.ArmorTier displayTier = (settings.getArmorTier() == BotSettings.ArmorTier.DIAMOND
                || settings.getArmorTier() == BotSettings.ArmorTier.NETHERITE)
                ? settings.getArmorTier()
                : BotSettings.ArmorTier.NETHERITE;

        // Slot 4: Armor Material Selector (Diamond <-> Netherite)
        setItem(4, ItemBuilder.of(displayTier == BotSettings.ArmorTier.DIAMOND
                        ? Material.DIAMOND_CHESTPLATE : Material.NETHERITE_CHESTPLATE)
                .name("<aqua><bold>Armor Material: " + displayTier.name() + "</bold></aqua>")
                .lore(
                        "<gray>Switch between <aqua>DIAMOND</aqua> and <dark_purple>NETHERITE</dark_purple>",
                        "<gray>armor for your kit & bot loadouts.",
                        "",
                        "<yellow>» Click to switch Diamond / Netherite</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            settings.setArmorTier(displayTier == BotSettings.ArmorTier.DIAMOND
                    ? BotSettings.ArmorTier.NETHERITE
                    : BotSettings.ArmorTier.DIAMOND);
            saveAndSyncArmor(settings);
        });

        // Row 1 (Slots 10, 12, 14, 16): Live Preview of Helmet, Chestplate, Leggings, Boots + Prot IV / Blast Prot IV Toggle
        setItem(10, buildArmorPieceButton(displayTier, "HELMET", "Helmet", settings.isBlastProtHelmet(), settings), e -> {
            settings.setBlastProtHelmet(!settings.isBlastProtHelmet());
            saveAndSyncArmor(settings);
        });

        setItem(12, buildArmorPieceButton(displayTier, "CHESTPLATE", "Chestplate", settings.isBlastProtChestplate(), settings), e -> {
            settings.setBlastProtChestplate(!settings.isBlastProtChestplate());
            saveAndSyncArmor(settings);
        });

        setItem(14, buildArmorPieceButton(displayTier, "LEGGINGS", "Leggings", settings.isBlastProtLeggings(), settings), e -> {
            settings.setBlastProtLeggings(!settings.isBlastProtLeggings());
            saveAndSyncArmor(settings);
        });

        setItem(16, buildArmorPieceButton(displayTier, "BOOTS", "Boots", settings.isBlastProtBoots(), settings), e -> {
            settings.setBlastProtBoots(!settings.isBlastProtBoots());
            saveAndSyncArmor(settings);
        });

        // Row 2 (Slots 19..25): Secondary Enchantment Toggles
        setItem(19, buildEnchantToggle("Helmet: Aqua Affinity & Respiration III",
                settings.isHelmetAquaRespiration(),
                "<gray>Adds <aqua>Aqua Affinity I</aqua> & <aqua>Respiration III</aqua> to Helmet."), e -> {
            settings.setHelmetAquaRespiration(!settings.isHelmetAquaRespiration());
            saveAndSyncArmor(settings);
        });

        setItem(20, buildEnchantToggle("All Pieces: Unbreaking III",
                settings.isArmorUnbreaking(),
                "<gray>Adds <aqua>Unbreaking III</aqua> to all 4 armor pieces."), e -> {
            settings.setArmorUnbreaking(!settings.isArmorUnbreaking());
            saveAndSyncArmor(settings);
        });

        setItem(21, buildEnchantToggle("All Pieces: Mending",
                settings.isArmorMending(),
                "<gray>Adds <aqua>Mending I</aqua> to repair armor with XP bottles."), e -> {
            settings.setArmorMending(!settings.isArmorMending());
            saveAndSyncArmor(settings);
        });

        setItem(22, buildEnchantToggle("Leggings: Swift Sneak III",
                settings.isLeggingsSwiftSneak(),
                "<gray>Adds <aqua>Swift Sneak III</aqua> for fast crouch-crystal movement."), e -> {
            settings.setLeggingsSwiftSneak(!settings.isLeggingsSwiftSneak());
            saveAndSyncArmor(settings);
        });

        setItem(23, buildEnchantToggle("Boots: Feather Falling IV",
                settings.isBootsFeatherFalling(),
                "<gray>Adds <aqua>Feather Falling IV</aqua> to reduce pearl & fall damage."), e -> {
            settings.setBootsFeatherFalling(!settings.isBootsFeatherFalling());
            saveAndSyncArmor(settings);
        });

        setItem(24, buildEnchantToggle("Boots: Depth Strider III",
                settings.isBootsDepthStrider(),
                "<gray>Adds <aqua>Depth Strider III</aqua> for water mobility."), e -> {
            settings.setBootsDepthStrider(!settings.isBootsDepthStrider());
            saveAndSyncArmor(settings);
        });

        setItem(25, buildEnchantToggle("All Pieces: Thorns III",
                settings.isArmorThorns(),
                "<gray>Toggles <aqua>Thorns III</aqua> on all armor pieces."), e -> {
            settings.setArmorThorns(!settings.isArmorThorns());
            saveAndSyncArmor(settings);
        });

        // Row 3 (Slots 29, 31, 33): Quick Protection Presets
        setItem(29, ItemBuilder.of(Material.TOTEM_OF_UNDYING)
                .name("<gold><bold>★ Preset: Standard CPVP Meta</bold></gold>")
                .lore(
                        "<gray>Prot IV Helmet, Chestplate & Boots",
                        "<gray>+ <gold>Blast Protection IV Leggings</gold>",
                        "<gray>+ Max utility enchantments (No Thorns).",
                        "",
                        "<yellow>» Click to apply preset</yellow>"
                )
                .build(), e -> {
            settings.setBlastProtHelmet(false);
            settings.setBlastProtChestplate(false);
            settings.setBlastProtLeggings(true);
            settings.setBlastProtBoots(false);
            settings.setArmorUnbreaking(true);
            settings.setArmorMending(true);
            settings.setBootsFeatherFalling(true);
            settings.setBootsDepthStrider(true);
            settings.setLeggingsSwiftSneak(true);
            settings.setHelmetAquaRespiration(true);
            settings.setArmorThorns(false);
            saveAndSyncArmor(settings);
        });

        setItem(31, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<red><bold>★ Preset: Double Blast Prot (2/2)</bold></red>")
                .lore(
                        "<gray>Prot IV Helmet & Chestplate",
                        "<gray>+ <gold>Blast Protection IV Leggings & Boots</gold>.",
                        "",
                        "<yellow>» Click to apply preset</yellow>"
                )
                .build(), e -> {
            settings.setBlastProtHelmet(false);
            settings.setBlastProtChestplate(false);
            settings.setBlastProtLeggings(true);
            settings.setBlastProtBoots(true);
            saveAndSyncArmor(settings);
        });

        setItem(33, ItemBuilder.of(Material.DIAMOND_SWORD)
                .name("<aqua><bold>★ Preset: Full Protection IV (4/4)</bold></aqua>")
                .lore(
                        "<gray>Protection IV on all 4 armor pieces",
                        "<gray>for maximum sword & melee damage reduction.",
                        "",
                        "<yellow>» Click to apply preset</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            settings.setBlastProtHelmet(false);
            settings.setBlastProtChestplate(false);
            settings.setBlastProtLeggings(false);
            settings.setBlastProtBoots(false);
            saveAndSyncArmor(settings);
        });

        // Bottom Bar (Slot 49: Back)
        setItem(49, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to " + (returnToKitEditor ? "Kit & Inventory Editor" : "Loadout Menu") + "</bold></yellow>")
                .lore("<gray>Return with your saved armor enchantments.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.1f);
            navigatingInternally = true;
            try {
                if (returnToKitEditor) {
                    new KitEditorMenu(plugin, player).open();
                } else {
                    new LoadoutMenu(plugin, player).open();
                }
            } finally {
                navigatingInternally = false;
            }
        });

        if (!returnToKitEditor) {
            MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_NONE);
        }
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private ItemStack buildArmorPieceButton(BotSettings.ArmorTier tier, String slotType, String label,
                                            boolean blastProt, BotSettings settings) {
        Material mat = Material.valueOf(tier.name() + "_" + slotType);
        String protLabel = blastProt ? "<gold>Blast Protection IV</gold>" : "<aqua>Protection IV</aqua>";
        ItemBuilder b = ItemBuilder.of(mat)
                .name("<white><bold>" + tier.name() + " " + label + "</bold></white>")
                .lore(
                        "<gray>Primary Enchant: " + protLabel,
                        "<gray>Unbreaking III: " + onOff(settings.isArmorUnbreaking())
                                + " <dark_gray>|</dark_gray> <gray>Mending: " + onOff(settings.isArmorMending()),
                        "",
                        "<yellow>» Click to toggle Protection IV / Blast Protection IV</yellow>"
                )
                .enchant(blastProt ? Enchantment.BLAST_PROTECTION : Enchantment.PROTECTION, 4);
        if (settings.isArmorUnbreaking()) b.enchant(Enchantment.UNBREAKING, 3);
        if (settings.isArmorMending()) b.enchant(Enchantment.MENDING, 1);
        if (settings.isArmorThorns()) b.enchant(Enchantment.THORNS, 3);
        if ("HELMET".equals(slotType) && settings.isHelmetAquaRespiration()) {
            b.enchant(Enchantment.AQUA_AFFINITY, 1).enchant(Enchantment.RESPIRATION, 3);
        } else if ("LEGGINGS".equals(slotType) && settings.isLeggingsSwiftSneak()) {
            b.enchant(Enchantment.SWIFT_SNEAK, 3);
        } else if ("BOOTS".equals(slotType)) {
            if (settings.isBootsFeatherFalling()) b.enchant(Enchantment.FEATHER_FALLING, 4);
            if (settings.isBootsDepthStrider()) b.enchant(Enchantment.DEPTH_STRIDER, 3);
        }
        return b.build();
    }

    private ItemStack buildEnchantToggle(String name, boolean enabled, String desc) {
        ItemBuilder b = ItemBuilder.of(enabled ? Material.ENCHANTED_BOOK : Material.BOOK)
                .name("<light_purple><bold>" + name + ": " + onOff(enabled) + "</bold></light_purple>")
                .lore(desc, "", "<yellow>» Click to toggle</yellow>");
        return b.build();
    }

    private String onOff(boolean enabled) {
        return enabled ? "<green>ON</green>" : "<red>OFF</red>";
    }

    private void saveAndSyncArmor(BotSettings settings) {
        plugin.savePlayerSettings(player);
        if (plugin.getKitEditorSession().isEditing(player)) {
            Kit kit = Kit.createFromSettings(settings);
            player.getInventory().setArmorContents(kit.getArmor());
        }
        player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.5f, 1.3f);
        open();
    }

    @Override
    public void handleClose(InventoryCloseEvent event) {
        if (navigatingInternally) {
            return;
        }
        if (returnToKitEditor && plugin.getKitEditorSession().isEditing(player)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && plugin.getKitEditorSession().isEditing(player)) {
                    player.setItemOnCursor(null);
                    plugin.getKitEditorSession().save(player);
                }
            });
        }
    }
}
