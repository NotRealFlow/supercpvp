package com.ultimatecpvp.bot.brain;

import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.Random;

public class Aim {
    private final Random random = new Random();

    // Persistent smooth human hand-drift offsets (avoid chaotic per-tick jitter)
    private float driftYaw = 0.0f;
    private float driftPitch = 0.0f;
    private float targetDriftYaw = 0.0f;
    private float targetDriftPitch = 0.0f;
    private int driftTimer = 0;

    public float[] calculateLookAngles(Location fromEye, Location toTarget, double accuracy, float maxTurnSpeed) {
        Vector diff = toTarget.toVector().subtract(fromEye.toVector());
        double dx = diff.getX();
        double dy = diff.getY();
        double dz = diff.getZ();

        double distXZ = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) (Math.toDegrees(Math.atan2(-dx, dz)));
        float targetPitch = (float) (Math.toDegrees(-Math.atan2(dy, distXZ)));

        // Smoothly update organic human aim drift if accuracy < 1.0
        if (accuracy < 1.0) {
            double clampedAcc = Math.max(0.2, Math.min(1.0, accuracy));
            double maxDriftDeg = (1.0 - clampedAcc) * 14.0;
            if (driftTimer <= 0) {
                targetDriftYaw = (float) ((random.nextDouble() * 2.0 - 1.0) * maxDriftDeg);
                targetDriftPitch = (float) ((random.nextDouble() * 2.0 - 1.0) * (maxDriftDeg * 0.55));
                driftTimer = 4 + random.nextInt(7);
            }
            driftTimer--;
            driftYaw += (targetDriftYaw - driftYaw) * 0.28f;
            driftPitch += (targetDriftPitch - driftPitch) * 0.28f;

            targetYaw += driftYaw;
            targetPitch += driftPitch;
        }

        // Smoothly interpolate toward target capped by maxTurnSpeed
        float currentYaw = fromEye.getYaw();
        float currentPitch = fromEye.getPitch();

        float deltaYaw = wrapDegrees(targetYaw - currentYaw);
        float deltaPitch = targetPitch - currentPitch;

        // Slight natural damping when close, crisp snap on larger flicks
        float clampedDeltaYaw = Math.max(-maxTurnSpeed, Math.min(maxTurnSpeed, deltaYaw));
        float clampedDeltaPitch = Math.max(-maxTurnSpeed, Math.min(maxTurnSpeed, deltaPitch));

        float newYaw = currentYaw + clampedDeltaYaw;
        float newPitch = Math.max(-90.0f, Math.min(90.0f, currentPitch + clampedDeltaPitch));

        return new float[]{newYaw, newPitch};
    }

    /**
     * Natural defensive look angle while eating a golden apple (slightly lowered & scanning opponent).
     */
    public float[] calculateEatLookAngles(Location fromEye, Location opponentLoc, float maxTurnSpeed) {
        Location shiftedTarget = opponentLoc.clone().add(0, 0.35, 0);
        return calculateLookAngles(fromEye, shiftedTarget, 0.72, Math.min(25.0f, maxTurnSpeed));
    }

    private float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0f;
        if (wrapped >= 180.0f) wrapped -= 360.0f;
        if (wrapped < -180.0f) wrapped += 360.0f;
        return wrapped;
    }
}
