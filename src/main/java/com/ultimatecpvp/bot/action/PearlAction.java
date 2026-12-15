package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.brain.Perception;
import com.ultimatecpvp.bot.calc.PearlBallistics;
import com.ultimatecpvp.nms.NmsActions;
import net.minecraft.world.InteractionHand;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

public class PearlAction implements BotAction {
    private enum ThrowPhase {
        IDLE,
        AIM_HOLD,
        THROW,
        SWAP_BACK
    }

    private int nextPearlReadyTick = 0;
    private ThrowPhase phase = ThrowPhase.IDLE;
    private int ticksInPhase = 0;
    private float plannedYaw = 0.0f;
    private float plannedPitch = 0.0f;
    private int plannedCooldownTicks = 30;

    @Override
    public double evaluate(CpvpBot bot) {
        if (!bot.getSettings().isEnablePearls() || !bot.getProfile().isUsePearls()) {
            resetPhase(bot);
            return 0.0;
        }
        if (bot.findHotbarSlot(Material.ENDER_PEARL) < 0) {
            resetPhase(bot);
            return 0.0;
        }

        // Complete an in-progress multi-tick pull-aim-throw-swap sequence seamlessly
        if (phase != ThrowPhase.IDLE) {
            return 99.5;
        }

        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid()) return 0.0;

        if (bukkitBot.hasCooldown(Material.ENDER_PEARL)) {
            return 0.0;
        }

        int ageTicks = bot.getPerception().getAgeTicks();
        if (ageTicks < nextPearlReadyTick) {
            return 0.0;
        }

        double distance = bot.getPerception().getDistance();
        double oppAbove = opponent.getLocation().getY() - bukkitBot.getLocation().getY();
        double effHp = bukkitBot.getHealth() + bukkitBot.getAbsorptionAmount();
        Tier tier = bot.getProfile().getTier();
        boolean outOfTotems = bot.getPerception().isBotOutOfTotems();
        int ticksSinceLast = bot.getPerception().getTicksSinceLastPearl();

        // 1. Out-of-totems emergency survival escape pearl when low HP and pressured, or trapped in hole/water
        if (outOfTotems) {
            if (bukkitBot.getHealth() <= 10.5 && distance < 5.0) {
                return 96.0;
            }
            if ((bot.getPerception().isBotStuckOrSlow() || bot.getPerception().isDirectPathBlocked())
                    && (distance < 7.0 || oppAbove > 0.70 || bot.getPerception().isBotInHole())) {
                return 95.0;
            }
            return 0.0; // Never aggressive-pearl when out of totems
        }

        // 1b. Defensive reset cooldown after rapid/self pops: only escape if cornered hurt, hold offensive pearls
        if (bot.getPerception().isBotCautionResetActive()) {
            if (bukkitBot.getHealth() <= 13.5 && distance < 5.0) {
                return 94.0;
            }
            if (!bot.getPerception().isBotStuckOrSlow() || (distance <= 5.0 && oppAbove <= 0.90)) {
                return 0.0;
            }
        }

        // 2. Genuine stuck/trapped escape (water, cobwebs, sealed hole/crater, wall-locked below opponent)
        if ((bot.getPerception().isBotStuckOrSlow() || (bot.getPerception().isBotInHole() && oppAbove > 0.75 && bot.getPerception().isDirectPathBlocked()))
                && (distance > 1.5 || oppAbove > 0.70 || bot.getPerception().isDirectPathBlocked() || bot.getPerception().isBotInHole())) {
            if (tier.isHighSkill()) {
                return 98.5;
            }
            if (tier == Tier.INTERMEDIATE) {
                return 94.0;
            }
            return 85.0;
        }

        // 3. Smart directional pearl reaction when opponent pearls
        if (tier.isHighSkill() && bot.getPerception().isOpponentPearlReacted()) {
            Perception.PearlResponse decision = bot.getPerception().getPearlDecision();
            if (decision == Perception.PearlResponse.CHASE_DIRECTION && (tier == Tier.HACKER || effHp >= 10.0)) {
                return 94.0;
            }
            if (decision == Perception.PearlResponse.COUNTER_ESCAPE) {
                return 93.0;
            }
            if (decision == Perception.PearlResponse.IGNORE_SHORT) {
                bot.getPerception().clearOpponentPearlLanding();
            }
        }

        // Health safety gate: real CPVP players avoid spending 5 pearl damage + cooldown when weak
        boolean oppNoTotem = bot.getPerception().isOpponentNoTotemReacted();
        double minAggressiveEffHp = (tier == Tier.HACKER) ? 6.5 : (oppNoTotem ? 8.0 : 11.0);
        if (effHp < minAggressiveEffHp) {
            // Lower tiers panic-pearl away if low HP and enemy is right in their face
            if (!tier.isHighSkill() && bot.getPerception().isBotLowHealth() && distance < 4.0) {
                return 80.0;
            }
            return 0.0;
        }

        // 4. Flank pearl behind persistent crystal spammer at true mid-range (never spam point-blank pearls)
        if ((tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM)
                && bot.getPerception().isOpponentCrystalSpamming()
                && ticksSinceLast >= (tier == Tier.HACKER ? 22 : 50)
                && distance >= (tier == Tier.HACKER ? 4.4 : 5.2) && distance <= 14.0
                && Math.abs(oppAbove) < 2.2) {
            return 90.0;
        }

        // 5. Fumble punish pearl at true closing distance (avoid burning pearl at 4 blocks where sprint-crystal works)
        double fumbleMinDist = (tier == Tier.HACKER) ? 4.2 : (oppNoTotem ? 5.0 : 5.8);
        if ((tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM)
                && bot.getPerception().isOpponentFumbleReacted()
                && distance >= fumbleMinDist && distance <= 15.0) {
            return 93.0;
        }

        // 6. Realistic neutral gap-close pearl by tier (plus cooldown pacing against continuous spam)
        if (shouldTriggerGapClosePearl(tier, distance, bot.getPerception().isOpponentGainingDistance(),
                effHp, oppNoTotem || bot.getPerception().getOpponentRecentlyPoppedTicks() > 0, ticksSinceLast)) {
            if (tier == Tier.HACKER) return 93.5;
            if (tier == Tier.COMPETITIVE || tier == Tier.CUSTOM) return 92.0;
            if (tier == Tier.EXPERT) return 91.0;
            if (tier == Tier.ADVANCED) return 88.0;
            return 65.0;
        }

        return 0.0;
    }

    /**
     * Evaluates whether a real CPVP player of this tier would commit an offensive gap-close pearl
     * rather than sprinting/crystaling on foot.
     */
    public static boolean shouldTriggerGapClosePearl(Tier tier, double distance, boolean oppGainingDistance,
                                                     double botEffHp, boolean oppHotVulnerable, int ticksSinceLastPearl) {
        double minHp = (tier == Tier.HACKER) ? 6.5 : (oppHotVulnerable ? 8.0 : 11.0);
        if (botEffHp < minHp) {
            return false;
        }
        int casualMinGap = switch (tier) {
            case HACKER -> 20;
            case COMPETITIVE, CUSTOM -> 45;
            case EXPERT -> 52;
            case ADVANCED -> 62;
            default -> 75;
        };
        if (!oppHotVulnerable && ticksSinceLastPearl < casualMinGap) {
            return false;
        }
        return switch (tier) {
            case HACKER -> distance >= 5.2 || (distance >= 4.2 && (oppGainingDistance || oppHotVulnerable));
            case COMPETITIVE, CUSTOM -> distance >= 7.8 || (distance >= 5.8 && (oppGainingDistance || oppHotVulnerable));
            case EXPERT -> distance >= 8.8 || (distance >= 6.5 && (oppGainingDistance || oppHotVulnerable));
            case ADVANCED -> distance >= 10.2 || (distance >= 7.6 && oppGainingDistance);
            default -> distance >= 12.0;
        };
    }

    /**
     * Computes a realistic crystal-range spacing landing point (~2.2-2.7 blocks in front of the
     * opponent, or ~1.3 blocks when chasing a fleeing vulnerable opponent) instead of landing
     * directly on top of their hitbox.
     */
    public static double[] computeSpacingPearlLandingOffset(double botX, double botZ, double oppX, double oppZ,
                                                            double oppVelX, double oppVelZ, boolean tightChase) {
        double toOppX = oppX - botX;
        double toOppZ = oppZ - botZ;
        double horiz = Math.hypot(toOppX, toOppZ);
        if (horiz < 0.5) {
            return new double[]{oppX, oppZ};
        }
        double leadX = oppX + oppVelX * 3.0;
        double leadZ = oppZ + oppVelZ * 3.0;
        double dirX = toOppX / horiz;
        double dirZ = toOppZ / horiz;
        double stopShort = tightChase ? Math.min(1.4, horiz * 0.22) : Math.min(2.45, Math.max(1.5, horiz * 0.28));
        return new double[]{leadX - dirX * stopShort, leadZ - dirZ * stopShort};
    }

    @Override
    public boolean execute(CpvpBot bot) {
        int pearlSlot = bot.findHotbarSlot(Material.ENDER_PEARL);
        if (pearlSlot < 0) {
            resetPhase(bot);
            return false;
        }

        Player bukkitBot = bot.getBukkitPlayer();
        Player opponent = bot.getOpponent();
        if (bukkitBot == null || opponent == null || !opponent.isValid()) {
            resetPhase(bot);
            return false;
        }

        PlayerInventory inv = bukkitBot.getInventory();
        Tier tier = bot.getProfile().getTier();
        boolean isHighTier = tier.isHighSkill();

        // Hacker Tier: Blatant 0-tick silent-flick packet pearl (instant swap -> snap -> throw -> swap back!)
        if (tier == Tier.HACKER) {
            inv.setHeldItemSlot(pearlSlot);
            float[] solved = planPearlThrowAngles(bot, bukkitBot, opponent, tier, true);
            NmsActions.setLook(bot.getNmsPlayer(), solved[0], solved[1]);
            NmsActions.useItem(bot.getNmsPlayer(), InteractionHand.MAIN_HAND);
            bot.getPerception().markPearlThrown();
            nextPearlReadyTick = bot.getPerception().getAgeTicks() + 20;

            int readySlot = bot.findHotbarSlot(Material.END_CRYSTAL);
            if (readySlot < 0) readySlot = bot.findHotbarSlot(Material.NETHERITE_SWORD);
            if (readySlot < 0) readySlot = bot.findHotbarSlot(Material.DIAMOND_SWORD);
            if (readySlot >= 0) {
                inv.setHeldItemSlot(readySlot);
            }
            NmsActions.broadcastEquipment(bot.getNmsPlayer());
            resetPhase(bot);
            return false;
        }

        // Phase 0 -> Phase 1: Pull out pearl, solve trajectory, begin smooth flick aim
        if (phase == ThrowPhase.IDLE) {
            inv.setHeldItemSlot(pearlSlot);
            NmsActions.broadcastEquipment(bot.getNmsPlayer());

            float[] solved = planPearlThrowAngles(bot, bukkitBot, opponent, tier, isHighTier);
            this.plannedYaw = solved[0];
            this.plannedPitch = solved[1];

            Perception perception = bot.getPerception();
            boolean urgentReason = perception.isBotOutOfTotems()
                    || perception.isBotStuckOrSlow()
                    || perception.isBotInHole()
                    || perception.isOpponentFumbleReacted()
                    || perception.getPearlDecision() != Perception.PearlResponse.NONE;
            int minVanillaCd = isHighTier ? 22 : 36;
            int extraPacing = urgentReason ? 4 : (tier == Tier.COMPETITIVE ? 22 : 30);
            this.plannedCooldownTicks = minVanillaCd + extraPacing;

            perception.setActivePearlAim(plannedYaw, plannedPitch, 3);

            float deltaYaw = Math.abs(angleDiff(bukkitBot.getLocation().getYaw(), plannedYaw));
            // Small/front flicks throw on the very next tick (50ms swap-to-throw); wide turns take 1 extra aim tick
            if (deltaYaw > 55.0f) {
                this.phase = ThrowPhase.AIM_HOLD;
                this.ticksInPhase = 0;
            } else {
                this.phase = ThrowPhase.THROW;
                this.ticksInPhase = 0;
            }
            return true;
        }

        // Phase 1: Complete wide-angle flick aim before throwing (1 tick)
        if (phase == ThrowPhase.AIM_HOLD) {
            inv.setHeldItemSlot(pearlSlot);
            bot.getPerception().setActivePearlAim(plannedYaw, plannedPitch, 2);
            phase = ThrowPhase.THROW;
            ticksInPhase = 0;
            return true;
        }

        // Phase 2: Exact throw tick with realistic pearl rotation & hand animation
        if (phase == ThrowPhase.THROW) {
            inv.setHeldItemSlot(pearlSlot);
            NmsActions.setLook(bot.getNmsPlayer(), plannedYaw, plannedPitch);
            NmsActions.useItem(bot.getNmsPlayer(), InteractionHand.MAIN_HAND);

            bot.getPerception().markPearlThrown();
            nextPearlReadyTick = bot.getPerception().getAgeTicks() + plannedCooldownTicks;

            // Keep pearl held briefly for 1 recovery tick so players see natural post-throw swap
            bot.getPerception().setActivePearlAim(plannedYaw, plannedPitch, 1);
            phase = ThrowPhase.SWAP_BACK;
            ticksInPhase = 0;
            return true;
        }

        // Phase 3: Swap cleanly to crystal/sword and release head control back to combat tracking
        bot.getPerception().clearActivePearlAim();
        int readySlot = isHighTier ? bot.findHotbarSlot(Material.END_CRYSTAL) : -1;
        if (readySlot < 0) readySlot = bot.findHotbarSlot(Material.NETHERITE_SWORD);
        if (readySlot < 0) readySlot = bot.findHotbarSlot(Material.DIAMOND_SWORD);
        if (readySlot < 0) readySlot = bot.findHotbarSlot(Material.END_CRYSTAL);
        if (readySlot >= 0) {
            inv.setHeldItemSlot(readySlot);
        }
        NmsActions.broadcastEquipment(bot.getNmsPlayer());

        phase = ThrowPhase.IDLE;
        ticksInPhase = 0;
        return false;
    }

    private void resetPhase(CpvpBot bot) {
        if (phase != ThrowPhase.IDLE && bot != null && bot.getPerception() != null) {
            bot.getPerception().clearActivePearlAim();
        }
        phase = ThrowPhase.IDLE;
        ticksInPhase = 0;
    }

    private float[] planPearlThrowAngles(CpvpBot bot, Player bukkitBot, Player opponent, Tier tier, boolean isHighTier) {
        Location eyeLoc = bukkitBot.getEyeLocation();
        Location botLoc = bukkitBot.getLocation();
        Location oppLoc = opponent.getLocation();
        Perception perception = bot.getPerception();
        boolean outOfTotems = perception.isBotOutOfTotems();

        Perception.PearlResponse pearlResp = perception.getPearlDecision();
        boolean cautionEscape = perception.isBotCautionResetActive()
                && bukkitBot.getHealth() <= 13.5
                && perception.getDistance() < 5.0;
        boolean escapeMode = outOfTotems || cautionEscape
                || pearlResp == Perception.PearlResponse.COUNTER_ESCAPE
                || (!isHighTier && perception.isBotLowHealth() && perception.getDistance() < 4.0);

        Location target;
        boolean trappedCloseBelowOpp = (perception.isBotInHole() || perception.isDirectPathBlocked() || perception.isBotStuckOrSlow())
                && (oppLoc.getY() - botLoc.getY() >= 0.65 || perception.getDistance() < 5.0);

        if (escapeMode) {
            target = selectSurfaceEscapeTarget(botLoc, oppLoc, pearlResp == Perception.PearlResponse.COUNTER_ESCAPE);
            if (pearlResp == Perception.PearlResponse.COUNTER_ESCAPE) {
                perception.clearOpponentPearlLanding();
            }
        } else if (trappedCloseBelowOpp) {
            // Find natural open surface landing spot outside the hole/wall (avoids vertical -72° sky pearls)
            Location holeExit = selectHoleEscapeSurfaceTarget(botLoc, oppLoc);
            if (holeExit != null) {
                target = holeExit;
            } else {
                double[] offset = computeSpacingPearlLandingOffset(
                        botLoc.getX(), botLoc.getZ(), oppLoc.getX(), oppLoc.getZ(), 0.0, 0.0, false);
                target = new Location(botLoc.getWorld(), offset[0], oppLoc.getY() + 0.4, offset[1]);
            }
        } else if (isHighTier
                && pearlResp == Perception.PearlResponse.CHASE_DIRECTION
                && perception.getPredictedOpponentPearlLanding() != null) {
            target = perception.getSmartPearlFollowTarget(botLoc);
            perception.clearOpponentPearlLanding();
        } else if ((tier == Tier.COMPETITIVE || tier == Tier.EXPERT)
                && perception.isOpponentCrystalSpamming()
                && bukkitBot.getHealth() >= 11.0) {
            // Aim ~2.4 blocks behind/beside crystal spammer to break their angle
            Vector oppForward = oppLoc.getDirection().setY(0);
            if (oppForward.lengthSquared() < 0.01) {
                oppForward = oppLoc.toVector().subtract(botLoc.toVector()).setY(0);
            }
            if (oppForward.lengthSquared() >= 0.01) {
                oppForward.normalize();
                target = oppLoc.clone().subtract(oppForward.multiply(2.4)).add(0, 0.35, 0);
            } else {
                target = oppLoc.clone().add(0, 0.4, 0);
            }
        } else {
            // Standard spacing pearl: land ~2.3 blocks short of opponent in prime crystal range
            Vector oppVel = isHighTier ? opponent.getVelocity().clone().setY(0) : new Vector();
            boolean tightChase = perception.isOpponentNoTotemReacted() || perception.getOpponentRecentlyPoppedTicks() > 0;
            double[] spaced = computeSpacingPearlLandingOffset(
                    botLoc.getX(), botLoc.getZ(),
                    oppLoc.getX(), oppLoc.getZ(),
                    oppVel.getX(), oppVel.getZ(),
                    tightChase
            );
            target = new Location(botLoc.getWorld(), spaced[0], oppLoc.getY() + 0.35, spaced[1]);
        }

        // Apply slight human aim variation by tier (even Competitive isn't laser pixel-perfect every time)
        double pearlAccuracy = Math.min(0.985, Math.max(0.75, bot.getEffectiveAccuracy()));
        float[] angles = bot.getAim().calculateLookAngles(eyeLoc, target, pearlAccuracy, 180.0f);
        float yaw = angles[0];

        double dx = target.getX() - eyeLoc.getX();
        double dy = target.getY() - eyeLoc.getY();
        double dz = target.getZ() - eyeLoc.getZ();
        double horizDist = Math.sqrt(dx * dx + dz * dz);

        boolean preferHighArc = (perception.isBotInHole() || perception.isDirectPathBlocked() || dy > 2.2) && horizDist < 9.0;
        float solvedPitch = PearlBallistics.solvePitch(dx, dy, dz, preferHighArc);
        if (!Float.isNaN(solvedPitch) && !preferHighArc
                && !PearlBallistics.hasClearTrajectory(eyeLoc, yaw, solvedPitch, Math.min(horizDist, 14.0))) {
            float highArcPitch = PearlBallistics.solvePitch(dx, dy, dz, true);
            if (!Float.isNaN(highArcPitch) && PearlBallistics.hasClearTrajectory(eyeLoc, yaw, highArcPitch, Math.min(horizDist, 14.0))) {
                solvedPitch = highArcPitch;
            }
        }

        // If direct trajectory hits a wall/hole lip, search natural flanking/rim-clearing trajectories
        if (Float.isNaN(solvedPitch) || !PearlBallistics.hasClearTrajectory(eyeLoc, yaw, solvedPitch, Math.min(horizDist, 7.5))) {
            float[] smartEscape = findSmartUnstuckAngles(bot, eyeLoc, botLoc, oppLoc, target, yaw, escapeMode);
            if (smartEscape != null) {
                yaw = smartEscape[0];
                solvedPitch = smartEscape[1];
            }
        }

        float pitch;
        if (!Float.isNaN(solvedPitch)) {
            pitch = solvedPitch;
        } else {
            float arcBoost = (float) Math.min(26.0, 4.0 + (horizDist * 1.15));
            pitch = Math.max(-50.0f, angles[1] - arcBoost);
        }
        return new float[]{yaw, Math.max(-85.0f, Math.min(85.0f, pitch))};
    }

    private Location selectSurfaceEscapeTarget(Location botLoc, Location oppLoc, boolean angleSideways) {
        World world = botLoc.getWorld();
        Vector away = botLoc.toVector().subtract(oppLoc.toVector()).setY(0);
        if (away.lengthSquared() < 0.01) {
            away = new Vector(1, 0, 0);
        } else {
            away.normalize();
        }
        if (angleSideways) {
            Vector side = new Vector(-away.getZ(), 0, away.getX());
            away = away.multiply(0.7).add(side.multiply(0.7)).normalize();
        }
        Location fallback = botLoc.clone().add(away.clone().multiply(12.0)).add(0, 1.0, 0);
        if (world == null) return fallback;

        for (double distTry : new double[]{13.0, 10.5, 15.0}) {
            for (double deg : new double[]{0.0, 30.0, -30.0, 60.0, -60.0}) {
                double rad = Math.toRadians(deg);
                double rx = away.getX() * Math.cos(rad) - away.getZ() * Math.sin(rad);
                double rz = away.getX() * Math.sin(rad) + away.getZ() * Math.cos(rad);
                Location landed = findOpenSurfaceNear(world, botLoc.getX() + rx * distTry, botLoc.getZ() + rz * distTry,
                        (int) Math.max(botLoc.getBlockY(), oppLoc.getBlockY()) + 3, botLoc.getBlockY() - 3);
                if (landed != null) {
                    return landed;
                }
            }
        }
        return fallback;
    }

    private Location selectHoleEscapeSurfaceTarget(Location botLoc, Location oppLoc) {
        World world = botLoc.getWorld();
        if (world == null) return null;
        Location eyeLoc = botLoc.clone().add(0, 1.62, 0);

        Vector toOpp = oppLoc.toVector().subtract(botLoc.toVector()).setY(0);
        if (toOpp.lengthSquared() < 0.01) {
            toOpp = new Vector(1, 0, 0);
        } else {
            toOpp.normalize();
        }

        int scanMaxY = Math.max(botLoc.getBlockY(), oppLoc.getBlockY()) + 3;
        int scanMinY = botLoc.getBlockY() - 2;
        double[] radii = {7.0, 9.5, 5.2};
        double[] anglesDeg = {35.0, -35.0, 70.0, -70.0, 110.0, -110.0, 0.0, 150.0, -150.0};

        for (double r : radii) {
            for (double deg : anglesDeg) {
                double rad = Math.toRadians(deg);
                double rx = toOpp.getX() * Math.cos(rad) - toOpp.getZ() * Math.sin(rad);
                double rz = toOpp.getX() * Math.sin(rad) + toOpp.getZ() * Math.cos(rad);
                Location cand = findOpenSurfaceNear(world, botLoc.getX() + rx * r, botLoc.getZ() + rz * r, scanMaxY, scanMinY);
                if (cand == null) continue;

                double cdx = cand.getX() - eyeLoc.getX();
                double cdy = cand.getY() - eyeLoc.getY();
                double cdz = cand.getZ() - eyeLoc.getZ();
                double chDist = Math.hypot(cdx, cdz);
                float[] look = new float[]{
                        (float) Math.toDegrees(Math.atan2(-cdx, cdz)), 0.0f
                };
                for (boolean highArc : new boolean[]{false, true}) {
                    float pitch = PearlBallistics.solvePitch(cdx, cdy, cdz, highArc);
                    if (!Float.isNaN(pitch) && pitch >= -52.0f
                            && PearlBallistics.hasClearTrajectory(eyeLoc, look[0], pitch, Math.min(chDist, 10.0))) {
                        return cand;
                    }
                }
            }
        }
        return null;
    }

    private static Location findOpenSurfaceNear(World world, double x, double z, int maxY, int minY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        for (int y = maxY; y >= minY; y--) {
            Block floor = world.getBlockAt(bx, y - 1, bz);
            Block feet = world.getBlockAt(bx, y, bz);
            Block head = world.getBlockAt(bx, y + 1, bz);
            if (floor.isSolid() && !floor.isLiquid()
                    && feet.isPassable() && !feet.isLiquid()
                    && head.isPassable() && !head.isLiquid()) {
                return new Location(world, bx + 0.5, y + 0.35, bz + 0.5);
            }
        }
        return null;
    }

    private float[] findSmartUnstuckAngles(CpvpBot bot, Location eyeLoc, Location botLoc,
                                           Location oppLoc, Location primaryTarget, float baseYaw, boolean escapeMode) {
        Vector toTarget = primaryTarget.toVector().subtract(botLoc.toVector()).setY(0);
        if (toTarget.lengthSquared() < 0.04) {
            toTarget = new Vector(1, 0, 0);
        } else {
            toTarget.normalize();
        }

        double[] angleOffsetsDeg = escapeMode
                ? new double[]{25.0, -25.0, 55.0, -55.0, 90.0, -90.0}
                : new double[]{32.0, -32.0, 62.0, -62.0, 95.0, -95.0, 130.0, -130.0};
        double[] radii = {5.5, 8.5};
        for (double deg : angleOffsetsDeg) {
            double rad = Math.toRadians(deg);
            double rx = toTarget.getX() * Math.cos(rad) - toTarget.getZ() * Math.sin(rad);
            double rz = toTarget.getX() * Math.sin(rad) + toTarget.getZ() * Math.cos(rad);

            for (double r : radii) {
                Location anchor = escapeMode ? primaryTarget : oppLoc;
                Location candidate = anchor.clone().add(rx * r * 0.55, 0.5, rz * r * 0.55);
                double cdx = candidate.getX() - eyeLoc.getX();
                double cdy = candidate.getY() - eyeLoc.getY();
                double cdz = candidate.getZ() - eyeLoc.getZ();
                double chDist = Math.sqrt(cdx * cdx + cdz * cdz);
                if (chDist < 3.0) continue;

                float[] candAngles = bot.getAim().calculateLookAngles(eyeLoc, candidate, 1.0, 180.0f);
                float candYaw = candAngles[0];
                for (boolean highArc : new boolean[]{false, true}) {
                    float candPitch = PearlBallistics.solvePitch(cdx, cdy, cdz, highArc);
                    if (!Float.isNaN(candPitch) && candPitch >= -54.0f
                            && PearlBallistics.hasClearTrajectory(eyeLoc, candYaw, candPitch, Math.min(chDist, 10.0))) {
                        return new float[]{candYaw, candPitch};
                    }
                }
            }
        }

        // Only if genuinely enclosed on all sides (1x1 deep hole), test realistic rim-clearing angles (-28°..-58°)
        float[] rimPitches = {-28.0f, -38.0f, -48.0f, -58.0f};
        float[] yawSweeps = {0.0f, 40.0f, -40.0f, 80.0f, -80.0f, 130.0f, -130.0f, 180.0f};
        for (float pitchCandidate : rimPitches) {
            for (float yawDelta : yawSweeps) {
                float testYaw = baseYaw + yawDelta;
                if (PearlBallistics.hasClearTrajectory(eyeLoc, testYaw, pitchCandidate, 4.2)) {
                    return new float[]{testYaw, pitchCandidate};
                }
            }
        }
        return null;
    }

    private static float angleDiff(float a, float b) {
        return ((b - a + 540.0f) % 360.0f) - 180.0f;
    }
}
