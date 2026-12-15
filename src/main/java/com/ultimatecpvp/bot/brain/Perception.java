package com.ultimatecpvp.bot.brain;

import com.ultimatecpvp.bot.CpvpBot;
import com.ultimatecpvp.bot.Tier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public class Perception {
    private static final int[][] CARDINAL_DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final double[] PATH_STEPS = {0.42, 0.78, 1.18, 1.65};
    private static final double[] PATH_SIDES = {0.0, -1.0, 1.0};
    private static final double[] CRATER_PROBES = {0.55, 1.05};

    public enum CombatPosture {
        BALANCED,
        AGGRESSIVE_PUNISH,
        ANTI_CRYSTAL_EVADE,
        ANCHOR_COUNTER,
        CAUTION_RESET,
        CONSERVATIVE_OUT_OF_TOTEMS
    }

    public enum PearlResponse {
        NONE,
        IGNORE_SHORT,
        TRACK_ONLY,
        HOLD_AND_HEAL,
        COUNTER_ESCAPE,
        CHASE_DIRECTION
    }

    private final Player botPlayer;
    private final Player opponent;
    private final StuckDetector stuckDetector = new StuckDetector();

    private int ageTicks = 0;
    private double prevDistance = 0.0;
    private double distance;
    private boolean opponentGainingDistance;
    private boolean opponentInHole;
    private boolean opponentShieldUp;
    private boolean opponentLowHealth;
    private boolean opponentHasNoTotem;
    private boolean opponentEating;
    private boolean opponentLookingAway;
    private boolean opponentInAir;
    private boolean opponentFumbling;

    // Human-like stimulus reaction latency counters
    private int shieldSeenTicks = 0;
    private int shieldReactionThreshold = 1;
    private int fumbleSeenTicks = 0;
    private int fumbleReactionThreshold = 1;
    private int noTotemSeenTicks = 0;
    private int noTotemReactionThreshold = 1;
    private int threatCrystalSeenTicks = 0;
    private int threatCrystalReactionThreshold = 1;
    private int pearlSeenTicks = 0;
    private int pearlReactionThreshold = 1;

    private boolean botLowHealth;
    private boolean botCriticallyLowHealth;
    private boolean botHasTotemInOffhand;
    private int botInventoryTotemCount;
    private boolean botOutOfTotems;
    private boolean botInHole;
    private boolean botBehindCover;
    private boolean botStuckOrSlow;

    private int opponentRecentlyPoppedTicks = 0;
    private int opponentShieldBrokenTicks = 0;
    private Location opponentPearlStartLoc = null;
    private Vector opponentPearlDir = null;
    private Location predictedOpponentPearlLanding = null;
    private int predictedOpponentPearlTicks = 0;
    private PearlResponse pearlDecision = PearlResponse.NONE;
    private boolean directPathBlocked = false;

    // Crystal spam & cover tracking
    private final ArrayDeque<Integer> opponentCrystalActivityTicks = new ArrayDeque<>();
    private Location lastOpponentCrystalLoc = null;
    private int opponentCrystalSpamTicks = 0;
    private boolean opponentCrystalSpamming = false;
    private Location antiCrystalCoverSpot = null;
    private CombatPosture combatPosture = CombatPosture.BALANCED;

    // Self-preservation & rapid-pop slowdown reset tracking
    private final ArrayDeque<Integer> botPopHistoryTicks = new ArrayDeque<>();
    private int lastBotSelfBlastTick = -1000;
    private int botCautionResetTicks = 0;
    private Location pendingSelfCrystalLoc = null;
    private int pendingSelfCrystalTicks = 0;

    // Multi-tick pearl throw coordination (prevents MovementController from fighting pearl aim)
    private int activePearlAimTicks = 0;
    private float activePearlYaw = 0.0f;
    private float activePearlPitch = 0.0f;
    private int lastPearlThrowAgeTick = -1000;

    private final List<EnderCrystal> nearbyThreatCrystals = new ArrayList<>();

    public Perception(Player botPlayer, Player opponent) {
        this.botPlayer = botPlayer;
        this.opponent = opponent;
    }

    public void update() {
        update(null);
    }

    public void update(CpvpBot bot) {
        if (botPlayer == null || opponent == null || !opponent.isValid()) return;
        ageTicks++;

        if (opponentRecentlyPoppedTicks > 0) {
            opponentRecentlyPoppedTicks--;
        }
        if (opponentShieldBrokenTicks > 0) {
            opponentShieldBrokenTicks--;
        }
        if (opponentCrystalSpamTicks > 0) {
            opponentCrystalSpamTicks--;
        }
        if (botCautionResetTicks > 0) {
            botCautionResetTicks--;
        }
        if (pendingSelfCrystalTicks > 0) {
            pendingSelfCrystalTicks--;
            if (pendingSelfCrystalTicks == 0) {
                pendingSelfCrystalLoc = null;
            }
        }
        if (predictedOpponentPearlTicks > 0) {
            predictedOpponentPearlTicks--;
            if (predictedOpponentPearlTicks == 0) {
                clearOpponentPearlLanding();
            }
        }
        if (activePearlAimTicks > 0) {
            activePearlAimTicks--;
        }

        Location botLoc = botPlayer.getLocation();
        Location oppLoc = opponent.getLocation();

        this.prevDistance = this.distance;
        this.distance = botLoc.distance(oppLoc);
        this.opponentGainingDistance = (prevDistance > 0.0 && distance > prevDistance + 0.12 && distance > 4.2);

        double oppHealth = opponent.getHealth();
        double botHealth = botPlayer.getHealth();

        this.opponentLowHealth = (oppHealth <= 8.0);
        this.botLowHealth = (botHealth <= 10.0);
        this.botCriticallyLowHealth = (botHealth <= 6.0);

        // Check if opponent is blocking with shield
        boolean nowShield = opponent.isBlocking();
        if (nowShield && !this.opponentShieldUp) {
            shieldReactionThreshold = rollReactionTicks(bot);
            shieldSeenTicks = 1;
        } else if (nowShield) {
            shieldSeenTicks++;
        } else {
            shieldSeenTicks = 0;
        }
        this.opponentShieldUp = nowShield;

        // Check if opponent or bot is in a hole, tight pocket, 3-sided surround, or crater below opponent
        this.opponentInHole = checkInHole(oppLoc) || checkThreeSidedSurround(oppLoc);
        this.botInHole = checkInHole(botLoc) || checkCraterOrPocket(botLoc, oppLoc);

        // Check opponent's totem readiness (fumble detection #1)
        ItemStack oppMain = opponent.getInventory().getItemInMainHand();
        ItemStack oppOff = opponent.getInventory().getItemInOffHand();
        boolean oppMainTotem = (oppMain != null && oppMain.getType() == Material.TOTEM_OF_UNDYING);
        boolean oppOffTotem = (oppOff != null && oppOff.getType() == Material.TOTEM_OF_UNDYING);
        boolean nowNoTotem = (!oppMainTotem && !oppOffTotem);
        if (nowNoTotem && !this.opponentHasNoTotem) {
            noTotemReactionThreshold = rollReactionTicks(bot);
            noTotemSeenTicks = 1;
        } else if (nowNoTotem) {
            noTotemSeenTicks++;
        } else {
            noTotemSeenTicks = 0;
        }
        this.opponentHasNoTotem = nowNoTotem;

        // Check if opponent is eating or drinking (fumble detection #2)
        this.opponentEating = opponent.isHandRaised();

        // Check if opponent is looking away from bot (fumble detection #3)
        Vector toBot = botLoc.toVector().subtract(oppLoc.toVector()).setY(0);
        if (toBot.lengthSquared() > 0.001) {
            toBot.normalize();
            Vector oppDir = oppLoc.getDirection().setY(0).normalize();
            double dot = toBot.dot(oppDir);
            this.opponentLookingAway = (dot < 0.45);
        } else {
            this.opponentLookingAway = false;
        }

        // Check if opponent is floating in air after blast (fumble detection #4)
        this.opponentInAir = (!opponent.isOnGround() && Math.abs(opponent.getVelocity().getY()) > 0.08);

        boolean nowFumbling = opponentHasNoTotem || opponentEating || (opponentLookingAway && distance < 4.5) || opponentInAir;
        if (nowFumbling && !this.opponentFumbling) {
            fumbleReactionThreshold = rollReactionTicks(bot);
            fumbleSeenTicks = 1;
        } else if (nowFumbling) {
            fumbleSeenTicks++;
        } else {
            fumbleSeenTicks = 0;
        }
        this.opponentFumbling = nowFumbling;

        // Check bot offhand totem
        ItemStack offhand = botPlayer.getInventory().getItemInOffHand();
        this.botHasTotemInOffhand = (offhand != null && offhand.getType() == Material.TOTEM_OF_UNDYING);

        // Count totems in bot inventory (storage + hotbar, excluding offhand)
        int count = 0;
        ItemStack[] storage = botPlayer.getInventory().getStorageContents();
        for (ItemStack item : storage) {
            if (item != null && item.getType() == Material.TOTEM_OF_UNDYING) {
                count += item.getAmount();
            }
        }
        this.botInventoryTotemCount = count;

        boolean infinite = (bot != null && bot.getSettings().isInfiniteTotems());
        this.botOutOfTotems = (!infinite && !botHasTotemInOffhand && botInventoryTotemCount == 0);

        // Update stuck / slow movement detection
        Material feetMat = botLoc.getBlock().getType();
        Material headMat = botLoc.getBlock().getRelative(0, 1, 0).getType();
        boolean inFluidOrWeb = botPlayer.isInWater() || botLoc.getBlock().isLiquid()
                || feetMat == Material.COBWEB || headMat == Material.COBWEB
                || feetMat == Material.POWDER_SNOW || headMat == Material.POWDER_SNOW;
        boolean horizColliding = (bot != null && bot.getNmsPlayer().horizontalCollision);
        double yBelowOpp = oppLoc.getY() - botLoc.getY();
        this.directPathBlocked = checkPathBlockedToward(botLoc, oppLoc)
                || (horizColliding && (distance > 1.35 || botInHole || yBelowOpp > 0.45));
        boolean nmsTryingMove = bot != null && (Math.abs(bot.getNmsPlayer().zza) > 0.18f
                || Math.abs(bot.getNmsPlayer().xxa) > 0.18f
                || horizColliding);
        boolean wantsToAdvance = (distance > 2.0 || yBelowOpp > 0.45 || directPathBlocked || (botInHole && distance > 1.2));
        boolean tryingForward = wantsToAdvance && (nmsTryingMove || directPathBlocked || (botInHole && yBelowOpp > 0.65));
        boolean ceilingBlocked = botLoc.getBlock().getRelative(0, 2, 0).isSolid() && (distance > 3.0 || yBelowOpp > 0.65);

        stuckDetector.update(botLoc.getX(), botLoc.getZ(), tryingForward, inFluidOrWeb, yBelowOpp, botInHole, ceilingBlocked);
        this.botStuckOrSlow = stuckDetector.isStuckOrSlow();

        // Find nearby crystals threatening bot
        boolean hadThreat = !nearbyThreatCrystals.isEmpty();
        nearbyThreatCrystals.clear();
        for (Entity e : botPlayer.getWorld().getNearbyEntities(botLoc, 5.0, 4.5, 5.0)) {
            if (e instanceof EnderCrystal crystal && crystal.isValid()) {
                nearbyThreatCrystals.add(crystal);
            }
        }
        if (!nearbyThreatCrystals.isEmpty()) {
            if (!hadThreat) {
                threatCrystalReactionThreshold = rollReactionTicks(bot);
                threatCrystalSeenTicks = 1;
            } else {
                threatCrystalSeenTicks++;
            }
        } else {
            threatCrystalSeenTicks = 0;
        }

        // Rolling crystal spam detection (last 55 ticks = 2.75s)
        while (!opponentCrystalActivityTicks.isEmpty() && (ageTicks - opponentCrystalActivityTicks.peekFirst()) > 55) {
            opponentCrystalActivityTicks.pollFirst();
        }
        if (isCrystalSpamTriggered(opponentCrystalActivityTicks.size(), !nearbyThreatCrystals.isEmpty())) {
            opponentCrystalSpamTicks = Math.max(opponentCrystalSpamTicks, 45);
        }
        this.opponentCrystalSpamming = opponentCrystalSpamTicks > 0;

        // Check whether bot already has solid obsidian/block cover toward closest crystal/opponent
        Location threatLoc = getPrimaryThreatLocation(botLoc, oppLoc);
        this.botBehindCover = checkBehindCover(botLoc, threatLoc);

        // Periodically scan for lower terrain dips / behind-cover spots against crystal spammers
        Tier tier = (bot != null) ? bot.getProfile().getTier() : Tier.INTERMEDIATE;
        if ((opponentCrystalSpamming || !nearbyThreatCrystals.isEmpty())
                && tier != Tier.BEGINNER && tier != Tier.NOVICE) {
            if (ageTicks % 4 == 0 || antiCrystalCoverSpot == null) {
                this.antiCrystalCoverSpot = findBestAntiCrystalCoverSpot(botLoc, oppLoc, threatLoc);
            }
        } else {
            this.antiCrystalCoverSpot = null;
        }

        if (predictedOpponentPearlLanding != null) {
            pearlSeenTicks++;
            if (pearlSeenTicks >= pearlReactionThreshold) {
                double throwDist = (opponentPearlStartLoc != null)
                        ? horizontalDist(opponentPearlStartLoc, predictedOpponentPearlLanding)
                        : distance;
                double botToLanding = horizontalDist(botLoc, predictedOpponentPearlLanding);
                double towardDot = 0.0;
                if (opponentPearlStartLoc != null && opponentPearlDir != null) {
                    Vector toBotHoriz = botLoc.toVector().subtract(opponentPearlStartLoc.toVector()).setY(0);
                    if (toBotHoriz.lengthSquared() > 0.01) {
                        towardDot = opponentPearlDir.dot(toBotHoriz.normalize());
                    }
                }
                double botEffHp = botPlayer.getHealth() + botPlayer.getAbsorptionAmount();
                boolean oppVuln = opponentLowHealth || opponentRecentlyPoppedTicks > 0
                        || opponentHasNoTotem || opponentEating;
                this.pearlDecision = evaluatePearlResponse(
                        tier, throwDist, botToLanding, towardDot,
                        botEffHp, botOutOfTotems, botCautionResetTicks > 0, oppVuln
                );
            }
        } else {
            pearlSeenTicks = 0;
            this.pearlDecision = PearlResponse.NONE;
        }

        // Rolling bot totem-pop window (last 95 ticks = 4.75s)
        while (!botPopHistoryTicks.isEmpty() && (ageTicks - botPopHistoryTicks.peekFirst()) > 95) {
            botPopHistoryTicks.pollFirst();
        }

        // Resolve dynamic combat posture for cohesive brain + movement behavior
        this.combatPosture = resolveCombatPosture(bot, tier);
    }

    public static boolean isCrystalSpamTriggered(int recentEventsInWindow, boolean hasNearbyThreatCrystal) {
        return recentEventsInWindow >= 3 || (recentEventsInWindow >= 2 && hasNearbyThreatCrystal);
    }

    public static boolean shouldTriggerSlowdownReset(boolean poppedRightAfterOwnBlast, int recentPopCount) {
        return poppedRightAfterOwnBlast || recentPopCount >= 2;
    }

    public static boolean hasSafeExplosionIFrames(int noDamageTicks, double lastDamage, double potentialSelfDamage) {
        return noDamageTicks > 10 && potentialSelfDamage <= lastDamage + 0.5;
    }

    private CombatPosture resolveCombatPosture(CpvpBot bot, Tier tier) {
        if (botOutOfTotems) {
            if (isOpponentNoTotemReacted() && distance <= 3.5) {
                return CombatPosture.AGGRESSIVE_PUNISH;
            }
            return CombatPosture.CONSERVATIVE_OUT_OF_TOTEMS;
        }
        if (isOpponentNoTotemReacted() && distance <= 5.0) {
            return CombatPosture.AGGRESSIVE_PUNISH;
        }
        if (tier != Tier.HACKER && botCautionResetTicks > 0) {
            return CombatPosture.CAUTION_RESET;
        }
        if (tier == Tier.HACKER
                || isOpponentFumbleReacted()
                || opponentRecentlyPoppedTicks > 0 || opponentShieldBrokenTicks > 0 || opponentLowHealth) {
            return CombatPosture.AGGRESSIVE_PUNISH;
        }

        boolean isHighTier = tier.isHighSkill();
        if (isHighTier && opponentCrystalSpamming) {
            boolean anchorsReady = (bot != null
                    && bot.getSettings().isEnableAnchors()
                    && bot.getProfile().isUseAnchors()
                    && bot.findHotbarSlot(Material.RESPAWN_ANCHOR) >= 0
                    && bot.findHotbarSlot(Material.GLOWSTONE) >= 0);
            if (anchorsReady && distance <= 5.2 && (botBehindCover || botInHole || antiCrystalCoverSpot == null)) {
                return CombatPosture.ANCHOR_COUNTER;
            }
            return CombatPosture.ANTI_CRYSTAL_EVADE;
        }
        return CombatPosture.BALANCED;
    }

    private Location getPrimaryThreatLocation(Location botLoc, Location oppLoc) {
        EnderCrystal closest = null;
        double minDistSq = Double.MAX_VALUE;
        for (EnderCrystal c : nearbyThreatCrystals) {
            if (!c.isValid()) continue;
            double d = c.getLocation().distanceSquared(botLoc);
            if (d < minDistSq) {
                minDistSq = d;
                closest = c;
            }
        }
        if (closest != null) return closest.getLocation();
        if (lastOpponentCrystalLoc != null && lastOpponentCrystalLoc.getWorld() == botLoc.getWorld()) {
            return lastOpponentCrystalLoc;
        }
        return oppLoc;
    }

    private boolean checkBehindCover(Location botLoc, Location threatLoc) {
        if (botLoc == null || threatLoc == null) return false;
        Vector dir = threatLoc.toVector().subtract(botLoc.toVector()).setY(0);
        if (dir.lengthSquared() < 0.05) return false;
        dir.normalize();

        int dx = (int) Math.round(dir.getX());
        int dz = (int) Math.round(dir.getZ());
        if (dx == 0 && dz == 0) return false;

        Block feetCover = botLoc.getBlock().getRelative(dx, 0, dz);
        return feetCover.getType().isOccluding();
    }

    private Location findBestAntiCrystalCoverSpot(Location botLoc, Location oppLoc, Location threatLoc) {
        World world = botLoc.getWorld();
        if (world == null) return null;

        int bx = botLoc.getBlockX();
        int by = botLoc.getBlockY();
        int bz = botLoc.getBlockZ();

        double currentScore = scoreCoverBlock(botLoc.getBlock(), botLoc, oppLoc, threatLoc);
        Location bestLoc = null;
        double bestScore = currentScore + 2.0; // Only move if noticeably safer/lower than current spot

        Vector oppFacing = oppLoc.getDirection().setY(0);
        if (oppFacing.lengthSquared() > 0.001) {
            oppFacing.normalize();
        }

        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    Block candidate = world.getBlockAt(bx + dx, by + dy, bz + dz);
                    if (!candidate.isPassable() || candidate.isLiquid()) continue;
                    if (!candidate.getRelative(0, 1, 0).isPassable() || candidate.getRelative(0, 1, 0).isLiquid()) continue;
                    if (!candidate.getRelative(0, -1, 0).isSolid()) continue;

                    double score = scoreCoverBlock(candidate, botLoc, oppLoc, threatLoc);

                    // Bonus for flanking behind opponent's facing angle
                    Location cLoc = candidate.getLocation().add(0.5, 0.0, 0.5);
                    if (oppFacing.lengthSquared() > 0.001) {
                        Vector fromOpp = cLoc.toVector().subtract(oppLoc.toVector()).setY(0);
                        if (fromOpp.lengthSquared() > 0.1) {
                            double behindDot = fromOpp.normalize().dot(oppFacing);
                            if (behindDot < -0.15) {
                                score += 3.5;
                            }
                        }
                    }

                    if (score > bestScore) {
                        bestScore = score;
                        bestLoc = cLoc;
                    }
                }
            }
        }
        return bestLoc;
    }

    private double scoreCoverBlock(Block candidate, Location botLoc, Location oppLoc, Location threatLoc) {
        double score = 0.0;
        Location cLoc = candidate.getLocation().add(0.5, 0.0, 0.5);

        // 1. Getting DOWN below threat Y reduces crystal ray exposure dramatically in CPVP
        if (threatLoc != null) {
            double yDiff = threatLoc.getY() - cLoc.getY();
            if (yDiff >= 0.8) {
                score += Math.min(7.5, yDiff * 3.5);
            } else if (cLoc.getBlockY() < botLoc.getBlockY()) {
                score += 4.5;
            }
        }

        // 2. Solid block immediately between candidate feet and threat/opponent acts as a blast shield
        if (threatLoc != null) {
            Vector toThreat = threatLoc.toVector().subtract(cLoc.toVector()).setY(0);
            if (toThreat.lengthSquared() > 0.1) {
                toThreat.normalize();
                int sx = (int) Math.round(toThreat.getX());
                int sz = (int) Math.round(toThreat.getZ());
                if ((sx != 0 || sz != 0) && candidate.getRelative(sx, 0, sz).getType().isOccluding()) {
                    score += 7.5;
                }
            }
        }

        // 3. Avoid hugging an existing crystal threat too tightly
        if (threatLoc != null) {
            double threatDist = cLoc.distance(threatLoc);
            if (threatDist < 2.3) {
                score -= 9.0;
            } else if (threatDist >= 3.0 && threatDist <= 5.0) {
                score += 1.5;
            }
        }

        // 4. Keep within realistic engagement distance (avoid wandering across arena)
        double oppDist = cLoc.distance(oppLoc);
        if (oppDist > 7.5) {
            score -= (oppDist - 7.5) * 1.5;
        }
        score -= cLoc.distance(botLoc) * 0.35;
        return score;
    }

    private int rollReactionTicks(CpvpBot bot) {
        if (bot == null) return 1;
        if (bot.isHackerMode()) return 1;
        int minMs;
        int maxMs;
        Integer customReact = bot.getEffectiveCustomReactionMs();
        if (customReact != null) {
            int base = customReact;
            minMs = Math.max(0, (int) (base * 0.85));
            maxMs = Math.min(1000, (int) (base * 1.15));
        } else {
            minMs = bot.getProfile().getReactionMinMs();
            maxMs = bot.getProfile().getReactionMaxMs();
        }
        int delayMs = bot.getTimer().getReactionDelayMs(minMs, maxMs);
        return Math.max(1, (int) Math.round(delayMs / 50.0));
    }

    public void notifyOpponentPoppedTotem() {
        this.opponentRecentlyPoppedTicks = 40;
    }

    public void notifyBotPoppedTotem() {
        this.botPopHistoryTicks.addLast(ageTicks);
        while (!botPopHistoryTicks.isEmpty() && (ageTicks - botPopHistoryTicks.peekFirst()) > 95) {
            botPopHistoryTicks.pollFirst();
        }
        boolean poppedAfterOwnBlast = (ageTicks - lastBotSelfBlastTick) <= 12;
        if (shouldTriggerSlowdownReset(poppedAfterOwnBlast, botPopHistoryTicks.size())) {
            int duration = botPopHistoryTicks.size() >= 2 ? 45 : 32; // ~1.6s to 2.25s defensive reset
            this.botCautionResetTicks = Math.max(this.botCautionResetTicks, duration);
        }
    }

    public void notifyBotTriggeredBlast(Location blastLoc) {
        this.lastBotSelfBlastTick = ageTicks;
        if (blastLoc != null && pendingSelfCrystalLoc != null && blastLoc.getWorld() == pendingSelfCrystalLoc.getWorld()
                && blastLoc.distanceSquared(pendingSelfCrystalLoc) <= 2.5) {
            this.pendingSelfCrystalLoc = null;
            this.pendingSelfCrystalTicks = 0;
        }
    }

    public void setPendingSelfCrystalLoc(Location crystalLoc) {
        if (crystalLoc != null) {
            this.pendingSelfCrystalLoc = crystalLoc.clone();
            this.pendingSelfCrystalTicks = 10;
        }
    }

    public void clearPendingSelfCrystalLoc() {
        this.pendingSelfCrystalLoc = null;
        this.pendingSelfCrystalTicks = 0;
    }

    public void notifyOpponentShieldBroken() {
        this.opponentShieldBrokenTicks = 45;
    }

    public void notifyOpponentCrystalActivity(Location crystalLoc) {
        this.opponentCrystalActivityTicks.addLast(ageTicks);
        if (crystalLoc != null) {
            this.lastOpponentCrystalLoc = crystalLoc.clone();
        }
    }

    public void notifyOpponentPearlLanding(Location landing) {
        notifyOpponentPearlLaunch(opponent != null ? opponent.getLocation() : landing, null, landing, null);
    }

    public void notifyOpponentPearlLaunch(Location startLoc, Vector velocity, Location landing, CpvpBot bot) {
        if (landing == null) return;
        this.opponentPearlStartLoc = (startLoc != null) ? startLoc.clone() : landing.clone();
        this.predictedOpponentPearlLanding = landing.clone();
        this.predictedOpponentPearlTicks = 36;
        this.pearlSeenTicks = 0;
        this.pearlDecision = PearlResponse.NONE;

        Vector dir = null;
        if (startLoc != null) {
            Vector delta = landing.toVector().subtract(startLoc.toVector()).setY(0);
            if (delta.lengthSquared() > 0.04) {
                dir = delta.normalize();
            }
        }
        if (dir == null && velocity != null) {
            Vector horizVel = velocity.clone().setY(0);
            if (horizVel.lengthSquared() > 0.01) {
                dir = horizVel.normalize();
            }
        }
        this.opponentPearlDir = dir;

        int baseReaction = rollReactionTicks(bot);
        Tier tier = (bot != null) ? bot.getProfile().getTier() : Tier.COMPETITIVE;
        int extraReadTicks = switch (tier) {
            case HACKER -> 0;
            case COMPETITIVE, CUSTOM -> 1;
            case EXPERT -> 2;
            default -> 3;
        };
        this.pearlReactionThreshold = (tier == Tier.HACKER) ? 1 : Math.min(8, Math.max(2, baseReaction + extraReadTicks));
    }

    public void clearOpponentPearlLanding() {
        this.opponentPearlStartLoc = null;
        this.opponentPearlDir = null;
        this.predictedOpponentPearlLanding = null;
        this.predictedOpponentPearlTicks = 0;
        this.pearlSeenTicks = 0;
        this.pearlDecision = PearlResponse.NONE;
    }

    public static PearlResponse evaluatePearlResponse(Tier tier, double throwHorizDist,
                                                      double botToLandingDist, double towardBotDot,
                                                      double botEffectiveHp, boolean botOutOfTotems,
                                                      boolean botCautionReset, boolean oppVulnerable) {
        if (!tier.isHighSkill()) {
            return PearlResponse.IGNORE_SHORT;
        }
        double minThrow = (tier == Tier.HACKER) ? 4.2 : 6.0;
        if (throwHorizDist < minThrow) {
            return PearlResponse.IGNORE_SHORT;
        }

        // Opponent pearled aggressively toward or onto us
        if (towardBotDot > 0.65 && botToLandingDist < 7.5) {
            if (botOutOfTotems || botCautionReset || botEffectiveHp < 13.0) {
                return PearlResponse.COUNTER_ESCAPE;
            }
            return PearlResponse.TRACK_ONLY;
        }

        if (botToLandingDist < 5.5) {
            return PearlResponse.IGNORE_SHORT;
        }

        // Bot itself is recovering/low and opponent isn't free to punish -> take the healing window!
        if (botOutOfTotems || botCautionReset || (botEffectiveHp < 11.5 && !oppVulnerable)) {
            return PearlResponse.HOLD_AND_HEAL;
        }

        if (tier == Tier.ADVANCED && throwHorizDist < 8.5 && !oppVulnerable) {
            return PearlResponse.TRACK_ONLY;
        }

        if (botToLandingDist < 6.5 && !oppVulnerable) {
            return PearlResponse.TRACK_ONLY;
        }

        return PearlResponse.CHASE_DIRECTION;
    }

    public Location getSmartPearlFollowTarget(Location botLoc) {
        if (predictedOpponentPearlLanding == null) return null;
        Location target = predictedOpponentPearlLanding.clone();
        if (botLoc != null && opponentPearlDir != null && opponentPearlDir.lengthSquared() > 0.01) {
            double distToLand = horizontalDist(botLoc, target);
            if (distToLand > 7.5) {
                // Aim ~2.5 blocks short along the opponent's pearl direction so bot lands in crystal range
                Location cutoff = target.clone().subtract(opponentPearlDir.clone().multiply(2.5));
                if (cutoff.getWorld() != null
                        && cutoff.getBlock().isPassable()
                        && cutoff.getBlock().getRelative(0, 1, 0).isPassable()) {
                    target = cutoff;
                }
            }
        }
        return target.add(0, 0.4, 0);
    }

    private static double horizontalDist(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    public static boolean checkPathBlockedToward(Location from, Location to) {
        if (from == null || to == null || from.getWorld() == null) return false;
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.15) return false;
        double ux = dx / len;
        double uz = dz / len;
        double px = -uz * 0.28;
        double pz = ux * 0.28;

        boolean ceilingAboveBot = from.getBlock().getRelative(0, 2, 0).isSolid();
        boolean oppSignificantlyAbove = (to.getY() - from.getY() >= 0.70);
        // When opponent is perched right above a crater/hole rim, horizontal distance can be < 0.55;
        // still probe up to 1.05 blocks toward their rim to catch the wall right in front of the bot.
        double maxCheck = oppSignificantlyAbove ? Math.max(Math.min(len, 1.85), 1.05) : Math.min(len, 1.85);
        World world = from.getWorld();
        double fx = from.getX(), fz = from.getZ();
        int fy = from.getBlockY();
        for (double step : PATH_STEPS) {
            if (step > maxCheck) break;
            for (double side : PATH_SIDES) {
                if (side != 0.0 && step > 1.15) continue;
                Block feet = world.getBlockAt(
                        (int) Math.floor(fx + ux * step + px * side),
                        fy,
                        (int) Math.floor(fz + uz * step + pz * side)
                );
                Block head = feet.getRelative(0, 1, 0);
                // Blocked if head height is solid, or if feet is solid and cannot be stepped onto cleanly
                if (head.isSolid()) {
                    return true;
                }
                if (feet.isSolid() && (head.getRelative(0, 1, 0).isSolid() || ceilingAboveBot)) {
                    return true;
                }
            }
        }
        return false;
    }

    public void markTrappedByObstacle() {
        this.directPathBlocked = true;
        this.botStuckOrSlow = true;
        this.stuckDetector.forceStuck();
    }

    public void setActivePearlAim(float yaw, float pitch, int ticks) {
        this.activePearlYaw = yaw;
        this.activePearlPitch = pitch;
        this.activePearlAimTicks = Math.max(0, ticks);
    }

    public void clearActivePearlAim() {
        this.activePearlAimTicks = 0;
    }

    public boolean isActivelyAimingPearl() {
        return activePearlAimTicks > 0;
    }

    public float getActivePearlYaw() {
        return activePearlYaw;
    }

    public float getActivePearlPitch() {
        return activePearlPitch;
    }

    public void markPearlThrown() {
        this.lastPearlThrowAgeTick = this.ageTicks;
    }

    public int getTicksSinceLastPearl() {
        return Math.max(0, ageTicks - lastPearlThrowAgeTick);
    }

    private boolean checkInHole(Location loc) {
        Block base = loc.getBlock();
        Block north = base.getRelative(0, 0, -1);
        Block south = base.getRelative(0, 0, 1);
        Block east = base.getRelative(1, 0, 0);
        Block west = base.getRelative(-1, 0, 0);
        return north.isSolid() && south.isSolid() && east.isSolid() && west.isSolid();
    }

    private boolean checkThreeSidedSurround(Location loc) {
        if (loc == null || loc.getWorld() == null) return false;
        Block base = loc.getBlock();
        int solidSides = 0;
        for (int[] d : CARDINAL_DIRS) {
            if (base.getRelative(d[0], 0, d[1]).isSolid()) {
                solidSides++;
            }
        }
        return solidSides >= 3;
    }

    private boolean checkCraterOrPocket(Location botLoc, Location oppLoc) {
        if (botLoc == null || botLoc.getWorld() == null) return false;
        World world = botLoc.getWorld();
        Block base = botLoc.getBlock();
        int solidSides = 0;
        for (int[] d : CARDINAL_DIRS) {
            if (base.getRelative(d[0], 0, d[1]).isSolid()) {
                solidSides++;
            }
        }
        // 3-sided pocket / corner / 1x2 pit behaves like an enclosed hole
        if (solidSides >= 3) {
            return true;
        }
        // Standing below opponent in a crater/trench right up against a solid wall toward them
        if (oppLoc != null && (oppLoc.getY() - botLoc.getY() >= 0.70) && solidSides >= 1) {
            double dx = oppLoc.getX() - botLoc.getX();
            double dz = oppLoc.getZ() - botLoc.getZ();
            double horiz = Math.hypot(dx, dz);
            if (horiz > 0.15) {
                double ux = dx / horiz;
                double uz = dz / horiz;
                double bx = botLoc.getX(), bz = botLoc.getZ();
                int by = botLoc.getBlockY();
                for (double probe : CRATER_PROBES) {
                    Block ahead = world.getBlockAt((int) Math.floor(bx + ux * probe), by, (int) Math.floor(bz + uz * probe));
                    if (ahead.isSolid() || ahead.getRelative(0, 1, 0).isSolid()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public int getAgeTicks() { return ageTicks; }
    public double getDistance() { return distance; }
    public boolean isOpponentGainingDistance() { return opponentGainingDistance; }
    public boolean isOpponentInHole() { return opponentInHole; }
    public boolean isOpponentShieldUp() { return opponentShieldUp; }
    public boolean isOpponentShieldReacted() { return opponentShieldUp && shieldSeenTicks >= shieldReactionThreshold; }
    public int getOpponentShieldBrokenTicks() { return opponentShieldBrokenTicks; }
    public boolean isOpponentLowHealth() { return opponentLowHealth; }
    public boolean isOpponentHasNoTotem() { return opponentHasNoTotem; }
    public boolean isOpponentNoTotemReacted() { return opponentHasNoTotem && noTotemSeenTicks >= noTotemReactionThreshold; }
    public boolean isOpponentEating() { return opponentEating; }
    public boolean isOpponentLookingAway() { return opponentLookingAway; }
    public boolean isOpponentInAir() { return opponentInAir; }
    public boolean isOpponentFumbling() { return opponentFumbling; }
    public boolean isOpponentFumbleReacted() { return opponentFumbling && fumbleSeenTicks >= fumbleReactionThreshold; }
    public boolean isThreatCrystalReacted() { return !nearbyThreatCrystals.isEmpty() && threatCrystalSeenTicks >= threatCrystalReactionThreshold; }
    public boolean isOpponentPearlReacted() { return predictedOpponentPearlLanding != null && pearlSeenTicks >= pearlReactionThreshold; }
    public PearlResponse getPearlDecision() { return pearlDecision; }
    public Vector getOpponentPearlDir() { return opponentPearlDir; }
    public boolean isTrackingOpponentPearlDirection() {
        return predictedOpponentPearlLanding != null && pearlSeenTicks >= pearlReactionThreshold && pearlSeenTicks <= pearlReactionThreshold + 10;
    }
    public boolean isDirectPathBlocked() { return directPathBlocked; }
    public boolean isOpponentCrystalSpamming() { return opponentCrystalSpamming; }
    public int getOpponentCrystalSpamCount() { return opponentCrystalActivityTicks.size(); }
    public Location getLastOpponentCrystalLoc() { return lastOpponentCrystalLoc; }
    public Location getAntiCrystalCoverSpot() { return antiCrystalCoverSpot; }
    public boolean isBotBehindCover() { return botBehindCover; }
    public CombatPosture getCombatPosture() { return combatPosture; }
    public boolean isBotCautionResetActive() { return botCautionResetTicks > 0; }
    public int getBotCautionResetTicks() { return botCautionResetTicks; }
    public Location getPendingSelfCrystalLoc() { return pendingSelfCrystalLoc; }

    public boolean isBotLowHealth() { return botLowHealth; }
    public boolean isBotCriticallyLowHealth() { return botCriticallyLowHealth; }
    public boolean isBotHasTotemInOffhand() { return botHasTotemInOffhand; }
    public int getBotInventoryTotemCount() { return botInventoryTotemCount; }
    public boolean isBotOutOfTotems() { return botOutOfTotems; }
    public boolean isBotInHole() { return botInHole; }
    public boolean isBotStuckOrSlow() { return botStuckOrSlow; }
    public int getOpponentRecentlyPoppedTicks() { return opponentRecentlyPoppedTicks; }
    public Location getPredictedOpponentPearlLanding() { return predictedOpponentPearlLanding; }
    public StuckDetector getStuckDetector() { return stuckDetector; }
    public List<EnderCrystal> getNearbyThreatCrystals() { return nearbyThreatCrystals; }
}
