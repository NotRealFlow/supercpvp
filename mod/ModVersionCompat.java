package com.ultimatecpvp.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Optional;

/**
 * Cross-version compatibility bridge for modded Minecraft 26.1.x and 26.x (Fabric, NeoForge, Forge).
 * Bridges API differences across 26.1.x, 26.2, and 26.3+ (such as 26.1.x Potions Holder$Reference,
 * 26.1.x Items.* vs 26.2+ ColorCollection, 26.1..26.2 ChatFormatting vs 26.3 TeamColor, and
 * 26.1..26.2 clickType vs 26.3 containerInput) using cached reflective handles.
 */
public final class ModVersionCompat {
    private static volatile Holder<MobEffect> cachedSpeed;
    private static volatile Holder<MobEffect> cachedStrength;
    private static volatile Holder<MobEffect> cachedResistance;
    private static volatile Item cachedBlackPane;
    private static volatile Item cachedGrayPane;

    private static volatile Field fallDistanceField;
    private static volatile Method setSelectedSlotMethod;
    private static volatile boolean setSelectedSlotChecked;
    private static volatile Field selectedSlotField;

    private static volatile Method cooldownMethod;
    private static volatile boolean cooldownTakesItemStack;
    private static volatile boolean cooldownChecked;

    private static volatile Method anchorCanSetSpawnMethod;
    private static volatile int anchorCanSetSpawnArity;
    private static volatile boolean anchorChecked;

    private static volatile Method levelPvpMethod;
    private static volatile boolean levelPvpChecked;
    private static volatile Method serverPvpMethod;
    private static volatile boolean serverPvpChecked;

    private static volatile Method containerIdMethod;
    private static volatile Method slotNumMethod;
    private static volatile Method buttonNumMethod;
    private static volatile Method clickTypeMethod;

    private static volatile Method entityLevelMethod;
    private static volatile Method itemStackGetComponentMethod;
    private static volatile Method serverPlayerEnderPearlsMethod;
    private static volatile boolean serverPlayerEnderPearlsChecked;
    private static volatile Method levelGameRulesMethod;
    private static volatile Holder<Potion> cachedStrongSwiftness;
    private static volatile Holder<Potion> cachedStrongStrength;

    private static volatile Field serverExpLevelField;
    private static volatile Field serverExpCenterField;
    private static volatile Field gameModeLevelField;
    private static volatile Field gameModePlayerField;

    private ModVersionCompat() {}

    /**
     * Resolves Entity's Level safely across Minecraft 26.1.x and 26.x.
     */
    public static Level getLevel(Entity entity) {
        if (entity == null) return null;
        Method m = entityLevelMethod;
        if (m == null) {
            try {
                m = Entity.class.getMethod("level");
                entityLevelMethod = m;
            } catch (Throwable ignored) {}
        }
        if (m != null) {
            try {
                Object res = m.invoke(entity);
                if (res instanceof Level l) return l;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Safely resolves the ServerLevel via {@link #getLevel(Entity)} across 26.1.x and 26.x.
     */
    public static ServerLevel getServerLevel(Entity entity) {
        Level lvl = getLevel(entity);
        return (lvl instanceof ServerLevel sl) ? sl : null;
    }

    /**
     * Returns entity world position using getX/getY/getZ across 26.1.x and 26.x.
     */
    public static Vec3 getPosition(Entity entity) {
        if (entity == null) return Vec3.ZERO;
        return new Vec3(entity.getX(), entity.getY(), entity.getZ());
    }

    /**
     * Sends a system chat message to a ServerPlayer using the invariant 2-arg overload.
     */
    public static void sendSystemMessage(ServerPlayer player, Component message) {
        if (player == null || message == null) return;
        try {
            player.sendSystemMessage(message, false);
        } catch (Throwable ignored) {}
    }

    /**
     * Reads a DataComponent from an ItemStack across 26.1.x and 26.x.
     */
    @SuppressWarnings("unchecked")
    public static <T> T getDataComponent(ItemStack stack, DataComponentType<T> type) {
        if (stack == null || stack.isEmpty() || type == null) return null;
        Method m = itemStackGetComponentMethod;
        if (m == null) {
            try {
                m = ItemStack.class.getMethod("get", DataComponentType.class);
                itemStackGetComponentMethod = m;
            } catch (Throwable ignored) {}
        }
        if (m != null) {
            try {
                return (T) m.invoke(stack, type);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Removes any in-flight ender pearls owned by a fake bot across 26.1.x and 26.x.
     */
    public static void clearBotEnderPearls(ServerPlayer fakePlayer) {
        if (fakePlayer == null) return;
        if (!serverPlayerEnderPearlsChecked) {
            try {
                serverPlayerEnderPearlsMethod = ServerPlayer.class.getMethod("getEnderPearls");
            } catch (Throwable ignored) {}
            serverPlayerEnderPearlsChecked = true;
        }
        if (serverPlayerEnderPearlsMethod != null) {
            try {
                Object res = serverPlayerEnderPearlsMethod.invoke(fakePlayer);
                if (res instanceof Collection<?> col && !col.isEmpty()) {
                    for (Object obj : new ArrayList<>(col)) {
                        if (obj instanceof Entity pearl && !pearl.isRemoved()) {
                            pearl.setRemoved(Entity.RemovalReason.UNLOADED_WITH_PLAYER);
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Resolves Potions.STRONG_SWIFTNESS safely across 26.1.x (where the static field type
     * is Holder$Reference) and 26.2+ (where it is Holder).
     */
    @SuppressWarnings("unchecked")
    public static Holder<Potion> getStrongSwiftnessPotion() {
        Holder<Potion> h = cachedStrongSwiftness;
        if (h == null) {
            h = resolvePotionField("STRONG_SWIFTNESS");
            cachedStrongSwiftness = h;
        }
        return h;
    }

    /**
     * Resolves Potions.STRONG_STRENGTH safely across 26.1.x (where the static field type
     * is Holder$Reference) and 26.2+ (where it is Holder).
     */
    @SuppressWarnings("unchecked")
    public static Holder<Potion> getStrongStrengthPotion() {
        Holder<Potion> h = cachedStrongStrength;
        if (h == null) {
            h = resolvePotionField("STRONG_STRENGTH");
            cachedStrongStrength = h;
        }
        return h;
    }

    @SuppressWarnings("unchecked")
    private static Holder<Potion> resolvePotionField(String... names) {
        for (String name : names) {
            try {
                Field f = Potions.class.getField(name);
                Object val = f.get(null);
                if (val instanceof Holder<?> h) {
                    return (Holder<Potion>) h;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    // ---- Shadow-free cached field extractors for Mixin hooks ----

    private static Field findCachedField(Class<?> cls, String... names) {
        Class<?> c = cls;
        while (c != null && c != Object.class) {
            for (String n : names) {
                try {
                    Field f = c.getDeclaredField(n);
                    f.setAccessible(true);
                    return f;
                } catch (Throwable ignored) {}
            }
            c = c.getSuperclass();
        }
        return null;
    }

    public static Object extractServerExplosionLevel(Object explosion) {
        if (explosion == null) return null;
        try {
            Field f = serverExpLevelField;
            if (f == null) {
                f = findCachedField(explosion.getClass(), "level");
                serverExpLevelField = f;
            }
            return f != null ? f.get(explosion) : null;
        } catch (Throwable ignored) { return null; }
    }

    public static Object extractServerExplosionCenter(Object explosion) {
        if (explosion == null) return null;
        try {
            Field f = serverExpCenterField;
            if (f == null) {
                f = findCachedField(explosion.getClass(), "center");
                serverExpCenterField = f;
            }
            return f != null ? f.get(explosion) : null;
        } catch (Throwable ignored) { return null; }
    }

    public static Object extractGameModeLevel(Object gameMode) {
        if (gameMode == null) return null;
        try {
            Field f = gameModeLevelField;
            if (f == null) {
                f = findCachedField(gameMode.getClass(), "level");
                gameModeLevelField = f;
            }
            return f != null ? f.get(gameMode) : null;
        } catch (Throwable ignored) { return null; }
    }

    public static Object extractGameModePlayer(Object gameMode) {
        if (gameMode == null) return null;
        try {
            Field f = gameModePlayerField;
            if (f == null) {
                f = findCachedField(gameMode.getClass(), "player");
                gameModePlayerField = f;
            }
            return f != null ? f.get(gameMode) : null;
        } catch (Throwable ignored) { return null; }
    }

    public static MinecraftServer getServer(ServerPlayer player) {
        ServerLevel lvl = getServerLevel(player);
        return lvl != null ? lvl.getServer() : null;
    }

    /**
     * Resolves SPEED / MOVEMENT_SPEED across 26.1.x and 26.x.
     */
    @SuppressWarnings("unchecked")
    public static Holder<MobEffect> getSpeedEffect() {
        Holder<MobEffect> h = cachedSpeed;
        if (h == null) {
            h = resolveMobEffectField("SPEED", "MOVEMENT_SPEED");
            cachedSpeed = h;
        }
        return h;
    }

    /**
     * Resolves STRENGTH / DAMAGE_BOOST across 26.1.x and 26.x.
     */
    @SuppressWarnings("unchecked")
    public static Holder<MobEffect> getStrengthEffect() {
        Holder<MobEffect> h = cachedStrength;
        if (h == null) {
            h = resolveMobEffectField("STRENGTH", "DAMAGE_BOOST");
            cachedStrength = h;
        }
        return h;
    }

    /**
     * Resolves RESISTANCE / DAMAGE_RESISTANCE across 26.1.x and 26.x.
     */
    @SuppressWarnings("unchecked")
    public static Holder<MobEffect> getResistanceEffect() {
        Holder<MobEffect> h = cachedResistance;
        if (h == null) {
            h = resolveMobEffectField("RESISTANCE", "DAMAGE_RESISTANCE");
            cachedResistance = h;
        }
        return h;
    }

    @SuppressWarnings("unchecked")
    private static Holder<MobEffect> resolveMobEffectField(String... fieldNames) {
        for (String name : fieldNames) {
            try {
                Field f = MobEffects.class.getField(name);
                Object val = f.get(null);
                if (val instanceof Holder<?> h) {
                    return (Holder<MobEffect>) h;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Zeroes Entity.fallDistance safely across 26.1.x and 26.x.
     */
    public static void resetFallDistance(Entity entity) {
        if (entity == null) return;
        try {
            Field f = fallDistanceField;
            if (f == null) {
                f = Entity.class.getDeclaredField("fallDistance");
                f.setAccessible(true);
                fallDistanceField = f;
            }
            if (f.getType() == float.class) {
                f.setFloat(entity, 0.0f);
            } else {
                f.setDouble(entity, 0.0);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Selects hotbar slot safely across 26.1.x and 26.x.
     */
    public static void selectHotbarSlot(ServerPlayer player, int slot) {
        if (player == null || slot < 0 || slot >= 9) return;
        Inventory inv = player.getInventory();
        if (!setSelectedSlotChecked) {
            try {
                setSelectedSlotMethod = Inventory.class.getMethod("setSelectedSlot", int.class);
            } catch (Throwable ignored) {}
            setSelectedSlotChecked = true;
        }
        if (setSelectedSlotMethod != null) {
            try {
                setSelectedSlotMethod.invoke(inv, slot);
                return;
            } catch (Throwable ignored) {}
        }
        try {
            Field f = selectedSlotField;
            if (f == null) {
                f = Inventory.class.getDeclaredField("selected");
                if (f.getType() == int.class) {
                    f.setAccessible(true);
                    selectedSlotField = f;
                }
            }
            if (f != null) {
                f.setInt(inv, slot);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Checks pearl/item cooldown safely across 26.1.x and 26.x.
     */
    public static boolean isOnCooldown(Player player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) return false;
        Object cooldowns = player.getCooldowns();
        if (cooldowns == null) return false;
        if (!cooldownChecked) {
            try {
                cooldownMethod = cooldowns.getClass().getMethod("isOnCooldown", ItemStack.class);
                cooldownTakesItemStack = true;
            } catch (Throwable ignored) {
                try {
                    cooldownMethod = cooldowns.getClass().getMethod("isOnCooldown", Item.class);
                    cooldownTakesItemStack = false;
                } catch (Throwable ignored2) {}
            }
            cooldownChecked = true;
        }
        if (cooldownMethod != null) {
            try {
                Object res = cooldownMethod.invoke(cooldowns, cooldownTakesItemStack ? stack : stack.getItem());
                if (res instanceof Boolean b) return b;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /**
     * Checks RespawnAnchorBlock.canSetSpawn safely across 26.1.x and 26.x.
     */
    public static boolean canAnchorSetSpawn(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return false;
        if (!anchorChecked) {
            try {
                anchorCanSetSpawnMethod = RespawnAnchorBlock.class.getMethod("canSetSpawn", ServerLevel.class, BlockPos.class);
                anchorCanSetSpawnArity = 2;
            } catch (Throwable ignored) {
                try {
                    anchorCanSetSpawnMethod = RespawnAnchorBlock.class.getMethod("canSetSpawn", Level.class, BlockPos.class);
                    anchorCanSetSpawnArity = 2;
                } catch (Throwable ignored2) {
                    try {
                        anchorCanSetSpawnMethod = RespawnAnchorBlock.class.getMethod("canSetSpawn", Level.class);
                        anchorCanSetSpawnArity = 1;
                    } catch (Throwable ignored3) {}
                }
            }
            anchorChecked = true;
        }
        if (anchorCanSetSpawnMethod != null) {
            try {
                Object res = (anchorCanSetSpawnArity == 2)
                        ? anchorCanSetSpawnMethod.invoke(null, level, pos)
                        : anchorCanSetSpawnMethod.invoke(null, (Level) level);
                if (res instanceof Boolean b) return b;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /**
     * Checks whether PvP is enabled on ServerLevel across 26.1.x and 26.x.
     */
    public static boolean isLevelPvpAllowed(ServerLevel level) {
        if (level == null) return true;
        if (!levelPvpChecked) {
            try {
                levelPvpMethod = level.getClass().getMethod("isPvpAllowed");
            } catch (Throwable ignored) {}
            levelPvpChecked = true;
        }
        if (levelPvpMethod != null) {
            try {
                Object res = levelPvpMethod.invoke(level);
                if (res instanceof Boolean b) return b;
            } catch (Throwable ignored) {}
        }
        MinecraftServer server = level.getServer();
        if (server != null) {
            if (!serverPvpChecked) {
                try {
                    serverPvpMethod = MinecraftServer.class.getMethod("isPvpAllowed");
                } catch (Throwable ignored) {}
                serverPvpChecked = true;
            }
            if (serverPvpMethod != null) {
                try {
                    Object res = serverPvpMethod.invoke(server);
                    if (res instanceof Boolean b) return b;
                } catch (Throwable ignored) {}
            }
        }
        return true;
    }

    /**
     * Updates PvP gamerule on ServerLevel ({@code net.minecraft.world.level.gamerules.GameRules.PVP})
     * across 26.1.x and 26.x.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean setLevelPvpAllowed(ServerLevel level, boolean enabled) {
        if (level == null) return false;
        try {
            Method grMethod = levelGameRulesMethod;
            if (grMethod == null) {
                try {
                    grMethod = level.getClass().getMethod("getGameRules");
                    levelGameRulesMethod = grMethod;
                } catch (Throwable ignored) {}
            }
            Object gameRules = (grMethod != null) ? grMethod.invoke(level) : null;
            if (gameRules != null) {
                for (String clsName : new String[]{
                        "net.minecraft.world.level.gamerules.GameRules",
                        "net.minecraft.world.level.GameRules"
                }) {
                    try {
                        Class<?> grCls = Class.forName(clsName);
                        Field pvpField = grCls.getField("PVP");
                        Object pvpKey = pvpField.get(null);
                        if (pvpKey != null) {
                            for (Method m : gameRules.getClass().getMethods()) {
                                if ("set".equals(m.getName()) && m.getParameterCount() == 3) {
                                    m.setAccessible(true);
                                    m.invoke(gameRules, pvpKey, Boolean.valueOf(enabled), level.getServer());
                                    return true;
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        MinecraftServer server = level.getServer();
        if (server != null) {
            try {
                Method m = MinecraftServer.class.getMethod("setPvpAllowed", boolean.class);
                m.invoke(server, enabled);
                return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /**
     * Checks whether a {@code CommandSourceStack} has operator/admin permissions (console always allowed).
     * Uses MC 26.x {@code PermissionSet} / {@code Permissions.COMMANDS_GAMEMASTER}.
     */
    public static boolean hasAdminPermission(Object commandSource) {
        if (commandSource == null) return true;
        try {
            Method permsMethod = commandSource.getClass().getMethod("permissions");
            Object permSet = permsMethod.invoke(commandSource);
            if (permSet != null) {
                Class<?> permsCls = Class.forName("net.minecraft.server.permissions.Permissions");
                Class<?> permInterface = Class.forName("net.minecraft.server.permissions.Permission");
                Object gmPerm = permsCls.getField("COMMANDS_GAMEMASTER").get(null);
                Method hasPerm = permSet.getClass().getMethod("hasPermission", permInterface);
                Object res = hasPerm.invoke(permSet, gmPerm);
                if (res instanceof Boolean b) return b;
            }
        } catch (Throwable ignored) {}
        try {
            Method m = commandSource.getClass().getMethod("hasPermission", int.class);
            Object res = m.invoke(commandSource, 2);
            if (res instanceof Boolean b) return b;
        } catch (Throwable ignored) {}
        return true;
    }

    private static volatile Field damageCooldownField;
    private static volatile boolean damageCooldownChecked;
    private static volatile Field lastHurtField;
    private static volatile boolean lastHurtChecked;

    /**
     * Returns the current invulnerability i-frame ticks remaining (0..20) on a LivingEntity.
     */
    public static int getNoDamageTicks(net.minecraft.world.entity.LivingEntity entity) {
        if (entity == null) return 0;
        if (!damageCooldownChecked) {
            Class<?> c = entity.getClass();
            while (c != null && c != Object.class && damageCooldownField == null) {
                for (String name : new String[]{"damageCooldownTime", "invulnerableTime"}) {
                    try {
                        Field f = c.getDeclaredField(name);
                        if (f.getType() == int.class) {
                            f.setAccessible(true);
                            damageCooldownField = f;
                            break;
                        }
                    } catch (Throwable ignored) {}
                }
                c = c.getSuperclass();
            }
            damageCooldownChecked = true;
        }
        if (damageCooldownField != null) {
            try {
                return damageCooldownField.getInt(entity);
            } catch (Throwable ignored) {}
        }
        return entity.hurtTime * 2;
    }

    /**
     * Returns the last recorded damage amount on a LivingEntity for explosion i-frame checks.
     */
    public static float getLastHurt(net.minecraft.world.entity.LivingEntity entity) {
        if (entity == null) return 0.0f;
        if (!lastHurtChecked) {
            Class<?> c = entity.getClass();
            while (c != null && c != Object.class && lastHurtField == null) {
                try {
                    Field f = c.getDeclaredField("lastHurt");
                    if (f.getType() == float.class) {
                        f.setAccessible(true);
                        lastHurtField = f;
                        break;
                    }
                } catch (Throwable ignored) {}
                c = c.getSuperclass();
            }
            lastHurtChecked = true;
        }
        if (lastHurtField != null) {
            try {
                return lastHurtField.getFloat(entity);
            } catch (Throwable ignored) {}
        }
        return 0.0f;
    }

    /**
     * Extracts containerId, slotNum, buttonNum, and clickType name from ServerboundContainerClickPacket
     * across 26.1..26.2 ({@code clickType}) and 26.3+ ({@code containerInput}).
     */
    public static int extractContainerId(ServerboundContainerClickPacket pkt) {
        if (containerIdMethod == null) {
            containerIdMethod = findPacketMethod(pkt.getClass(), "containerId", "getContainerId");
        }
        if (containerIdMethod != null) {
            try {
                Object r = containerIdMethod.invoke(pkt);
                if (r instanceof Number n) return n.intValue();
            } catch (Throwable ignored) {}
        }
        return -1;
    }

    public static int extractSlotNum(ServerboundContainerClickPacket pkt) {
        if (slotNumMethod == null) {
            slotNumMethod = findPacketMethod(pkt.getClass(), "slotNum", "getSlotNum");
        }
        if (slotNumMethod != null) {
            try {
                Object r = slotNumMethod.invoke(pkt);
                if (r instanceof Number n) return n.intValue();
            } catch (Throwable ignored) {}
        }
        return -1;
    }

    public static int extractButtonNum(ServerboundContainerClickPacket pkt) {
        if (buttonNumMethod == null) {
            buttonNumMethod = findPacketMethod(pkt.getClass(), "buttonNum", "getButtonNum");
        }
        if (buttonNumMethod != null) {
            try {
                Object r = buttonNumMethod.invoke(pkt);
                if (r instanceof Number n) return n.intValue();
            } catch (Throwable ignored) {}
        }
        return 0;
    }

    public static String extractClickTypeName(ServerboundContainerClickPacket pkt) {
        if (clickTypeMethod == null) {
            clickTypeMethod = findPacketMethod(pkt.getClass(), "containerInput", "clickType", "getClickType");
        }
        if (clickTypeMethod != null) {
            try {
                Object r = clickTypeMethod.invoke(pkt);
                if (r instanceof Enum<?> en) return en.name();
            } catch (Throwable ignored) {}
        }
        return "PICKUP";
    }

    private static Method findPacketMethod(Class<?> cls, String... names) {
        for (String name : names) {
            try {
                Method m = cls.getMethod(name);
                m.setAccessible(true);
                return m;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static final java.util.Map<String, Item> COLORED_ITEM_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Resolves colored items (CONCRETE, DYED_TERRACOTTA, STAINED_GLASS_PANE) across 26.1.x
     * static fields AND 26.2+ ColorCollection via reflection without referencing ColorCollection in bytecode.
     */
    public static Item resolveColoredItem(String colorCollectionField, String legacyField, String registryPath, DyeColor color, Item fallback) {
        String key = colorCollectionField + ":" + color.getName();
        Item cached = COLORED_ITEM_CACHE.get(key);
        if (cached != null) return cached;

        Item resolved = null;
        if (legacyField != null) {
            try {
                Field f = Items.class.getField(legacyField);
                Object val = f.get(null);
                if (val instanceof Item it && it != Items.AIR) resolved = it;
            } catch (Throwable ignored) {}
        }
        if (resolved == null && colorCollectionField != null) {
            try {
                Field ccField = Items.class.getField(colorCollectionField);
                Object cc = ccField.get(null);
                if (cc != null) {
                    Method pick = cc.getClass().getMethod("pick", DyeColor.class);
                    Object picked = pick.invoke(cc, color);
                    if (picked instanceof Item it && it != Items.AIR) resolved = it;
                }
            } catch (Throwable ignored) {}
        }
        if (resolved == null && registryPath != null) {
            try {
                Object id = createResourceIdentifier("minecraft", registryPath);
                if (id != null) {
                    Object reg = BuiltInRegistries.ITEM;
                    for (String mName : new String[]{"getValue", "get", "getHolder"}) {
                        for (Method m : reg.getClass().getMethods()) {
                            if (!m.getName().equals(mName) || m.getParameterCount() != 1
                                    || !m.getParameterTypes()[0].isAssignableFrom(id.getClass())) {
                                continue;
                            }
                            Object res = m.invoke(reg, id);
                            if (res instanceof Item it && it != Items.AIR) {
                                resolved = it;
                                break;
                            }
                            if (res instanceof Optional<?> opt && opt.isPresent() && opt.get() instanceof Holder<?> h
                                    && h.value() instanceof Item it && it != Items.AIR) {
                                resolved = it;
                                break;
                            }
                        }
                        if (resolved != null) break;
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (resolved == null) resolved = fallback;
        COLORED_ITEM_CACHE.put(key, resolved);
        return resolved;
    }

    public static Item resolveConcrete(DyeColor color) {
        String prefix = color.name();
        return resolveColoredItem("CONCRETE", prefix + "_CONCRETE", color.getName() + "_concrete", color, Items.STONE);
    }

    public static Item resolveTerracotta(DyeColor color) {
        String prefix = color.name();
        return resolveColoredItem("DYED_TERRACOTTA", prefix + "_TERRACOTTA", color.getName() + "_terracotta", color, Items.TERRACOTTA);
    }

    /**
     * Resolves BLACK_STAINED_GLASS_PANE / GRAY_STAINED_GLASS_PANE across 26.1.x
     * AND Items.STAINED_GLASS_PANE (ColorCollection) in 26.2+ without referencing ColorCollection in bytecode.
     */
    public static Item resolveStainedGlassPane(boolean blackBorder) {
        if (blackBorder && cachedBlackPane != null) return cachedBlackPane;
        if (!blackBorder && cachedGrayPane != null) return cachedGrayPane;

        Item resolved = null;
        // 1. Try 26.1.x static fields on Items
        String fieldName = blackBorder ? "BLACK_STAINED_GLASS_PANE" : "GRAY_STAINED_GLASS_PANE";
        try {
            Field f = Items.class.getField(fieldName);
            Object val = f.get(null);
            if (val instanceof Item it && it != Items.AIR) {
                resolved = it;
            }
        } catch (Throwable ignored) {}

        // 2. Try 26.2+ ColorCollection via reflection (zero compile-time ref to ColorCollection)
        if (resolved == null) {
            try {
                Field ccField = Items.class.getField("STAINED_GLASS_PANE");
                Object cc = ccField.get(null);
                if (cc != null) {
                    Method pick = cc.getClass().getMethod("pick", DyeColor.class);
                    Object picked = pick.invoke(cc, blackBorder ? DyeColor.BLACK : DyeColor.GRAY);
                    if (picked instanceof Item it && it != Items.AIR) {
                        resolved = it;
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 3. Registry fallback via BuiltInRegistries.ITEM
        if (resolved == null) {
            try {
                String path = blackBorder ? "black_stained_glass_pane" : "gray_stained_glass_pane";
                Object id = createResourceIdentifier("minecraft", path);
                if (id != null) {
                    Object reg = BuiltInRegistries.ITEM;
                    for (String mName : new String[]{"getValue", "get", "getHolder"}) {
                        for (Method m : reg.getClass().getMethods()) {
                            if (!m.getName().equals(mName) || m.getParameterCount() != 1
                                    || !m.getParameterTypes()[0].isAssignableFrom(id.getClass())) {
                                continue;
                            }
                            Object res = m.invoke(reg, id);
                            if (res instanceof Item it && it != Items.AIR) {
                                resolved = it;
                                break;
                            }
                            if (res instanceof Optional<?> opt && opt.isPresent() && opt.get() instanceof Holder<?> h
                                    && h.value() instanceof Item it && it != Items.AIR) {
                                resolved = it;
                                break;
                            }
                        }
                        if (resolved != null) break;
                    }
                }
            } catch (Throwable ignored) {}
        }

        if (resolved == null) {
            resolved = Items.GLASS_PANE;
        }
        if (blackBorder) cachedBlackPane = resolved;
        else cachedGrayPane = resolved;
        return resolved;
    }

    /**
     * Resolves {@code net.minecraft.resources.Identifier} (or fallback {@code ResourceLocation}) across 26.1.x and 26.x.
     */
    public static Object createResourceIdentifier(String namespace, String path) {
        for (String clsName : new String[]{
                "net.minecraft.resources.Identifier",
                "net.minecraft.resources.ResourceLocation"
        }) {
            try {
                Class<?> cls = Class.forName(clsName);
                for (String mName : new String[]{"fromNamespaceAndPath", "tryBuild"}) {
                    try {
                        Method m = cls.getMethod(mName, String.class, String.class);
                        Object res = m.invoke(null, namespace, path);
                        if (res != null) return res;
                    } catch (Throwable ignored) {}
                }
                for (String mName : new String[]{"withDefaultNamespace", "parse", "tryParse"}) {
                    try {
                        Method m = cls.getMethod(mName, String.class);
                        Object res = m.invoke(null, path);
                        if (res != null) return res;
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Resolves Enchantment RegistryLookup / HolderGetter across 26.1.x and 26.x.
     */
    @SuppressWarnings("unchecked")
    public static HolderGetter<Enchantment> getEnchantmentLookup(Entity entity) {
        if (entity == null) return null;
        Level lvl = getLevel(entity);
        if (lvl == null) return null;
        RegistryAccess access = lvl.registryAccess();
        if (access == null) return null;
        for (String mName : new String[]{"lookupOrThrow", "registryOrThrow"}) {
            try {
                Method m = access.getClass().getMethod(mName, ResourceKey.class);
                Object res = m.invoke(access, Registries.ENCHANTMENT);
                if (res instanceof HolderGetter<?> hg) {
                    return (HolderGetter<Enchantment>) hg;
                }
            } catch (Throwable ignored) {}
        }
        for (String mName : new String[]{"lookup", "registry"}) {
            try {
                Method m = access.getClass().getMethod(mName, ResourceKey.class);
                Object res = m.invoke(access, Registries.ENCHANTMENT);
                if (res instanceof Optional<?> opt && opt.isPresent() && opt.get() instanceof HolderGetter<?> hg) {
                    return (HolderGetter<Enchantment>) hg;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Assigns a per-tier colored scoreboard team to a fake bot player across MC 26.3+
     * ({@code PlayerTeam.setColor(Optional<TeamColor>)}) and 26.1.x..26.2 ({@code setColor(ChatFormatting)}).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void assignBotTeamColor(ServerPlayer bot, String teamId, String colorName) {
        if (bot == null || teamId == null || colorName == null) return;
        try {
            MinecraftServer server = getServer(bot);
            if (server == null) return;
            net.minecraft.world.scores.Scoreboard board = server.getScoreboard();
            if (board == null) return;
            String safeId = teamId.length() > 16 ? teamId.substring(0, 16) : teamId;
            net.minecraft.world.scores.PlayerTeam team = board.getPlayerTeam(safeId);
            if (team == null) {
                team = board.addPlayerTeam(safeId);
            }
            team.setAllowFriendlyFire(true);
            boolean colored = false;
            try {
                Class<?> tcCls = Class.forName("net.minecraft.world.scores.TeamColor");
                Object tcVal = Enum.valueOf((Class<Enum>) tcCls, colorName);
                Method setColor = team.getClass().getMethod("setColor", Optional.class);
                setColor.invoke(team, Optional.of(tcVal));
                colored = true;
            } catch (Throwable ignored) {}
            if (!colored) {
                try {
                    Class<?> cfCls = Class.forName("net.minecraft.ChatFormatting");
                    Object cfVal = Enum.valueOf((Class<Enum>) cfCls, colorName);
                    Method setColor = team.getClass().getMethod("setColor", cfCls);
                    setColor.invoke(team, cfVal);
                } catch (Throwable ignored) {}
            }
            board.addPlayerToTeam(bot.getScoreboardName(), team);
        } catch (Throwable ignored) {}
    }

    /**
     * Removes a fake bot player from its scoreboard team on despawn.
     */
    public static void clearBotTeam(ServerPlayer bot) {
        if (bot == null) return;
        try {
            MinecraftServer server = getServer(bot);
            if (server == null) return;
            net.minecraft.world.scores.Scoreboard board = server.getScoreboard();
            if (board == null) return;
            net.minecraft.world.scores.PlayerTeam team = board.getPlayersTeam(bot.getScoreboardName());
            if (team != null) {
                board.removePlayerFromTeam(bot.getScoreboardName(), team);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Sends a chat message with a clickable Modrinth URL across MC 26.1.x and 26.x ({@code ClickEvent$OpenUrl}),
     * gracefully falling back to plain formatted text with the URL.
     */
    public static void sendUpdateAvailableChat(ServerPlayer player, String currentVersion, String latestVersion, String url) {
        if (player == null || url == null) return;
        String prefix = "§6§lUpdate Available! §7Running §c" + currentVersion
                + " §7— update to §a§l" + latestVersion + "§7: ";
        try {
            net.minecraft.network.chat.MutableComponent base = net.minecraft.network.chat.Component.literal(prefix);
            net.minecraft.network.chat.MutableComponent link = net.minecraft.network.chat.Component.literal("§b§nDownload on Modrinth");
            Object clickEvent = null;
            try {
                Class<?> openUrlCls = Class.forName("net.minecraft.network.chat.ClickEvent$OpenUrl");
                clickEvent = openUrlCls.getConstructor(java.net.URI.class).newInstance(java.net.URI.create(url));
            } catch (Throwable ignored) {}
            if (clickEvent != null) {
                final Object finalEvent = clickEvent;
                link = link.withStyle(style -> {
                    try {
                        Class<?> ceIntf = Class.forName("net.minecraft.network.chat.ClickEvent");
                        Method withClick = style.getClass().getMethod("withClickEvent", ceIntf);
                        return (net.minecraft.network.chat.Style) withClick.invoke(style, finalEvent);
                    } catch (Throwable ignored) {}
                    return style;
                });
            }
            base.append(link);
            sendSystemMessage(player, base);
            return;
        } catch (Throwable ignored) {}
        try {
            sendSystemMessage(player, net.minecraft.network.chat.Component.literal(prefix + "§b" + url));
        } catch (Throwable ignored) {}
    }
}
