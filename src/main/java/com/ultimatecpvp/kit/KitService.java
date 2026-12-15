package com.ultimatecpvp.kit;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.*;

public class KitService {
    public static final int OFFHAND_SLOT = 40;

    private final UltimateCpvpPractice plugin;
    // Map of Player UUID -> Map of Slot Index (0-35, 40) -> KitSlotCategory
    private final Map<UUID, Map<Integer, KitSlotCategory>> customLayouts = new HashMap<>();

    public KitService(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    public void giveKit(Player player, BotSettings settings) {
        giveKit(player, settings, false);
    }

    public void giveKit(Player player, BotSettings settings, boolean isPlayer) {
        giveKit(player, settings, isPlayer, false);
    }

    public void giveKit(Player player, BotSettings settings, boolean isPlayer, boolean forceMirror) {
        Kit kit = Kit.createFromSettings(settings);

        if (isPlayer && !forceMirror && !settings.isMirrorKitToPlayer()) {
            // Even when keeping custom survival inventory, ensure armor is equipped by default if missing (unless ArmorTier.NONE)
            PlayerInventory inv = player.getInventory();
            if (settings.getArmorTier() != BotSettings.ArmorTier.NONE && isMissingArmor(inv)) {
                Kit.equipArmor(inv, kit.getArmor());
                player.updateInventory();
            }
            return;
        }

        Map<Integer, KitSlotCategory> layout = isPlayer ? customLayouts.get(player.getUniqueId()) : null;

        if (layout == null || layout.isEmpty()) {
            kit.apply(player);
            return;
        }

        // Check whether this layout was saved via the v0.2.0.0 full-inventory GUI editor (contains EMPTY or detailed slots)
        boolean fullCustomInventory = layout.size() >= 36
                || layout.containsValue(KitSlotCategory.EMPTY)
                || layout.containsValue(KitSlotCategory.GOLDEN_APPLE)
                || layout.containsValue(KitSlotCategory.IRON_SWORD)
                || layout.containsValue(KitSlotCategory.DIAMOND_SWORD)
                || layout.containsValue(KitSlotCategory.NETHERITE_SWORD);

        PlayerInventory inv = player.getInventory();
        inv.clear();

        if (fullCustomInventory) {
            KitSlotCategory offCat = layout.get(OFFHAND_SLOT);
            if (offCat != null && offCat != KitSlotCategory.EMPTY && offCat != KitSlotCategory.UNKNOWN) {
                inv.setItemInOffHand(Kit.createItemForCategory(offCat, settings));
            } else if (offCat == null && kit.getOffhand() != null) {
                inv.setItemInOffHand(kit.getOffhand());
            }

            for (int slot = 0; slot < 36; slot++) {
                KitSlotCategory cat = layout.get(slot);
                if (cat != null && cat != KitSlotCategory.EMPTY && cat != KitSlotCategory.UNKNOWN) {
                    ItemStack created = Kit.createItemForCategory(cat, settings);
                    if (created != null) {
                        inv.setItem(slot, created);
                    }
                }
            }
            Kit.equipArmor(inv, kit.getArmor());
            player.updateInventory();
            return;
        }

        // Legacy category pool redistribution
        List<ItemStack> pool = new ArrayList<>();
        if (kit.getOffhand() != null && kit.getOffhand().getType() != Material.AIR) {
            pool.add(kit.getOffhand().clone());
        }
        for (ItemStack is : kit.getContents()) {
            if (is != null && is.getType() != Material.AIR) {
                pool.add(is.clone());
            }
        }

        // 1. Offhand slot (40)
        KitSlotCategory offhandCategory = layout.get(OFFHAND_SLOT);
        if (offhandCategory != null) {
            Iterator<ItemStack> it = pool.iterator();
            while (it.hasNext()) {
                ItemStack item = it.next();
                if (KitSlotCategory.fromItem(item) == offhandCategory) {
                    inv.setItemInOffHand(item);
                    it.remove();
                    break;
                }
            }
        } else if (kit.getOffhand() != null) {
            inv.setItemInOffHand(kit.getOffhand());
        }

        // 2. Inventory slots (0-35)
        for (int slot = 0; slot < 36; slot++) {
            KitSlotCategory desiredCategory = layout.get(slot);
            if (desiredCategory != null && desiredCategory != KitSlotCategory.UNKNOWN) {
                Iterator<ItemStack> it = pool.iterator();
                while (it.hasNext()) {
                    ItemStack item = it.next();
                    if (KitSlotCategory.fromItem(item) == desiredCategory) {
                        inv.setItem(slot, item);
                        it.remove();
                        break;
                    }
                }
            }
        }

        // 3. Place any remaining items in pool into first free empty slots
        for (ItemStack remaining : pool) {
            inv.addItem(remaining);
        }

        Kit.equipArmor(inv, kit.getArmor());
        player.updateInventory();
    }

    private boolean isMissingArmor(PlayerInventory inv) {
        return isAirOrNull(inv.getHelmet())
                || isAirOrNull(inv.getChestplate())
                || isAirOrNull(inv.getLeggings())
                || isAirOrNull(inv.getBoots());
    }

    private boolean isAirOrNull(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    public void saveLayout(Player player) {
        Map<Integer, KitSlotCategory> layout = new HashMap<>();
        PlayerInventory inv = player.getInventory();

        for (int i = 0; i < 36; i++) {
            ItemStack is = inv.getItem(i);
            KitSlotCategory cat = KitSlotCategory.fromDetailedItem(is);
            if (cat != KitSlotCategory.UNKNOWN) {
                layout.put(i, cat);
            }
        }

        // Offhand
        ItemStack offhand = inv.getItemInOffHand();
        KitSlotCategory offCat = KitSlotCategory.fromDetailedItem(offhand);
        if (offCat != KitSlotCategory.UNKNOWN) {
            layout.put(OFFHAND_SLOT, offCat);
        }

        customLayouts.put(player.getUniqueId(), layout);
        plugin.getStatsRepository().saveKitLayout(player.getUniqueId(), layout);
    }

    public void loadLayout(UUID uuid, Map<Integer, KitSlotCategory> layout) {
        if (layout != null) {
            customLayouts.put(uuid, layout);
        }
    }

    public void resetLayout(Player player) {
        customLayouts.remove(player.getUniqueId());
        plugin.getStatsRepository().saveKitLayout(player.getUniqueId(), null);
    }

    public Map<Integer, KitSlotCategory> getLayout(UUID uuid) {
        return customLayouts.get(uuid);
    }
}
