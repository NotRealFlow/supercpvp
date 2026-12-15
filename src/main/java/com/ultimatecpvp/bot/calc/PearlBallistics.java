package com.ultimatecpvp.bot.calc;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

public final class PearlBallistics {
    public static final double INITIAL_SPEED = 1.5;
    public static final double DRAG = 0.99;
    public static final double GRAVITY = 0.03;
    public static final int MAX_SIM_TICKS = 120;

    private PearlBallistics() {}

    /**
     * Solves for the vertical look pitch (in Minecraft degrees: negative = looking up, positive = looking down)
     * required for an Ender Pearl thrown at 1.5 blocks/tick with 0.99 drag and 0.03 gravity/tick^2
     * to hit a target offset (dx, dy, dz) from the thrower's eye position.
     *
     * @return pitch in degrees [-89.0, 89.0], or Float.NaN if out of range.
     */
    public static float solvePitch(double dx, double dy, double dz, boolean preferHighArc) {
        double targetHorizDist = Math.sqrt(dx * dx + dz * dz);
        if (targetHorizDist < 0.2) {
            return dy >= 0 ? -85.0f : 85.0f;
        }

        // When preferHighArc is true (e.g., pearling out of a hole/crater or over an obstacle),
        // aim for an elevated apex above the target so the pearl clears walls while still landing quickly.
        double effectiveDy = preferHighArc ? (dy + Math.max(2.5, targetHorizDist * 0.25)) : dy;

        float startPitch = 45.0f;
        float endPitch = -75.0f;
        float step = -0.25f;

        float bestPitch = Float.NaN;
        double bestError = Double.MAX_VALUE;

        for (float pitch = startPitch; pitch >= endPitch; pitch += step) {
            double rad = Math.toRadians(-pitch); // positive elevation angle
            double vh = INITIAL_SPEED * Math.cos(rad);
            double vy = INITIAL_SPEED * Math.sin(rad);

            if (vh <= 0.01) continue;

            double h = 0.0;
            double y = 0.0;
            double prevH = 0.0;
            double prevY = 0.0;

            for (int tick = 0; tick < MAX_SIM_TICKS; tick++) {
                prevH = h;
                prevY = y;

                h += vh;
                y += vy;

                vh *= DRAG;
                vy = (vy * DRAG) - GRAVITY;

                if (h >= targetHorizDist) {
                    double frac = (targetHorizDist - prevH) / Math.max(1e-6, h - prevH);
                    double interpY = prevY + frac * (y - prevY);
                    double error = Math.abs(interpY - effectiveDy);
                    if (error < bestError) {
                        bestError = error;
                        bestPitch = pitch;
                        if (error < 0.15) {
                            return bestPitch;
                        }
                    }
                    break;
                }
            }
        }

        return (bestError <= 1.8) ? bestPitch : Float.NaN;
    }

    @FunctionalInterface
    public interface SolidBlockCheck {
        boolean isSolidAt(int bx, int by, int bz);
    }

    /**
     * Checks if a simulated pearl trajectory from eyeLoc with (yaw, pitch) has a clear path free of solid blocks
     * for the first portion of its arc. Sub-steps each tick so thin hole walls cannot be skipped over.
     */
    public static boolean hasClearTrajectory(Location eyeLoc, float yaw, float pitch, double targetHorizDist) {
        if (eyeLoc == null || eyeLoc.getWorld() == null) return true;
        World world = eyeLoc.getWorld();
        return hasClearGridTrajectory(
                eyeLoc.getX(), eyeLoc.getY(), eyeLoc.getZ(),
                yaw, pitch, targetHorizDist,
                (bx, by, bz) -> world.getBlockAt(bx, by, bz).isSolid()
        );
    }

    public static boolean hasClearGridTrajectory(double startX, double startY, double startZ,
                                                 float yaw, float pitch, double targetHorizDist,
                                                 SolidBlockCheck solidCheck) {
        if (solidCheck == null) return true;

        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);

        double vx = -Math.sin(yawRad) * Math.cos(pitchRad) * INITIAL_SPEED;
        double vy = -Math.sin(pitchRad) * INITIAL_SPEED;
        double vz = Math.cos(yawRad) * Math.cos(pitchRad) * INITIAL_SPEED;

        double x = startX;
        double y = startY;
        double z = startZ;
        double maxCheckDistSq = Math.max(1.0, (targetHorizDist - 1.2) * (targetHorizDist - 1.2));

        final int subSteps = 4;
        for (int tick = 0; tick < 35; tick++) {
            double nextX = x + vx;
            double nextY = y + vy;
            double nextZ = z + vz;

            for (int s = 1; s <= subSteps; s++) {
                double frac = s / (double) subSteps;
                double sx = x + vx * frac;
                double sy = y + vy * frac;
                double sz = z + vz * frac;

                double dSq = (sx - startX) * (sx - startX) + (sz - startZ) * (sz - startZ);
                if (dSq >= maxCheckDistSq) {
                    return true;
                }
                if (solidCheck.isSolidAt((int) Math.floor(sx), (int) Math.floor(sy), (int) Math.floor(sz))) {
                    return false;
                }
            }

            x = nextX;
            y = nextY;
            z = nextZ;
            vx *= DRAG;
            vy = (vy * DRAG) - GRAVITY;
            vz *= DRAG;
        }
        return true;
    }

    /**
     * Predicts where a pearl launched from startLoc with velocity vel will land in the world.
     */
    public static Location predictPearlLanding(Location startLoc, Vector vel) {
        if (startLoc == null || startLoc.getWorld() == null || vel == null) return null;
        World world = startLoc.getWorld();

        double x = startLoc.getX();
        double y = startLoc.getY();
        double z = startLoc.getZ();
        double vx = vel.getX();
        double vy = vel.getY();
        double vz = vel.getZ();

        final int subSteps = 4;
        for (int tick = 0; tick < 60; tick++) {
            for (int s = 1; s <= subSteps; s++) {
                double frac = s / (double) subSteps;
                double sx = x + vx * frac;
                double sy = y + vy * frac;
                double sz = z + vz * frac;
                Block b = world.getBlockAt((int) Math.floor(sx), (int) Math.floor(sy), (int) Math.floor(sz));
                if (b.isSolid()) {
                    return new Location(world, sx, Math.floor(sy) + 1.0, sz);
                }
            }

            x += vx;
            y += vy;
            z += vz;

            vx *= DRAG;
            vy = (vy * DRAG) - GRAVITY;
            vz *= DRAG;
        }
        return new Location(world, x, y, z);
    }
}
