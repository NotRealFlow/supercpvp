package com.ultimatecpvp.gui;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.util.ItemBuilder;
import com.ultimatecpvp.util.Text;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

public class LoadoutMenu extends Menu {

    private final UltimateCpvpPractice plugin;
    private static final int[] TOTEM_PRESETS = {4, 8, 14, 24, 48};
    private static final int[] TOTEM_SLOTS = {10, 11, 12, 13, 14};

    public LoadoutMenu(UltimateCpvpPractice plugin, Player player) {
        super(player, 6, "<gradient:#00bfff:#1e90ff><bold>Bot Loadout & Presets</bold></gradient>");
        this.plugin = plugin;
    }

    @Override
    public void build() {
        BotSettings settings = plugin.getPlayerSettings(player);
        String totemLabel = settings.isInfiniteTotems() ? "Infinite" : String.valueOf(settings.getTotemsCount());

        // Slot 4: Overview Header
        setItem(4, ItemBuilder.of(Material.ARMOR_STAND)
                .name("<aqua><bold>Current Bot Equipment</bold></aqua>")
                .lore(
                        "<gray>Tier: " + settings.getTier().getFormattedName() + " <dark_gray>|</dark_gray> <gray>Totems: <yellow>" + totemLabel + "</yellow>",
                        "<gray>Armor: <aqua>" + settings.getArmorTier().name() + "</aqua> <dark_gray>|</dark_gray> <gray>Sword: <aqua>" + settings.getSwordTier().name() + " S" + settings.getSwordSharpness() + "</aqua>",
                        "",
                        "<dark_gray>Loadout changes save automatically (Ranked eligible unless AI is custom-tuned)."
                )
                .build());

        // Row 1: Totems (Quick Picks + Fine Counter + Infinite)
        for (int i = 0; i < TOTEM_PRESETS.length; i++) {
            int count = TOTEM_PRESETS[i];
            boolean selected = !settings.isInfiniteTotems() && settings.getTotemsCount() == count;
            ItemBuilder builder = ItemBuilder.of(Material.TOTEM_OF_UNDYING, Math.min(64, Math.max(1, count)))
                    .name((selected ? "<green><bold>✔ " : "<yellow>") + count + " Totems" + (selected ? "</bold></green>" : "</yellow>"))
                    .lore(
                            "<gray>Sets bot inventory to <white>" + count + "</white> totems.",
                            "",
                            selected ? "<green>Currently selected</green>" : "<yellow>» Click to apply</yellow>"
                    );
            if (selected) {
                builder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
            }
            setItem(TOTEM_SLOTS[i], builder.build(), e -> {
                settings.setInfiniteTotems(false);
                settings.setTotemsCount(count);
                saveAndRefresh();
            });
        }

        // Slot 15: Custom Totem Adjuster
        setItem(15, ItemBuilder.of(Material.NAME_TAG)
                .name("<gold><bold>Custom Totems: " + totemLabel + "</bold></gold>")
                .lore(
                        "<gray>Set any custom amount from <white>0</white> to <white>64</white>.",
                        "",
                        "<green>Left-Click:</green> +1  <dark_gray>|</dark_gray>  <red>Right-Click:</red> -1",
                        "<green>Shift-Left:</green> +4 <dark_gray>|</dark_gray>  <red>Shift-Right:</red> -4"
                )
                .build(), e -> {
            settings.setInfiniteTotems(false);
            int delta = e.isShiftClick() ? 4 : 1;
            int next = settings.getTotemsCount() + (e.isRightClick() ? -delta : delta);
            settings.setTotemsCount(next);
            saveAndRefresh();
        });

        // Slot 16: Infinite Totems
        boolean inf = settings.isInfiniteTotems();
        ItemBuilder infBuilder = ItemBuilder.of(Material.NETHER_STAR)
                .name((inf ? "<green><bold>✔ Infinite Totems: ON</bold></green>" : "<gray><bold>Infinite Totems: OFF</bold></gray>"))
                .lore(
                        "<gray>Bot replenishes offhand totems endlessly.",
                        "<gray>Great for practicing combos & high-speed pops!",
                        "",
                        "<yellow>» Click to toggle</yellow>"
                );
        if (inf) {
            infBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        setItem(16, infBuilder.build(), e -> {
            settings.setInfiniteTotems(!settings.isInfiniteTotems());
            saveAndRefresh();
        });

        // Row 2: Armor, Armor Enchants, Sword, Sharpness, Axe
        setItem(19, ItemBuilder.of(getArmorIcon(settings.getArmorTier()))
                .name("<aqua><bold>Armor Material: " + settings.getArmorTier().name() + "</bold></aqua>")
                .lore(
                        "<gray>Adjust bot armor durability & protection.",
                        "",
                        "<green>Left-Click:</green> Next tier",
                        "<red>Right-Click:</red> Previous tier"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            settings.setArmorTier(e.isRightClick()
                    ? settings.getArmorTier().previous()
                    : settings.getArmorTier().next());
            saveAndRefresh();
        });

        setItem(20, ItemBuilder.of(Material.ENCHANTING_TABLE)
                .name("<light_purple><bold>✦ Diamond/Netherite Armor Enchants</bold></light_purple>")
                .lore(
                        "<gray>Customize Protection IV vs Blast Protection IV,",
                        "<gray>Unbreaking III, Mending, Feather Falling IV,",
                        "<gray>Depth Strider III & Swift Sneak III per piece.",
                        "",
                        "<green>» Click to open Armor Enchant Studio</green>"
                )
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            new ArmorEnchantMenu(plugin, player, false).open();
        });

        setItem(21, ItemBuilder.of(getSwordIcon(settings.getSwordTier()))
                .name("<aqua><bold>Sword Material: " + settings.getSwordTier().name() + "</bold></aqua>")
                .lore(
                        "<gray>Choose the sword tier held by the bot.",
                        "",
                        "<green>Left-Click:</green> Next tier",
                        "<red>Right-Click:</red> Previous tier"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            settings.setSwordTier(e.isRightClick()
                    ? settings.getSwordTier().previous()
                    : settings.getSwordTier().next());
            saveAndRefresh();
        });

        setItem(23, ItemBuilder.of(Material.ENCHANTED_BOOK)
                .name("<light_purple><bold>Sword Sharpness: Level " + settings.getSwordSharpness() + "</bold></light_purple>")
                .lore(
                        "<gray>Enchantment level on the bot's sword <white>(0 - 5)</white>.",
                        "",
                        "<green>Left-Click:</green> +1 Sharpness",
                        "<red>Right-Click:</red> -1 Sharpness"
                )
                .build(), e -> {
            int cur = settings.getSwordSharpness();
            int next = e.isRightClick() ? (cur <= 0 ? 5 : cur - 1) : (cur >= 5 ? 0 : cur + 1);
            settings.setSwordSharpness(next);
            saveAndRefresh();
        });

        setItem(25, ItemBuilder.of(Material.NETHERITE_AXE)
                .name("<yellow><bold>Shield-Break Axe: " + onOff(settings.isEnableAxe()) + "</bold></yellow>")
                .lore(
                        "<gray>Allows the bot to swap to an axe to",
                        "<gray>disable your shield when blocking.",
                        "",
                        "<yellow>» Click to toggle</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            settings.setEnableAxe(!settings.isEnableAxe());
            saveAndRefresh();
        });

        // Row 3: Crystals (28), Gapples (29), Anchors (30), Potions (31), Pearls (32), Mirror Kit (33)
        setItem(28, toggleItem(Material.END_CRYSTAL, "End Crystals", settings.isEnableCrystals(),
                "<gray>Enables obsidian + crystal combat & chaining."), e -> {
            settings.setEnableCrystals(!settings.isEnableCrystals());
            saveAndRefresh();
        });

        setItem(29, toggleItem(Material.ENCHANTED_GOLDEN_APPLE, "Enchanted Gapples", settings.isEnableGapples(),
                "<gray>Gives the bot God Apples for healing & fire res."), e -> {
            settings.setEnableGapples(!settings.isEnableGapples());
            saveAndRefresh();
        });

        setItem(30, toggleItem(Material.RESPAWN_ANCHOR, "Respawn Anchors", settings.isEnableAnchors(),
                "<gray>Enables anchor + glowstone blasting (Intermediate+)."), e -> {
            settings.setEnableAnchors(!settings.isEnableAnchors());
            saveAndRefresh();
        });

        ItemBuilder potionBuilder = ItemBuilder.of(Material.SPLASH_POTION)
                .name("<gold><bold>Combat Potions: " + onOff(settings.isEnablePotions()) + "</bold></gold>")
                .lore(
                        "<gray>Equips <aqua>Speed II</aqua> & <red>Strength II</red> splash potions.",
                        "<gray>Intermediate+ bots throw potions dynamically.",
                        "",
                        "<yellow>» Click to toggle</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP)
                .custom(meta -> {
                    if (meta instanceof PotionMeta pm) {
                        pm.setBasePotionType(PotionType.STRONG_SWIFTNESS);
                    }
                });
        if (settings.isEnablePotions()) {
            potionBuilder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        setItem(31, potionBuilder.build(), e -> {
            settings.setEnablePotions(!settings.isEnablePotions());
            saveAndRefresh();
        });

        setItem(32, toggleItem(Material.ENDER_PEARL, "Ender Pearls", settings.isEnablePearls(),
                "<gray>Enables aggro chasing & defensive pearl escapes."), e -> {
            settings.setEnablePearls(!settings.isEnablePearls());
            saveAndRefresh();
        });

        setItem(33, toggleItem(Material.ENDER_CHEST, "Mirror Player Kit", settings.isMirrorKitToPlayer(),
                "<gray>Matches your own CPVP armor & loadout scale."), e -> {
            settings.setMirrorKitToPlayer(!settings.isMirrorKitToPlayer());
            saveAndRefresh();
        });

        // Row 4: One-Click Presets (38, 39, 41, 42)
        setItem(38, ItemBuilder.of(Material.NETHERITE_CHESTPLATE)
                .name("<gold><bold>★ Preset: Standard Meta</bold></gold>")
                .lore(
                        "<gray>Full Netherite (Sharp V), <yellow>24 Totems</yellow>,",
                        "<gray>Crystals, Anchors, Pearls, Gapples & Potions.",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            settings.applyStandardMetaPreset();
            applyPresetNotify("Standard Meta");
        });

        setItem(39, ItemBuilder.of(Material.OBSIDIAN)
                .name("<light_purple><bold>★ Preset: Flat Crystal Only</bold></light_purple>")
                .lore(
                        "<gray>Standard Meta kit (<yellow>24 Totems</yellow>) with",
                        "<gray><red>Anchors disabled</red> — pure crystal + pearl.",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .build(), e -> {
            settings.applyFlatCrystalPreset();
            applyPresetNotify("Flat Crystal Only");
        });

        setItem(41, ItemBuilder.of(Material.APPLE)
                .name("<green><bold>★ Preset: Endurance Marathon</bold></green>")
                .lore(
                        "<gray>Standard Meta gear with <yellow>48 Totems</yellow>",
                        "<gray>for extended drain & stamina training.",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .build(), e -> {
            settings.applyEndurancePreset();
            applyPresetNotify("Endurance Marathon");
        });

        setItem(42, ItemBuilder.of(Material.DIAMOND_SWORD)
                .name("<aqua><bold>★ Preset: Sword & Pearl</bold></aqua>")
                .lore(
                        "<gray>Full Diamond (Sharp V), <yellow>8 Totems</yellow>,",
                        "<gray>Pearls, Gapples & Potions — <red>no Crystals/Anchors</red>.",
                        "",
                        "<yellow>» Click to load preset</yellow>"
                )
                .flags(ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            settings.applySwordPearlPreset();
            applyPresetNotify("Sword & Pearl");
        });

        // Bottom Controls: 47 (Back), 49 (Global Reset), 51 (Start Fight)
        setItem(47, ItemBuilder.of(Material.ARROW)
                .name("<yellow><bold>« Back to Main Menu</bold></yellow>")
                .lore("<gray>Return to the hub.")
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
            new MainMenu(plugin, player).open();
        });

        setItem(49, ItemBuilder.of(Material.TNT)
                .name("<red><bold>↺ Global Reset (Flagship Settings)</bold></red>")
                .lore(
                        "<gray>Resets <white>everything</white> (kit, armor enchants,",
                        "<gray>loadout, custom bot, dummy & drills) back to",
                        "<gray>flagship defaults!",
                        "",
                        "<yellow>» Click to open Global Reset confirmation!</yellow>"
                )
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.15f);
            new ConfirmResetMenu(plugin, player).open();
        });

        setItem(51, ItemBuilder.of(Material.END_CRYSTAL)
                .name("<green><bold>▶ Start Fight</bold></green>")
                .lore("<gray>Fight with this loadout immediately!")
                .enchant(Enchantment.UNBREAKING, 1)
                .flags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES)
                .build(), e -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
            player.closeInventory();
            plugin.getFightManager().startFight(player, null);
        });

        MenuNav.applyQuickNavBar(this, plugin, player, MenuNav.TAB_LOADOUT);
        fillBorder(Material.BLACK_STAINED_GLASS_PANE);
        fillBackground(Material.GRAY_STAINED_GLASS_PANE);
    }

    private org.bukkit.inventory.ItemStack toggleItem(Material mat, String title, boolean enabled, String desc) {
        ItemBuilder builder = ItemBuilder.of(mat)
                .name("<white><bold>" + title + ": " + onOff(enabled) + "</bold></white>")
                .lore(desc, "", "<yellow>» Click to toggle</yellow>")
                .flags(ItemFlag.HIDE_ATTRIBUTES);
        if (enabled) {
            builder.enchant(Enchantment.UNBREAKING, 1).flags(ItemFlag.HIDE_ENCHANTS);
        }
        return builder.build();
    }

    private void saveAndRefresh() {
        plugin.savePlayerSettings(player);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.25f);
        open();
    }

    private void applyPresetNotify(String presetName) {
        plugin.savePlayerSettings(player);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
        Text.send(player, "<green>Loaded loadout preset: <white><bold>" + presetName + "</bold></white><green>.");
        open();
    }

    private String onOff(boolean enabled) {
        return enabled ? "<green>ON</green>" : "<red>OFF</red>";
    }

    private Material getArmorIcon(BotSettings.ArmorTier tier) {
        return switch (tier) {
            case NONE -> Material.BARRIER;
            case LEATHER -> Material.LEATHER_CHESTPLATE;
            case CHAINMAIL -> Material.CHAINMAIL_CHESTPLATE;
            case IRON -> Material.IRON_CHESTPLATE;
            case GOLD -> Material.GOLDEN_CHESTPLATE;
            case DIAMOND -> Material.DIAMOND_CHESTPLATE;
            case NETHERITE -> Material.NETHERITE_CHESTPLATE;
        };
    }

    private Material getSwordIcon(BotSettings.SwordTier tier) {
        return switch (tier) {
            case WOODEN -> Material.WOODEN_SWORD;
            case STONE -> Material.STONE_SWORD;
            case IRON -> Material.IRON_SWORD;
            case GOLDEN -> Material.GOLDEN_SWORD;
            case DIAMOND -> Material.DIAMOND_SWORD;
            case NETHERITE -> Material.NETHERITE_SWORD;
        };
    }
}
