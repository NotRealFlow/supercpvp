package com.ultimatecpvp.bot.calc;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class PlacementFinder {
    public static final double MAX_REACH = 4.5;

    public static class Candidate {
        private final Block baseBlock;
        private final Location crystalLoc;
        private final boolean needsObsidian;
        private final EnderCrystal existingCrystal;
        private final double targetDamage;
        private final double selfDamage;
        private final double rawSelfDamage;
        private final double score;

        public Candidate(Block baseBlock, Location crystalLoc, boolean needsObsidian,
                         EnderCrystal existingCrystal, double targetDamage, double selfDamage, double score) {
            this(baseBlock, crystalLoc, needsObsidian, existingCrystal, targetDamage, selfDamage, selfDamage, score);
        }

        public Candidate(Block baseBlock, Location crystalLoc, boolean needsObsidian,
                         EnderCrystal existingCrystal, double targetDamage, double selfDamage,
                         double rawSelfDamage, double score) {
            this.baseBlock = baseBlock;
            this.crystalLoc = crystalLoc;
            this.needsObsidian = needsObsidian;
            this.existingCrystal = existingCrystal;
            this.targetDamage = targetDamage;
            this.selfDamage = selfDamage;
            this.rawSelfDamage = rawSelfDamage;
            this.score = score;
        }

        public Block getBaseBlock() { return baseBlock; }
        public Location getCrystalLoc() { return crystalLoc; }
        public boolean isNeedsObsidian() { return needsObsidian; }
        public EnderCrystal getExistingCrystal() { return existingCrystal; }
        public double getTargetDamage() { return targetDamage; }
        public double getSelfDamage() { return selfDamage; }
        public double getRawSelfDamage() { return rawSelfDamage; }
        public double getScore() { return score; }
    }

    private PlacementFinder() {}

    public static List<Candidate> findCrystalPlacements(LivingEntity bot, LivingEntity target, double selfWeight, boolean allowSuicide) {
        return findCrystalPlacements(bot, target, null, selfWeight, allowSuicide, MAX_REACH);
    }

    public static List<Candidate> findCrystalPlacements(LivingEntity bot, LivingEntity target, Location predictedTargetLoc, double selfWeight, boolean allowSuicide) {
        return findCrystalPlacements(bot, target, predictedTargetLoc, selfWeight, allowSuicide, MAX_REACH);
    }

    public static List<Candidate> findCrystalPlacements(LivingEntity bot, LivingEntity target, Location predictedTargetLoc, double selfWeight, boolean allowSuicide, double maxReach) {
        List<Candidate> candidates = new ArrayList<>(16);
        if (bot == null || target == null || !target.isValid()) return candidates;

        Location botEye = bot.getEyeLocation();
        Location botLoc = bot.getLocation();
        Location targetLoc = target.getLocation();
        World world = bot.getWorld();
        if (world == null) return candidates;

        double eyeX = botEye.getX(), eyeY = botEye.getY(), eyeZ = botEye.getZ();
        double botX = botLoc.getX(), botY = botLoc.getY(), botZ = botLoc.getZ();
        double tarX = targetLoc.getX(), tarY = targetLoc.getY(), tarZ = targetLoc.getZ();
        double maxReachSq = maxReach * maxReach;
        double botHealth = bot.getHealth();
        boolean hasPredicted = predictedTargetLoc != null && predictedTargetLoc.getWorld() == world;
        double predX = hasPredicted ? predictedTargetLoc.getX() : 0.0;
        double predY = hasPredicted ? predictedTargetLoc.getY() : 0.0;
        double predZ = hasPredicted ? predictedTargetLoc.getZ() : 0.0;

        int targetX = targetLoc.getBlockX();
        int targetY = targetLoc.getBlockY();
        int targetZ = targetLoc.getBlockZ();

        int searchRadius = maxReach > 4.6 ? 5 : 4;

        // Hoist ONE spatial entity query across the entire search volume (eliminates 100-150 spatial chunk lookups/tick!)
        BoundingBox scanBounds = new BoundingBox(
                targetX - searchRadius - 1.0, targetY - 3.0, targetZ - searchRadius - 1.0,
                targetX + searchRadius + 2.0, targetY + 6.0, targetZ + searchRadius + 2.0
        );
        List<EnderCrystal> nearbyCrystals = new ArrayList<>(8);
        List<BoundingBox> nearbyLivingBoxes = new ArrayList<>(8);
        for (Entity entity : world.getNearbyEntities(scanBounds)) {
            if (!entity.isValid()) continue;
            if (entity instanceof EnderCrystal ec) {
                nearbyCrystals.add(ec);
            } else if (entity instanceof LivingEntity) {
                nearbyLivingBoxes.add(entity.getBoundingBox());
            }
        }

        // Hoist armor, enchantment, resistance & AABB snapshots ONCE for target and bot
        DamageCalc.DamageProfile targetProfile = DamageCalc.DamageProfile.capture(target);
        DamageCalc.DamageProfile botProfile = DamageCalc.DamageProfile.capture(bot);

        for (int dx = -searchRadius; dx <= searchRadius; dx++) {
            int px = targetX + dx;
            double cx = px + 0.5;
            double edx = cx - eyeX;
            double edxSq = edx * edx;
            if (edxSq > maxReachSq) continue;

            for (int dz = -searchRadius; dz <= searchRadius; dz++) {
                int pz = targetZ + dz;
                double cz = pz + 0.5;
                double edz = cz - eyeZ;
                double horizEyeSq = edxSq + edz * edz;
                if (horizEyeSq > maxReachSq) continue;

                for (int dy = -2; dy <= 2; dy++) {
                    int py = targetY + dy;
                    double cy = py + 1.0;
                    double edy = cy - eyeY;
                    if (horizEyeSq + edy * edy > maxReachSq) continue;

                    // Optimistic upper-bound damage prune BEFORE touching chunks or raytracing!
                    double tdx = cx - tarX, tdy = cy - tarY, tdz = cz - tarZ;
                    double targetDistSq = tdx * tdx + tdy * tdy + tdz * tdz;
                    if (targetDistSq > 144.0) continue;
                    double targetDist = Math.sqrt(targetDistSq);
                    if (DamageCalc.estimateMaxPossibleDamage(targetDist, DamageCalc.CRYSTAL_RADIUS, targetProfile) < 3.4) {
                        continue;
                    }

                    Block block = world.getBlockAt(px, py, pz);
                    Material mat = block.getType();

                    boolean isObsidian = (mat == Material.OBSIDIAN || mat == Material.BEDROCK);
                    boolean canPlaceObsidian = !isObsidian && block.isPassable() && !block.isLiquid()
                            && world.getBlockAt(px, py - 1, pz).isSolid();

                    if (!isObsidian && !canPlaceObsidian) continue;

                    Block spaceAbove = world.getBlockAt(px, py + 1, pz);
                    if (!spaceAbove.isPassable() || spaceAbove.isLiquid()) continue;

                    double cMinX = cx - 0.9, cMaxX = cx + 0.9;
                    double cMinY = cy, cMaxY = cy + 2.0;
                    double cMinZ = cz - 0.9, cMaxZ = cz + 0.9;

                    boolean entityBlocked = false;
                    for (int i = 0; i < nearbyLivingBoxes.size(); i++) {
                        BoundingBox b = nearbyLivingBoxes.get(i);
                        if (b.getMaxX() > cMinX && b.getMinX() < cMaxX
                                && b.getMaxY() > cMinY && b.getMinY() < cMaxY
                                && b.getMaxZ() > cMinZ && b.getMinZ() < cMaxZ) {
                            entityBlocked = true;
                            break;
                        }
                    }
                    if (entityBlocked) continue;

                    EnderCrystal existingCrystal = null;
                    for (int i = 0; i < nearbyCrystals.size(); i++) {
                        EnderCrystal ec = nearbyCrystals.get(i);
                        BoundingBox b = ec.getBoundingBox();
                        if (b.getMaxX() > cMinX && b.getMinX() < cMaxX
                                && b.getMaxY() > cMinY && b.getMinY() < cMaxY
                                && b.getMaxZ() > cMinZ && b.getMinZ() < cMaxZ) {
                            existingCrystal = ec;
                            break;
                        }
                    }

                    Location crystalLoc = new Location(world, cx, cy, cz);
                    DamageCalc.DamageResult targetRes = DamageCalc.calculateDamageFast(world, crystalLoc, targetDist, targetProfile, DamageCalc.CRYSTAL_RADIUS);
                    double targetDmg = targetRes.finalDamage;
                    if (targetDmg < 3.4) continue;

                    double bdx = cx - botX, bdy = cy - botY, bdz = cz - botZ;
                    double botDist = Math.sqrt(bdx * bdx + bdy * bdy + bdz * bdz);
                    DamageCalc.DamageResult selfRes = DamageCalc.calculateDamageFast(world, crystalLoc, botDist, botProfile, DamageCalc.CRYSTAL_RADIUS);
                    double selfDmg = selfRes.finalDamage;

                    if (!allowSuicide && selfDmg >= botHealth) {
                        continue;
                    }

                    double leadDist = hasPredicted
                            ? Math.sqrt((cx - predX) * (cx - predX) + (cy - predY) * (cy - predY) + (cz - predZ) * (cz - predZ))
                            : -1.0;

                    double score = scoreCandidate(
                            targetDmg, selfDmg, selfWeight,
                            canPlaceObsidian, existingCrystal != null,
                            tarY, botY, cy,
                            botDist, leadDist
                    );

                    candidates.add(new Candidate(block, crystalLoc, canPlaceObsidian, existingCrystal,
                            targetDmg, selfDmg, selfRes.rawDamage, score));
                }
            }
        }

        candidates.sort(Comparator.comparingDouble(Candidate::getScore).reversed());
        return candidates;
    }

    /**
     * Scores a crystal candidate using real CPVP explosion geometry:
     * favors enemy foot exposure, waist-high obsidian self-occlusion, safe spacing,
     * and non-linear aversion to heavy self-damage that could pop the bot's own totem.
     */
    public static double scoreCandidate(double targetDmg, double selfDmg, double selfWeight,
                                        boolean needsObsidian, boolean hasExistingCrystal,
                                        double targetY, double botY, double crystalY,
                                        double botDistToCrystal, double leadDist) {
        double score = targetDmg - (selfDmg * selfWeight);

        // Strong non-linear penalty on self-damage above 6.0 HP to stop self-pop trades
        if (selfDmg > 6.0) {
            score -= Math.pow(selfDmg - 6.0, 1.35) * 0.65;
        }

        // Low-ground / feet-occlusion bonus: obsidian placed at or above bot's feet shields lower rays
        if (crystalY >= botY + 0.85 && selfDmg <= 4.0 && targetDmg >= 6.0) {
            score += 3.2;
        }

        // Penalize dangerous point-blank foot crystals right next to the bot
        if (crystalY <= botY + 0.45 && botDistToCrystal < 2.2) {
            score -= 4.5;
        }

        // Prefer already placed obsidian slightly over placing new obsidian (faster crystal cadence)
        if (!needsObsidian && !hasExistingCrystal && targetDmg >= 5.0) {
            score += 1.4;
        }

        // Slight preference for opponent foot/leg-level crystals (higher vertical knockup + easier double crystal)
        if (crystalY <= targetY + 0.5 && targetDmg >= 6.0) {
            score += 2.2;
        }

        // Predictive lead bonus when opponent is moving
        if (leadDist >= 0.0 && leadDist <= 2.6) {
            score += Math.max(0.0, 2.0 - leadDist * 0.7);
        }

        if (hasExistingCrystal) {
            score += 5.0;
        }
        return score;
    }
}
