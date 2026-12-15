package com.ultimatecpvp.util;

import org.bukkit.EntityEffect;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Multi-version compatibility helper supporting Paper/Purpur/Spigot across
 * Minecraft 26.2 and 26.3.
 */
public final class VersionCompat {
    private static Attribute cachedMaxHealthAttr;
    private static Particle cachedExplosionParticle;
    private static EntityEffect cachedTotemEffect;
    private static volatile boolean pvpRuleResolved = false;
    private static GameRule<Boolean> cachedPvpRule;

    private VersionCompat() {}

    public static double getMaxHealth(Player player) {
        if (player == null) return 20.0;
        try {
            Attribute attr = resolveMaxHealthAttribute();
            if (attr != null) {
                AttributeInstance inst = player.getAttribute(attr);
                if (inst != null) {
                    return inst.getValue();
                }
            }
        } catch (Throwable ignored) {}
        return 20.0;
    }

    private static Attribute resolveMaxHealthAttribute() {
        if (cachedMaxHealthAttr != null) return cachedMaxHealthAttr;
        for (String fieldName : new String[]{"MAX_HEALTH", "GENERIC_MAX_HEALTH"}) {
            try {
                Field f = Attribute.class.getField(fieldName);
                Object val = f.get(null);
                if (val instanceof Attribute a) {
                    cachedMaxHealthAttr = a;
                    return a;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static void spawnExplosionParticle(Location loc) {
        if (loc == null || loc.getWorld() == null) return;
        try {
            Particle p = resolveExplosionParticle();
            if (p != null) {
                loc.getWorld().spawnParticle(p, loc, 1);
            }
        } catch (Throwable ignored) {}
    }

    private static Particle resolveExplosionParticle() {
        if (cachedExplosionParticle != null) return cachedExplosionParticle;
        for (String name : new String[]{"EXPLOSION_EMITTER", "EXPLOSION", "EXPLOSION_HUGE"}) {
            try {
                cachedExplosionParticle = Particle.valueOf(name);
                return cachedExplosionParticle;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static void playTotemEffect(Player player) {
        if (player == null) return;
        try {
            EntityEffect effect = resolveTotemEffect();
            if (effect != null) {
                player.playEffect(effect);
            }
        } catch (Throwable ignored) {}
    }

    private static EntityEffect resolveTotemEffect() {
        if (cachedTotemEffect != null) return cachedTotemEffect;
        for (String name : new String[]{"PROTECTED_FROM_DEATH", "TOTEM_RESURRECT"}) {
            try {
                Field f = EntityEffect.class.getField(name);
                Object val = f.get(null);
                if (val instanceof EntityEffect eff) {
                    cachedTotemEffect = eff;
                    return eff;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static String getPotionEffectKey(PotionEffectType type) {
        if (type == null) return "";
        try {
            NamespacedKey key = type.getKey();
            if (key != null) {
                return key.getKey();
            }
        } catch (Throwable ignored) {}
        return type.toString();
    }

    public static PotionEffectType getPotionEffectByKey(String rawKey) {
        if (rawKey == null || rawKey.isEmpty()) return null;
        try {
            String clean = rawKey.toLowerCase();
            int colon = clean.indexOf(':');
            if (colon >= 0) clean = clean.substring(colon + 1);
            PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(clean));
            if (type != null) return type;
        } catch (Throwable ignored) {}
        try {
            java.lang.reflect.Method m = PotionEffectType.class.getMethod("getByName", String.class);
            Object res = m.invoke(null, rawKey);
            if (res instanceof PotionEffectType pet) return pet;
        } catch (Throwable ignored) {}
        return null;
    }

    @SuppressWarnings("unchecked")
    private static GameRule<Boolean> resolvePvpGameRule() {
        if (pvpRuleResolved) return cachedPvpRule;
        pvpRuleResolved = true;
        // Paper 26.x: org.bukkit.GameRules.PVP (and GameRule.PVP)
        for (String clsName : new String[]{"org.bukkit.GameRules", "org.bukkit.GameRule"}) {
            try {
                Class<?> cls = Class.forName(clsName);
                Field f = cls.getField("PVP");
                Object val = f.get(null);
                if (val instanceof GameRule<?> gr && gr.getType() == Boolean.class) {
                    cachedPvpRule = (GameRule<Boolean>) gr;
                    return cachedPvpRule;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Checks whether PvP is enabled in the given world using Paper 26.x {@code GameRules.PVP}
     * when available, falling back to legacy {@code World.getPVP()} on older servers.
     */
    public static boolean isWorldPvpEnabled(World world) {
        if (world == null) return true;
        try {
            GameRule<Boolean> pvpRule = resolvePvpGameRule();
            if (pvpRule != null) {
                Boolean val = world.getGameRuleValue(pvpRule);
                if (val != null) {
                    return val;
                }
            }
        } catch (Throwable ignored) {}
        try {
            Method m = World.class.getMethod("getPVP");
            Object res = m.invoke(world);
            if (res instanceof Boolean b) return b;
        } catch (Throwable ignored) {}
        return true;
    }

    /**
     * Updates whether PvP is enabled in the given world using Paper 26.x {@code GameRules.PVP}
     * when available, falling back to legacy {@code World.setPVP(boolean)} on older servers.
     */
    public static void setWorldPvpEnabled(World world, boolean enabled) {
        if (world == null) return;
        try {
            GameRule<Boolean> pvpRule = resolvePvpGameRule();
            if (pvpRule != null) {
                world.setGameRule(pvpRule, enabled);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            Method m = World.class.getMethod("setPVP", boolean.class);
            m.invoke(world, enabled);
        } catch (Throwable ignored) {}
    }
}
