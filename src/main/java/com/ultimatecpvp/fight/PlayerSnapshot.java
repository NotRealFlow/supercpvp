package com.ultimatecpvp.fight;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class PlayerSnapshot {
    private final Player player;
    private final File file;

    private ItemStack[] inventoryContents;
    private ItemStack[] armorContents;
    private ItemStack offHandItem;
    private int level;
    private float exp;
    private double health;
    private int foodLevel;
    private float saturation;
    private GameMode gameMode;
    private Collection<PotionEffect> activePotionEffects;
    private Location location;

    public PlayerSnapshot(Plugin plugin, Player player) {
        this.player = player;
        File folder = new File(plugin.getDataFolder(), "snapshots");
        if (!folder.exists()) folder.mkdirs();
        this.file = new File(folder, player.getUniqueId() + ".yml");
    }

    public static boolean hasSnapshot(Plugin plugin, Player player) {
        File f = new File(new File(plugin.getDataFolder(), "snapshots"), player.getUniqueId() + ".yml");
        return f.exists();
    }

    public static void restoreIfPresent(Plugin plugin, Player player) {
        if (hasSnapshot(plugin, player)) {
            PlayerSnapshot snapshot = new PlayerSnapshot(plugin, player);
            snapshot.restore();
        }
    }

    private static ItemStack[] deepClone(ItemStack[] items) {
        if (items == null) return null;
        ItemStack[] copy = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            copy[i] = (items[i] != null) ? items[i].clone() : null;
        }
        return copy;
    }

    public void capture() {
        this.inventoryContents = deepClone(player.getInventory().getStorageContents());
        this.armorContents = deepClone(player.getInventory().getArmorContents());
        ItemStack off = player.getInventory().getItemInOffHand();
        this.offHandItem = (off != null) ? off.clone() : null;
        this.level = player.getLevel();
        this.exp = player.getExp();
        this.health = player.getHealth();
        this.foodLevel = player.getFoodLevel();
        this.saturation = player.getSaturation();
        this.gameMode = player.getGameMode();
        this.activePotionEffects = new ArrayList<>(player.getActivePotionEffects());
        this.location = player.getLocation().clone();

        saveToDisk();
    }

    public void restore() {
        if (!file.exists() && inventoryContents == null) return;

        if (inventoryContents == null) {
            loadFromDisk();
        }

        // Strip any Super CPVP items from cursor, storage, armor, and offhand BEFORE restoring original items
        try {
            player.setItemOnCursor(null);
        } catch (Throwable ignored) {}
        player.getInventory().clear();
        player.getInventory().setArmorContents(new ItemStack[4]);
        player.getInventory().setItemInOffHand(null);

        if (inventoryContents != null) {
            ItemStack[] restoredStorage = deepClone(inventoryContents);
            if (restoredStorage.length <= 36) {
                player.getInventory().setStorageContents(restoredStorage);
            } else {
                player.getInventory().setContents(restoredStorage);
            }
        }
        if (armorContents != null) {
            com.ultimatecpvp.kit.Kit.equipArmor(player.getInventory(), deepClone(armorContents));
        }
        if (offHandItem != null) {
            player.getInventory().setItemInOffHand(offHandItem.clone());
        }
        player.updateInventory();
        player.setLevel(level);
        player.setExp(exp);
        if (!player.isDead()) {
            player.setHealth(Math.max(1.0, Math.min(health, com.ultimatecpvp.util.VersionCompat.getMaxHealth(player))));
        }
        player.setFoodLevel(foodLevel);
        player.setSaturation(saturation);
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        if (gameMode != null) {
            player.setGameMode(gameMode);
        }

        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        if (activePotionEffects != null) {
            for (PotionEffect effect : activePotionEffects) {
                player.addPotionEffect(effect);
            }
        }

        if (file.exists()) {
            file.delete();
        }
    }

    private void saveToDisk() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("inventory", inventoryContents);
        config.set("armor", armorContents);
        config.set("offhand", offHandItem);
        config.set("level", level);
        config.set("exp", exp);
        config.set("health", health);
        config.set("food", foodLevel);
        config.set("saturation", saturation);
        config.set("gamemode", gameMode.name());
        config.set("location", location);

        List<String> effects = new ArrayList<>();
        for (PotionEffect effect : activePotionEffects) {
            effects.add(com.ultimatecpvp.util.VersionCompat.getPotionEffectKey(effect.getType()) + ":" + effect.getDuration() + ":" + effect.getAmplifier());
        }
        config.set("effects", effects);

        try {
            config.save(file);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void loadFromDisk() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        List<?> inv = config.getList("inventory");
        if (inv != null) {
            this.inventoryContents = inv.toArray(new ItemStack[0]);
        }
        List<?> arm = config.getList("armor");
        if (arm != null) {
            this.armorContents = arm.toArray(new ItemStack[0]);
        }
        this.offHandItem = config.getItemStack("offhand");
        this.level = config.getInt("level");
        this.exp = (float) config.getDouble("exp");
        this.health = config.getDouble("health", 20.0);
        this.foodLevel = config.getInt("food", 20);
        this.saturation = (float) config.getDouble("saturation", 5.0);
        String gmStr = config.getString("gamemode", "SURVIVAL");
        try {
            this.gameMode = (gmStr != null && !gmStr.isBlank()) ? GameMode.valueOf(gmStr) : GameMode.SURVIVAL;
        } catch (IllegalArgumentException ignored) {
            this.gameMode = GameMode.SURVIVAL;
        }
        this.location = config.getLocation("location");
        this.activePotionEffects = new ArrayList<>();

        List<String> effList = config.getStringList("effects");
        for (String eff : effList) {
            String[] parts = eff.split(":");
            if (parts.length == 3) {
                try {
                    PotionEffectType type = com.ultimatecpvp.util.VersionCompat.getPotionEffectByKey(parts[0]);
                    if (type != null) {
                        activePotionEffects.add(new PotionEffect(type, Integer.parseInt(parts[1]), Integer.parseInt(parts[2])));
                    }
                } catch (IllegalArgumentException ignored) {}
            }
        }
    }

    public Location getLocation() { return location; }
    public File getFile() { return file; }
}
