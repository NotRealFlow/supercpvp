package com.ultimatecpvp.gui;

import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

public abstract class Menu implements InventoryHolder {
    protected final Player player;
    protected final int size;
    protected final String title;
    protected final Inventory inventory;
    private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();

    public Menu(Player player, int rows, String title) {
        this.player = player;
        this.size = rows * 9;
        this.title = title;
        this.inventory = Bukkit.createInventory(this, this.size, Text.render(title));
    }

    public abstract void build();

    public void open() {
        build();
        if (player.getOpenInventory().getTopInventory().getHolder() == this) {
            player.updateInventory();
            return;
        }
        player.openInventory(inventory);
    }

    public void setItem(int slot, ItemStack item, Consumer<InventoryClickEvent> action) {
        if (slot >= 0 && slot < size) {
            inventory.setItem(slot, item);
            if (action != null) {
                actions.put(slot, action);
            } else {
                actions.remove(slot);
            }
        }
    }

    public void setItem(int slot, ItemStack item) {
        setItem(slot, item, null);
    }

    private void setIfEmpty(int slot, ItemStack item) {
        ItemStack existing = getInventory().getItem(slot);
        if (existing == null || existing.getType().isAir()) {
            setItem(slot, item);
        }
    }

    public void fillBackground(Material material) {
        ItemStack filler = ItemBuilder.of(material).name(" ").build();
        for (int i = 0; i < size; i++) {
            setIfEmpty(i, filler);
        }
    }

    public void fillBorder(Material material) {
        ItemStack filler = ItemBuilder.of(material).name(" ").build();
        int rows = size / 9;
        for (int c = 0; c < 9; c++) {
            setIfEmpty(c, filler);
            setIfEmpty((rows - 1) * 9 + c, filler);
        }
        for (int r = 1; r < rows - 1; r++) {
            setIfEmpty(r * 9, filler);
            setIfEmpty(r * 9 + 8, filler);
        }
    }

    public void handleClick(InventoryClickEvent event) {
        event.setCancelled(true);
        int slot = event.getRawSlot();
        Consumer<InventoryClickEvent> action = actions.get(slot);
        if (action != null) {
            action.accept(event);
        }
    }

    public void handleDrag(InventoryDragEvent event) {
        event.setCancelled(true);
    }

    public void handleClose(InventoryCloseEvent event) {
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
