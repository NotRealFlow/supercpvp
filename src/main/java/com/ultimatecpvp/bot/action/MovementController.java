package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.brain.Perception;
import com.ultimatecpvp.nms.NmsActions;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.Random;

public class MovementController {
    private static final int[][] CARDINAL_DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] Y_OFFSETS = {1, 0, -1};
    private static final double[] LEDGE_PROBES = {0.55, 0.85};
    private static final double[] WALL_DIST_PROBES = {0.44, 0.72};
    private static final double[] WALL_SIDE_OFFSETS = {0.0, -1.0, 1.0};

    private static final class BfsScratch {
        int[] visitedStamp = new int[0];
        int generation = 1;
        int[] qx = new int[0];
        int[] qy = new int[0];
        int[] qz = new int[0];
        int[] qStep = new int[0];
        int[] fx = new int[0];
        int[] fy = new int[0];
        int[] fz = new int[0];

        int nextStamp(int maxNodes) {
            if (visitedStamp.length < maxNodes) {
                visitedStamp = new int[maxNodes];
                qx = new int[maxNodes];
                qy = new int[maxNodes];
                qz = new int[maxNodes];
                qStep = new int[maxNodes];
                fx = new int[maxNodes];
                fy = new int[maxNodes];
                fz = new int[maxNodes];
                generation = 1;
                return 1;
            }
            generation++;
            if (generation == Integer.MAX_VALUE) {
                java.util.Arrays.fill(visitedStamp, 0);
                generation = 1;
            }
            return generation;
        }
    }

    private final Random random = new Random();
    private final BfsScratch bfsScratch = new BfsScratch();
    private float strafeDir = 1.0f;
    private int strafeTicks = 0;
    private int sprintResetTicks = 0;

    // 3-tick hole-escape BFS cache to avoid re-running 676-node 3D BFS every tick when stationary
    private int cachedBfsTick = -100;
    private int cachedBx = Integer.MIN_VALUE, cachedBy = Integer.MIN_VALUE, cachedBz = Integer.MIN_VALUE;
    private int cachedOx = Integer.MIN_VALUE, cachedOy = Integer.MIN_VALUE, cachedOz = Integer.MIN_VALUE;
    private int[] cachedBfsStep = null;

    // Dummy Bot movement state
    private int dummyWanderTicks = 0;
    private int dummyPauseTicks = 0;
    private float dummyWanderYaw = 0.0f;
    private int dummyJumpCooldown = 0;

    public void triggerSprintReset(int ticks) {
        this.sprintResetTicks = Math.max(this.sprintResetTicks, ticks);
    }

    public static float getMaxTurnSpeed(Tier tier) {
        return switch (tier) {
            case BEGINNER -> 16.0f;
            case NOVICE -> 36.0f;
            case INTERMEDIATE -> 52.0f;
            case ADVANCED -> 74.0f;
            case EXPERT -> 105.0f;
            case CUSTOM -> 125.0f;
            case COMPETITIVE -> 145.0f;
            case HACKER -> 360.0f;
            case DUMMY -> 90.0f;
        };
    }

    @FunctionalInterface
    public interface HoleGridQuery {
        boolean isWalkable(int dx, int dy, int dz);
    }

    public static int[] findHoleEscapeStep(HoleGridQuery walkable, HoleGridQuery solidFloor,
                                           int radius, double targetDx, double targetDy, double targetDz) {
        return findHoleEscapeStepInternal(walkable, solidFloor, radius, targetDx, targetDy, targetDz, null);
    }

    private static int[] findHoleEscapeStepInternal(HoleGridQuery walkable, HoleGridQuery solidFloor,
                                                    int radius, double targetDx, double targetDy, double targetDz,
                                                    BfsScratch scratch) {
        if (walkable == null || solidFloor == null || radius < 1) return null;

        int size = radius * 2 + 1;
        int minY = -1;
        int maxY = 2;
        int yLevels = maxY - minY + 1; // 4 levels: -1, 0, +1, +2
        int maxNodes = size * yLevels * size;

        int[] visitedStamp;
        int stamp;
        int[] qx, qy, qz, qStep, fx, fy, fz;
        if (scratch != null) {
            stamp = scratch.nextStamp(maxNodes);
            visitedStamp = scratch.visitedStamp;
            qx = scratch.qx;
            qy = scratch.qy;
            qz = scratch.qz;
            qStep = scratch.qStep;
            fx = scratch.fx;
            fy = scratch.fy;
            fz = scratch.fz;
        } else {
            stamp = 1;
            visitedStamp = new int[maxNodes];
            qx = new int[maxNodes];
            qy = new int[maxNodes];
            qz = new int[maxNodes];
            qStep = new int[maxNodes];
            fx = new int[maxNodes];
            fy = new int[maxNodes];
            fz = new int[maxNodes];
        }

        int head = 0;
        int tail = 0;
        int startIdx = (radius * yLevels + (-minY)) * size + radius;
        visitedStamp[startIdx] = stamp;
        qx[tail] = 0;
        qy[tail] = 0;
        qz[tail] = 0;
        qStep[tail] = 0;
        fx[tail] = 0;
        fy[tail] = 0;
        fz[tail] = 0;
        tail++;

        double startHorizDist = Math.hypot(targetDx, targetDz);
        int[] bestFirstStep = null;
        double bestScore = 0.25;

        while (head < tail) {
            int cx = qx[head];
            int cy = qy[head];
            int cz = qz[head];
            int cStep = qStep[head];
            int cfx = fx[head];
            int cfy = fy[head];
            int cfz = fz[head];
            head++;

            if (cStep > 0) {
                double remHoriz = Math.hypot(targetDx - cx, targetDz - cz);
                double gainHoriz = startHorizDist - remHoriz;
                double heightGain = (targetDy > 0.5)
                        ? Math.min(targetDy, Math.max(0.0, cy))
                        : (cy > 0 ? cy * 0.6 : 0.0);

                int openSides = 0;
                for (int[] d : CARDINAL_DIRS) {
                    if (walkable.isWalkable(cx + d[0], cy, cz + d[1])
                            && walkable.isWalkable(cx + d[0], cy + 1, cz + d[1])) {
                        openSides++;
                    }
                }

                // Check whether stepping toward the target from (cx, cy, cz) hits an immediate wall
                boolean blockedTowardTarget = false;
                double remDx = targetDx - cx;
                double remDz = targetDz - cz;
                if (remDx * remDx + remDz * remDz > 0.1225) {
                    int stepX = Math.abs(remDx) >= 0.45 ? (remDx > 0 ? 1 : -1) : 0;
                    int stepZ = Math.abs(remDz) >= 0.45 ? (remDz > 0 ? 1 : -1) : 0;
                    if (stepX != 0 && (!walkable.isWalkable(cx + stepX, cy, cz)
                            || !walkable.isWalkable(cx + stepX, cy + 1, cz))) {
                        blockedTowardTarget = true;
                    }
                    if (stepZ != 0 && (!walkable.isWalkable(cx, cy, cz + stepZ)
                            || !walkable.isWalkable(cx, cy + 1, cz + stepZ))) {
                        blockedTowardTarget = true;
                    }
                }

                // Only accept climb-outs (cy >= 1) OR true open-surface exits (cy == 0, >= 3 open sides,
                // unobstructed toward target, positive horizontal progress) so enclosed crater/pit floors return null.
                boolean isClimbedRim = (cy >= 1) && (openSides >= 2 || gainHoriz >= -0.25);
                boolean isOpenSurfaceEscape = (cy == 0) && (openSides >= 3) && !blockedTowardTarget && gainHoriz > 0.25;

                if (isClimbedRim || isOpenSurfaceEscape) {
                    double score = (gainHoriz * 1.6)
                            + (heightGain * 2.5)
                            + (isClimbedRim ? 3.8 : 2.8)
                            + (openSides == 4 ? 1.0 : 0.0)
                            - (cStep * 0.25);
                    if (score > bestScore) {
                        bestScore = score;
                        bestFirstStep = new int[]{cfx, cfy, cfz};
                    }
                }
            }

            if (cStep >= radius * 2) continue;

            for (int[] d : CARDINAL_DIRS) {
                int nx = cx + d[0];
                int nz = cz + d[1];
                if (nx < -radius || nx > radius || nz < -radius || nz > radius) continue;

                for (int dyStep : Y_OFFSETS) {
                    int ny = cy + dyStep;
                    if (ny < minY || ny > maxY) continue;

                    int idx = ((nx + radius) * yLevels + (ny - minY)) * size + (nz + radius);
                    if (visitedStamp[idx] == stamp) continue;

                    // Climbing 1 block requires headroom at current tile
                    if (dyStep > 0 && !walkable.isWalkable(cx, cy + 2, cz)) continue;
                    // Dropping 1 block requires headroom at destination's upper space
                    if (dyStep < 0 && !walkable.isWalkable(nx, cy + 1, nz)) continue;

                    if (!walkable.isWalkable(nx, ny, nz)
                            || !walkable.isWalkable(nx, ny + 1, nz)
                            || !solidFloor.isWalkable(nx, ny - 1, nz)) {
                        continue;
                    }

                    visitedStamp[idx] = stamp;
                    qx[tail] = nx;
                    qy[tail] = ny;
                    qz[tail] = nz;
                    qStep[tail] = cStep + 1;
                    if (cStep == 0) {
                        fx[tail] = nx;
                        fy[tail] = ny;
                        fz[tail] = nz;
                    } else {
                        fx[tail] = cfx;
                        fy[tail] = cfy;
                        fz[tail] = cfz;
                    }
                    tail++;
                }
            }
        }
        return bestFirstStep;
    }

    /**
     * Converts a desired world horizontal direction (desiredX, desiredZ) into Minecraft
     * local movement inputs {strafe (xxa), forward (zza)} relative to the entity's yaw.
     */
    public static float[] computeLocalMovement(float yawDegrees, double desiredX, double desiredZ) {
        double len = Math.sqrt(desiredX * desiredX + desiredZ * desiredZ);
        if (len < 1e-5) {
            return new float[]{0.0f, 0.0f};
        }
        double dx = desiredX / len;
        double dz = desiredZ / len;

        double rad = Math.toRadians(yawDegrees);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);

        double localStrafe = dx * cos + dz * sin;
        double localForward = -dx * sin + dz * cos;
        return new float[]{(float) Math.max(-1.0, Math.min(1.0, localStrafe)),
                (float) Math.max(-1.0, Math.min(1.0, localForward))};
    }

    public void tick(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid()) return;

        Location botLoc = bukkitBot.getLocation();
        Location oppLoc = opponent.getLocation();
        Perception perception = bot.getPerception();
        double dist = perception.getDistance();
        Tier tier = bot.getProfile().getTier();
        boolean isHighTier = tier.isHighSkill();

        float maxTurn = getMaxTurnSpeed(tier);
        float[] lookAngles;
        if (perception.isActivelyAimingPearl()) {
            // Smooth, fast human flick toward pearl landing arc without fighting PearlAction
            float flickSpeed = Math.max(95.0f, maxTurn * 1.15f);
            float nextYaw = stepAngle(botLoc.getYaw(), perception.getActivePearlYaw(), flickSpeed);
            float nextPitch = clampPitch(stepAngle(botLoc.getPitch(), perception.getActivePearlPitch(), flickSpeed));
            lookAngles = new float[]{nextYaw, nextPitch};
        } else if (bot.getNmsPlayer().isUsingItem()) {
            lookAngles = bot.getAim().calculateEatLookAngles(bukkitBot.getEyeLocation(), oppLoc, maxTurn);
        } else if (perception.isTrackingOpponentPearlDirection() && perception.getPredictedOpponentPearlLanding() != null) {
            Location pearlAim = perception.getPredictedOpponentPearlLanding().clone().add(0, 1.0, 0);
            lookAngles = bot.getAim().calculateLookAngles(
                    bukkitBot.getEyeLocation(),
                    pearlAim,
                    bot.getEffectiveAccuracy(),
                    maxTurn
            );
        } else {
            Location aimPoint = oppLoc.clone().add(0, 1.25, 0);
            if (tier == Tier.EXPERT || tier == Tier.COMPETITIVE || tier == Tier.HACKER || tier == Tier.CUSTOM) {
                Vector oppVel = opponent.getVelocity().clone().setY(0);
                if (oppVel.lengthSquared() > 0.002) {
                    aimPoint.add(oppVel.multiply(tier == Tier.HACKER ? 1.8 : 1.5));
                }
            }
            lookAngles = bot.getAim().calculateLookAngles(
                    bukkitBot.getEyeLocation(),
                    aimPoint,
                    bot.getEffectiveAccuracy(),
                    maxTurn
            );
        }
        NmsActions.setLook(bot.getNmsPlayer(), lookAngles[0], lookAngles[1]);
        float currentYaw = lookAngles[0];

        // While actively aiming & releasing a pearl, pause forward wall-pushing so the throw is clean
        if (perception.isActivelyAimingPearl()) {
            bukkitBot.setSneaking(false);
            NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 0.0f, false, false);
            return;
        }

        // --- WATER & LIQUID HANDLING ---
        boolean inWater = bukkitBot.isInWater() || botLoc.getBlock().isLiquid();
        if (inWater) {
            bukkitBot.setSneaking(false);
            Vector vel = bukkitBot.getVelocity();
            if (vel.getY() < 0.15) {
                vel.setY(0.22);
                bukkitBot.setVelocity(vel);
            }
            NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 1.0f, true, true);
            return;
        }

        // Reactive strafe flip when taking damage
        int hurtTime = bot.getNmsPlayer().hurtTime;
        if (hurtTime == 9 && random.nextDouble() < bot.getProfile().getStrafeFrequency()) {
            strafeDir = (strafeDir == 0.0f) ? (random.nextBoolean() ? 1.0f : -1.0f) : -strafeDir;
            strafeTicks = 8 + random.nextInt(14);
        }

        // Respect vanilla knockback stun on initial hit-impact and while launched mid-air
        if (!bot.hasNoKnockback() && (hurtTime >= 9 || (hurtTime > 6 && !bukkitBot.isOnGround()))) {
            bukkitBot.setSneaking(false);
            NmsActions.setMovement(bot.getNmsPlayer(), strafeDir * 0.4f, 0.0f, false, false);
            return;
        }

        // Backpedal + strafe naturally while eating golden apple (wall-guarded)
        if (bot.getNmsPlayer().isUsingItem()) {
            updateStrafeTimer(bot);
            applyWallSafeMovement(
                    bot, botLoc, oppLoc, currentYaw,
                    strafeDir * 0.85f, dist < 7.0 ? -0.65f : 0.0f,
                    false, false,
                    perception.isBotBehindCover() || perception.isBotInHole(),
                    false
            );
            return;
        }

        // Threat crystal active avoidance: step diagonally away from close crystal while facing opponent (Novice+)
        if (tier != Tier.BEGINNER && perception.isThreatCrystalReacted()) {
            EnderCrystal closestThreat = null;
            double minCrystalDist = Double.MAX_VALUE;
            for (EnderCrystal crystal : perception.getNearbyThreatCrystals()) {
                if (!crystal.isValid()) continue;
                double cDist = crystal.getLocation().distance(botLoc);
                if (cDist < minCrystalDist) {
                    minCrystalDist = cDist;
                    closestThreat = crystal;
                }
            }
            double threatRadius = perception.isBotOutOfTotems() ? 3.2 : (isHighTier ? 2.4 : 1.6);
            if (closestThreat != null && minCrystalDist < threatRadius) {
                Vector away = botLoc.toVector().subtract(closestThreat.getLocation().toVector()).setY(0);
                if (away.lengthSquared() < 0.01) {
                    away = botLoc.toVector().subtract(oppLoc.toVector()).setY(0);
                }
                Vector side = new Vector(-away.getZ(), 0, away.getX()).multiply(strafeDir);
                Vector evadeVec = away.normalize().multiply(0.8).add(side.normalize().multiply(0.5));
                float[] local = computeLocalMovement(currentYaw, evadeVec.getX(), evadeVec.getZ());
                applyWallSafeMovement(
                        bot, botLoc, oppLoc, currentYaw,
                        local[0], local[1],
                        false, false,
                        isHighTier && perception.isBotBehindCover(),
                        false
                );
                return;
            }
        }

        float forward = 0.0f;
        float strafe = 0.0f;
        boolean sprint = false;
        boolean jump = false;
        boolean sneak = false;

        // --- SELF-CRYSTAL DETONATION STEP-BACK (Place -> Step Back -> Detonate, Novice+) ---
        org.bukkit.Location pendingCrystal = perception.getPendingSelfCrystalLoc();
        if (tier != Tier.BEGINNER && pendingCrystal != null && pendingCrystal.getWorld() == bukkitBot.getWorld()) {
            org.bukkit.Location currentBotLoc = bukkitBot.getLocation();
            double crystalDist = currentBotLoc.distance(pendingCrystal);
            double rawSelf = com.ultimatecpvp.bot.calc.DamageCalc.calculateRawCrystalDamage(pendingCrystal, bukkitBot);
            boolean safeIFrames = Perception.hasSafeExplosionIFrames(
                    bukkitBot.getNoDamageTicks(), bukkitBot.getLastDamage(), rawSelf);
            if (crystalDist < 2.4 && !perception.isBotBehindCover() && !safeIFrames) {
                updateStrafeTimer(bot);
                double dx = currentBotLoc.getX() - pendingCrystal.getX();
                double dz = currentBotLoc.getZ() - pendingCrystal.getZ();
                float[] localMove = computeLocalMovement(currentBotLoc.getYaw(), dx, dz);
                applyWallSafeMovement(
                        bot, currentBotLoc, oppLoc, currentYaw,
                        localMove[0] * 0.45f + strafeDir * 0.35f, localMove[1],
                        false, false, false, false
                );
                return;
            }
        }

        // --- SMART HOLE & WALL-OBSTACLE EXIT NAVIGATION ---
        Perception.CombatPosture posture = perception.getCombatPosture();
        boolean oppAbove = (oppLoc.getY() - botLoc.getY() >= 0.45);
        boolean oppOutsideHole = oppAbove || dist > 1.85;
        boolean stayForAntiCrystal = (posture == Perception.CombatPosture.ANTI_CRYSTAL_EVADE
                || posture == Perception.CombatPosture.ANCHOR_COUNTER) && !oppAbove && dist <= 5.0 && !perception.isDirectPathBlocked();
        boolean needsObstacleEscape = (perception.isBotInHole() || perception.isDirectPathBlocked() || bot.getNmsPlayer().horizontalCollision)
                && oppOutsideHole && !stayForAntiCrystal;
        if (needsObstacleEscape) {
            final World world = botLoc.getWorld();
            if (world != null) {
                final int bx = botLoc.getBlockX();
                final int by = botLoc.getBlockY();
                final int bz = botLoc.getBlockZ();
                final int ox = oppLoc.getBlockX();
                final int oy = oppLoc.getBlockY();
                final int oz = oppLoc.getBlockZ();
                int curTick = perception.getAgeTicks();
                int[] step;
                if (curTick - cachedBfsTick < 3
                        && bx == cachedBx && by == cachedBy && bz == cachedBz
                        && ox == cachedOx && oy == cachedOy && oz == cachedOz) {
                    step = cachedBfsStep;
                } else {
                    step = findHoleEscapeStepInternal(
                            (dx, dy, dz) -> {
                                Block b = world.getBlockAt(bx + dx, by + dy, bz + dz);
                                return b.isPassable() && !b.isLiquid();
                            },
                            (dx, dy, dz) -> world.getBlockAt(bx + dx, by + dy, bz + dz).isSolid(),
                            6,
                            oppLoc.getX() - (bx + 0.5),
                            oppLoc.getY() - by,
                            oppLoc.getZ() - (bz + 0.5),
                            bfsScratch
                    );
                    cachedBfsTick = curTick;
                    cachedBx = bx; cachedBy = by; cachedBz = bz;
                    cachedOx = ox; cachedOy = oy; cachedOz = oz;
                    cachedBfsStep = step;
                }
                if (step != null) {
                    updateStrafeTimer(bot);
                    double destX = bx + step[0] + 0.5;
                    double destZ = bz + step[2] + 0.5;
                    if (step[1] > 0) {
                        // Two-phase ledge hop: jump vertically first without grinding against the wall face,
                        // then glide onto the ledge once feet clear ~0.35 blocks.
                        double riseY = botLoc.getY() - by;
                        if (riseY < 0.35) {
                            double centerDx = (bx + 0.5) - botLoc.getX();
                            double centerDz = (bz + 0.5) - botLoc.getZ();
                            float[] centerLocal = computeLocalMovement(currentYaw, centerDx, centerDz);
                            float gentleX = Math.hypot(centerDx, centerDz) > 0.14 ? centerLocal[0] * 0.35f : 0.0f;
                            float gentleZ = Math.hypot(centerDx, centerDz) > 0.14 ? centerLocal[1] * 0.35f : 0.0f;
                            boolean stepJump = bukkitBot.isOnGround();
                            bukkitBot.setSneaking(false);
                            NmsActions.setMovement(bot.getNmsPlayer(), gentleX, gentleZ, stepJump, false);
                        } else {
                            float[] local = computeLocalMovement(currentYaw, destX - botLoc.getX(), destZ - botLoc.getZ());
                            bukkitBot.setSneaking(false);
                            NmsActions.setMovement(bot.getNmsPlayer(), local[0], local[1], false, false);
                        }
                        return;
                    } else {
                        float[] local = computeLocalMovement(currentYaw, destX - botLoc.getX(), destZ - botLoc.getZ());
                        applyWallSafeMovement(
                                bot, botLoc, oppLoc, currentYaw,
                                local[0] + (strafeDir * 0.08f), local[1],
                                false, dist > 3.2, false, false
                        );
                        return;
                    }
                } else {
                    // Boxed in or in a crater below opponent with no walkable climb-out:
                    // Mark trapped for high-tier pearl-out and STOP pushing against any wall!
                    perception.markTrappedByObstacle();
                    double centerDx = (bx + 0.5) - botLoc.getX();
                    double centerDz = (bz + 0.5) - botLoc.getZ();
                    double centerDist = Math.hypot(centerDx, centerDz);
                    if (bot.getNmsPlayer().horizontalCollision && centerDist > 0.12) {
                        float[] centerLocal = computeLocalMovement(currentYaw, centerDx, centerDz);
                        bukkitBot.setSneaking(false);
                        NmsActions.setMovement(bot.getNmsPlayer(), centerLocal[0] * 0.35f, centerLocal[1] * 0.35f, false, false);
                    } else {
                        bukkitBot.setSneaking(perception.isBotInHole() && !bukkitBot.isOnGround() ? false : oppAbove);
                        NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 0.0f, false, false);
                    }
                    return;
                }
            }
        }

        // --- CAUTION RESET PACING AFTER RAPID OR SELF-CAUSED POPS ---
        if (posture == Perception.CombatPosture.CAUTION_RESET) {
            updateStrafeTimer(bot);
            if (perception.isBotBehindCover()) {
                applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, strafeDir * 0.45f, 0.0f, false, false, true, false);
                return;
            }
            if (dist < 3.6) {
                forward = -0.85f;
            } else if (dist <= 5.2) {
                forward = 0.0f;
            } else {
                forward = 0.45f;
            }
            applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, strafeDir * 0.75f, forward, false, false, false, false);
            return;
        }

        // --- CONSERVATIVE YET ACTIVE SPACING WHEN OUT OF TOTEMS ---
        if (perception.isBotOutOfTotems()) {
            updateStrafeTimer(bot);
            double hp = bukkitBot.getHealth();
            boolean crystalMode = bot.getSettings().isEnableCrystals() && !perception.isOpponentNoTotemReacted();
            boolean aggressiveSafe = (hp >= 12.0 || perception.isOpponentFumbleReacted() || perception.isOpponentNoTotemReacted());

            if (perception.isBotBehindCover() && !perception.getNearbyThreatCrystals().isEmpty() && hp < 13.0) {
                // Crouch behind obsidian shield briefly while dangerous crystals sit nearby
                applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, strafeDir * 0.45f, 0.0f, false, false, true, false);
                return;
            }

            if (crystalMode && aggressiveSafe) {
                // Maintain conservative 2.9-4.3 block crystal zone so out-of-totems bots keep crystaling without self-popping
                if (dist < 2.9) {
                    forward = -0.70f;
                } else if (dist <= 4.3) {
                    forward = 0.15f;
                } else {
                    forward = 0.85f;
                    sprint = true;
                }
            } else if (aggressiveSafe) {
                if (dist > 3.3) {
                    forward = 0.90f;
                    sprint = true;
                } else if (dist >= 2.2) {
                    forward = 0.40f;
                } else {
                    forward = -0.50f;
                }
            } else {
                // Hurt & out of totems: kite at safer mid-range instead of freezing dead in a hole
                if (dist < 3.4) {
                    forward = -0.85f;
                } else if (dist <= 5.2) {
                    forward = 0.15f;
                } else {
                    forward = 0.65f;
                    sprint = true;
                }
            }
            applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, strafeDir, forward, jump, sprint, false, true);
            return;
        }

        // --- SMART ANTI-CRYSTAL-SPAM EVASION ("GET DOWN & GET BEHIND") FOR HIGHER LEVELS ---
        if (isHighTier && (posture == Perception.CombatPosture.ANTI_CRYSTAL_EVADE
                || (perception.isOpponentCrystalSpamming() && posture == Perception.CombatPosture.ANCHOR_COUNTER))) {
            Location coverSpot = perception.getAntiCrystalCoverSpot();
            if (coverSpot != null && botLoc.distance(coverSpot) > 0.75) {
                Vector toCover = coverSpot.toVector().subtract(botLoc.toVector()).setY(0);
                float[] local = computeLocalMovement(currentYaw, toCover.getX(), toCover.getZ());
                boolean stepUp = (coverSpot.getBlockY() > botLoc.getBlockY() && bukkitBot.isOnGround());
                applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, local[0], local[1], stepUp, toCover.length() > 2.2, false, false);
                return;
            }

            // Already in cover / hole while enemy spams crystals -> duck down only if enemy isn't outside/above escaping!
            if ((perception.isBotBehindCover() || perception.isBotInHole()) && !oppOutsideHole) {
                updateStrafeTimer(bot);
                float closeForward = dist > 4.2 ? 0.55f : (dist < 2.1 ? -0.35f : 0.1f);
                applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, strafeDir * 0.7f, closeForward, false, false, true, false);
                return;
            }

            // Open ground against crystal spammer: flank laterally toward opponent's back angle instead of straight-line W-keying!
            updateStrafeTimer(bot);
            if (strafeDir == 0.0f) {
                strafeDir = random.nextBoolean() ? 1.0f : -1.0f;
            }
            Vector toOpp = oppLoc.toVector().subtract(botLoc.toVector()).setY(0);
            if (toOpp.lengthSquared() > 0.01) {
                toOpp.normalize();
                Vector perp = new Vector(-toOpp.getZ(), 0, toOpp.getX()).multiply(strafeDir);
                double approachWeight = dist > 5.0 ? 0.65 : (dist < 2.6 ? -0.45 : 0.30);
                Vector flankDir = perp.multiply(0.95).add(toOpp.multiply(approachWeight));
                float[] local = computeLocalMovement(currentYaw, flankDir.getX(), flankDir.getZ());
                applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, local[0], local[1], false, dist > 4.2, false, true);
                return;
            }
        }

        // --- TIER-SPECIFIC HUMAN FOOTWORK & SPACING ---
        boolean crystalsPreferred = bot.getSettings().isEnableCrystals() && bot.findHotbarSlot(org.bukkit.Material.END_CRYSTAL) >= 0;
        if (tier == Tier.HACKER) {
            // Hacker BHop & aggressive speed spacing
            if (dist > 3.1 || perception.isOpponentGainingDistance()) {
                forward = 1.0f;
                sprint = true;
                if (bukkitBot.isOnGround() && dist > 3.4) jump = true;
            } else if (dist >= 2.2) {
                forward = 0.65f;
                sprint = true;
            } else {
                forward = -0.35f;
                sprint = true;
            }
        } else if (tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.CUSTOM) {
            boolean popRush = perception.getOpponentRecentlyPoppedTicks() > 0
                    || perception.getOpponentShieldBrokenTicks() > 0
                    || posture == Perception.CombatPosture.AGGRESSIVE_PUNISH;
            float attackReady = bot.getNmsPlayer().getAttackStrengthScale(0.5f);

            if (popRush) {
                if (dist > 3.0 || perception.isOpponentGainingDistance()) {
                    forward = 1.0f;
                    sprint = true;
                    if (bukkitBot.isOnGround() && dist > 4.0) jump = true;
                } else if (dist >= 2.0) {
                    forward = 0.60f;
                    sprint = true;
                } else if (dist < 1.65 && attackReady < 0.85f) {
                    forward = -0.45f;
                } else {
                    forward = 0.15f;
                }
            } else if (crystalsPreferred) {
                // Hold optimal 2.7-3.8 block crystal spacing rather than mindlessly sword-hugging
                if (dist > 3.7 || perception.isOpponentGainingDistance()) {
                    forward = 1.0f;
                    sprint = true;
                    if (bukkitBot.isOnGround() && dist > 4.6) jump = true;
                } else if (dist >= 2.7) {
                    forward = 0.25f;
                    sprint = false;
                } else {
                    forward = -0.35f;
                    sprint = false;
                }
            } else if (dist > 3.2) {
                forward = 1.0f;
                sprint = true;
                if (bukkitBot.isOnGround() && dist > 4.2) jump = true;
            } else if (dist >= 2.2) {
                forward = 0.50f;
                sprint = true;
            } else if (dist < 1.75 && attackReady < 0.85f) {
                forward = -0.45f;
            } else {
                forward = 0.15f;
            }
        } else if (tier == Tier.ADVANCED) {
            float attackReady = bot.getNmsPlayer().getAttackStrengthScale(0.5f);
            if (crystalsPreferred && posture != Perception.CombatPosture.AGGRESSIVE_PUNISH) {
                if (dist > 3.9) {
                    forward = 1.0f;
                    sprint = true;
                    if (bukkitBot.isOnGround() && dist > 5.0) jump = true;
                } else if (dist >= 2.6) {
                    forward = 0.25f;
                } else {
                    forward = -0.30f;
                }
            } else if (dist > 3.5) {
                forward = 1.0f;
                sprint = true;
                if (bukkitBot.isOnGround() && dist > 5.0) jump = true;
            } else if (dist >= 2.0) {
                forward = 0.55f;
                sprint = true;
            } else if (dist < 1.65 && attackReady < 0.80f) {
                forward = -0.35f;
            } else {
                forward = 0.0f;
            }
        } else if (tier == Tier.INTERMEDIATE) {
            if (dist > 4.2) {
                forward = 1.0f;
                sprint = true;
                if (bukkitBot.isOnGround() && dist > 6.5) jump = true;
            } else if (dist > 2.2) {
                forward = 0.45f;
            } else {
                forward = -0.2f;
            }
        } else if (tier == Tier.NOVICE) {
            if (dist > 4.5) {
                forward = 1.0f;
                sprint = true;
            } else if (dist < 2.0) {
                forward = -0.35f;
            } else {
                forward = 0.35f;
            }
        } else {
            // True Beginner: slower, hesitant walk & gentle spacing so new players can learn CPvP combos
            if (dist > 4.2) {
                forward = 0.65f;
                sprint = (dist > 9.0);
            } else if (dist < 1.8) {
                forward = -0.25f;
            } else {
                forward = 0.25f;
            }
        }

        // Authentic W-Tap sprint reset for hits (Intermediate+)
        if (sprintResetTicks > 0) {
            sprintResetTicks--;
            sprint = false;
            forward = 0.0f;
        }

        // Strafing behavior
        updateStrafeTimer(bot);
        strafe = (tier == Tier.BEGINNER) ? (strafeDir * 0.55f) : strafeDir;

        applyWallSafeMovement(bot, botLoc, oppLoc, currentYaw, strafe, forward, jump, sprint, sneak, true);
    }

    /**
     * Converts desired local movement into world-space direction, probes ahead for blocking
     * walls (including diagonal/side strafing), allows 1-block step-ups only when appropriate,
     * and prevents ANY state from continuously pushing into a solid wall.
     */
    private void applyWallSafeMovement(CpvpBot bot, Location botLoc, Location oppLoc, float yawDeg,
                                       float strafe, float forward, boolean jump, boolean sprint,
                                       boolean sneak, boolean allowAutoStepJump) {
        Player bukkitBot = bot.getBukkitPlayer();
        World world = botLoc.getWorld();
        if (world == null || (Math.abs(strafe) < 0.04f && Math.abs(forward) < 0.04f)) {
            bukkitBot.setSneaking(sneak && !sprint && !jump);
            NmsActions.setMovement(bot.getNmsPlayer(), strafe, forward, jump, sprint);
            return;
        }

        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double lx = Math.cos(rad);
        double lz = Math.sin(rad);

        double wx = strafe * lx + forward * fx;
        double wz = strafe * lz + forward * fz;
        double origMag = Math.min(1.0, Math.hypot(wx, wz));
        if (origMag < 0.04) {
            bukkitBot.setSneaking(sneak && !sprint && !jump);
            NmsActions.setMovement(bot.getNmsPlayer(), strafe, forward, jump, sprint);
            return;
        }

        double ux = wx / origMag;
        double uz = wz / origMag;
        boolean ceilingBlocked = botLoc.getBlock().getRelative(0, 2, 0).isSolid();
        boolean oppAbove = (oppLoc != null && (oppLoc.getY() - botLoc.getY() >= 0.45));

        if (allowAutoStepJump && forward > 0.25f && bukkitBot.isOnGround() && !ceilingBlocked
                && hasSteppableLedge(world, botLoc, ux, uz)
                && !isHardWallBlocked(world, botLoc, ux, uz, ceilingBlocked)) {
            jump = true;
            sneak = false;
        }

        boolean hardBlocked = isHardWallBlocked(world, botLoc, ux, uz, ceilingBlocked);
        // If feet block is 1-high and opponent is straight above while we didn't get a climb route, don't grind into it
        if (!hardBlocked && !jump && hasSteppableLedge(world, botLoc, ux, uz) && oppAbove && bot.getNmsPlayer().horizontalCollision) {
            hardBlocked = true;
        }

        if (hardBlocked) {
            bot.getPerception().markTrappedByObstacle();
            sprint = false;
            jump = false;

            double safeWx = (Math.abs(wx) > 0.06 && !isHardWallBlocked(world, botLoc, Math.signum(wx), 0.0, ceilingBlocked)) ? wx : 0.0;
            double safeWz = (Math.abs(wz) > 0.06 && !isHardWallBlocked(world, botLoc, 0.0, Math.signum(wz), ceilingBlocked)) ? wz : 0.0;

            if (Math.hypot(safeWx, safeWz) < 0.08) {
                // Both intended components hit a wall; test perpendicular slide if unobstructed
                double perpAx = -uz;
                double perpAz = ux;
                double perpBx = uz;
                double perpBz = -ux;
                boolean canA = !isHardWallBlocked(world, botLoc, perpAx, perpAz, ceilingBlocked);
                boolean canB = !isHardWallBlocked(world, botLoc, perpBx, perpBz, ceilingBlocked);
                if (canA && !canB) {
                    safeWx = perpAx * 0.65;
                    safeWz = perpAz * 0.65;
                } else if (canB && !canA) {
                    safeWx = perpBx * 0.65;
                    safeWz = perpBz * 0.65;
                } else if (canA) {
                    double pref = strafeDir != 0.0f ? strafeDir : 1.0;
                    safeWx = (pref >= 0 ? perpAx : perpBx) * 0.65;
                    safeWz = (pref >= 0 ? perpAz : perpBz) * 0.65;
                } else {
                    // Boxed in: stop walking into walls
                    bukkitBot.setSneaking(sneak);
                    NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 0.0f, false, false);
                    return;
                }
            }

            float[] safeLocal = computeLocalMovement(yawDeg, safeWx, safeWz);
            double scale = Math.min(origMag, 0.85);
            strafe = (float) (safeLocal[0] * scale);
            forward = (float) (safeLocal[1] * scale);
        }

        // 1vX Multi-Bot Teammate Separation: spread out around opponent instead of stacking
        if (!bot.getTeammateBots().isEmpty()) {
            double sepX = 0.0;
            double sepZ = 0.0;
            for (CpvpBot mate : bot.getTeammateBots()) {
                if (mate == null || mate == bot || !mate.isActive() || !mate.getBukkitPlayer().isValid()) continue;
                Location mLoc = mate.getBukkitPlayer().getLocation();
                if (mLoc.getWorld() != world) continue;
                double dx = botLoc.getX() - mLoc.getX();
                double dz = botLoc.getZ() - mLoc.getZ();
                double d = Math.hypot(dx, dz);
                if (d < 2.2 && d > 0.01) {
                    double push = (2.2 - d) / 2.2;
                    sepX += (dx / d) * push * 0.65;
                    sepZ += (dz / d) * push * 0.65;
                } else if (d <= 0.01) {
                    sepX += (random.nextDouble() - 0.5) * 0.8;
                    sepZ += (random.nextDouble() - 0.5) * 0.8;
                }
            }
            if (Math.hypot(sepX, sepZ) > 0.08 && !isHardWallBlocked(world, botLoc, sepX, sepZ, ceilingBlocked)) {
                float[] sepLocal = computeLocalMovement(yawDeg, sepX, sepZ);
                strafe = Math.max(-1.0f, Math.min(1.0f, strafe + sepLocal[0] * 0.65f));
                forward = Math.max(-1.0f, Math.min(1.0f, forward + sepLocal[1] * 0.45f));
            }
        }

        bukkitBot.setSneaking(sneak && !sprint && !jump);
        NmsActions.setMovement(bot.getNmsPlayer(), strafe, forward, jump, sprint);

        // Hacker / Custom Speed Strafe multiplier when moving unobstructed on ground
        if (bot.hasSpeedCheat() && !hardBlocked && bukkitBot.isOnGround() && (Math.abs(strafe) > 0.2f || Math.abs(forward) > 0.2f)) {
            Vector vel = bukkitBot.getVelocity();
            double mult = bot.isHackerMode() ? 1.24 : 1.15;
            double nVx = Math.max(-0.52, Math.min(0.52, vel.getX() * mult));
            double nVz = Math.max(-0.52, Math.min(0.52, vel.getZ() * mult));
            bukkitBot.setVelocity(new Vector(nVx, vel.getY(), nVz));
        }
    }

    /**
     * Dedicated movement controller for Dummy Bot mode (Stand Still / Mindless Wander / Circle Strafe / Erratic Bunny-Hop).
     */
    public void tickDummy(CpvpBot bot) {
        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid()) return;

        var settings = bot.getSettings();
        var mode = settings.getDummyMovement();
        Location botLoc = bukkitBot.getLocation();
        Location oppLoc = opponent.getLocation();

        float lookYaw = botLoc.getYaw();
        float lookPitch = botLoc.getPitch();

        if (settings.isDummyLookAtPlayer() || mode == com.ultimatecpvp.bot.BotSettings.DummyMovement.STRAFE) {
            float[] angles = bot.getAim().calculateLookAngles(
                    bukkitBot.getEyeLocation(),
                    oppLoc.clone().add(0, 1.25, 0),
                    1.0,
                    70.0f
            );
            lookYaw = angles[0];
            lookPitch = angles[1];
            NmsActions.setLook(bot.getNmsPlayer(), lookYaw, lookPitch);
        }

        // Swim safely if knocked into water
        if (bukkitBot.isInWater() || botLoc.getBlock().isLiquid()) {
            bukkitBot.setSneaking(false);
            Vector vel = bukkitBot.getVelocity();
            if (vel.getY() < 0.15) {
                vel.setY(0.22);
                bukkitBot.setVelocity(vel);
            }
            NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 0.5f, true, false);
            return;
        }

        if (mode == com.ultimatecpvp.bot.BotSettings.DummyMovement.STAND_STILL) {
            bukkitBot.setSneaking(false);
            NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 0.0f, false, false);
            return;
        }

        if (mode == com.ultimatecpvp.bot.BotSettings.DummyMovement.STRAFE) {
            if (strafeTicks <= 0) {
                strafeTicks = 18 + random.nextInt(18);
                strafeDir = (strafeDir >= 0.0f) ? -1.0f : 1.0f;
            }
            strafeTicks--;
            double dist = bot.getPerception().getDistance();
            float forward = dist > 4.6 ? 0.65f : (dist < 2.6 ? -0.45f : 0.0f);
            applyWallSafeMovement(bot, botLoc, oppLoc, lookYaw, strafeDir * 0.85f, forward, false, false, false, true);
            return;
        }

        // WANDER or BUNNY_HOP: mindless roaming inside a 11-block leash around arenaCenter
        if (dummyPauseTicks > 0) {
            dummyPauseTicks--;
            bukkitBot.setSneaking(false);
            NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 0.0f, false, false);
            return;
        }

        Location anchor = bot.getArenaCenter() != null ? bot.getArenaCenter() : oppLoc;
        double dxAnchor = anchor.getX() - botLoc.getX();
        double dzAnchor = anchor.getZ() - botLoc.getZ();
        double distFromAnchorSq = dxAnchor * dxAnchor + dzAnchor * dzAnchor;

        if (dummyWanderTicks <= 0 || bot.getNmsPlayer().horizontalCollision || distFromAnchorSq > 121.0) {
            if (mode == com.ultimatecpvp.bot.BotSettings.DummyMovement.WANDER
                    && distFromAnchorSq <= 100.0 && !bot.getNmsPlayer().horizontalCollision
                    && random.nextDouble() < 0.22) {
                dummyPauseTicks = 10 + random.nextInt(16);
                dummyWanderTicks = 0;
                NmsActions.setMovement(bot.getNmsPlayer(), 0.0f, 0.0f, false, false);
                return;
            }
            if (distFromAnchorSq > 100.0) {
                float backYaw = (float) Math.toDegrees(Math.atan2(-dxAnchor, dzAnchor));
                dummyWanderYaw = backYaw + (random.nextFloat() * 70.0f - 35.0f);
            } else {
                dummyWanderYaw = random.nextFloat() * 360.0f - 180.0f;
            }
            dummyWanderTicks = 18 + random.nextInt(32);
        }
        dummyWanderTicks--;

        if (!settings.isDummyLookAtPlayer()) {
            lookYaw = stepAngle(botLoc.getYaw(), dummyWanderYaw, 35.0f);
            lookPitch = stepAngle(botLoc.getPitch(), 0.0f, 20.0f);
            NmsActions.setLook(bot.getNmsPlayer(), lookYaw, lookPitch);
        }

        double rad = Math.toRadians(dummyWanderYaw);
        double wx = -Math.sin(rad);
        double wz = Math.cos(rad);
        float[] local = computeLocalMovement(lookYaw, wx, wz);
        float speedScale = (mode == com.ultimatecpvp.bot.BotSettings.DummyMovement.BUNNY_HOP) ? 0.90f : 0.72f;

        boolean jump = false;
        if (mode == com.ultimatecpvp.bot.BotSettings.DummyMovement.BUNNY_HOP) {
            if (dummyJumpCooldown > 0) {
                dummyJumpCooldown--;
            } else if (bukkitBot.isOnGround()) {
                jump = true;
                dummyJumpCooldown = 12 + random.nextInt(13);
            }
        }

        applyWallSafeMovement(bot, botLoc, oppLoc, lookYaw,
                local[0] * speedScale, local[1] * speedScale,
                jump, mode == com.ultimatecpvp.bot.BotSettings.DummyMovement.BUNNY_HOP, false, true);
    }

    private static boolean hasSteppableLedge(World world, Location botLoc, double ux, double uz) {
        int by = botLoc.getBlockY();
        double bx = botLoc.getX();
        double bz = botLoc.getZ();
        for (double probe : LEDGE_PROBES) {
            Block feet = world.getBlockAt((int) Math.floor(bx + ux * probe), by, (int) Math.floor(bz + uz * probe));
            if ((feet.isSolid() || feet.isLiquid())
                    && !feet.getRelative(0, 1, 0).isSolid()
                    && !feet.getRelative(0, 2, 0).isSolid()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isHardWallBlocked(World world, Location botLoc, double ux, double uz, boolean ceilingBlocked) {
        double len = Math.hypot(ux, uz);
        if (len < 1e-4) return false;
        ux /= len;
        uz /= len;
        double px = -uz * 0.27;
        double pz = ux * 0.27;
        double bx = botLoc.getX();
        int by = botLoc.getBlockY();
        double bz = botLoc.getZ();

        for (double distProbe : WALL_DIST_PROBES) {
            for (double side : WALL_SIDE_OFFSETS) {
                Block feet = world.getBlockAt(
                        (int) Math.floor(bx + ux * distProbe + px * side),
                        by,
                        (int) Math.floor(bz + uz * distProbe + pz * side)
                );
                Block head = feet.getRelative(0, 1, 0);
                if (head.isSolid()) {
                    return true;
                }
                if (feet.isSolid() && (head.getRelative(0, 1, 0).isSolid() || ceilingBlocked)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static float stepAngle(float current, float target, float maxDelta) {
        float diff = ((target - current + 540.0f) % 360.0f) - 180.0f;
        if (diff > maxDelta) diff = maxDelta;
        if (diff < -maxDelta) diff = -maxDelta;
        return current + diff;
    }

    private static float clampPitch(float pitch) {
        return Math.max(-90.0f, Math.min(90.0f, pitch));
    }

    private void updateStrafeTimer(CpvpBot bot) {
        if (strafeTicks <= 0) {
            Tier tier = bot.getProfile().getTier();
            strafeTicks = (tier == Tier.COMPETITIVE || tier == Tier.EXPERT)
                    ? (8 + random.nextInt(12))
                    : (14 + random.nextInt(18));
            if (random.nextDouble() < bot.getProfile().getStrafeFrequency()) {
                strafeDir = random.nextBoolean() ? 1.0f : -1.0f;
            } else {
                strafeDir = 0.0f;
            }
        }
        strafeTicks--;
    }
}
