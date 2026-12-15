package com.ultimatecpvp.bot.calc;

import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

public final class DamageCalc {
    public static final double CRYSTAL_RADIUS = 12.0;
    public static final double ANCHOR_RADIUS = 10.0;

    public static final class DamageResult {
        public static final DamageResult ZERO = new DamageResult(0.0, 0.0);
        public final double rawDamage;
        public final double finalDamage;

        public DamageResult(double rawDamage, double finalDamage) {
            this.rawDamage = rawDamage;
            this.finalDamage = finalDamage;
        }
    }

    /**
     * Precomputed immutable per-tick entity defensive snapshot to avoid rescanning armor,
     * enchantments, potion effects, and bounding boxes hundreds of times per tick.
     */
    public static final class DamageProfile {
        public final double defense;
        public final double toughnessDivisor;
        public final double enchantFactor;
        public final double resistanceFactor;
        public final double diffMultiplier;
        public final double minX, maxX, minY, maxY, minZ, maxZ, midX, midY, midZ;

        public DamageProfile(double defense, double toughness, int blastProtEpf,
                             double resistanceFactor, double diffMultiplier,
                             double minX, double maxX, double minY, double maxY, double minZ, double maxZ) {
            this.defense = defense;
            this.toughnessDivisor = 2.0 + toughness / 4.0;
            this.enchantFactor = 1.0 - (Math.min(20.0, blastProtEpf) * 0.04);
            this.resistanceFactor = resistanceFactor;
            this.diffMultiplier = diffMultiplier;
            this.minX = minX; this.maxX = maxX;
            this.minY = minY; this.maxY = maxY;
            this.minZ = minZ; this.maxZ = maxZ;
            this.midX = (minX + maxX) * 0.5;
            this.midY = (minY + maxY) * 0.5;
            this.midZ = (minZ + maxZ) * 0.5;
        }

        public static DamageProfile capture(LivingEntity entity) {
            double defense = getArmorDefense(entity);
            double toughness = getArmorToughness(entity);
            int epf = getBlastProtectionEpf(entity);
            double resFactor = 1.0;
            if (entity.hasPotionEffect(PotionEffectType.RESISTANCE)) {
                var effect = entity.getPotionEffect(PotionEffectType.RESISTANCE);
                if (effect != null) {
                    resFactor = Math.max(0.0, 1.0 - ((effect.getAmplifier() + 1) * 0.20));
                }
            }
            World world = entity.getWorld();
            double diffMult = (world != null && world.getDifficulty() == Difficulty.HARD) ? 1.5 : 1.0;
            BoundingBox box = entity.getBoundingBox();
            return new DamageProfile(defense, toughness, epf, resFactor, diffMult,
                    box.getMinX(), box.getMaxX(), box.getMinY(), box.getMaxY(), box.getMinZ(), box.getMaxZ());
        }

        public double applyReductions(double rawDamage) {
            double effDefense = Math.max(defense * 0.2, defense - (rawDamage / toughnessDivisor));
            if (effDefense > 20.0) effDefense = 20.0;
            else if (effDefense < 0.0) effDefense = 0.0;
            double dmg = rawDamage * (1.0 - effDefense / 25.0) * enchantFactor * resistanceFactor;
            return dmg > 0.0 ? dmg : 0.0;
        }
    }

    private DamageCalc() {}

    /**
     * Fast upper-bound damage estimate assuming full exposure (1.0) — lets callers skip
     * expensive raytracing on out-of-range or low-damage blocks.
     */
    public static double estimateMaxPossibleDamage(double dist, double maxRadius, DamageProfile profile) {
        if (profile == null || dist > maxRadius) return 0.0;
        double impact = 1.0 - (dist / maxRadius);
        double rawMax = Math.floor((impact * impact + impact) * 42.0 + 1.0) * profile.diffMultiplier;
        return profile.applyReductions(rawMax);
    }

    /**
     * Computes both raw and post-reduction explosion damage in a single zero-allocation exposure pass.
     */
    public static DamageResult calculateDamageFast(World world, Location explosionLoc, double dist,
                                                   DamageProfile profile, double maxRadius) {
        if (world == null || explosionLoc == null || profile == null || dist > maxRadius) {
            return DamageResult.ZERO;
        }
        double exposure = calculateExposureFast(world, explosionLoc, profile);
        if (exposure <= 0.0) return DamageResult.ZERO;
        double impact = (1.0 - (dist / maxRadius)) * exposure;
        double rawDamage = Math.floor((impact * impact + impact) * 42.0 + 1.0) * profile.diffMultiplier;
        return new DamageResult(rawDamage, profile.applyReductions(rawDamage));
    }

    private static double calculateExposureFast(World world, Location explosionLoc, DamageProfile p) {
        double ex = explosionLoc.getX(), ey = explosionLoc.getY(), ez = explosionLoc.getZ();
        Vector scratchDir = new Vector();
        int hits = 0;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.minX, p.minY, p.minZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.minX, p.minY, p.maxZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.minX, p.maxY, p.minZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.minX, p.maxY, p.maxZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.maxX, p.minY, p.minZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.maxX, p.minY, p.maxZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.maxX, p.maxY, p.minZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.maxX, p.maxY, p.maxZ, scratchDir)) hits++;
        if (rayVisible(world, explosionLoc, ex, ey, ez, p.midX, p.midY, p.midZ, scratchDir)) hits++;
        return hits / 9.0;
    }

    private static boolean rayVisible(World world, Location origin, double ex, double ey, double ez,
                                      double tx, double ty, double tz, Vector scratchDir) {
        double dx = tx - ex, dy = ty - ey, dz = tz - ez;
        double lenSq = dx * dx + dy * dy + dz * dz;
        if (lenSq < 1e-6) return true;
        double len = Math.sqrt(lenSq);
        scratchDir.setX(dx / len).setY(dy / len).setZ(dz / len);
        RayTraceResult result = world.rayTraceBlocks(origin, scratchDir, len);
        if (result == null || result.getHitBlock() == null) return true;
        return !result.getHitBlock().getType().isOccluding();
    }

    public static double calculateCrystalDamage(Location explosionLoc, LivingEntity target) {
        return calculateExplosionDamage(explosionLoc, target, CRYSTAL_RADIUS);
    }

    public static double calculateAnchorDamage(Location explosionLoc, LivingEntity target) {
        return calculateExplosionDamage(explosionLoc, target, ANCHOR_RADIUS);
    }

    public static double calculateRawCrystalDamage(Location explosionLoc, LivingEntity target) {
        return calculateRawExplosionDamage(explosionLoc, target, CRYSTAL_RADIUS);
    }

    public static double calculateRawAnchorDamage(Location explosionLoc, LivingEntity target) {
        return calculateRawExplosionDamage(explosionLoc, target, ANCHOR_RADIUS);
    }

    /**
     * Pre-armor raw explosion damage matching vanilla {@code LivingEntity.hurtServer}'s {@code amount}
     * parameter (stored in {@code lastHurt} for immunity-frame comparisons).
     */
    public static double calculateRawExplosionDamage(Location explosionLoc, LivingEntity target, double maxRadius) {
        if (explosionLoc == null || target == null || target.isDead()) return 0.0;
        Location targetLoc = target.getLocation();
        double dist = explosionLoc.distance(targetLoc);
        if (dist > maxRadius) return 0.0;
        double exposure = calculateExposure(explosionLoc, target);
        if (exposure <= 0.0) return 0.0;
        double impact = (1.0 - (dist / maxRadius)) * exposure;
        double rawDamage = Math.floor((impact * impact + impact) * 42.0 + 1.0);
        World world = target.getWorld();
        if (world != null && world.getDifficulty() == Difficulty.HARD) {
            rawDamage *= 1.5;
        }
        return rawDamage;
    }

    public static double calculateExplosionDamage(Location explosionLoc, LivingEntity target, double maxRadius) {
        if (explosionLoc == null || target == null || target.isDead()) return 0.0;

        Location targetLoc = target.getLocation();
        double dist = explosionLoc.distance(targetLoc);
        if (dist > maxRadius) return 0.0;

        double exposure = calculateExposure(explosionLoc, target);
        if (exposure <= 0.0) return 0.0;

        double impact = (1.0 - (dist / maxRadius)) * exposure;
        double rawDamage = Math.floor((impact * impact + impact) * 42.0 + 1.0);

        // Difficulty scaling (Paper default is Hard for competitive CPvP = 1.5x)
        World world = target.getWorld();
        if (world != null && world.getDifficulty() == Difficulty.HARD) {
            rawDamage *= 1.5;
        }

        // Armor reductions
        double defense = getArmorDefense(target);
        double toughness = getArmorToughness(target);
        int blastProtEpf = getBlastProtectionEpf(target);

        double effDefense = Math.max(defense * 0.2, defense - (rawDamage / (2.0 + toughness / 4.0)));
        effDefense = Math.min(20.0, Math.max(0.0, effDefense));
        double damageAfterArmor = rawDamage * (1.0 - effDefense / 25.0);

        // Enchantment reduction (up to 80%)
        double epf = Math.min(20.0, blastProtEpf);
        double damageAfterEnchants = damageAfterArmor * (1.0 - (epf * 0.04));

        // Resistance potion effect
        if (target.hasPotionEffect(PotionEffectType.RESISTANCE)) {
            var effect = target.getPotionEffect(PotionEffectType.RESISTANCE);
            if (effect != null) {
                int amp = effect.getAmplifier() + 1;
                damageAfterEnchants *= Math.max(0.0, 1.0 - (amp * 0.20));
            }
        }

        return Math.max(0.0, damageAfterEnchants);
    }

    public static double calculateExposure(Location explosionLoc, LivingEntity target) {
        World world = explosionLoc.getWorld();
        if (world == null || target == null) return 0.0;

        BoundingBox box = target.getBoundingBox();
        Vector expVec = explosionLoc.toVector();

        int rayCount = 0;
        int hitCount = 0;

        // Sample 8 corners + center (9 points is 3x faster than 27 points and produces ~98% identical results)
        double minX = box.getMinX(), maxX = box.getMaxX();
        double minY = box.getMinY(), maxY = box.getMaxY();
        double minZ = box.getMinZ(), maxZ = box.getMaxZ();
        double midX = (minX + maxX) * 0.5, midY = (minY + maxY) * 0.5, midZ = (minZ + maxZ) * 0.5;

        Vector[] points = new Vector[]{
                new Vector(minX, minY, minZ),
                new Vector(minX, minY, maxZ),
                new Vector(minX, maxY, minZ),
                new Vector(minX, maxY, maxZ),
                new Vector(maxX, minY, minZ),
                new Vector(maxX, minY, maxZ),
                new Vector(maxX, maxY, minZ),
                new Vector(maxX, maxY, maxZ),
                new Vector(midX, midY, midZ)
        };

        for (Vector targetPoint : points) {
            rayCount++;
            Vector dir = targetPoint.clone().subtract(expVec);
            double length = dir.length();
            if (length < 0.001) {
                hitCount++;
                continue;
            }
            dir.normalize();

            RayTraceResult result = world.rayTraceBlocks(explosionLoc, dir, length);
            if (result == null || result.getHitBlock() == null) {
                hitCount++;
            } else {
                Block hit = result.getHitBlock();
                if (!hit.getType().isOccluding()) {
                    hitCount++;
                }
            }
        }

        return rayCount > 0 ? (double) hitCount / rayCount : 0.0;
    }

    public static double getArmorDefense(LivingEntity entity) {
        if (entity.getEquipment() == null) return 0.0;
        double defense = 0.0;
        for (ItemStack armor : entity.getEquipment().getArmorContents()) {
            if (armor == null) continue;
            Material type = armor.getType();
            if (type.name().endsWith("_HELMET")) {
                if (type == Material.NETHERITE_HELMET || type == Material.DIAMOND_HELMET) defense += 3.0;
                else if (type == Material.IRON_HELMET) defense += 2.0;
                else defense += 1.0;
            } else if (type.name().endsWith("_CHESTPLATE")) {
                if (type == Material.NETHERITE_CHESTPLATE || type == Material.DIAMOND_CHESTPLATE) defense += 8.0;
                else if (type == Material.IRON_CHESTPLATE) defense += 6.0;
                else defense += 3.0;
            } else if (type.name().endsWith("_LEGGINGS")) {
                if (type == Material.NETHERITE_LEGGINGS || type == Material.DIAMOND_LEGGINGS) defense += 6.0;
                else if (type == Material.IRON_LEGGINGS) defense += 5.0;
                else defense += 2.0;
            } else if (type.name().endsWith("_BOOTS")) {
                if (type == Material.NETHERITE_BOOTS || type == Material.DIAMOND_BOOTS) defense += 3.0;
                else if (type == Material.IRON_BOOTS) defense += 2.0;
                else defense += 1.0;
            }
        }
        return defense;
    }

    public static double getArmorToughness(LivingEntity entity) {
        if (entity.getEquipment() == null) return 0.0;
        double toughness = 0.0;
        for (ItemStack armor : entity.getEquipment().getArmorContents()) {
            if (armor == null) continue;
            Material type = armor.getType();
            if (type.name().startsWith("NETHERITE_")) {
                toughness += 3.0;
            } else if (type.name().startsWith("DIAMOND_")) {
                toughness += 2.0;
            }
        }
        return toughness;
    }

    public static int getBlastProtectionEpf(LivingEntity entity) {
        if (entity.getEquipment() == null) return 0;
        int epf = 0;
        for (ItemStack armor : entity.getEquipment().getArmorContents()) {
            if (armor == null || !armor.hasItemMeta()) continue;
            int blastLevel = armor.getEnchantmentLevel(Enchantment.BLAST_PROTECTION);
            int protLevel = armor.getEnchantmentLevel(Enchantment.PROTECTION);
            epf += (blastLevel * 2) + protLevel;
        }
        return Math.min(20, epf);
    }
}
