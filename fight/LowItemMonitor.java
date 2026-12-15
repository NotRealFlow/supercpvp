package com.ultimatecpvp.fight;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Tracks consumable CPVP kit items during refill-eligible sessions (FFA Sandbox, Dummy Bot fights,
 * and Custom Bot fights) and triggers a non-spammy low-item reminder to use {@code /refill}.
 *
 * Pure Java with no Bukkit or NMS imports so Paper, Fabric, NeoForge, and Forge share identical logic.
 */
public final class LowItemMonitor {
    public static final String LOW_ITEM_MESSAGE =
            "Looks like your running low on items! Type /refill to get a restock!";

    public static final int CHECK_INTERVAL_TICKS = 10;
    public static final int NEW_LOW_COOLDOWN_TICKS = 240;     // 12 seconds minimum between reminders
    public static final int REPEAT_LOW_COOLDOWN_TICKS = 900;  // 45 seconds before re-reminding same item

    public enum TrackedItem {
        END_CRYSTAL(12),
        OBSIDIAN(12),
        ENDER_PEARL(4),
        GOLDEN_APPLE(8),
        ENCHANTED_GOLDEN_APPLE(8),
        RESPAWN_ANCHOR(8),
        GLOWSTONE(8),
        EXPERIENCE_BOTTLE(12),
        TOTEM(3),
        SPLASH_POTION(0);

        private final int defaultThreshold;

        TrackedItem(int defaultThreshold) {
            this.defaultThreshold = defaultThreshold;
        }

        public int getDefaultThreshold() {
            return defaultThreshold;
        }
    }

    private final EnumMap<TrackedItem, Integer> baselineCounts = new EnumMap<>(TrackedItem.class);
    private final Set<TrackedItem> alreadyWarned = EnumSet.noneOf(TrackedItem.class);
    private int lastWarnTick = -10_000;

    public void captureBaseline(Map<TrackedItem, Integer> initialCounts, boolean infiniteTotems) {
        baselineCounts.clear();
        alreadyWarned.clear();
        lastWarnTick = -10_000;
        if (initialCounts == null) return;
        for (Map.Entry<TrackedItem, Integer> entry : initialCounts.entrySet()) {
            TrackedItem item = entry.getKey();
            int count = entry.getValue() != null ? entry.getValue() : 0;
            if (item == null || count <= 0) continue;
            if (item == TrackedItem.TOTEM && infiniteTotems) continue;
            baselineCounts.put(item, count);
        }
    }

    public boolean hasTrackedItems() {
        return !baselineCounts.isEmpty();
    }

    public static int computeLowThreshold(TrackedItem item, int initialCount) {
        if (item == null || initialCount <= 0) return -1;
        if (item == TrackedItem.SPLASH_POTION) {
            return 0;
        }
        if (initialCount == 1) {
            return 0;
        }
        return Math.min(item.defaultThreshold, Math.max(1, initialCount / 4));
    }

    /**
     * Evaluates current consumable counts against the baseline kit snapshot.
     *
     * @return {@code true} if the player should receive the low-item {@code /refill} reminder now.
     */
    public boolean checkAndShouldRemind(int currentTick, Map<TrackedItem, Integer> currentCounts) {
        if (baselineCounts.isEmpty() || currentCounts == null) {
            return false;
        }

        boolean hasAnyLow = false;
        boolean hasNewlyLow = false;
        EnumSet<TrackedItem> currentlyLow = EnumSet.noneOf(TrackedItem.class);

        for (Map.Entry<TrackedItem, Integer> entry : baselineCounts.entrySet()) {
            TrackedItem item = entry.getKey();
            int initial = entry.getValue();
            int threshold = computeLowThreshold(item, initial);
            if (threshold < 0) continue;

            int current = currentCounts.getOrDefault(item, 0);
            if (current <= threshold) {
                hasAnyLow = true;
                currentlyLow.add(item);
                if (!alreadyWarned.contains(item)) {
                    hasNewlyLow = true;
                }
            } else {
                alreadyWarned.remove(item);
            }
        }

        if (!hasAnyLow) {
            return false;
        }

        int elapsed = currentTick - lastWarnTick;
        if (hasNewlyLow && elapsed >= NEW_LOW_COOLDOWN_TICKS) {
            alreadyWarned.addAll(currentlyLow);
            lastWarnTick = currentTick;
            return true;
        }
        if (elapsed >= REPEAT_LOW_COOLDOWN_TICKS) {
            alreadyWarned.addAll(currentlyLow);
            lastWarnTick = currentTick;
            return true;
        }
        return false;
    }
}
