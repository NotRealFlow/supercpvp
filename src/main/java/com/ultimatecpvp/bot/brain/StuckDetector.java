package com.ultimatecpvp.bot.brain;

public class StuckDetector {
    public static final int WINDOW_TICKS = 20;
    public static final double MIN_DISPLACEMENT_PER_SEC = 0.80;

    private final double[] xHistory = new double[WINDOW_TICKS];
    private final double[] zHistory = new double[WINDOW_TICKS];
    private int head = 0;
    private int count = 0;
    private int forwardIntentTicks = 0;
    private boolean stuckOrSlow = false;

    public void update(double x, double z, boolean tryingToMoveForward, boolean inFluidOrCobweb,
                       double yBelowOpponent, boolean inHoleOrCrater, boolean ceilingBlocked) {
        xHistory[head] = x;
        zHistory[head] = z;
        head = (head + 1) % WINDOW_TICKS;
        if (count < WINDOW_TICKS) {
            count++;
        }

        if (tryingToMoveForward) {
            forwardIntentTicks = Math.min(WINDOW_TICKS, forwardIntentTicks + 1);
        } else {
            forwardIntentTicks = Math.max(0, forwardIntentTicks - 2);
        }

        // 1. Immediate fluid / cobweb / powder snow trap
        if (inFluidOrCobweb) {
            this.stuckOrSlow = true;
            return;
        }

        // 2. Deep hole or 1-2 block obsidian hole when opponent is outside/above
        if (inHoleOrCrater && (yBelowOpponent > 2.2 || (yBelowOpponent > 0.85 && forwardIntentTicks >= 5))) {
            this.stuckOrSlow = true;
            return;
        }

        // 3. Ceiling blocked while trying to advance
        if (ceilingBlocked && tryingToMoveForward) {
            this.stuckOrSlow = true;
            return;
        }

        // 4a. Fast wall/obstacle pin detection: 8 ticks (~0.4s) of trying to advance with virtually zero progress
        if (count >= 8 && forwardIntentTicks >= 6) {
            int idx8 = (head - 8 + WINDOW_TICKS) % WINDOW_TICKS;
            double dx8 = x - xHistory[idx8];
            double dz8 = z - zHistory[idx8];
            double dist8 = Math.sqrt(dx8 * dx8 + dz8 * dz8);
            if (dist8 < 0.22) {
                this.stuckOrSlow = true;
                return;
            }
        }

        // 4b. Low horizontal displacement over the last 20 ticks while trying to move forward
        if (count >= WINDOW_TICKS && forwardIntentTicks >= 12) {
            int oldestIdx = head; // head now points to the oldest entry after wrap
            double dx = x - xHistory[oldestIdx];
            double dz = z - zHistory[oldestIdx];
            double horizDisplacement = Math.sqrt(dx * dx + dz * dz);
            if (horizDisplacement < MIN_DISPLACEMENT_PER_SEC) {
                this.stuckOrSlow = true;
                return;
            }
        }

        this.stuckOrSlow = false;
    }

    public void forceStuck() {
        this.stuckOrSlow = true;
    }

    public boolean isStuckOrSlow() {
        return stuckOrSlow;
    }

    public void reset() {
        count = 0;
        head = 0;
        forwardIntentTicks = 0;
        stuckOrSlow = false;
    }
}
