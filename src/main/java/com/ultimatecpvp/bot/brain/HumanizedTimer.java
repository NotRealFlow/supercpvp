package com.ultimatecpvp.bot.brain;

import java.util.Random;

public class HumanizedTimer {
    private final Random random = new Random();

    public int getReactionDelayMs(int minMs, int maxMs) {
        if (minMs >= maxMs) return minMs;
        // Gaussian distribution centered around average
        double mean = (minMs + maxMs) / 2.0;
        double stdDev = (maxMs - minMs) / 4.0;
        double delay = mean + (random.nextGaussian() * stdDev);
        return (int) Math.max(minMs, Math.min(maxMs, delay));
    }

    public long getNextClickDelayMs(int targetCps) {
        if (targetCps <= 0) return 200;
        double baseInterval = 1000.0 / targetCps;
        // Jitter clicks by +/- 15%
        double jitter = (random.nextDouble() * 0.30 - 0.15) * baseInterval;
        return (long) Math.max(10, baseInterval + jitter);
    }

    public int getRetotemDelayTicks(int minTicks, int maxTicks) {
        if (minTicks >= maxTicks) return minTicks;
        return minTicks + random.nextInt(maxTicks - minTicks + 1);
    }

    public boolean rollMistake(double mistakeChance) {
        if (mistakeChance <= 0.0) return false;
        return random.nextDouble() < mistakeChance;
    }
}
