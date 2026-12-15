package com.ultimatecpvp.mod;

import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.stats.PlayerProfile;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.UUID;

/**
 * Lightweight reflective command fallback used when {@link MojangModRuntime} is not loaded
 * (such as offline unit tests).
 */
public final class ReflectiveModFallback {
    private final UltimateCpvpModEngine engine;

    public ReflectiveModFallback(UltimateCpvpModEngine engine) {
        this.engine = engine;
    }

    public Object extractPlayer(Object source) {
        if (source == null) return null;
        for (String mName : new String[]{"getPlayerOrException", "method_9207", "getPlayer", "method_44023"}) {
            try {
                Method m = source.getClass().getMethod(mName);
                m.setAccessible(true);
                Object p = m.invoke(source);
                if (p != null) return p;
            } catch (Throwable ignored) {}
        }
        for (Method m : source.getClass().getMethods()) {
            if (m.getParameterCount() == 0) {
                String rt = m.getReturnType().getName();
                if (rt.endsWith("ServerPlayer") || rt.endsWith("class_3222")) {
                    try {
                        m.setAccessible(true);
                        Object p = m.invoke(source);
                        if (p != null) return p;
                    } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    public UUID extractUuid(Object player) {
        if (player == null) return new UUID(0L, 0L);
        for (String mName : new String[]{"getUUID", "method_5667", "getUuid"}) {
            try {
                Method m = player.getClass().getMethod(mName);
                m.setAccessible(true);
                Object id = m.invoke(player);
                if (id instanceof UUID u) return u;
            } catch (Throwable ignored) {}
        }
        for (Method m : player.getClass().getMethods()) {
            if (m.getParameterCount() == 0 && m.getReturnType() == UUID.class) {
                try {
                    m.setAccessible(true);
                    Object id = m.invoke(player);
                    if (id instanceof UUID u) return u;
                } catch (Throwable ignored) {}
            }
        }
        return new UUID(0L, 0L);
    }

    public String extractName(Object player) {
        if (player == null) return "Player";
        for (String mName : new String[]{"getScoreboardName", "method_5820", "getName"}) {
            try {
                Method m = player.getClass().getMethod(mName);
                m.setAccessible(true);
                Object res = m.invoke(player);
                if (res instanceof String s) return s;
            } catch (Throwable ignored) {}
        }
        return "Player";
    }

    public void sendMessage(Object target, String text) {
        if (target == null || text == null) return;
        Object component = createLiteralComponent(target.getClass().getClassLoader(), text);
        if (component == null) return;

        for (String mName : new String[]{"sendSystemMessage", "method_43496", "method_7353", "method_9226"}) {
            for (Method m : target.getClass().getMethods()) {
                if (!m.getName().equals(mName)) continue;
                try {
                    m.setAccessible(true);
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(component.getClass())) {
                        m.invoke(target, component);
                        return;
                    } else if (m.getParameterCount() == 2
                            && m.getParameterTypes()[0].isAssignableFrom(component.getClass())
                            && m.getParameterTypes()[1] == boolean.class) {
                        m.invoke(target, component, false);
                        return;
                    }
                } catch (Throwable ignored) {}
            }
        }

        for (Method m : target.getClass().getMethods()) {
            if (m.getReturnType() == void.class && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].isAssignableFrom(component.getClass())) {
                try {
                    m.setAccessible(true);
                    m.invoke(target, component);
                    return;
                } catch (Throwable ignored) {}
            }
        }
    }

    private Object createLiteralComponent(ClassLoader cl, String text) {
        for (String cName : new String[]{"net.minecraft.network.chat.Component", "net.minecraft.class_2561"}) {
            try {
                Class<?> compClass = Class.forName(cName, false, cl);
                for (String mName : new String[]{"literal", "method_43470", "method_30163"}) {
                    try {
                        Method m = compClass.getMethod(mName, String.class);
                        m.setAccessible(true);
                        return m.invoke(null, text);
                    } catch (Throwable ignored) {}
                }
                for (Method m : compClass.getDeclaredMethods()) {
                    if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1
                            && m.getParameterTypes()[0] == String.class
                            && compClass.isAssignableFrom(m.getReturnType())) {
                        m.setAccessible(true);
                        return m.invoke(null, text);
                    }
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public void showHub(Object source) {
        Object player = extractPlayer(source);
        Object target = player != null ? player : source;
        UUID uuid = extractUuid(player);
        BotSettings s = engine.getSettings(uuid);
        sendMessage(target, "§6§l═══ Super CPVP Practice v" + UltimateCpvpModEngine.VERSION + " Hub ═══");
        sendMessage(target, " §7Selected Tier: §e" + s.getTier().getDisplayName() + " §8| §7Mode: §61v" + s.getBotCount());
        sendMessage(target, " §7Totems: §e" + (s.isInfiniteTotems() ? "Infinite" : s.getTotemsCount()) + " §8| §7Armor: §b" + s.getArmorTier().name());
        sendMessage(target, " §a▶ /cpvp fight [tier] [1..5] §7- Start a 1v1 or 1vX Bot Duel");
        sendMessage(target, " §6▶ /cpvp 1vx <2..5> [tier] §7- Configure & start 1vX Multi-Bot Mode");
        sendMessage(target, " §b▶ /cpvp drill <crystal|anchor|pearl|totem|hitcrystal|hole|doublehand>");
        sendMessage(target, " §e▶ /cpvp ffa [refill|leave] §7- Enter FFA Sandbox mode");
        sendMessage(target, " §d▶ /cpvp stats §8| §c/cpvp reset §8| §f/cpvp leave");
    }

    public void handleFight(Object source, Tier overrideTier, int overrideCount) {
        Object player = extractPlayer(source);
        Object target = player != null ? player : source;
        UUID uuid = extractUuid(player);
        BotSettings s = engine.getSettings(uuid);
        if (overrideTier != null) s.setTier(overrideTier);
        if (overrideCount > 0) s.setBotCount(overrideCount);
        engine.saveSettings(uuid);
        TierProfile tp = engine.getEffectiveTierProfile(s.getTier(), s);
        sendMessage(target, "§a§lFIGHT STARTING! §7(1v" + s.getBotCount() + " vs " + ModText.toLegacy(tp.getName()) + "§7)");
    }

    public void handleDrill(Object source, DrillType type) {
        Object player = extractPlayer(source);
        Object target = player != null ? player : source;
        sendMessage(target, "§b§lDRILL STARTED: §f" + type.getTitle() + " §7(" + type.getDescription() + ")");
    }

    public void handleFfa(Object source) {
        Object player = extractPlayer(source);
        Object target = player != null ? player : source;
        sendMessage(target, "§a§lFFA SANDBOX ACTIVE! §7Practice freely (/cpvp ffa refill or /cpvp leave).");
    }

    public void handleLeave(Object source) {
        Object player = extractPlayer(source);
        Object target = player != null ? player : source;
        sendMessage(target, "§eSession ended. Arena & inventory restored!");
    }

    public void handleStats(Object source) {
        Object player = extractPlayer(source);
        Object target = player != null ? player : source;
        PlayerProfile prof = engine.getProfile(extractUuid(player), extractName(player));
        sendMessage(target, "§6§l═══ Super CPVP Practice Stats ═══");
        for (Tier t : Tier.values()) {
            if (!t.isRanked()) continue;
            sendMessage(target, " §e" + t.getDisplayName() + ": §6" + prof.getElo(t)
                    + " ELO §7(§a" + prof.getWins(t) + "W §7/ §c" + prof.getLosses(t) + "L§7)");
        }
        sendMessage(target, " §7Current Streak: §a" + prof.getCurrentStreak() + " §8| §7Best: §6" + prof.getBestStreak());
    }

    public void handleHelp(Object source) {
        Object player = extractPlayer(source);
        Object target = player != null ? player : source;
        sendMessage(target, "§6§l═══ Super CPVP Practice v" + UltimateCpvpModEngine.VERSION + " Guide ═══");
        sendMessage(target, " §6/cpvp §7- Open main CPVP hub menu");
        sendMessage(target, " §6/cpvp fight [tier] [1..5] §7- Fight a bot (beginner..competitive, hacker, custom)");
        sendMessage(target, " §6/cpvp 1vx [2..5] [tier] §7- Open 1vX Multi-Bot menu or launch a 1vX fight");
        sendMessage(target, " §6/cpvp ffa [refill|leave] §7- Free-For-All & Sandbox kit mode");
        sendMessage(target, " §6/cpvp drill [type|settings] §7- Practice drills & Drill Customization Studio");
        sendMessage(target, " §6/cpvp reset §7- Global Reset: restore ALL settings to flagship defaults");
        sendMessage(target, " §6/cpvp stats §7- View ELO ratings and win streaks");
        sendMessage(target, " §6/cpvp leave §7- Leave fight/drill/FFA & safely restore arena");
    }
}
