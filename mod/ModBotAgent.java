package com.ultimatecpvp.mod;

import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.bot.brain.HumanizedTimer;
import com.ultimatecpvp.bot.brain.StuckDetector;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.nms.FakePacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.*;

/**
 * Pure Mojang-mapped 1:1 Bot AI Brain matching the Paper plugin's CpvpBot, BotBrain, Perception,
 * PlacementFinder, DamageCalc, CrystalAction, AnchorAction, PearlAction, MeleeAction,
 * HealAction, PotionAction, TotemAction, DefensiveAction, MovementController, StuckDetector, and Aim.
 *
 * Uses Paper's exact utility-scored action arbitration with +6.0 hysteresis, tier-specific melee vs
 * crystal preferences (Beginner favors sword, Novice mixes sword & crystal, Intermediate+ uses
 * potions/anchors/hit-crystals, Competitive plays like a top human tournament player, Hacker uses 0t cheats),
 * zero mid-air crystal placement, and drill dummy support.
 */
public final class ModBotAgent {

    public enum CombatPosture {
        BALANCED,
        AGGRESSIVE_PUNISH,
        CAUTION_RESET,
        CONSERVATIVE_OUT_OF_TOTEMS,
        ANTI_CRYSTAL_EVADE,
        ANCHOR_COUNTER
    }

    public enum ActionType {
        NONE,
        PEARL,
        DEFENSIVE,
        HEAL,
        POTION,
        ANCHOR,
        CRYSTAL,
        MELEE
    }

    private final ServerPlayer bot;
    private final ServerPlayer opponent;
    private final ServerLevel level;
    private final BotSettings settings;
    private final TierProfile profile;
    private final FightTracker tracker;
    private final Map<BlockPos, BlockState> originalBlocks;
    private List<ModBotAgent> teammates = Collections.emptyList();

    private final HumanizedTimer timer = new HumanizedTimer();
    private final StuckDetector stuckDetector = new StuckDetector();
    private final Random random = new Random();

    // Organic aim drift state (1:1 with Aim.java)
    private float driftYaw = 0.0f;
    private float driftPitch = 0.0f;
    private float targetDriftYaw = 0.0f;
    private float targetDriftPitch = 0.0f;
    private int driftTimer = 0;

    // Movement state (1:1 with MovementController.java)
    private float strafeDir = 1.0f;
    private int strafeTicks = 0;
    private int sprintResetTicks = 0;

    // Perception & state tracking (1:1 with Perception.java)
    private int ageTicks = 0;
    private int actionCooldownTicks = 0;
    private int retotemTimer = -1;
    private int cautionResetTicks = 0;
    private int ticksSinceLastPearl = 200;
    private int nextPearlReadyTick = 0;
    private int nextSurroundReadyTick = 0;
    private int nextHitCrystalTick = 0;
    private int nextMeleeTick = 0;
    private int nextAnchorReadyTick = 0;
    private int nextSplashReadyTick = 20;
    private int opponentShieldBrokenTicks = 0;
    private int opponentRecentlyPoppedTicks = 0;
    private int lastBotSelfBlastTick = -100;
    private final Deque<Integer> botPopHistoryTicks = new ArrayDeque<>();
    private final Deque<Integer> opponentCrystalActivityTicks = new ArrayDeque<>();
    private Vec3 lastOpponentCrystalVec = null;
    private int opponentCrystalSpamTicks = 0;
    private Vec3 antiCrystalCoverSpot = null;
    private boolean botBehindCover = false;
    private Vec3 pendingSelfCrystalLoc = null;
    private int pendingSelfCrystalTicks = 0;
    private boolean directPathBlocked = false;

    // Reaction delay counters (1:1 with Perception.java)
    private boolean opponentShieldUp = false;
    private boolean opponentHasNoTotem = false;
    private boolean hadThreatCrystal = false;
    private int shieldSeenTicks = 0;
    private int shieldReactionThreshold = 3;
    private int noTotemSeenTicks = 0;
    private int noTotemReactionThreshold = 3;
    private int fumbleSeenTicks = 0;
    private int fumbleReactionThreshold = 3;
    private int threatCrystalSeenTicks = 0;
    private int threatCrystalReactionThreshold = 2;

    private boolean opponentInAir = false;
    private boolean opponentEating = false;
    private boolean opponentLookingAway = false;
    private boolean opponentFumbling = false;
    private boolean opponentCrystalSpamming = false;
    private CombatPosture combatPosture = CombatPosture.BALANCED;
    private ActionType lastActionType = ActionType.NONE;
    private static final double HYSTERESIS_BONUS = 6.0;

    // Multi-tick Crystal state (1:1 with CrystalAction.java)
    private BlockPos pendingCrystalBase = null;
    private EndCrystal pendingCrystalToBreak = null;
    private int breakCooldownTicks = 0;
    private int nextBeginnerCrystalTick = 0;
    private CrystalCandidate cachedCrystalCandidate = null;

    // Multi-tick Anchor state (1:1 with AnchorAction.java)
    private enum AnchorStep { DONE, PLACE, CHARGE, DETONATE }
    private AnchorStep anchorStep = AnchorStep.DONE;
    private BlockPos targetAnchorPos = null;
    private int anchorStepDelay = 0;

    // Multi-tick Pearl state (1:1 with PearlAction.java)
    private enum PearlPhase { IDLE, AIM_HOLD, THROW, SWAP_BACK }
    private PearlPhase pearlPhase = PearlPhase.IDLE;
    private int pearlPhaseTicks = 0;
    private float plannedPearlYaw = 0.0f;
    private float plannedPearlPitch = 0.0f;

    // Multi-tick Splash Potion state (1:1 with PotionAction.java)
    private int pendingPotionSlot = -1;
    private Holder<MobEffect> pendingPotionEffect = null;

    // Multi-tick Heal & Melee state (1:1 with HealAction.java & MeleeAction.java)
    private boolean currentlyEating = false;
    private boolean preparingCrit = false;
    private int critTimeoutTicks = 0;
    private double prevOppDist = 0.0;
    private boolean opponentGainingDistance = false;

    // Drill & Dummy configuration & fight-end lifecycle guard
    private boolean passive = false;
    private volatile boolean eliminated = false;
    private DrillType drillMode = null;
    private double drillIntensityMultiplier = 1.0;
    private Vec3 arenaCenter;
    private int lastDamageTick = -1000;
    private int dummyWanderTicks = 0;
    private int dummyPauseTicks = 0;
    private float dummyWanderYaw = 0.0f;
    private int dummyJumpCooldown = 0;
    private boolean dummyEating = false;

    // Performance scratch & short-lived caches (zero per-tick allocation hotpath)
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final Direction[] HORIZONTAL_DIRS = {
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };
    private static final int[][] CARDINAL_DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] Y_OFFSETS = {1, 0, -1};
    private static final double[] LEDGE_PROBES = {0.55, 0.85};
    private static final double[] WALL_DIST_PROBES = {0.44, 0.72};
    private static final double[] WALL_SIDE_OFFSETS = {0.0, -1.0, 1.0};

    private static final class BfsScratch {
        int[] visitedStamp = new int[0];
        int generation = 1;
        int[] qx = new int[0], qy = new int[0], qz = new int[0], qStep = new int[0];
        int[] fx = new int[0], fy = new int[0], fz = new int[0];

        int nextStamp(int maxNodes) {
            if (visitedStamp.length < maxNodes) {
                visitedStamp = new int[maxNodes];
                qx = new int[maxNodes]; qy = new int[maxNodes]; qz = new int[maxNodes]; qStep = new int[maxNodes];
                fx = new int[maxNodes]; fy = new int[maxNodes]; fz = new int[maxNodes];
                generation = 1;
                return 1;
            }
            generation++;
            if (generation == Integer.MAX_VALUE) {
                Arrays.fill(visitedStamp, 0);
                generation = 1;
            }
            return generation;
        }
    }

    private final BfsScratch bfsScratch = new BfsScratch();
    private int cachedBfsTick = -100;
    private BlockPos cachedBfsBotPos = null;
    private BlockPos cachedBfsOppPos = null;
    private int[] cachedBfsStep = null;

    private CrystalCandidate shortCachedCandidate = null;
    private int shortCachedCandTick = -100;
    private Vec3 shortCachedBotPos = null;
    private Vec3 shortCachedOppPos = null;

    public ModBotAgent(ServerPlayer bot, ServerPlayer opponent, ServerLevel level,
                       BotSettings settings, TierProfile profile, FightTracker tracker,
                       Map<BlockPos, BlockState> originalBlocks) {
        this.bot = bot;
        this.opponent = opponent;
        this.level = level;
        this.settings = settings;
        this.profile = profile;
        this.tracker = tracker;
        this.originalBlocks = originalBlocks;
        this.arenaCenter = ModVersionCompat.getPosition(bot);
        int reactTicks = rollReactionTicks();
        this.shieldReactionThreshold = reactTicks;
        this.noTotemReactionThreshold = reactTicks;
        this.fumbleReactionThreshold = reactTicks;
        this.threatCrystalReactionThreshold = Math.max(1, reactTicks - 1);
    }

    public ServerPlayer getBot() { return bot; }
    public ServerPlayer getOpponent() { return opponent; }
    public FightTracker getTracker() { return tracker; }
    public void setPassive(boolean passive) { this.passive = passive; }
    public boolean isPassive() { return passive; }
    public boolean isEliminated() { return eliminated; }
    public void markEliminated() { this.eliminated = true; }
    public void setArenaCenter(Vec3 arenaCenter) {
        if (arenaCenter != null) this.arenaCenter = arenaCenter;
    }

    public boolean isDummyMode() {
        return profile.getTier() == Tier.DUMMY
                || (profile.getTier() == Tier.CUSTOM && settings.isCustomBotDummyMode());
    }

    public boolean canBotUseTotems() {
        return !isDummyMode() || settings.getDummyTotemMode() != BotSettings.DummyTotemMode.NONE;
    }

    public boolean hasDummyInfiniteTotems() {
        if (isDummyMode()) {
            return switch (settings.getDummyTotemMode()) {
                case INFINITE -> true;
                case NONE -> false;
                case USE_LOADOUT -> settings.isInfiniteTotems();
            };
        }
        return settings.isInfiniteTotems();
    }

    public boolean isInstantAutoTotem() {
        return isHackerMode()
                || (isDummyMode() && canBotUseTotems() && settings.getDummyRetotemTicks() == 0);
    }

    public void setDrillMode(DrillType drillMode, double intensityMultiplier) {
        this.drillMode = drillMode;
        this.drillIntensityMultiplier = Math.max(0.5, Math.min(2.5, intensityMultiplier));
    }

    public DrillType getDrillMode() { return drillMode; }

    public void setTeammates(List<ModBotAgent> teammates) {
        this.teammates = teammates != null ? teammates : Collections.emptyList();
    }

    public boolean isHackerMode() {
        return profile.getTier() == Tier.HACKER;
    }

    public boolean hasSpeedCheat() {
        return profile.getTier() == Tier.HACKER
                || (profile.getTier() == Tier.CUSTOM && settings.isCustomSpeedBoost())
                || (isDummyMode() && settings.isDummySpeedBoost());
    }

    public boolean hasNoKnockback() {
        return profile.getTier() == Tier.HACKER
                || (profile.getTier() == Tier.CUSTOM && settings.isCustomNoKnockback())
                || (isDummyMode() && settings.isDummyNoKnockback());
    }

    public double getEffectiveAccuracy() {
        if (isHackerMode()) return 1.0;
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomAccuracy() != null) {
            return settings.getCustomAccuracy();
        }
        return profile.getAimAccuracy();
    }

    public int getEffectiveCrystalSpeedTicks() {
        if (isHackerMode()) return 0;
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomCrystalSpeedTicks() != null) {
            return Math.max(0, settings.getCustomCrystalSpeedTicks());
        }
        return Math.max(2, profile.getCrystalSpeedTicks());
    }

    public int getEffectiveCps() {
        if (isHackerMode()) return 20;
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomCps() != null) {
            return settings.getCustomCps();
        }
        return profile.getCps();
    }

    private int getEffectiveRetotemDelayTicks() {
        if (isDummyMode()) return Math.max(0, settings.getDummyRetotemTicks());
        if (isHackerMode()) return 0;
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomRetotemDelayTicks() != null) {
            return Math.max(0, settings.getCustomRetotemDelayTicks());
        }
        int min = Math.max(0, profile.getRetotemMinTicks());
        int max = Math.max(min, profile.getRetotemMaxTicks());
        return timer.getRetotemDelayTicks(min, max);
    }

    private int rollReactionTicks() {
        if (isHackerMode()) return 1;
        int minMs = profile.getReactionMinMs();
        int maxMs = profile.getReactionMaxMs();
        if (profile.getTier() == Tier.CUSTOM && settings.getCustomReactionMs() != null) {
            int base = settings.getCustomReactionMs();
            minMs = Math.max(0, (int) (base * 0.85));
            maxMs = Math.min(1000, (int) (base * 1.15));
        }
        int delayMs = timer.getReactionDelayMs(minMs, maxMs);
        return Math.max(1, (int) Math.round(delayMs / 50.0));
    }

    public void notifyBotPoppedTotem() {
        if (tracker != null) {
            tracker.getBotStats().recordTotemPop();
        }
        botPopHistoryTicks.addLast(ageTicks);
        while (!botPopHistoryTicks.isEmpty() && (ageTicks - botPopHistoryTicks.peekFirst()) > 95) {
            botPopHistoryTicks.pollFirst();
        }
        boolean poppedAfterOwnBlast = (ageTicks - lastBotSelfBlastTick) <= 12;
        if (!isHackerMode() && (poppedAfterOwnBlast || botPopHistoryTicks.size() >= 2)) {
            int dur = botPopHistoryTicks.size() >= 2 ? 45 : 32;
            cautionResetTicks = Math.max(cautionResetTicks, dur);
        }
        if (isInstantAutoTotem()) {
            instantHackerAutoTotem();
        }
        MojangModRuntime.broadcastModEquipment(bot);
    }

    public void notifyOpponentPoppedTotem() {
        this.opponentRecentlyPoppedTicks = 40;
    }

    public void notifyOpponentCrystalActivity(Vec3 crystalLoc) {
        this.opponentCrystalActivityTicks.addLast(ageTicks);
        if (crystalLoc != null) {
            this.lastOpponentCrystalVec = crystalLoc;
        }
    }

    // ==================== MAIN TICK LOOP (1:1 WITH CpvpBot + BotBrain) ====================

    public void tick() {
        if (eliminated || !((Entity) bot).isAlive()) return;
        ageTicks++;
        ticksSinceLastPearl++;
        if (cautionResetTicks > 0) cautionResetTicks--;
        if (opponentShieldBrokenTicks > 0) opponentShieldBrokenTicks--;
        if (opponentRecentlyPoppedTicks > 0) opponentRecentlyPoppedTicks--;
        if (opponentCrystalSpamTicks > 0) opponentCrystalSpamTicks--;
        if (pendingSelfCrystalTicks > 0) {
            pendingSelfCrystalTicks--;
            if (pendingSelfCrystalTicks == 0) {
                pendingSelfCrystalLoc = null;
            }
        }

        if (ageTicks <= 2) {
            if (bot.connection instanceof FakePacketListener fpl) {
                fpl.markFakeClientLoaded();
            }
            FakePacketListener.clearSpawnInvulnerability(bot);
        }

        boolean wasJustHurt = ((LivingEntity) bot).hurtTime >= 8;
        if (wasJustHurt) {
            lastDamageTick = ageTicks;
        }
        Vec3 preVel = ((Entity) bot).getDeltaMovement();

        // Re-apply vanilla melee knockback captured from ClientboundSetEntityMotionPacket
        // (vanilla Player.causeExtraKnockback sends that packet to the target and resets deltaMovement)
        boolean appliedMeleeKb = false;
        if (bot.connection instanceof FakePacketListener fpl) {
            Vec3 pendingKb = fpl.consumePendingKnockbackMotion();
            if (pendingKb != null && !hasNoKnockback()) {
                Vec3 curVel = ((Entity) bot).getDeltaMovement();
                if (pendingKb.distanceToSqr(curVel) > 1.0e-5) {
                    ((Entity) bot).setDeltaMovement(pendingKb);
                    if (pendingKb.y > 0.05) {
                        ((Entity) bot).setOnGround(false);
                    }
                    ((LivingEntity) bot).zza = 0.0f;
                    ((Entity) bot).setSprinting(false);
                    appliedMeleeKb = true;
                    wasJustHurt = true;
                    lastDamageTick = ageTicks;
                }
            }
        }

        bot.doTick();

        // Anti-KB cheat for Hacker / Custom / Dummy Bot with Anti-KB
        if (hasNoKnockback() && (wasJustHurt || ((LivingEntity) bot).hurtTime >= 7)) {
            Vec3 cur = ((Entity) bot).getDeltaMovement();
            ((Entity) bot).setDeltaMovement(preVel.x * 0.15, Math.min(cur.y, 0.08), preVel.z * 0.15);
        }

        if (appliedMeleeKb || wasJustHurt || ((LivingEntity) bot).hurtTime >= 8) {
            lastDamageTick = ageTicks;
            MojangModRuntime.broadcastModMotion(bot);
        }

        if (ageTicks == 1 || ageTicks == 4 || ageTicks % 20 == 0) {
            MojangModRuntime.broadcastModEquipment(bot);
        }

        if (opponent == null || !((Entity) opponent).isAlive()) {
            return;
        }

        // Passive Drill Dummy behavior (1:1 with CrystalSpeedDrill, AnchorDrill, HitCrystalDrill)
        if (passive) {
            tickPassiveDrillDummy();
            return;
        }

        if (isInstantAutoTotem()) {
            instantHackerAutoTotem();
        }
        if (hasSpeedCheat() && ageTicks % 30 == 1) {
            Holder<MobEffect> spd = ModVersionCompat.getSpeedEffect();
            if (spd != null) ((LivingEntity) bot).addEffect(new MobEffectInstance(spd, 80, isHackerMode() ? 2 : 1, false, false));
            if (isHackerMode() && settings.isEnablePotions()) {
                Holder<MobEffect> str = ModVersionCompat.getStrengthEffect();
                if (str != null) ((LivingEntity) bot).addEffect(new MobEffectInstance(str, 80, 1, false, false));
            }
        }

        // Customizable Dummy Bot mode (1:1 with Paper BotBrain.tickDummyMode + MovementController.tickDummy)
        if (isDummyMode()) {
            tickDummyMode();
            if (isInstantAutoTotem()) {
                instantHackerAutoTotem();
            }
            return;
        }

        // 1. Update Perception & Combat Posture (1:1 with Perception.java)
        updatePerception();

        // 2. Continuous movement, anti-crystal cover seeking, circle-strafe & 3D BFS hole escape
        tickMovement();

        // 3. Priority 100: Offhand Totem replenishment (1:1 with TotemAction.java)
        if (!hasOffhandTotem(bot)) {
            if (settings.isInfiniteTotems() || countInventoryTotems(bot) > 0) {
                if (((LivingEntity) bot).isUsingItem()) {
                    ((LivingEntity) bot).stopUsingItem();
                    currentlyEating = false;
                }
                if (tickTotemAction()) {
                    return;
                }
            }
        } else {
            retotemTimer = -1;
        }

        // 4. Ongoing multi-tick actions (Pearl, Gapple eating, Potion splash, Crystal chain, or Anchor sequence)
        if (pearlPhase != PearlPhase.IDLE) {
            if (!tickPearlSequence()) {
                applyActionCooldown();
            }
            return;
        }
        if (currentlyEating) {
            if (!tickHealAction()) {
                applyActionCooldown();
            }
            return;
        }
        if (pendingPotionEffect != null) {
            if (!tickPotionAction()) {
                applyActionCooldown();
            }
            return;
        }
        if (pendingCrystalBase != null || breakCooldownTicks > 0) {
            if (!tickOngoingCrystalChain()) {
                applyActionCooldown();
            }
            return;
        }
        if (anchorStep != AnchorStep.DONE && targetAnchorPos != null) {
            if (!tickAnchorSequence()) {
                applyActionCooldown();
            }
            return;
        }

        // Ongoing multi-tick jump-crit melee preparation
        if (preparingCrit) {
            boolean useAxe = isOpponentShieldReacted() && settings.isEnableAxe() && findHotbarSlot(Items.NETHERITE_AXE) >= 0;
            if (!executeMeleeAttack(useAxe)) {
                applyActionCooldown();
            }
            return;
        }

        if (actionCooldownTicks > 0) {
            actionCooldownTicks--;
            return;
        }

        // 5. Utility-scored action selection with +6.0 hysteresis (1:1 with BotBrain.java)
        executeBestUtilityAction();

        if (isHackerMode()) {
            instantHackerAutoTotem();
        }
    }

    private void tickPassiveDrillDummy() {
        // Always keep dummy alive & replenished with totems and full health
        if (((LivingEntity) bot).getHealth() < ((LivingEntity) bot).getMaxHealth()) {
            ((LivingEntity) bot).setHealth(((LivingEntity) bot).getMaxHealth());
        }
        if (!hasOffhandTotem(bot)) {
            bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            MojangModRuntime.broadcastModEquipment(bot);
        }
        double dx = ((Entity) opponent).getX() - ((Entity) bot).getX();
        double dy = (((Entity) opponent).getY() + ((Entity) opponent).getEyeHeight() * 0.8) - ((Entity) bot).getEyeY();
        double dz = ((Entity) opponent).getZ() - ((Entity) bot).getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(0.01, Math.hypot(dx, dz))));
        MojangModRuntime.setModLook(bot, yaw, clampPitch(pitch));

        if (drillMode == DrillType.CRYSTAL_SPEED) {
            // Strafe side-to-side scaled by DrillIntensity (1:1 with CrystalSpeedDrill)
            strafeTicks--;
            if (strafeTicks <= 0) {
                strafeDir = -strafeDir;
                strafeTicks = Math.max(8, (int) Math.round(25.0 / drillIntensityMultiplier));
            }
            double dist = Math.hypot(dx, dz);
            float forward = (dist > 5.0) ? 0.5f : (dist < 2.2 ? -0.4f : 0.0f);
            float strafeSpeed = (float) Math.min(1.0, 0.7 * drillIntensityMultiplier);
            MojangModRuntime.setModMovement(bot, strafeDir * strafeSpeed, forward, false, false);
        } else if (drillMode == DrillType.HIT_CRYSTAL) {
            // 1:1 with HitCrystalDrill
            strafeTicks--;
            if (strafeTicks <= 0) {
                strafeDir = -strafeDir;
                strafeTicks = Math.max(8, (int) Math.round(22.0 / drillIntensityMultiplier));
            }
            double dist = Math.hypot(dx, dz);
            float forward = (dist > 4.2) ? 0.65f : (dist < 2.0 ? -0.35f : 0.15f);
            float strafeSpeed = (float) Math.min(1.0, 0.55 * drillIntensityMultiplier);
            MojangModRuntime.setModMovement(bot, strafeDir * strafeSpeed, forward, false, dist > 4.8);
        } else {
            MojangModRuntime.setModMovement(bot, 0.0f, 0.0f, false, false);
        }
    }

    /**
     * Customizable Dummy Bot AI (1:1 with Paper BotBrain.tickDummyMode + MovementController.tickDummy).
     * Never attacks, places crystals/anchors, or pearls.
     */
    private void tickDummyMode() {
        // 1. Optional Auto-Heal (after 2s / 40 ticks without taking damage)
        if (settings.isDummyAutoHeal() && (ageTicks - lastDamageTick) >= 40) {
            float maxHp = ((LivingEntity) bot).getMaxHealth();
            if (((LivingEntity) bot).getHealth() < maxHp) {
                ((LivingEntity) bot).setHealth(maxHp);
                ((Entity) bot).clearFire();
            }
        }

        // 2. Movement & Look
        tickDummyMovement();

        // 3. Totem management (NONE / USE_LOADOUT / INFINITE with exact dummyRetotemTicks)
        if (canBotUseTotems() && !hasOffhandTotem(bot)) {
            if (hasDummyInfiniteTotems() || countInventoryTotems(bot) > 0) {
                if (((LivingEntity) bot).isUsingItem()) {
                    ((LivingEntity) bot).stopUsingItem();
                    dummyEating = false;
                }
                tickTotemAction();
                return;
            }
        } else {
            retotemTimer = -1;
        }

        // 4. Optional Gapple Eating
        if (settings.isDummyEatGapples() && settings.isEnableGapples()) {
            if (dummyEating) {
                if (!((LivingEntity) bot).isUsingItem()) {
                    dummyEating = false;
                    int swordSlot = findSwordSlot();
                    if (swordSlot >= 0) selectHotbarSlot(swordSlot);
                    MojangModRuntime.broadcastModEquipment(bot);
                }
            } else if (((LivingEntity) bot).getHealth() <= 12.0f && ((LivingEntity) bot).getAbsorptionAmount() <= 2.0f) {
                int appleSlot = findHotbarSlot(Items.ENCHANTED_GOLDEN_APPLE);
                if (appleSlot < 0) appleSlot = findHotbarSlot(Items.GOLDEN_APPLE);
                if (appleSlot >= 0) {
                    selectHotbarSlot(appleSlot);
                    ((LivingEntity) bot).startUsingItem(InteractionHand.MAIN_HAND);
                    MojangModRuntime.broadcastModEquipment(bot);
                    dummyEating = true;
                }
            }
        }
    }

    private void tickDummyMovement() {
        Vec3 botPos = ModVersionCompat.getPosition(bot);
        Vec3 oppPos = ModVersionCompat.getPosition(opponent);
        var mode = settings.getDummyMovement();

        float lookYaw = ((Entity) bot).getYRot();
        if (settings.isDummyLookAtPlayer() || mode == BotSettings.DummyMovement.STRAFE) {
            float[] angles = calculateHumanLookAngles(new Vec3(oppPos.x, oppPos.y + 1.25, oppPos.z), 1.0, 70.0f);
            lookYaw = angles[0];
            MojangModRuntime.setModLook(bot, angles[0], angles[1]);
        }

        BlockPos botFeet = ((Entity) bot).blockPosition();
        if (((Entity) bot).isInWater() || level.getBlockState(botFeet).liquid()) {
            ((Entity) bot).setShiftKeyDown(false);
            Vec3 vel = ((Entity) bot).getDeltaMovement();
            if (vel.y < 0.15) ((Entity) bot).setDeltaMovement(vel.x, 0.22, vel.z);
            MojangModRuntime.setModMovement(bot, 0.0f, 0.5f, true, false);
            return;
        }

        if (mode == BotSettings.DummyMovement.STAND_STILL) {
            ((Entity) bot).setShiftKeyDown(false);
            MojangModRuntime.setModMovement(bot, 0.0f, 0.0f, false, false);
            return;
        }

        if (mode == BotSettings.DummyMovement.STRAFE) {
            if (strafeTicks <= 0) {
                strafeTicks = 18 + random.nextInt(18);
                strafeDir = (strafeDir >= 0.0f) ? -1.0f : 1.0f;
            }
            strafeTicks--;
            double dist = botPos.distanceTo(oppPos);
            float forward = dist > 4.6 ? 0.65f : (dist < 2.6 ? -0.45f : 0.0f);
            applyWallSafeMovement(botPos, oppPos, lookYaw, strafeDir * 0.85f, forward, false, false, false, true);
            return;
        }

        // WANDER or BUNNY_HOP: mindless roaming inside an 11-block leash around arenaCenter
        if (dummyPauseTicks > 0) {
            dummyPauseTicks--;
            ((Entity) bot).setShiftKeyDown(false);
            MojangModRuntime.setModMovement(bot, 0.0f, 0.0f, false, false);
            return;
        }

        Vec3 anchor = arenaCenter != null ? arenaCenter : oppPos;
        double dxAnchor = anchor.x - botPos.x;
        double dzAnchor = anchor.z - botPos.z;
        double distFromAnchorSq = dxAnchor * dxAnchor + dzAnchor * dzAnchor;

        if (dummyWanderTicks <= 0 || ((Entity) bot).horizontalCollision || distFromAnchorSq > 121.0) {
            if (mode == BotSettings.DummyMovement.WANDER
                    && distFromAnchorSq <= 100.0 && !((Entity) bot).horizontalCollision
                    && random.nextDouble() < 0.22) {
                dummyPauseTicks = 10 + random.nextInt(16);
                dummyWanderTicks = 0;
                MojangModRuntime.setModMovement(bot, 0.0f, 0.0f, false, false);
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
            lookYaw = stepAngle(((Entity) bot).getYRot(), dummyWanderYaw, 35.0f);
            float lookPitch = stepAngle(((Entity) bot).getXRot(), 0.0f, 20.0f);
            MojangModRuntime.setModLook(bot, lookYaw, lookPitch);
        }

        double rad = Math.toRadians(dummyWanderYaw);
        double wx = -Math.sin(rad);
        double wz = Math.cos(rad);
        float[] local = computeLocalMovement(lookYaw, wx, wz);
        float speedScale = (mode == BotSettings.DummyMovement.BUNNY_HOP) ? 0.90f : 0.72f;

        boolean jump = false;
        if (mode == BotSettings.DummyMovement.BUNNY_HOP) {
            if (dummyJumpCooldown > 0) {
                dummyJumpCooldown--;
            } else if (((Entity) bot).onGround()) {
                jump = true;
                dummyJumpCooldown = 12 + random.nextInt(13);
            }
        }

        applyWallSafeMovement(botPos, oppPos, lookYaw,
                local[0] * speedScale, local[1] * speedScale,
                jump, mode == BotSettings.DummyMovement.BUNNY_HOP, false, true);
    }

    private void updatePerception() {
        Vec3 botPos = ModVersionCompat.getPosition(bot);
        Vec3 oppPos = ModVersionCompat.getPosition(opponent);
        double dist = botPos.distanceTo(oppPos);
        this.opponentGainingDistance = (prevOppDist > 0.0 && dist > prevOppDist + 0.12 && dist > 4.2);
        this.prevOppDist = dist;

        Vec3 oppVel = ((Entity) opponent).getDeltaMovement();
        this.opponentInAir = !((Entity) opponent).onGround() && Math.abs(oppVel.y) > 0.08;
        this.opponentEating = ((LivingEntity) opponent).isUsingItem();

        // Check if opponent is looking away from bot (1:1 with Perception.java: dot < 0.45)
        Vec3 oppLook = ((Entity) opponent).getLookAngle();
        double lookLen = Math.hypot(oppLook.x, oppLook.z);
        Vec3 oppToBot = botPos.subtract(oppPos);
        double horizLen = Math.hypot(oppToBot.x, oppToBot.z);
        if (horizLen > 0.03 && lookLen > 0.01) {
            double dot = ((oppLook.x / lookLen) * (oppToBot.x / horizLen)) + ((oppLook.z / lookLen) * (oppToBot.z / horizLen));
            this.opponentLookingAway = dot < 0.45;
        } else {
            this.opponentLookingAway = false;
        }

        // Check opponent shield reaction (rising-edge threshold roll, 1:1 with Perception.java)
        boolean nowShield = ((LivingEntity) opponent).isBlocking();
        if (nowShield && !this.opponentShieldUp) {
            shieldReactionThreshold = rollReactionTicks();
            shieldSeenTicks = 1;
        } else if (nowShield) {
            shieldSeenTicks++;
        } else {
            shieldSeenTicks = 0;
        }
        this.opponentShieldUp = nowShield;

        // Check opponent missing totem in BOTH hands (1:1 with Perception.java)
        ItemStack oppMainStack = ((LivingEntity) opponent).getMainHandItem();
        boolean oppHasAnyTotem = hasOffhandTotem(opponent)
                || (oppMainStack != null && !oppMainStack.isEmpty() && oppMainStack.getItem() == Items.TOTEM_OF_UNDYING);
        boolean nowNoTotem = !oppHasAnyTotem;
        if (nowNoTotem && !this.opponentHasNoTotem) {
            noTotemReactionThreshold = rollReactionTicks();
            noTotemSeenTicks = 1;
        } else if (nowNoTotem) {
            noTotemSeenTicks++;
        } else {
            noTotemSeenTicks = 0;
        }
        this.opponentHasNoTotem = nowNoTotem;

        // Check opponent fumbling (1:1 with Perception.java line 212!)
        boolean nowFumbling = opponentHasNoTotem || opponentEating || (opponentLookingAway && dist < 4.5) || opponentInAir;
        if (nowFumbling && !this.opponentFumbling) {
            fumbleReactionThreshold = rollReactionTicks();
            fumbleSeenTicks = 1;
        } else if (nowFumbling) {
            fumbleSeenTicks++;
        } else {
            fumbleSeenTicks = 0;
        }
        this.opponentFumbling = nowFumbling;

        // Check threat crystals near bot (rising-edge threshold roll, 1:1 with Perception.java)
        boolean nowThreat = hasAnyNearbyCrystal(5.0);
        if (nowThreat) {
            if (!hadThreatCrystal) {
                threatCrystalReactionThreshold = rollReactionTicks();
                threatCrystalSeenTicks = 1;
            } else {
                threatCrystalSeenTicks++;
            }
        } else {
            threatCrystalSeenTicks = 0;
        }
        this.hadThreatCrystal = nowThreat;

        // Rolling crystal spam window (55 ticks = 2.75s, 1:1 with Perception.java)
        while (!opponentCrystalActivityTicks.isEmpty() && (ageTicks - opponentCrystalActivityTicks.peekFirst()) > 55) {
            opponentCrystalActivityTicks.pollFirst();
        }
        if (opponentCrystalActivityTicks.size() >= 3 || (opponentCrystalActivityTicks.size() >= 2 && nowThreat)) {
            opponentCrystalSpamTicks = Math.max(opponentCrystalSpamTicks, 45);
        }
        this.opponentCrystalSpamming = opponentCrystalSpamTicks > 0;

        // Direct path blocked check + StuckDetector update
        boolean inHole = isEntityInHole(bot);
        boolean inFluid = ((Entity) bot).isInWater() || ((Entity) bot).isInLava();
        double yBelowOpp = oppPos.y - botPos.y;
        boolean horizColliding = ((Entity) bot).horizontalCollision;
        this.directPathBlocked = isDirectStepBlocked(((Entity) bot).blockPosition(), oppPos.x - botPos.x, oppPos.z - botPos.z)
                || (horizColliding && (dist > 1.35 || inHole || yBelowOpp > 0.45));
        boolean nmsTryingMove = Math.abs(((LivingEntity) bot).zza) > 0.18f
                || Math.abs(((LivingEntity) bot).xxa) > 0.18f || horizColliding;
        boolean wantsAdvance = (dist > 2.0 || yBelowOpp > 0.45 || directPathBlocked || (inHole && dist > 1.2));
        boolean ceilingBlocked = !isPassable(level, ((Entity) bot).blockPosition().above(2)) && (dist > 3.0 || yBelowOpp > 0.65);
        stuckDetector.update(botPos.x, botPos.z, wantsAdvance && (nmsTryingMove || directPathBlocked || (inHole && yBelowOpp > 0.65)),
                inFluid, yBelowOpp, inHole, ceilingBlocked);

        Vec3 threatVec = lastOpponentCrystalVec != null ? lastOpponentCrystalVec : oppPos;
        this.botBehindCover = checkBehindCover(botPos, threatVec);
        Tier tier = profile.getTier();
        if ((opponentCrystalSpamming || nowThreat) && tier != Tier.BEGINNER && tier != Tier.NOVICE) {
            if (ageTicks % 4 == 0 || antiCrystalCoverSpot == null) {
                this.antiCrystalCoverSpot = findBestAntiCrystalCoverSpot(botPos, oppPos, threatVec);
            }
        } else {
            this.antiCrystalCoverSpot = null;
        }

        this.combatPosture = resolveCombatPosture(dist);
    }

    private boolean hasAnyNearbyCrystal(double radius) {
        AABB box = ((Entity) bot).getBoundingBox().inflate(radius);
        for (EndCrystal ec : level.getEntitiesOfClass(EndCrystal.class, box)) {
            if (((Entity) ec).isAlive()) return true;
        }
        return false;
    }

    private CombatPosture resolveCombatPosture(double dist) {
        boolean outOfTotems = isBotOutOfTotems();
        if (outOfTotems) {
            if (isOpponentNoTotemReacted() && dist <= 3.5) {
                return CombatPosture.AGGRESSIVE_PUNISH;
            }
            return CombatPosture.CONSERVATIVE_OUT_OF_TOTEMS;
        }
        if (isOpponentNoTotemReacted() && dist <= 5.0) {
            return CombatPosture.AGGRESSIVE_PUNISH;
        }
        if (!isHackerMode() && cautionResetTicks > 0) {
            return CombatPosture.CAUTION_RESET;
        }
        float oppEffHp = ((LivingEntity) opponent).getHealth() + ((LivingEntity) opponent).getAbsorptionAmount();
        if (isHackerMode() || isOpponentFumbleReacted() || opponentRecentlyPoppedTicks > 0
                || opponentShieldBrokenTicks > 0 || oppEffHp <= 8.5f) {
            return CombatPosture.AGGRESSIVE_PUNISH;
        }
        if (profile.getTier().isHighSkill() && opponentCrystalSpamming) {
            boolean anchorsReady = settings.isEnableAnchors() && profile.isUseAnchors()
                    && findHotbarSlot(Items.RESPAWN_ANCHOR) >= 0 && findHotbarSlot(Items.GLOWSTONE) >= 0;
            if (anchorsReady && dist <= 5.2 && (botBehindCover || isEntityInHole(bot) || antiCrystalCoverSpot == null)) {
                return CombatPosture.ANCHOR_COUNTER;
            }
            return CombatPosture.ANTI_CRYSTAL_EVADE;
        }
        return CombatPosture.BALANCED;
    }

    private boolean isOpponentShieldReacted() {
        return opponentShieldUp && shieldSeenTicks >= shieldReactionThreshold;
    }

    private boolean isOpponentNoTotemReacted() {
        return opponentHasNoTotem && noTotemSeenTicks >= noTotemReactionThreshold;
    }

    private boolean isOpponentFumbleReacted() {
        return opponentFumbling && fumbleSeenTicks >= fumbleReactionThreshold;
    }

    private boolean isThreatCrystalReacted() {
        return hadThreatCrystal && threatCrystalSeenTicks >= threatCrystalReactionThreshold;
    }

    private boolean isBotOutOfTotems() {
        return !settings.isInfiniteTotems() && countInventoryTotems(bot) == 0 && !hasOffhandTotem(bot);
    }

    private static boolean hasOffhandTotem(ServerPlayer p) {
        ItemStack off = ((LivingEntity) p).getOffhandItem();
        return off != null && !off.isEmpty() && off.getItem() == Items.TOTEM_OF_UNDYING;
    }

    private void applyActionCooldown() {
        if (isHackerMode()) {
            actionCooldownTicks = 0;
            return;
        }
        int targetCps = getEffectiveCps();
        long intervalMs = timer.getNextClickDelayMs(targetCps);
        int baseTicks = Math.max(0, (int) Math.round(intervalMs / 50.0) - 1);
        if (cautionResetTicks > 0) {
            baseTicks += 2;
        }
        actionCooldownTicks = baseTicks;
    }

    // ==================== 1. TOTEM ACTION (1:1 WITH TotemAction.java) ====================

    void instantHackerAutoTotem() {
        if (!canBotUseTotems() || hasOffhandTotem(bot)) return;
        if (hasDummyInfiniteTotems()) {
            bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            MojangModRuntime.broadcastModEquipment(bot);
            return;
        }
        Inventory inv = bot.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack it = inv.getItem(i);
            if (it != null && !it.isEmpty() && it.getItem() == Items.TOTEM_OF_UNDYING) {
                it.shrink(1);
                if (it.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                MojangModRuntime.broadcastModEquipment(bot);
                break;
            }
        }
    }

    private boolean tickTotemAction() {
        if (!canBotUseTotems()) {
            retotemTimer = -1;
            return false;
        }
        if (retotemTimer < 0) {
            int delay = getEffectiveRetotemDelayTicks();
            boolean exactDelay = isDummyMode() || isHackerMode()
                    || (profile.getTier() == Tier.CUSTOM && settings.getCustomRetotemDelayTicks() != null);
            if (!exactDelay && timer.rollMistake(profile.getMistakeChance() * 0.5)) {
                delay += 4;
            }
            retotemTimer = delay;
        }
        if (retotemTimer > 0) {
            retotemTimer--;
            return true;
        }

        if (hasDummyInfiniteTotems()) {
            bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        } else {
            Inventory inv = bot.getInventory();
            for (int i = 0; i < 36; i++) {
                ItemStack it = inv.getItem(i);
                if (it != null && !it.isEmpty() && it.getItem() == Items.TOTEM_OF_UNDYING) {
                    it.shrink(1);
                    if (it.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                    bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                    break;
                }
            }
        }

        // Double-hand totem on high tiers when critically low HP or caution reset, UNLESS opponent is fumbling or bot is dummy
        if (!isDummyMode() && profile.getTier().isHighSkill() && !opponentFumbling
                && (((LivingEntity) bot).getHealth() <= 6.0f || cautionResetTicks > 0)) {
            int hotbarTotem = findHotbarSlot(Items.TOTEM_OF_UNDYING);
            if (hotbarTotem < 0) {
                Inventory inv = bot.getInventory();
                int swapSlot = findHotbarSlot(Items.AIR);
                if (swapSlot < 0) swapSlot = findHotbarSlot(Items.EXPERIENCE_BOTTLE);
                if (swapSlot >= 0) {
                    for (int i = 9; i < 36; i++) {
                        ItemStack cand = inv.getItem(i);
                        if (cand != null && !cand.isEmpty() && cand.getItem() == Items.TOTEM_OF_UNDYING) {
                            ItemStack displaced = inv.getItem(swapSlot);
                            inv.setItem(swapSlot, cand);
                            inv.setItem(i, displaced);
                            hotbarTotem = swapSlot;
                            break;
                        }
                    }
                }
            }
            if (hotbarTotem >= 0) {
                selectHotbarSlot(hotbarTotem);
            }
        }

        MojangModRuntime.broadcastModEquipment(bot);
        retotemTimer = -1;
        return false;
    }

    // ==================== 2. MOVEMENT & HOLE-ESCAPE BFS (1:1 WITH MovementController.java) ====================

    private void tickMovement() {
        Vec3 botPos = ModVersionCompat.getPosition(bot);
        Vec3 oppPos = ModVersionCompat.getPosition(opponent);
        double bx = botPos.x, by = botPos.y, bz = botPos.z;
        double ox = oppPos.x, oy = oppPos.y, oz = oppPos.z;
        double dist = botPos.distanceTo(oppPos);
        Tier tier = profile.getTier();
        boolean isHighTier = tier.isHighSkill();
        float maxTurn = getMaxTurnSpeed(tier);

        // 1. Head look update (1:1 with MovementController.java lines 224-258)
        float currentYaw;
        if (pearlPhase == PearlPhase.AIM_HOLD || pearlPhase == PearlPhase.THROW) {
            float flickSpeed = Math.max(95.0f, maxTurn * 1.15f);
            float ny = stepAngle(((Entity) bot).getYRot(), plannedPearlYaw, flickSpeed);
            float np = clampPitch(stepAngle(((Entity) bot).getXRot(), plannedPearlPitch, flickSpeed));
            MojangModRuntime.setModLook(bot, ny, np);
            currentYaw = ny;
        } else if (pendingPotionEffect != null) {
            currentYaw = ((Entity) bot).getYRot();
            MojangModRuntime.setModLook(bot, currentYaw, 85.0f);
        } else if (((LivingEntity) bot).isUsingItem() || currentlyEating) {
            float[] angles = calculateHumanLookAngles(new Vec3(ox, oy + 0.35, oz), 0.72, Math.min(25.0f, maxTurn));
            MojangModRuntime.setModLook(bot, angles[0], angles[1]);
            currentYaw = angles[0];
        } else {
            Vec3 aimTarget = new Vec3(ox, oy + 1.25, oz);
            if (tier == Tier.EXPERT || tier == Tier.COMPETITIVE || tier == Tier.HACKER || tier == Tier.CUSTOM) {
                Vec3 oppVel = ((Entity) opponent).getDeltaMovement();
                if (oppVel.horizontalDistanceSqr() > 0.002) {
                    double mult = isHackerMode() ? 1.8 : 1.5;
                    aimTarget = aimTarget.add(oppVel.x * mult, 0.0, oppVel.z * mult);
                }
            }
            float[] angles = calculateHumanLookAngles(aimTarget, getEffectiveAccuracy(), maxTurn);
            MojangModRuntime.setModLook(bot, angles[0], angles[1]);
            currentYaw = angles[0];
        }

        // Pause forward wall-pushing while actively aiming & releasing a pearl
        if (pearlPhase == PearlPhase.AIM_HOLD || pearlPhase == PearlPhase.THROW) {
            ((Entity) bot).setShiftKeyDown(false);
            MojangModRuntime.setModMovement(bot, 0.0f, 0.0f, false, false);
            return;
        }

        // Water & liquid swim handling (1:1 with MovementController.java lines 267-278)
        BlockPos botFeet = ((Entity) bot).blockPosition();
        boolean inWater = ((Entity) bot).isInWater() || level.getBlockState(botFeet).liquid();
        if (inWater) {
            ((Entity) bot).setShiftKeyDown(false);
            Vec3 vel = ((Entity) bot).getDeltaMovement();
            if (vel.y < 0.15) {
                ((Entity) bot).setDeltaMovement(vel.x, 0.22, vel.z);
            }
            MojangModRuntime.setModMovement(bot, 0.0f, 1.0f, true, true);
            return;
        }

        // Reactive strafe flip when taking damage (1:1 with MovementController.java lines 280-285)
        int hurtTime = ((LivingEntity) bot).hurtTime;
        if (hurtTime == 9 && random.nextDouble() < profile.getStrafeFrequency()) {
            strafeDir = (strafeDir == 0.0f) ? (random.nextBoolean() ? 1.0f : -1.0f) : -strafeDir;
            strafeTicks = 8 + random.nextInt(14);
        }

        // Respect vanilla knockback stun on initial hit-impact and while launched mid-air
        if (!hasNoKnockback() && (hurtTime >= 9 || (hurtTime > 6 && !((Entity) bot).onGround()))) {
            ((Entity) bot).setShiftKeyDown(false);
            MojangModRuntime.setModMovement(bot, strafeDir * 0.4f, 0.0f, false, false);
            return;
        }

        // Natural backpedal + strafe while eating golden apple
        if (((LivingEntity) bot).isUsingItem() || currentlyEating) {
            updateStrafeTimer();
            applyWallSafeMovement(botPos, oppPos, currentYaw,
                    strafeDir * 0.85f, dist < 7.0 ? -0.65f : 0.0f,
                    false, false, botBehindCover || isEntityInHole(bot), false);
            return;
        }

        // Threat crystal active diagonal evasion (1:1 with MovementController.java lines 307-337, Novice+)
        if (tier != Tier.BEGINNER && isThreatCrystalReacted()) {
            EndCrystal closestThreat = null;
            double minCrystalDist = Double.MAX_VALUE;
            AABB tBox = ((Entity) bot).getBoundingBox().inflate(5.0);
            for (EndCrystal ec : level.getEntitiesOfClass(EndCrystal.class, tBox)) {
                if (!((Entity) ec).isAlive()) continue;
                double cDist = ModVersionCompat.getPosition(ec).distanceTo(botPos);
                if (cDist < minCrystalDist) {
                    minCrystalDist = cDist;
                    closestThreat = ec;
                }
            }
            double threatRadius = isBotOutOfTotems() ? 3.2 : (isHighTier ? 2.4 : 1.6);
            if (closestThreat != null && minCrystalDist < threatRadius) {
                double ax = bx - ((Entity) closestThreat).getX();
                double az = bz - ((Entity) closestThreat).getZ();
                double aLen = Math.hypot(ax, az);
                if (aLen < 0.1) {
                    ax = bx - ox;
                    az = bz - oz;
                    aLen = Math.max(0.1, Math.hypot(ax, az));
                }
                ax /= aLen;
                az /= aLen;
                double sx = -az * (strafeDir == 0.0f ? 1.0f : strafeDir);
                double sz = ax * (strafeDir == 0.0f ? 1.0f : strafeDir);
                float[] local = computeLocalMovement(currentYaw, ax * 0.8 + sx * 0.5, az * 0.8 + sz * 0.5);
                applyWallSafeMovement(botPos, oppPos, currentYaw, local[0], local[1],
                        false, false, isHighTier && botBehindCover, false);
                return;
            }
        }

        // Self-crystal detonation step-back while pendingSelfCrystalLoc is active (1:1 with MovementController.java lines 346-364, Novice+)
        if (tier != Tier.BEGINNER && pendingSelfCrystalLoc != null) {
            double cDist = botPos.distanceTo(pendingSelfCrystalLoc);
            double rawSelf = calculateRawExplosionDamage(level, pendingSelfCrystalLoc, bot, 12.0);
            boolean safeIFrames = hasSafeExplosionIFrames(bot, rawSelf);
            if (cDist < 2.4 && !botBehindCover && !safeIFrames) {
                updateStrafeTimer();
                float[] localMove = computeLocalMovement(currentYaw, bx - pendingSelfCrystalLoc.x, bz - pendingSelfCrystalLoc.z);
                applyWallSafeMovement(botPos, oppPos, currentYaw,
                        localMove[0] * 0.45f + strafeDir * 0.35f, localMove[1],
                        false, false, false, false);
                return;
            }
        }

        // Smart hole & wall-obstacle exit navigation via 3D BFS (radius 6, 1:1 with MovementController.java lines 366-441)
        boolean oppAbove = (oy - by >= 0.45);
        boolean oppOutsideHole = oppAbove || dist > 1.85;
        boolean inHole = isEntityInHole(bot);
        boolean stayForAntiCrystal = (combatPosture == CombatPosture.ANTI_CRYSTAL_EVADE
                || combatPosture == CombatPosture.ANCHOR_COUNTER) && !oppAbove && dist <= 5.0 && !directPathBlocked;
        boolean needsObstacleEscape = (inHole || directPathBlocked || ((Entity) bot).horizontalCollision)
                && oppOutsideHole && !stayForAntiCrystal;
        if (needsObstacleEscape) {
            BlockPos oppBlock = ((Entity) opponent).blockPosition();
            int[] step;
            if (ageTicks - cachedBfsTick < 3
                    && botFeet.equals(cachedBfsBotPos) && oppBlock.equals(cachedBfsOppPos)) {
                step = cachedBfsStep;
            } else {
                step = findHoleEscapeStep(
                        (ix, iy, iz) -> isPassable(level, botFeet.offset(ix, iy, iz)),
                        (ix, iy, iz) -> isSolidFloor(level, botFeet.offset(ix, iy, iz)),
                        6,
                        ox - (botFeet.getX() + 0.5),
                        oy - botFeet.getY(),
                        oz - (botFeet.getZ() + 0.5),
                        bfsScratch
                );
                cachedBfsTick = ageTicks;
                cachedBfsBotPos = botFeet.immutable();
                cachedBfsOppPos = oppBlock.immutable();
                cachedBfsStep = step;
            }
            if (step != null) {
                updateStrafeTimer();
                double destX = botFeet.getX() + step[0] + 0.5;
                double destZ = botFeet.getZ() + step[2] + 0.5;
                if (step[1] > 0) {
                    // Two-phase ledge hop (jump cleanly without grinding wall face, then glide onto ledge)
                    double riseY = by - botFeet.getY();
                    if (riseY < 0.35) {
                        double cdx = (botFeet.getX() + 0.5) - bx;
                        double cdz = (botFeet.getZ() + 0.5) - bz;
                        float[] cl = computeLocalMovement(currentYaw, cdx, cdz);
                        float gx = Math.hypot(cdx, cdz) > 0.14 ? cl[0] * 0.35f : 0.0f;
                        float gz = Math.hypot(cdx, cdz) > 0.14 ? cl[1] * 0.35f : 0.0f;
                        ((Entity) bot).setShiftKeyDown(false);
                        MojangModRuntime.setModMovement(bot, gx, gz, ((Entity) bot).onGround(), false);
                    } else {
                        float[] local = computeLocalMovement(currentYaw, destX - bx, destZ - bz);
                        ((Entity) bot).setShiftKeyDown(false);
                        MojangModRuntime.setModMovement(bot, local[0], local[1], false, false);
                    }
                    return;
                } else {
                    float[] local = computeLocalMovement(currentYaw, destX - bx, destZ - bz);
                    applyWallSafeMovement(botPos, oppPos, currentYaw,
                            local[0] + (strafeDir * 0.08f), local[1],
                            false, dist > 3.2, false, false);
                    return;
                }
            } else {
                stuckDetector.forceStuck();
                double cdx = (botFeet.getX() + 0.5) - bx;
                double cdz = (botFeet.getZ() + 0.5) - bz;
                if (((Entity) bot).horizontalCollision && Math.hypot(cdx, cdz) > 0.12) {
                    float[] cl = computeLocalMovement(currentYaw, cdx, cdz);
                    ((Entity) bot).setShiftKeyDown(false);
                    MojangModRuntime.setModMovement(bot, cl[0] * 0.35f, cl[1] * 0.35f, false, false);
                } else {
                    ((Entity) bot).setShiftKeyDown(inHole && ((Entity) bot).onGround() && oppAbove);
                    MojangModRuntime.setModMovement(bot, 0.0f, 0.0f, false, false);
                }
                return;
            }
        }

        // Caution reset pacing (1:1 with MovementController.java lines 443-459)
        if (combatPosture == CombatPosture.CAUTION_RESET) {
            updateStrafeTimer();
            if (botBehindCover) {
                applyWallSafeMovement(botPos, oppPos, currentYaw, strafeDir * 0.45f, 0.0f, false, false, true, false);
                return;
            }
            float cf = (dist < 3.6) ? -0.85f : (dist <= 5.2 ? 0.0f : 0.45f);
            applyWallSafeMovement(botPos, oppPos, currentYaw, strafeDir * 0.75f, cf, false, false, false, false);
            return;
        }

        // Out-of-totems conservative spacing (1:1 with MovementController.java lines 461-506)
        if (isBotOutOfTotems()) {
            updateStrafeTimer();
            float hp = ((LivingEntity) bot).getHealth();
            boolean crystalMode = settings.isEnableCrystals() && !isOpponentNoTotemReacted();
            boolean aggroSafe = (hp >= 12.0f || isOpponentFumbleReacted() || isOpponentNoTotemReacted());
            if (botBehindCover && hadThreatCrystal && hp < 13.0f) {
                applyWallSafeMovement(botPos, oppPos, currentYaw, strafeDir * 0.45f, 0.0f, false, false, true, false);
                return;
            }
            float of;
            boolean os = false;
            if (crystalMode && aggroSafe) {
                if (dist < 2.9) of = -0.70f;
                else if (dist <= 4.3) of = 0.15f;
                else { of = 0.85f; os = true; }
            } else if (aggroSafe) {
                if (dist > 3.3) { of = 0.90f; os = true; }
                else if (dist >= 2.2) of = 0.40f;
                else of = -0.50f;
            } else {
                if (dist < 3.4) of = -0.85f;
                else if (dist <= 5.2) of = 0.15f;
                else { of = 0.65f; os = true; }
            }
            applyWallSafeMovement(botPos, oppPos, currentYaw, strafeDir, of, false, os, false, true);
            return;
        }

        // High-tier Anti-Crystal-Spam cover seeking & lateral flanking (1:1 with MovementController.java lines 508-543)
        if (isHighTier && (combatPosture == CombatPosture.ANTI_CRYSTAL_EVADE
                || (opponentCrystalSpamming && combatPosture == CombatPosture.ANCHOR_COUNTER))) {
            if (antiCrystalCoverSpot != null && botPos.distanceTo(antiCrystalCoverSpot) > 0.75) {
                double cdx = antiCrystalCoverSpot.x - bx;
                double cdz = antiCrystalCoverSpot.z - bz;
                float[] local = computeLocalMovement(currentYaw, cdx, cdz);
                boolean stepUp = (BlockPos.containing(antiCrystalCoverSpot).getY() > botFeet.getY() && ((Entity) bot).onGround());
                applyWallSafeMovement(botPos, oppPos, currentYaw, local[0], local[1], stepUp, Math.hypot(cdx, cdz) > 2.2, false, false);
                return;
            }
            if ((botBehindCover || inHole) && !oppOutsideHole) {
                updateStrafeTimer();
                float closeFwd = dist > 4.2 ? 0.55f : (dist < 2.1 ? -0.35f : 0.1f);
                applyWallSafeMovement(botPos, oppPos, currentYaw, strafeDir * 0.7f, closeFwd, false, false, true, false);
                return;
            }
            updateStrafeTimer();
            if (strafeDir == 0.0f) strafeDir = random.nextBoolean() ? 1.0f : -1.0f;
            double toX = ox - bx, toZ = oz - bz;
            double toLen = Math.hypot(toX, toZ);
            if (toLen > 0.1) {
                toX /= toLen;
                toZ /= toLen;
                double perpX = -toZ * strafeDir;
                double perpZ = toX * strafeDir;
                double appW = dist > 5.0 ? 0.65 : (dist < 2.6 ? -0.45 : 0.30);
                float[] local = computeLocalMovement(currentYaw, perpX * 0.95 + toX * appW, perpZ * 0.95 + toZ * appW);
                applyWallSafeMovement(botPos, oppPos, currentYaw, local[0], local[1], false, dist > 4.2, false, true);
                return;
            }
        }

        // --- TIER-SPECIFIC HUMAN FOOTWORK & SPACING (1:1 WITH MovementController.java lines 545-647!) ---
        float forward = 0.0f;
        boolean sprint = false;
        boolean jump = false;
        boolean sneak = false;
        boolean crystalsPreferred = settings.isEnableCrystals() && findHotbarSlot(Items.END_CRYSTAL) >= 0;

        if (tier == Tier.HACKER) {
            if (dist > 3.1 || opponentGainingDistance) {
                forward = 1.0f;
                sprint = true;
                if (((Entity) bot).onGround() && dist > 3.4) jump = true;
            } else if (dist >= 2.2) {
                forward = 0.65f;
                sprint = true;
            } else {
                forward = -0.35f;
                sprint = true;
            }
        } else if (tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.CUSTOM) {
            boolean popRush = opponentRecentlyPoppedTicks > 0
                    || opponentShieldBrokenTicks > 0
                    || combatPosture == CombatPosture.AGGRESSIVE_PUNISH;
            float attackReady = ((Player) bot).getAttackStrengthScale(0.5f);
            if (popRush) {
                if (dist > 3.0 || opponentGainingDistance) {
                    forward = 1.0f;
                    sprint = true;
                    if (((Entity) bot).onGround() && dist > 4.0) jump = true;
                } else if (dist >= 2.0) {
                    forward = 0.60f;
                    sprint = true;
                } else if (dist < 1.65 && attackReady < 0.85f) {
                    forward = -0.45f;
                } else {
                    forward = 0.15f;
                }
            } else if (crystalsPreferred) {
                if (dist > 3.7 || opponentGainingDistance) {
                    forward = 1.0f;
                    sprint = true;
                    if (((Entity) bot).onGround() && dist > 4.6) jump = true;
                } else if (dist >= 2.7) {
                    forward = 0.25f;
                } else {
                    forward = -0.35f;
                }
            } else if (dist > 3.2) {
                forward = 1.0f;
                sprint = true;
                if (((Entity) bot).onGround() && dist > 4.2) jump = true;
            } else if (dist >= 2.2) {
                forward = 0.50f;
                sprint = true;
            } else if (dist < 1.75 && attackReady < 0.85f) {
                forward = -0.45f;
            } else {
                forward = 0.15f;
            }
        } else if (tier == Tier.ADVANCED) {
            float attackReady = ((Player) bot).getAttackStrengthScale(0.5f);
            if (crystalsPreferred && combatPosture != CombatPosture.AGGRESSIVE_PUNISH) {
                if (dist > 3.9) {
                    forward = 1.0f;
                    sprint = true;
                    if (((Entity) bot).onGround() && dist > 5.0) jump = true;
                } else if (dist >= 2.6) {
                    forward = 0.25f;
                } else {
                    forward = -0.30f;
                }
            } else if (dist > 3.5) {
                forward = 1.0f;
                sprint = true;
                if (((Entity) bot).onGround() && dist > 5.0) jump = true;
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
                if (((Entity) bot).onGround() && dist > 6.5) jump = true;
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

        updateStrafeTimer();
        float finalStrafe = (tier == Tier.BEGINNER) ? (strafeDir * 0.55f) : strafeDir;
        applyWallSafeMovement(botPos, oppPos, currentYaw, finalStrafe, forward, jump, sprint, sneak, true);
    }

    private void updateStrafeTimer() {
        if (strafeTicks <= 0) {
            Tier tier = profile.getTier();
            strafeTicks = (tier == Tier.COMPETITIVE || tier == Tier.EXPERT)
                    ? (8 + random.nextInt(12))
                    : (14 + random.nextInt(18));
            if (random.nextDouble() < profile.getStrafeFrequency()) {
                strafeDir = random.nextBoolean() ? 1.0f : -1.0f;
            } else {
                strafeDir = 0.0f;
            }
        }
        strafeTicks--;
    }

    private void applyWallSafeMovement(Vec3 botPos, Vec3 oppPos, float yawDeg,
                                       float strafe, float forward, boolean jump, boolean sprint,
                                       boolean sneak, boolean allowAutoStepJump) {
        if (Math.abs(strafe) < 0.04f && Math.abs(forward) < 0.04f) {
            ((Entity) bot).setShiftKeyDown(sneak && !sprint && !jump);
            MojangModRuntime.setModMovement(bot, strafe, forward, jump, sprint);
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
            ((Entity) bot).setShiftKeyDown(sneak && !sprint && !jump);
            MojangModRuntime.setModMovement(bot, strafe, forward, jump, sprint);
            return;
        }

        double ux = wx / origMag;
        double uz = wz / origMag;
        BlockPos feet = ((Entity) bot).blockPosition();
        boolean ceilingBlocked = !isPassable(level, feet.above(2));
        boolean oppAbove = (oppPos != null && (oppPos.y - botPos.y >= 0.45));

        if (allowAutoStepJump && forward > 0.25f && ((Entity) bot).onGround() && !ceilingBlocked
                && hasSteppableLedge(botPos, ux, uz)
                && !isHardWallBlocked(botPos, ux, uz, ceilingBlocked)) {
            jump = true;
            sneak = false;
        }

        boolean hardBlocked = isHardWallBlocked(botPos, ux, uz, ceilingBlocked);
        if (!hardBlocked && !jump && hasSteppableLedge(botPos, ux, uz) && oppAbove && ((Entity) bot).horizontalCollision) {
            hardBlocked = true;
        }

        if (hardBlocked) {
            stuckDetector.forceStuck();
            sprint = false;
            jump = false;
            double safeWx = (Math.abs(wx) > 0.06 && !isHardWallBlocked(botPos, Math.signum(wx), 0.0, ceilingBlocked)) ? wx : 0.0;
            double safeWz = (Math.abs(wz) > 0.06 && !isHardWallBlocked(botPos, 0.0, Math.signum(wz), ceilingBlocked)) ? wz : 0.0;

            if (Math.hypot(safeWx, safeWz) < 0.08) {
                double perpAx = -uz, perpAz = ux;
                double perpBx = uz, perpBz = -ux;
                boolean canA = !isHardWallBlocked(botPos, perpAx, perpAz, ceilingBlocked);
                boolean canB = !isHardWallBlocked(botPos, perpBx, perpBz, ceilingBlocked);
                if (canA && !canB) {
                    safeWx = perpAx * 0.65; safeWz = perpAz * 0.65;
                } else if (canB && !canA) {
                    safeWx = perpBx * 0.65; safeWz = perpBz * 0.65;
                } else if (canA) {
                    double pref = strafeDir != 0.0f ? strafeDir : 1.0;
                    safeWx = (pref >= 0 ? perpAx : perpBx) * 0.65;
                    safeWz = (pref >= 0 ? perpAz : perpBz) * 0.65;
                } else {
                    ((Entity) bot).setShiftKeyDown(sneak);
                    MojangModRuntime.setModMovement(bot, 0.0f, 0.0f, false, false);
                    return;
                }
            }
            float[] safeLocal = computeLocalMovement(yawDeg, safeWx, safeWz);
            double scale = Math.min(origMag, 0.85);
            strafe = (float) (safeLocal[0] * scale);
            forward = (float) (safeLocal[1] * scale);
        }

        // 1vX Multi-Bot Teammate Separation (1:1 with MovementController.java lines 753-777)
        if (!teammates.isEmpty()) {
            double sepX = 0.0, sepZ = 0.0;
            for (ModBotAgent mate : teammates) {
                if (mate == null || mate == this || !((Entity) mate.bot).isAlive()) continue;
                Vec3 mPos = ModVersionCompat.getPosition(mate.bot);
                double sdx = botPos.x - mPos.x;
                double sdz = botPos.z - mPos.z;
                double sd = Math.hypot(sdx, sdz);
                if (sd < 2.2 && sd > 0.01) {
                    double push = (2.2 - sd) / 2.2;
                    sepX += (sdx / sd) * push * 0.65;
                    sepZ += (sdz / sd) * push * 0.65;
                } else if (sd <= 0.01) {
                    sepX += (random.nextDouble() - 0.5) * 0.8;
                    sepZ += (random.nextDouble() - 0.5) * 0.8;
                }
            }
            if (Math.hypot(sepX, sepZ) > 0.08 && !isHardWallBlocked(botPos, sepX, sepZ, ceilingBlocked)) {
                float[] sepLocal = computeLocalMovement(yawDeg, sepX, sepZ);
                strafe = Math.max(-1.0f, Math.min(1.0f, strafe + sepLocal[0] * 0.65f));
                forward = Math.max(-1.0f, Math.min(1.0f, forward + sepLocal[1] * 0.45f));
            }
        }

        ((Entity) bot).setShiftKeyDown(sneak && !sprint && !jump);
        MojangModRuntime.setModMovement(bot, strafe, forward, jump, sprint);

        // Hacker / Custom Speed Strafe multiplier on ground (1:1 with MovementController.java lines 783-789!)
        if (hasSpeedCheat() && !hardBlocked && ((Entity) bot).onGround() && (Math.abs(strafe) > 0.2f || Math.abs(forward) > 0.2f)) {
            Vec3 vel = ((Entity) bot).getDeltaMovement();
            double mult = isHackerMode() ? 1.24 : 1.15;
            double nVx = Math.max(-0.52, Math.min(0.52, vel.x * mult));
            double nVz = Math.max(-0.52, Math.min(0.52, vel.z * mult));
            ((Entity) bot).setDeltaMovement(nVx, vel.y, nVz);
        }
    }

    private boolean hasSteppableLedge(Vec3 botPos, double ux, double uz) {
        int by = (int) Math.floor(botPos.y);
        for (double probe : LEDGE_PROBES) {
            BlockPos f = new BlockPos((int) Math.floor(botPos.x + ux * probe), by, (int) Math.floor(botPos.z + uz * probe));
            if ((isSolidFloor(level, f) || level.getBlockState(f).liquid())
                    && isPassable(level, f.above()) && isPassable(level, f.above(2))) {
                return true;
            }
        }
        return false;
    }

    private boolean isHardWallBlocked(Vec3 botPos, double ux, double uz, boolean ceilingBlocked) {
        double len = Math.hypot(ux, uz);
        if (len < 1e-4) return false;
        ux /= len;
        uz /= len;
        double px = -uz * 0.27;
        double pz = ux * 0.27;
        int by = (int) Math.floor(botPos.y);
        for (double distProbe : WALL_DIST_PROBES) {
            for (double side : WALL_SIDE_OFFSETS) {
                BlockPos f = new BlockPos(
                        (int) Math.floor(botPos.x + ux * distProbe + px * side),
                        by,
                        (int) Math.floor(botPos.z + uz * distProbe + pz * side));
                BlockPos h = f.above();
                if (!isPassable(level, h)) return true;
                if (!isPassable(level, f) && (!isPassable(level, h.above()) || ceilingBlocked)) return true;
            }
        }
        return false;
    }

    private boolean isDirectStepBlocked(BlockPos feet, double dx, double dz) {
        if (Math.hypot(dx, dz) < 0.4) return false;
        int sx = Math.abs(dx) >= 0.4 ? (dx > 0 ? 1 : -1) : 0;
        int sz = Math.abs(dz) >= 0.4 ? (dz > 0 ? 1 : -1) : 0;
        BlockPos step = feet.offset(sx, 0, sz);
        return !isPassable(level, step) || !isPassable(level, step.above());
    }

    // ==================== 3. UTILITY-SCORED ACTION ARBITRATION (1:1 WITH BotBrain.java) ====================

    /**
     * Pure deterministic helper exposed for unit testing tier melee vs crystal utility scoring.
     */
    public static double computeTierActionBaseScore(Tier tier, ActionType actionType, boolean crystalsAvailable,
                                                    double dist, boolean attackReady, boolean hasExistingCrystal,
                                                    boolean hitCrystalWindowReady) {
        if (actionType == ActionType.MELEE) {
            double maxReach = (tier == Tier.HACKER) ? 4.35 : 3.5;
            if (dist > maxReach || !attackReady) return 0.0;
            if (!crystalsAvailable) return 85.0;
            if (tier.isHighSkill() && hitCrystalWindowReady && dist <= 3.1) return 83.0;
            return switch (tier) {
                case BEGINNER -> 86.0;
                case NOVICE -> 72.0;
                case INTERMEDIATE -> 64.0;
                case ADVANCED -> 58.0;
                case EXPERT, COMPETITIVE, CUSTOM -> 54.0;
                case HACKER -> 80.0;
                case DUMMY -> 0.0;
            };
        }
        if (actionType == ActionType.CRYSTAL) {
            if (tier == Tier.DUMMY || !crystalsAvailable || dist > (tier == Tier.HACKER ? 8.0 : 7.0)) return 0.0;
            return switch (tier) {
                case BEGINNER -> (hasExistingCrystal || dist > 3.6) ? 64.0 : 34.0;
                case NOVICE -> hasExistingCrystal ? 68.0 : 58.0;
                case INTERMEDIATE -> hasExistingCrystal ? 78.0 : 72.0;
                default -> hasExistingCrystal ? 86.0 : 79.0;
            };
        }
        return 0.0;
    }

    private void executeBestUtilityAction() {
        double dist = Math.hypot(((Entity) opponent).getX() - ((Entity) bot).getX(),
                ((Entity) opponent).getZ() - ((Entity) bot).getZ());
        boolean outOfTotems = isBotOutOfTotems();
        Tier tier = profile.getTier();

        // Drill override: Pearl & Dodge drill focuses heavily on pearls and movement pressure
        if (drillMode == DrillType.PEARL_DODGE && settings.isEnablePearls()
                && ageTicks >= nextPearlReadyTick && findHotbarSlot(Items.ENDER_PEARL) >= 0 && dist >= 4.2) {
            if (startPearlSequence()) {
                lastActionType = ActionType.PEARL;
                return;
            }
        }

        this.cachedCrystalCandidate = null;
        BlockPos bestAnchorCandidate = null;

        double pearlScore = scorePearlAction(dist, outOfTotems, tier);
        double defensiveScore = scoreDefensiveAction(outOfTotems, tier);
        double healScore = scoreHealAction(dist, outOfTotems, tier);
        double potionScore = scorePotionAction(dist, outOfTotems, tier);

        double anchorScore = 0.0;
        if (settings.isEnableAnchors() && profile.isUseAnchors() && ageTicks >= nextAnchorReadyTick
                && dist <= 5.4 && findHotbarSlot(Items.RESPAWN_ANCHOR) >= 0 && findHotbarSlot(Items.GLOWSTONE) >= 0) {
            bestAnchorCandidate = findBestAnchorPos();
            if (bestAnchorCandidate != null) {
                anchorScore = scoreAnchorAction(bestAnchorCandidate, dist, tier);
            }
        }

        double crystalScore = scoreCrystalAction(dist, outOfTotems, tier);
        double meleeScore = scoreMeleeAction(dist, tier);

        // Apply +6.0 sticky hysteresis bonus to the last active action type when score < 95.0 (1:1 with BotBrain.java)
        if (lastActionType == ActionType.PEARL && pearlScore > 0 && pearlScore < 95.0) pearlScore += HYSTERESIS_BONUS;
        if (lastActionType == ActionType.DEFENSIVE && defensiveScore > 0 && defensiveScore < 95.0) defensiveScore += HYSTERESIS_BONUS;
        if (lastActionType == ActionType.HEAL && healScore > 0 && healScore < 95.0) healScore += HYSTERESIS_BONUS;
        if (lastActionType == ActionType.POTION && potionScore > 0 && potionScore < 95.0) potionScore += HYSTERESIS_BONUS;
        if (lastActionType == ActionType.ANCHOR && anchorScore > 0 && anchorScore < 95.0) anchorScore += HYSTERESIS_BONUS;
        if (lastActionType == ActionType.CRYSTAL && crystalScore > 0 && crystalScore < 95.0) crystalScore += HYSTERESIS_BONUS;
        if (lastActionType == ActionType.MELEE && meleeScore > 0 && meleeScore < 95.0) meleeScore += HYSTERESIS_BONUS;

        ActionType bestType = ActionType.NONE;
        double bestScore = 0.0;

        if (pearlScore > bestScore) { bestScore = pearlScore; bestType = ActionType.PEARL; }
        if (defensiveScore > bestScore) { bestScore = defensiveScore; bestType = ActionType.DEFENSIVE; }
        if (healScore > bestScore) { bestScore = healScore; bestType = ActionType.HEAL; }
        if (potionScore > bestScore) { bestScore = potionScore; bestType = ActionType.POTION; }
        if (anchorScore > bestScore) { bestScore = anchorScore; bestType = ActionType.ANCHOR; }
        if (crystalScore > bestScore) { bestScore = crystalScore; bestType = ActionType.CRYSTAL; }
        if (meleeScore > bestScore) { bestScore = meleeScore; bestType = ActionType.MELEE; }

        if (bestType == ActionType.NONE || bestScore <= 0.0) {
            return;
        }

        this.lastActionType = bestType;
        switch (bestType) {
            case PEARL -> startPearlSequence();
            case DEFENSIVE -> {
                if (outOfTotems) {
                    EndCrystal counter = findSafeCounterCrystal();
                    if (counter != null && ((Entity) counter).isAlive()) {
                        breakCrystalEntity(counter);
                        applyActionCooldown();
                        break;
                    }
                }
                BlockPos shieldPos = findDefensiveShieldBlock();
                if (shieldPos != null && placeObsidianOnFloor(shieldPos)) {
                    int readySlot = findHotbarSlot(Items.END_CRYSTAL);
                    if (readySlot < 0) readySlot = findSwordSlot();
                    if (readySlot >= 0) selectHotbarSlot(readySlot);
                    MojangModRuntime.broadcastModEquipment(bot);
                    nextSurroundReadyTick = ageTicks + (outOfTotems ? 8 : 14);
                    applyActionCooldown();
                }
            }
            case HEAL -> tickHealAction();
            case POTION -> tickPotionAction();
            case ANCHOR -> {
                if (bestAnchorCandidate != null) {
                    targetAnchorPos = bestAnchorCandidate;
                    BlockState st = level.getBlockState(bestAnchorCandidate);
                    if (st.getBlock() == Blocks.RESPAWN_ANCHOR) {
                        int charges = st.getValue(RespawnAnchorBlock.CHARGE);
                        anchorStep = charges > 0 ? AnchorStep.DETONATE : AnchorStep.CHARGE;
                    } else {
                        anchorStep = AnchorStep.PLACE;
                    }
                    anchorStepDelay = 0;
                    tickAnchorSequence();
                }
            }
            case CRYSTAL -> executeCrystalCycle(outOfTotems);
            case MELEE -> {
                boolean shieldUp = (isHackerMode() && ((LivingEntity) opponent).isBlocking()) || isOpponentShieldReacted();
                boolean useAxe = shieldUp && settings.isEnableAxe() && findHotbarSlot(Items.NETHERITE_AXE) >= 0;
                if (!executeMeleeAttack(useAxe)) {
                    applyActionCooldown();
                }
            }
            default -> {}
        }
    }

    private double scorePearlAction(double dist, boolean outOfTotems, Tier tier) {
        if (!settings.isEnablePearls() || !profile.isUsePearls() || ageTicks < nextPearlReadyTick) return 0.0;
        if (findHotbarSlot(Items.ENDER_PEARL) < 0) return 0.0;
        if (ModVersionCompat.isOnCooldown(bot, new ItemStack(Items.ENDER_PEARL))) return 0.0;

        float botHp = ((LivingEntity) bot).getHealth();
        float botEffHp = botHp + ((LivingEntity) bot).getAbsorptionAmount();
        double oppAbove = ((Entity) opponent).getY() - ((Entity) bot).getY();
        boolean directBlocked = isDirectStepBlocked(((Entity) bot).blockPosition(),
                ((Entity) opponent).getX() - ((Entity) bot).getX(),
                ((Entity) opponent).getZ() - ((Entity) bot).getZ());

        if (outOfTotems) {
            if (botHp <= 10.5f && dist < 5.0) return 96.0;
            if ((stuckDetector.isStuckOrSlow() || directBlocked) && (dist < 7.0 || oppAbove > 0.70 || isEntityInHole(bot))) {
                return 95.0;
            }
            return 0.0;
        }
        if (!isHackerMode() && cautionResetTicks > 0) {
            if (botHp <= 13.5f && dist < 5.0) return 94.0;
            if (!stuckDetector.isStuckOrSlow() || (dist <= 5.0 && oppAbove <= 0.90)) return 0.0;
        }
        if ((stuckDetector.isStuckOrSlow() || (isEntityInHole(bot) && oppAbove > 0.75 && directBlocked))
                && (dist > 1.5 || oppAbove > 0.70 || directBlocked || isEntityInHole(bot))) {
            if (tier.isHighSkill()) return 98.5;
            if (tier == Tier.INTERMEDIATE) return 94.0;
            return 85.0;
        }
        boolean oppNoTotem = isOpponentNoTotemReacted();
        double minAggroHp = isHackerMode() ? 6.5 : (oppNoTotem ? 8.0 : 11.0);
        if (botEffHp < minAggroHp) {
            if (!tier.isHighSkill() && botHp <= 10.0f && dist < 4.0) return 80.0;
            return 0.0;
        }
        if ((tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM)
                && opponentCrystalSpamming
                && ticksSinceLastPearl >= (isHackerMode() ? 22 : 50)
                && dist >= (isHackerMode() ? 4.4 : 5.2) && dist <= 14.0
                && Math.abs(oppAbove) < 2.2) {
            return 90.0;
        }
        double fumbleMinDist = isHackerMode() ? 4.2 : (oppNoTotem ? 5.0 : 5.8);
        if ((tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM)
                && isOpponentFumbleReacted() && dist >= fumbleMinDist && dist <= 15.0) {
            return 93.0;
        }
        boolean oppVulnerable = oppNoTotem || opponentRecentlyPoppedTicks > 0;
        if (shouldTriggerGapClosePearl(tier, dist, opponentGainingDistance, botEffHp, oppVulnerable, ticksSinceLastPearl)) {
            if (tier == Tier.HACKER) return 93.5;
            if (tier == Tier.COMPETITIVE || tier == Tier.CUSTOM) return 92.0;
            if (tier == Tier.EXPERT) return 91.0;
            if (tier == Tier.ADVANCED) return 88.0;
            return 65.0;
        }
        return 0.0;
    }

    private double scoreDefensiveAction(boolean outOfTotems, Tier tier) {
        if (outOfTotems && isThreatCrystalReacted() && findSafeCounterCrystal() != null) {
            return 94.0;
        }
        if (ageTicks < nextSurroundReadyTick || !((Entity) bot).onGround()) return 0.0;
        if (findHotbarSlot(Items.OBSIDIAN) < 0) return 0.0;

        boolean hasDangerous = isThreatCrystalReacted();
        boolean isHighTier = tier.isHighSkill();
        boolean crystalSpamThreat = isHighTier && opponentCrystalSpamming
                && !isOpponentFumbleReacted() && !botBehindCover && !isEntityInHole(bot);

        if (outOfTotems) {
            double dist = Math.hypot(((Entity) opponent).getX() - ((Entity) bot).getX(),
                    ((Entity) opponent).getZ() - ((Entity) bot).getZ());
            boolean pressuredClose = (dist <= 3.8 && ((LivingEntity) bot).getHealth() <= 12.5f);
            if ((hasDangerous || (isHighTier && pressuredClose)) && !isEntityInHole(bot) && !botBehindCover
                    && findDefensiveShieldBlock() != null) {
                return 96.0;
            }
            return 0.0;
        }
        if ((crystalSpamThreat || (isHighTier && hasDangerous && !botBehindCover))
                && findDefensiveShieldBlock() != null) {
            return 92.0;
        }
        return 0.0;
    }

    private double scoreHealAction(double dist, boolean outOfTotems, Tier tier) {
        if (!settings.isEnableGapples()) return 0.0;
        if (findHotbarSlot(Items.ENCHANTED_GOLDEN_APPLE) < 0 && findHotbarSlot(Items.GOLDEN_APPLE) < 0) return 0.0;

        float hp = ((LivingEntity) bot).getHealth();
        float abs = ((LivingEntity) bot).getAbsorptionAmount();
        boolean behindCover = !hasLineOfSight(opponent, bot) || botBehindCover;

        if (outOfTotems) {
            if (tier == Tier.BEGINNER) {
                return (hp <= 8.0f && dist >= 5.5 && abs <= 2.0f) ? 55.0 : 0.0;
            }
            if (isOpponentNoTotemReacted() && dist < 4.5) return 0.0;
            if (hp <= 13.5f && (dist >= 3.4 || (behindCover && dist >= 2.8)) && abs <= 4.0f) return 88.0;
            return 0.0;
        }
        if (tier != Tier.BEGINNER && isOpponentFumbleReacted()) return 0.0;

        boolean isHighTier = (tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM);
        double minSafeDist = isHighTier ? (behindCover ? 3.0 : 4.2) : (behindCover ? 3.6 : 4.8);
        if (dist < minSafeDist) return 0.0;

        if (tier != Tier.BEGINNER && cautionResetTicks > 0) {
            return (hp <= 15.0f && abs <= 4.0f) ? 86.0 : 0.0;
        }
        if (abs > 1.0f) return 0.0;
        if (isHighTier) {
            return (hp <= 12.0f && (dist >= 4.4 || behindCover)) ? 70.0 : 0.0;
        }
        if (tier == Tier.BEGINNER) {
            return (hp <= 7.0f && dist >= 6.5) ? 30.0 : 0.0;
        }
        if (hp <= 10.0f && dist >= 5.0) return 35.0;
        return 0.0;
    }

    private double scorePotionAction(double dist, boolean outOfTotems, Tier tier) {
        if (!settings.isEnablePotions() || ageTicks < nextSplashReadyTick) return 0.0;
        if (tier == Tier.BEGINNER || tier == Tier.NOVICE) return 0.0;
        if (!((Entity) bot).onGround() || ((Entity) bot).isInWater()) return 0.0;
        if (outOfTotems && dist < 4.5) return 0.0;
        if (isOpponentFumbleReacted() && dist < 4.5) return 0.0;

        Holder<MobEffect> needed = getNeededSplashPotionEffect(tier);
        if (needed == null || findSplashPotionInventorySlot(needed) < 0) return 0.0;

        if (ageTicks < 80 && dist >= 3.2) return 89.0;
        if (dist >= 4.2) return 68.0;
        return 0.0;
    }

    private double scoreAnchorAction(BlockPos candidate, double dist, Tier tier) {
        boolean outOfTotems = isBotOutOfTotems();
        if (outOfTotems && ((LivingEntity) bot).getHealth() < 12.0f) return 0.0;
        BlockState st = level.getBlockState(candidate);
        if (st.getBlock() == Blocks.RESPAWN_ANCHOR && st.getValue(RespawnAnchorBlock.CHARGE) > 0) {
            return 90.0;
        }
        if (!isHackerMode() && cautionResetTicks > 0) return 60.0;
        if (tier.isHighSkill() && opponentCrystalSpamming && dist <= 5.2 && !outOfTotems) {
            return (tier == Tier.EXPERT || tier == Tier.COMPETITIVE || tier == Tier.HACKER) ? 89.0 : 85.0;
        }
        if (isEntityInHole(opponent) && dist <= 5.0) {
            return outOfTotems ? 78.0 : 88.0;
        }
        if (opponentShieldBrokenTicks > 0 && dist <= 4.8 && !outOfTotems) {
            return 87.0;
        }
        if (dist <= 4.2) {
            return outOfTotems ? 68.0 : 52.0;
        }
        return 0.0;
    }

    private double scoreCrystalAction(double dist, boolean outOfTotems, Tier tier) {
        boolean crystalsAvailable = settings.isEnableCrystals() && findHotbarSlot(Items.END_CRYSTAL) >= 0;
        if (!crystalsAvailable || dist > (isHackerMode() ? 8.2 : 7.2)) return 0.0;
        if (tier == Tier.BEGINNER && ageTicks < nextBeginnerCrystalTick) return 0.0;

        this.cachedCrystalCandidate = selectBestCrystalCandidate(outOfTotems);
        if (cachedCrystalCandidate == null) return 0.0;

        if (outOfTotems) {
            if (tier != Tier.BEGINNER && isOpponentNoTotemReacted() && dist <= 5.2) return 92.0;
            if (tier != Tier.BEGINNER && ((LivingEntity) bot).getHealth() >= 12.0f) return 83.0;
            return tier == Tier.BEGINNER ? 34.0 : 58.0;
        }
        if (!isHackerMode() && cautionResetTicks > 0) return tier == Tier.BEGINNER ? 28.0 : 64.0;
        if (tier != Tier.BEGINNER && isOpponentNoTotemReacted() && dist <= 5.5) return 98.0;
        if (tier != Tier.BEGINNER && opponentRecentlyPoppedTicks > 0 && dist <= 5.5) return 96.0;
        if (tier != Tier.BEGINNER && isOpponentFumbleReacted() && dist <= 5.2) return 94.0;
        if (tier != Tier.BEGINNER && opponentShieldBrokenTicks > 0 && dist <= 5.5) return 90.0;
        if (tier != Tier.BEGINNER && opponentCrystalSpamming && cachedCrystalCandidate.existingCrystal != null
                && ((Entity) cachedCrystalCandidate.existingCrystal).isAlive()) {
            return 91.0;
        }

        if (tier == Tier.BEGINNER) {
            return dist > 5.2 ? 0.0 : 34.0;
        } else if (tier == Tier.NOVICE) {
            return dist > 6.5 ? 8.0 : 58.0;
        } else if (tier == Tier.INTERMEDIATE) {
            return dist > 7.0 ? 10.0 : 72.0;
        } else {
            return dist > 7.0 ? 10.0 : 83.0;
        }
    }

    private double scoreMeleeAction(double dist, Tier tier) {
        double maxReach = isHackerMode() ? 4.35 : 3.8;
        if (dist > maxReach) return 0.0;

        boolean outOfTotems = isBotOutOfTotems();
        boolean shieldUp = (isHackerMode() && ((LivingEntity) opponent).isBlocking()) || isOpponentShieldReacted();
        if (shieldUp && settings.isEnableAxe() && findHotbarSlot(Items.NETHERITE_AXE) >= 0) {
            return outOfTotems ? 88.0 : 94.0;
        }

        boolean attackReady = ((Player) bot).getAttackStrengthScale(0.5f) >= getMeleeThreshold(tier);
        if (!attackReady) return 0.0;

        if (isHackerMode() && ageTicks >= nextMeleeTick) return 86.0;

        boolean noTotem = isOpponentNoTotemReacted();
        boolean eatingFumble = opponentEating && isOpponentFumbleReacted();
        boolean crystalsReady = settings.isEnableCrystals() && findHotbarSlot(Items.END_CRYSTAL) >= 0;

        if (outOfTotems) {
            if (tier != Tier.BEGINNER && (noTotem || eatingFumble) && dist <= 3.5) return 93.0;
            if (dist <= 3.5 && ageTicks >= nextMeleeTick) return crystalsReady ? 65.0 : 80.0;
            return 0.0;
        }
        if (tier != Tier.BEGINNER && noTotem && dist <= 3.3) return 92.0;
        if (tier != Tier.BEGINNER && eatingFumble && dist <= 3.2) return 88.0;
        if (opponentShieldBrokenTicks > 0 && dist <= 3.2 && ageTicks >= nextMeleeTick) return 85.0;
        if (ageTicks < nextMeleeTick) return 0.0;

        if (tier == Tier.BEGINNER) {
            return dist <= 3.5 ? 86.0 : 45.0;
        } else if (tier == Tier.NOVICE) {
            return dist <= 3.4 ? (crystalsReady ? 72.0 : 84.0) : 35.0;
        } else if (tier == Tier.INTERMEDIATE) {
            return dist <= 3.1 ? (crystalsReady ? 64.0 : 80.0) : 28.0;
        } else if (tier == Tier.ADVANCED) {
            return dist <= 2.9 ? (crystalsReady ? 54.0 : 76.0) : 20.0;
        } else {
            if (crystalsReady && ageTicks >= nextHitCrystalTick && dist <= 2.9
                    && ((Entity) opponent).onGround() && !isEntityInHole(opponent) && cautionResetTicks == 0) {
                return 84.0;
            }
            float oppEffHp = ((LivingEntity) opponent).getHealth() + ((LivingEntity) opponent).getAbsorptionAmount();
            if (oppEffHp <= 10.0f && dist <= 2.8) return 76.0;
            if (dist <= 2.7) return crystalsReady ? 46.0 : 78.0;
            return 0.0;
        }
    }

    // ==================== 4. SPLASH POTION ACTION (1:1 WITH PotionAction.java) ====================

    private Holder<MobEffect> getNeededSplashPotionEffect(Tier tier) {
        Holder<MobEffect> spd = ModVersionCompat.getSpeedEffect();
        if (spd != null && !((LivingEntity) bot).hasEffect(spd)) {
            return spd;
        }
        Holder<MobEffect> str = ModVersionCompat.getStrengthEffect();
        if (tier.isHighSkill() && str != null && !((LivingEntity) bot).hasEffect(str)) {
            return str;
        }
        return null;
    }

    private int findSplashPotionInventorySlot(Holder<MobEffect> effect) {
        Inventory inv = bot.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack st = inv.getItem(i);
            if (st == null || st.isEmpty() || st.getItem() != Items.SPLASH_POTION) continue;
            if (stackHasPotionEffect(st, effect)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean stackHasPotionEffect(ItemStack stack, Holder<MobEffect> desired) {
        try {
            PotionContents contents = ModVersionCompat.getDataComponent(stack, DataComponents.POTION_CONTENTS);
            if (contents == null) return false;
            for (MobEffectInstance inst : contents.getAllEffects()) {
                if (inst.getEffect().equals(desired)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean tickPotionAction() {
        Inventory inv = bot.getInventory();
        if (pendingPotionEffect == null) {
            Holder<MobEffect> needed = getNeededSplashPotionEffect(profile.getTier());
            if (needed == null) {
                resetPotionState();
                return false;
            }
            int slot = findSplashPotionInventorySlot(needed);
            if (slot < 0) {
                resetPotionState();
                return false;
            }
            if (slot >= 9) {
                ItemStack potionStack = inv.getItem(slot);
                ItemStack displaced = inv.getItem(8);
                inv.setItem(8, potionStack);
                inv.setItem(slot, displaced);
                slot = 8;
            }
            selectHotbarSlot(slot);
            MojangModRuntime.setModLook(bot, ((Entity) bot).getYRot(), 85.0f);
            MojangModRuntime.broadcastModEquipment(bot);
            this.pendingPotionSlot = slot;
            this.pendingPotionEffect = needed;
            return true;
        }

        if (pendingPotionSlot >= 0 && pendingPotionSlot < 9) {
            selectHotbarSlot(pendingPotionSlot);
            MojangModRuntime.setModLook(bot, ((Entity) bot).getYRot(), 85.0f);
            bot.gameMode.useItem(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND);
            MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
        }
        nextSplashReadyTick = ageTicks + 50;
        resetPotionState();

        int readySlot = profile.getTier().isHighSkill() ? findHotbarSlot(Items.END_CRYSTAL) : -1;
        if (readySlot < 0) readySlot = findSwordSlot();
        if (readySlot >= 0) selectHotbarSlot(readySlot);
        MojangModRuntime.broadcastModEquipment(bot);
        return false;
    }

    private void resetPotionState() {
        this.pendingPotionSlot = -1;
        this.pendingPotionEffect = null;
    }

    // ==================== 5. CRYSTAL ACTION (1:1 WITH CrystalAction + PlacementFinder — ZERO AIR CRYSTALS!) ====================

    private static final class CrystalCandidate {
        final BlockPos basePos;
        final Vec3 crystalVec;
        final boolean needsObsidian;
        final EndCrystal existingCrystal;
        final double targetDamage;
        final double selfDamage;
        final double rawSelfDamage;
        final double score;

        CrystalCandidate(BlockPos basePos, Vec3 crystalVec, boolean needsObsidian,
                         EndCrystal existingCrystal, double targetDamage, double selfDamage,
                         double rawSelfDamage, double score) {
            this.basePos = basePos;
            this.crystalVec = crystalVec;
            this.needsObsidian = needsObsidian;
            this.existingCrystal = existingCrystal;
            this.targetDamage = targetDamage;
            this.selfDamage = selfDamage;
            this.rawSelfDamage = rawSelfDamage;
            this.score = score;
        }
    }

    private boolean tickOngoingCrystalChain() {
        // Clear stale pending break if crystal was destroyed externally so we never stall (1:1 with CrystalAction.java)
        if (pendingCrystalToBreak != null && !((Entity) pendingCrystalToBreak).isAlive()) {
            pendingCrystalToBreak = null;
            breakCooldownTicks = 0;
            pendingSelfCrystalLoc = null;
            pendingSelfCrystalTicks = 0;
        }

        // Step 2 of sequential obsidian -> crystal placement across ticks
        if (pendingCrystalBase != null) {
            BlockPos basePos = pendingCrystalBase;
            pendingCrystalBase = null;
            return placeCrystalAndScheduleBreak(basePos);
        }

        if (breakCooldownTicks > 0) {
            breakCooldownTicks--;
            if (breakCooldownTicks == 0) {
                if (pendingCrystalToBreak != null && ((Entity) pendingCrystalToBreak).isAlive()) {
                    Vec3 cLoc = ModVersionCompat.getPosition(pendingCrystalToBreak);
                    if (!isBreakSafeForSelf(cLoc)) {
                        // Safety abort: cancel break cleanly without stalling (1:1 with CrystalAction.java)
                        pendingCrystalToBreak = null;
                        pendingSelfCrystalLoc = null;
                        pendingSelfCrystalTicks = 0;
                        if (profile.getTier() == Tier.BEGINNER) {
                            nextBeginnerCrystalTick = ageTicks + 30;
                        }
                        return false;
                    }
                    if (!shouldHoldForImmunityFrames(cLoc)) {
                        breakCrystalEntity(pendingCrystalToBreak);
                        pendingCrystalToBreak = null;
                    } else {
                        breakCooldownTicks = 1;
                    }
                } else {
                    AABB box = ((Entity) opponent).getBoundingBox().inflate(3.5);
                    for (EndCrystal ec : level.getEntitiesOfClass(EndCrystal.class, box)) {
                        if (((Entity) ec).isAlive() && isBreakSafeForSelf(ModVersionCompat.getPosition(ec))) {
                            breakCrystalEntity(ec);
                            break;
                        }
                    }
                }
            }
            return breakCooldownTicks > 0;
        }
        return false;
    }

    private boolean executeCrystalCycle(boolean outOfTotems) {
        if (timer.rollMistake(profile.getMistakeChance())) {
            if (profile.getTier() == Tier.BEGINNER) {
                nextBeginnerCrystalTick = ageTicks + 25;
            }
            breakCooldownTicks = 2;
            return false;
        }

        CrystalCandidate best = cachedCrystalCandidate != null ? cachedCrystalCandidate : selectBestCrystalCandidate(outOfTotems);
        cachedCrystalCandidate = null;
        if (best == null) return false;

        // If a valid crystal already exists on the best candidate, break it safely
        if (best.existingCrystal != null && ((Entity) best.existingCrystal).isAlive()) {
            Vec3 cPos = ModVersionCompat.getPosition(best.existingCrystal);
            if (!isBreakSafeForSelf(cPos)) {
                return false;
            }
            breakCrystalEntity(best.existingCrystal);
            applyActionCooldown();
            return false;
        }

        // Track pending self crystal location for smooth step-back during placement/break (1:1 with CrystalAction.java)
        this.pendingSelfCrystalLoc = best.crystalVec;
        this.pendingSelfCrystalTicks = 12;

        // 1. Place Obsidian if required (MUST be supported by a solid floor block below — NEVER in air!)
        if (best.needsObsidian) {
            if (!placeObsidianOnFloor(best.basePos)) {
                this.pendingSelfCrystalLoc = null;
                this.pendingSelfCrystalTicks = 0;
                return false;
            }
            if (isHackerMode()) {
                return placeCrystalAndScheduleBreak(best.basePos);
            }
            // Human tiers (including Competitive!) wait 1 tick after placing obsidian before switching to End Crystal
            this.pendingCrystalBase = best.basePos;
            return true;
        }

        // 2. Base block is already Obsidian or Bedrock -> place End Crystal and schedule break
        return placeCrystalAndScheduleBreak(best.basePos);
    }

    private boolean placeObsidianOnFloor(BlockPos basePos) {
        int obsSlot = findHotbarSlot(Items.OBSIDIAN);
        if (obsSlot < 0) return false;

        // Strict solid-ground check: NEVER place obsidian in mid-air!
        BlockPos floorPos = basePos.below();
        if (!isSolidFloor(level, floorPos) || !isPassable(level, basePos) || hasBlockingEntityAtBlock(level, basePos)) {
            return false;
        }

        selectHotbarSlot(obsSlot);
        originalBlocks.putIfAbsent(basePos, level.getBlockState(basePos));
        aimAtImmediate(new Vec3(basePos.getX() + 0.5, basePos.getY() + 0.5, basePos.getZ() + 0.5));

        Vec3 hitVec = new Vec3(floorPos.getX() + 0.5, floorPos.getY() + 1.0, floorPos.getZ() + 0.5);
        BlockHitResult hitResult = new BlockHitResult(hitVec, Direction.UP, floorPos, false);
        bot.gameMode.useItemOn(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND, hitResult);
        if (level.getBlockState(basePos).getBlock() != Blocks.OBSIDIAN) {
            level.setBlockAndUpdate(basePos, Blocks.OBSIDIAN.defaultBlockState());
        }
        MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
        MojangModRuntime.broadcastModEquipment(bot);
        return true;
    }

    private boolean placeCrystalAndScheduleBreak(BlockPos basePos) {
        int crystalSlot = findHotbarSlot(Items.END_CRYSTAL);
        if (crystalSlot < 0) return false;

        // STRICT CHECK: Base block MUST be Obsidian or Bedrock, and space above MUST be empty air!
        Block baseBlock = level.getBlockState(basePos).getBlock();
        if (baseBlock != Blocks.OBSIDIAN && baseBlock != Blocks.BEDROCK) {
            return false;
        }
        BlockPos abovePos = basePos.above();
        if (!level.isEmptyBlock(abovePos)) {
            return false;
        }
        // Check blocking living entities / existing crystals only (do NOT block on XP orbs or dropped items!)
        AABB checkBox = new AABB(abovePos.getX(), abovePos.getY(), abovePos.getZ(),
                abovePos.getX() + 1.0, abovePos.getY() + 2.0, abovePos.getZ() + 1.0);
        for (Entity e : level.getEntities(null, checkBox)) {
            if ((e instanceof LivingEntity || e instanceof EndCrystal) && e.isAlive()) {
                this.pendingSelfCrystalLoc = null;
                this.pendingSelfCrystalTicks = 0;
                return false;
            }
        }

        selectHotbarSlot(crystalSlot);
        Vec3 topVec = new Vec3(basePos.getX() + 0.5, basePos.getY() + 1.0, basePos.getZ() + 0.5);
        aimAtImmediate(topVec);

        BlockHitResult hitResult = new BlockHitResult(topVec, Direction.UP, basePos, false);
        bot.gameMode.useItemOn(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND, hitResult);
        MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
        MojangModRuntime.broadcastModEquipment(bot);

        // Locate the newly placed EndCrystal on top of basePos
        AABB searchBox = new AABB(topVec.x - 1.5, topVec.y - 0.5, topVec.z - 1.5,
                topVec.x + 1.5, topVec.y + 2.0, topVec.z + 1.5);
        List<EndCrystal> spawned = level.getEntitiesOfClass(EndCrystal.class, searchBox);
        if (spawned.isEmpty()) {
            this.pendingSelfCrystalLoc = null;
            this.pendingSelfCrystalTicks = 0;
            return false;
        }
        if (tracker != null) {
            tracker.getBotStats().recordCrystalPlaced();
        }

        int speedTicks = getEffectiveCrystalSpeedTicks();
        if (!isHackerMode() && cautionResetTicks > 0) {
            speedTicks = Math.max(speedTicks + 2, 3);
        }

        EndCrystal targetCrystal = spawned.get(0);
        this.pendingSelfCrystalLoc = ModVersionCompat.getPosition(targetCrystal);
        this.pendingSelfCrystalTicks = Math.max(4, speedTicks + 4);

        if (speedTicks <= 0) {
            if (isBreakSafeForSelf(ModVersionCompat.getPosition(targetCrystal))) {
                breakCrystalEntity(targetCrystal);
            } else {
                this.pendingSelfCrystalLoc = null;
                this.pendingSelfCrystalTicks = 0;
            }
            applyActionCooldown();
            return false;
        } else {
            this.pendingCrystalToBreak = targetCrystal;
            this.breakCooldownTicks = speedTicks;
            return true;
        }
    }

    private void breakCrystalEntity(EndCrystal crystal) {
        if (crystal == null || !((Entity) crystal).isAlive()) return;
        this.lastBotSelfBlastTick = ageTicks;
        if (profile.getTier() == Tier.BEGINNER) {
            this.nextBeginnerCrystalTick = ageTicks + 45;
        }
        this.pendingSelfCrystalLoc = null;
        this.pendingSelfCrystalTicks = 0;
        aimAtImmediate(ModVersionCompat.getPosition(crystal).add(0.0, 0.5, 0.0));
        MojangModRuntime.attackModTarget(bot, crystal);
        if (tracker != null) {
            tracker.getBotStats().recordCrystalBroken();
        }
    }

    private CrystalCandidate selectBestCrystalCandidate(boolean outOfTotems) {
        Tier tier = profile.getTier();
        if (tier == Tier.DUMMY) return null;
        boolean caution = !isHackerMode() && cautionResetTicks > 0;

        // 2-tick candidate cache when neither bot nor opponent moved > 0.25 blocks
        Vec3 curBotPos = ModVersionCompat.getPosition(bot);
        Vec3 curOppPos = ModVersionCompat.getPosition(opponent);
        if (shortCachedCandidate != null
                && (ageTicks - shortCachedCandTick) <= 1
                && shortCachedBotPos != null && shortCachedOppPos != null
                && curBotPos.distanceToSqr(shortCachedBotPos) <= 0.0625
                && curOppPos.distanceToSqr(shortCachedOppPos) <= 0.0625) {
            CrystalCandidate cc = shortCachedCandidate;
            boolean stillValid;
            if (cc.existingCrystal != null) {
                stillValid = ((Entity) cc.existingCrystal).isAlive();
            } else {
                Block b = level.getBlockState(cc.basePos).getBlock();
                boolean baseOk = cc.needsObsidian ? isPassable(level, cc.basePos) : (b == Blocks.OBSIDIAN || b == Blocks.BEDROCK);
                stillValid = baseOk && level.isEmptyBlock(cc.basePos.above());
            }
            if (stillValid) {
                double botEffHp = ((LivingEntity) bot).getHealth() + ((LivingEntity) bot).getAbsorptionAmount();
                double oppEffHp = ((LivingEntity) opponent).getHealth() + ((LivingEntity) opponent).getAbsorptionAmount();
                if (passesSafetyFilter(cc, botEffHp, oppEffHp, outOfTotems, caution, tier.isHighSkill())) {
                    return cc;
                }
            }
        }

        double selfWeight;
        if (outOfTotems) {
            selfWeight = 2.6;
        } else if (caution) {
            selfWeight = 2.2;
        } else {
            selfWeight = switch (tier) {
                case BEGINNER -> 2.2;
                case NOVICE -> 1.5;
                case INTERMEDIATE -> 1.35;
                case ADVANCED -> 1.20;
                case EXPERT, CUSTOM -> 1.15;
                case COMPETITIVE -> 1.05;
                case HACKER -> 0.85;
                case DUMMY -> 2.0;
            };
        }

        boolean oppNoTotem = isOpponentNoTotemReacted();
        boolean allowLethalTrade = !outOfTotems && !caution && oppNoTotem;

        Vec3 predictedTarget = null;
        if (tier.isHighSkill()) {
            Vec3 vel = ((Entity) opponent).getDeltaMovement();
            if (vel.lengthSqr() > 0.002) {
                double dyPred = ((Entity) opponent).onGround() ? 0.0 : Math.max(-1.4, vel.y * 2.5 - 0.15);
                predictedTarget = curOppPos.add(vel.x * 2.6, dyPred, vel.z * 2.6);
            }
        }

        double maxReach = isHackerMode() ? 5.25 : 4.5;
        List<CrystalCandidate> candidates = findCrystalPlacements(predictedTarget, selfWeight, allowLethalTrade, maxReach);
        if (candidates.isEmpty()) {
            shortCachedCandidate = null;
            return null;
        }

        double botEffHp = ((LivingEntity) bot).getHealth() + ((LivingEntity) bot).getAbsorptionAmount();
        double oppEffHp = ((LivingEntity) opponent).getHealth() + ((LivingEntity) opponent).getAbsorptionAmount();
        boolean obsAvailable = findHotbarSlot(Items.OBSIDIAN) >= 0;
        boolean isHighTier = tier.isHighSkill();

        CrystalCandidate chosen = null;
        // Pass 1: Existing crystals in range
        for (CrystalCandidate c : candidates) {
            if (c.existingCrystal == null || !((Entity) c.existingCrystal).isAlive()) continue;
            if (!passesSafetyFilter(c, botEffHp, oppEffHp, outOfTotems, caution, isHighTier)) continue;
            if (c.targetDamage >= 5.0) {
                chosen = c;
                break;
            }
        }

        // Pass 2: Best new crystal placement (existing obsidian or new obsidian on solid ground)
        if (chosen == null) {
            for (CrystalCandidate c : candidates) {
                if (c.needsObsidian && !obsAvailable) continue;
                if (!passesSafetyFilter(c, botEffHp, oppEffHp, outOfTotems, caution, isHighTier)) continue;
                double minTargetDmg = outOfTotems ? 5.0 : 3.5;
                if (c.targetDamage >= minTargetDmg) {
                    chosen = c;
                    break;
                }
            }
        }
        shortCachedCandidate = chosen;
        shortCachedCandTick = ageTicks;
        shortCachedBotPos = curBotPos;
        shortCachedOppPos = curOppPos;
        return chosen;
    }

    private List<CrystalCandidate> findCrystalPlacements(Vec3 predictedTarget, double selfWeight, boolean allowSuicide, double maxReach) {
        List<CrystalCandidate> list = new ArrayList<>(16);
        Vec3 botEye = ((Entity) bot).getEyePosition();
        Vec3 botPos = ModVersionCompat.getPosition(bot);
        Vec3 targetPos = ModVersionCompat.getPosition(opponent);
        BlockPos targetBlock = ((Entity) opponent).blockPosition();
        double maxReachSq = maxReach * maxReach;
        double botHealth = ((LivingEntity) bot).getHealth();

        int searchRadius = maxReach > 4.6 ? 5 : 4;

        // Hoist ONE single spatial entity query across the entire search volume (eliminates 100-150 chunk queries per tick!)
        AABB scanBounds = new AABB(
                targetBlock.getX() - searchRadius - 1.0, targetBlock.getY() - 3.0, targetBlock.getZ() - searchRadius - 1.0,
                targetBlock.getX() + searchRadius + 2.0, targetBlock.getY() + 6.0, targetBlock.getZ() + searchRadius + 2.0
        );
        List<EndCrystal> nearbyCrystals = new ArrayList<>(8);
        List<AABB> nearbyLivingBoxes = new ArrayList<>(8);
        for (Entity e : level.getEntities(null, scanBounds)) {
            if (!e.isAlive()) continue;
            if (e instanceof EndCrystal ec) {
                nearbyCrystals.add(ec);
            } else if (e instanceof LivingEntity) {
                nearbyLivingBoxes.add(e.getBoundingBox());
            }
        }

        // Hoist armor, enchantment, resistance & AABB snapshots ONCE for target and bot (eliminates ~200+ inventory/enchant scans!)
        ModDamageProfile targetProfile = ModDamageProfile.capture(level, opponent);
        ModDamageProfile botProfile = ModDamageProfile.capture(level, bot);

        int tx = targetBlock.getX(), ty = targetBlock.getY(), tz = targetBlock.getZ();
        BlockPos.MutableBlockPos mPos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos mBelow = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos mAbove = new BlockPos.MutableBlockPos();

        for (int dx = -searchRadius; dx <= searchRadius; dx++) {
            int px = tx + dx;
            double cx = px + 0.5;
            double edx = cx - botEye.x;
            double edxSq = edx * edx;
            if (edxSq > maxReachSq) continue;

            for (int dz = -searchRadius; dz <= searchRadius; dz++) {
                int pz = tz + dz;
                double cz = pz + 0.5;
                double edz = cz - botEye.z;
                double horizEyeSq = edxSq + edz * edz;
                if (horizEyeSq > maxReachSq) continue;

                for (int dy = -2; dy <= 2; dy++) {
                    int py = ty + dy;
                    double cy = py + 1.0;
                    double edy = cy - botEye.y;
                    if (horizEyeSq + edy * edy > maxReachSq) continue;

                    // Quick optimistic upper-bound prune BEFORE touching chunk/raytracing!
                    double tdx = cx - targetPos.x, tdy = cy - targetPos.y, tdz = cz - targetPos.z;
                    double targetDistSq = tdx * tdx + tdy * tdy + tdz * tdz;
                    if (targetDistSq > 144.0) continue; // > 12.0 crystal blast radius
                    double targetDist = Math.sqrt(targetDistSq);
                    if (estimateMaxPossibleDamage(targetDist, 12.0, targetProfile) < 3.4) continue;

                    mPos.set(px, py, pz);
                    BlockState baseState = level.getBlockState(mPos);
                    Block block = baseState.getBlock();

                    boolean isObsidian = (block == Blocks.OBSIDIAN || block == Blocks.BEDROCK);
                    boolean canPlaceObsidian = false;
                    if (!isObsidian) {
                        if (!(baseState.isAir() || (!baseState.liquid() && (baseState.canBeReplaced() || baseState.getCollisionShape(level, mPos).isEmpty())))) {
                            continue;
                        }
                        mBelow.set(px, py - 1, pz);
                        if (!isSolidFloor(level, mBelow)) continue;
                        // Check if any living entity/crystal blocks placing obsidian at (px, py, pz)
                        boolean baseBlocked = false;
                        for (int i = 0; i < nearbyLivingBoxes.size(); i++) {
                            AABB b = nearbyLivingBoxes.get(i);
                            if (b.maxX > px && b.minX < px + 1.0 && b.maxY > py && b.minY < py + 1.0 && b.maxZ > pz && b.minZ < pz + 1.0) {
                                baseBlocked = true;
                                break;
                            }
                        }
                        if (!baseBlocked) {
                            for (int i = 0; i < nearbyCrystals.size(); i++) {
                                AABB b = ((Entity) nearbyCrystals.get(i)).getBoundingBox();
                                if (b.maxX > px && b.minX < px + 1.0 && b.maxY > py && b.minY < py + 1.0 && b.maxZ > pz && b.minZ < pz + 1.0) {
                                    baseBlocked = true;
                                    break;
                                }
                            }
                        }
                        if (baseBlocked) continue;
                        canPlaceObsidian = true;
                    }

                    mAbove.set(px, py + 1, pz);
                    if (!level.isEmptyBlock(mAbove)) continue;

                    double cMinX = cx - 0.9, cMaxX = cx + 0.9;
                    double cMinY = cy, cMaxY = cy + 2.0;
                    double cMinZ = cz - 0.9, cMaxZ = cz + 0.9;

                    boolean entityBlocked = false;
                    for (int i = 0; i < nearbyLivingBoxes.size(); i++) {
                        AABB b = nearbyLivingBoxes.get(i);
                        if (b.maxX > cMinX && b.minX < cMaxX && b.maxY > cMinY && b.minY < cMaxY && b.maxZ > cMinZ && b.minZ < cMaxZ) {
                            entityBlocked = true;
                            break;
                        }
                    }
                    if (entityBlocked) continue;

                    EndCrystal existingCrystal = null;
                    for (int i = 0; i < nearbyCrystals.size(); i++) {
                        EndCrystal ec = nearbyCrystals.get(i);
                        AABB b = ((Entity) ec).getBoundingBox();
                        if (b.maxX > cMinX && b.minX < cMaxX && b.maxY > cMinY && b.minY < cMaxY && b.maxZ > cMinZ && b.minZ < cMaxZ) {
                            existingCrystal = ec;
                            break;
                        }
                    }

                    Vec3 crystalVec = new Vec3(cx, cy, cz);
                    DamageResult targetRes = calculateDamageFast(level, crystalVec, targetDist, targetProfile, 12.0);
                    double targetDmg = targetRes.finalDamage;
                    if (targetDmg < 3.4) continue;

                    double bdx = cx - botPos.x, bdy = cy - botPos.y, bdz = cz - botPos.z;
                    double botDist = Math.sqrt(bdx * bdx + bdy * bdy + bdz * bdz);
                    DamageResult selfRes = calculateDamageFast(level, crystalVec, botDist, botProfile, 12.0);
                    double selfDmg = selfRes.finalDamage;

                    if (!allowSuicide && selfDmg >= botHealth) {
                        continue;
                    }

                    double leadDist = predictedTarget != null ? crystalVec.distanceTo(predictedTarget) : -1.0;
                    double score = scoreCandidate(
                            targetDmg, selfDmg, selfWeight,
                            canPlaceObsidian, existingCrystal != null,
                            targetPos.y, botPos.y, cy,
                            botDist, leadDist
                    );

                    list.add(new CrystalCandidate(mPos.immutable(), crystalVec, canPlaceObsidian, existingCrystal,
                            targetDmg, selfDmg, selfRes.rawDamage, score));
                }
            }
        }

        list.sort(Comparator.comparingDouble((CrystalCandidate c) -> c.score).reversed());
        return list;
    }

    private static double scoreCandidate(double targetDmg, double selfDmg, double selfWeight,
                                         boolean needsObsidian, boolean hasExistingCrystal,
                                         double targetY, double botY, double crystalY,
                                         double botDistToCrystal, double leadDist) {
        double score = targetDmg - (selfDmg * selfWeight);
        if (selfDmg > 6.0) {
            score -= Math.pow(selfDmg - 6.0, 1.35) * 0.65;
        }
        if (crystalY >= botY + 0.85 && selfDmg <= 4.0 && targetDmg >= 6.0) {
            score += 3.2;
        }
        if (crystalY <= botY + 0.45 && botDistToCrystal < 2.2) {
            score -= 4.5;
        }
        if (!needsObsidian && !hasExistingCrystal && targetDmg >= 5.0) {
            score += 1.4;
        }
        if (crystalY <= targetY + 0.5 && targetDmg >= 6.0) {
            score += 2.2;
        }
        if (leadDist >= 0.0 && leadDist <= 2.6) {
            score += Math.max(0.0, 2.0 - leadDist * 0.7);
        }
        if (hasExistingCrystal) {
            score += 5.0;
        }
        return score;
    }

    private static boolean hasSafeExplosionIFrames(LivingEntity entity, double rawIncomingDmg) {
        int noDamageTicks = ModVersionCompat.getNoDamageTicks(entity);
        float lastHurt = ModVersionCompat.getLastHurt(entity);
        return noDamageTicks > 10 && rawIncomingDmg <= (lastHurt + 0.5);
    }

    private boolean passesSafetyFilter(CrystalCandidate c, double botEffHp, double oppEffHp,
                                       boolean outOfTotems, boolean cautionReset, boolean isHighTier) {
        double selfDmg = c.selfDamage;
        double targetDmg = c.targetDamage;
        double rawSelfDmg = c.rawSelfDamage;
        boolean hasSafeIFrames = hasSafeExplosionIFrames(bot, rawSelfDmg);
        boolean lethalFinisher = isOpponentNoTotemReacted() && targetDmg >= oppEffHp;

        if (outOfTotems) {
            double maxSelf = botEffHp >= 13.0 ? 6.5 : 4.2;
            if (!hasSafeIFrames && (selfDmg > maxSelf || selfDmg >= (botEffHp - 5.0))) return false;
            return lethalFinisher || targetDmg >= selfDmg * 1.15;
        }
        if (cautionReset && !hasSafeIFrames && !lethalFinisher) {
            if (selfDmg > 4.0 || selfDmg >= (botEffHp - 4.5) || targetDmg < selfDmg * 1.35) return false;
        }
        if (!hasSafeIFrames && !lethalFinisher) {
            if (selfDmg >= (botEffHp - 2.5)) return false;
            if (isHighTier && !isHackerMode() && selfDmg > 5.5 && targetDmg < (selfDmg * 1.15)) return false;
        }

        // 1vX Teammate Friendly-Fire Awareness
        if (!teammates.isEmpty() && !lethalFinisher) {
            for (ModBotAgent mate : teammates) {
                if (mate == null || mate == this || !((Entity) mate.bot).isAlive()) continue;
                double mateHp = ((LivingEntity) mate.bot).getHealth() + ((LivingEntity) mate.bot).getAbsorptionAmount();
                double mateDmg = calculateCrystalDamage(level, c.crystalVec, mate.bot);
                if (mateDmg >= (mateHp - 2.0) && mateDmg > 6.0) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isBreakSafeForSelf(Vec3 crystalLoc) {
        double selfDmg = calculateCrystalDamage(level, crystalLoc, bot);
        double rawSelfDmg = calculateRawExplosionDamage(level, crystalLoc, bot, 12.0);
        double targetDmg = calculateCrystalDamage(level, crystalLoc, opponent);
        double botEffHp = ((LivingEntity) bot).getHealth() + ((LivingEntity) bot).getAbsorptionAmount();
        double oppEffHp = ((LivingEntity) opponent).getHealth() + ((LivingEntity) opponent).getAbsorptionAmount();
        if (hasSafeExplosionIFrames(bot, rawSelfDmg)) {
            return true;
        }
        if (isOpponentNoTotemReacted() && targetDmg >= oppEffHp) {
            return true;
        }
        if (isBotOutOfTotems()) {
            return selfDmg < (botEffHp - 4.5) && selfDmg <= 6.8;
        }
        if (!isHackerMode() && cautionResetTicks > 0) {
            return selfDmg <= 4.5 && selfDmg < (botEffHp - 4.0);
        }
        return selfDmg < (botEffHp - 2.5);
    }

    private boolean shouldHoldForImmunityFrames(Vec3 crystalLoc) {
        Tier tier = profile.getTier();
        if (tier != Tier.EXPERT && tier != Tier.COMPETITIVE) return false;
        // Vanilla i-frames are ONLY active while damageCooldownTime > 10 (ticks 20 -> 11).
        // Release at <= 11 so Expert & Competitive detonate on the exact first vulnerable tick!
        if (isOpponentNoTotemReacted() || ModVersionCompat.getNoDamageTicks(opponent) <= 11) {
            return false;
        }
        double rawEstDmg = calculateRawExplosionDamage(level, crystalLoc, opponent, 12.0);
        return rawEstDmg <= ModVersionCompat.getLastHurt(opponent) + 0.5;
    }

    // ==================== 6. ANCHOR ACTION (1:1 WITH AnchorAction.java) ====================

    private boolean tickAnchorSequence() {
        double dist = Math.hypot(((Entity) opponent).getX() - ((Entity) bot).getX(),
                ((Entity) opponent).getZ() - ((Entity) bot).getZ());
        if (dist > 5.8 || targetAnchorPos == null) {
            anchorStep = AnchorStep.DONE;
            targetAnchorPos = null;
            return false;
        }
        if (anchorStepDelay > 0) {
            anchorStepDelay--;
            return true;
        }

        Tier tier = profile.getTier();
        int stepWait = (tier == Tier.COMPETITIVE || tier == Tier.EXPERT || tier == Tier.HACKER || tier == Tier.CUSTOM) ? 0 : 1;
        Vec3 center = new Vec3(targetAnchorPos.getX() + 0.5, targetAnchorPos.getY() + 0.5, targetAnchorPos.getZ() + 0.5);
        aimAtImmediate(center);

        switch (anchorStep) {
            case PLACE -> {
                int anchorSlot = findHotbarSlot(Items.RESPAWN_ANCHOR);
                if (anchorSlot < 0 || !isPassable(level, targetAnchorPos) || !hasSolidSupportFace(targetAnchorPos)) {
                    anchorStep = AnchorStep.DONE;
                    targetAnchorPos = null;
                    return false;
                }
                selectHotbarSlot(anchorSlot);
                originalBlocks.putIfAbsent(targetAnchorPos, level.getBlockState(targetAnchorPos));
                BlockPos below = targetAnchorPos.below();
                if (isSolidFloor(level, below)) {
                    BlockHitResult hit = new BlockHitResult(new Vec3(below.getX() + 0.5, below.getY() + 1.0, below.getZ() + 0.5), Direction.UP, below, false);
                    bot.gameMode.useItemOn(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND, hit);
                }
                if (level.getBlockState(targetAnchorPos).getBlock() != Blocks.RESPAWN_ANCHOR) {
                    level.setBlockAndUpdate(targetAnchorPos, Blocks.RESPAWN_ANCHOR.defaultBlockState());
                }
                MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
                MojangModRuntime.broadcastModEquipment(bot);
                anchorStep = AnchorStep.CHARGE;
                anchorStepDelay = stepWait;
                return true;
            }
            case CHARGE -> {
                BlockState curState = level.getBlockState(targetAnchorPos);
                if (curState.getBlock() != Blocks.RESPAWN_ANCHOR) {
                    anchorStep = AnchorStep.DONE;
                    targetAnchorPos = null;
                    return false;
                }
                int glowSlot = findHotbarSlot(Items.GLOWSTONE);
                if (glowSlot < 0) {
                    anchorStep = AnchorStep.DONE;
                    targetAnchorPos = null;
                    return false;
                }
                selectHotbarSlot(glowSlot);
                originalBlocks.putIfAbsent(targetAnchorPos, curState);
                BlockHitResult hit = new BlockHitResult(center, Direction.UP, targetAnchorPos, false);
                bot.gameMode.useItemOn(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND, hit);
                BlockState afterCharge = level.getBlockState(targetAnchorPos);
                if (afterCharge.getBlock() == Blocks.RESPAWN_ANCHOR && afterCharge.getValue(RespawnAnchorBlock.CHARGE) == 0) {
                    RespawnAnchorBlock.charge(bot, level, targetAnchorPos, afterCharge);
                }
                MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
                MojangModRuntime.broadcastModEquipment(bot);
                anchorStep = AnchorStep.DETONATE;
                anchorStepDelay = stepWait;
                return true;
            }
            case DETONATE -> {
                BlockState curState = level.getBlockState(targetAnchorPos);
                if (curState.getBlock() != Blocks.RESPAWN_ANCHOR) {
                    anchorStep = AnchorStep.DONE;
                    targetAnchorPos = null;
                    return false;
                }
                double selfDmg = calculateExplosionDamage(level, center, bot, 10.0);
                double rawSelfDmg = calculateRawExplosionDamage(level, center, bot, 10.0);
                double botEffHp = ((LivingEntity) bot).getHealth() + ((LivingEntity) bot).getAbsorptionAmount();
                boolean safeIFrames = hasSafeExplosionIFrames(bot, rawSelfDmg);
                if (!safeIFrames && !opponentHasNoTotem && selfDmg >= (botEffHp - 2.5)) {
                    anchorStep = AnchorStep.DONE;
                    targetAnchorPos = null;
                    return false;
                }
                int nonFuelSlot = findSwordSlot();
                if (nonFuelSlot < 0) nonFuelSlot = findHotbarSlot(Items.OBSIDIAN);
                if (nonFuelSlot >= 0) selectHotbarSlot(nonFuelSlot);
                this.lastBotSelfBlastTick = ageTicks;
                BlockHitResult hit = new BlockHitResult(center, Direction.UP, targetAnchorPos, false);
                bot.gameMode.useItemOn(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND, hit);
                MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
                MojangModRuntime.broadcastModEquipment(bot);
                if (tracker != null) tracker.getBotStats().recordAnchorDetonated();
                nextAnchorReadyTick = ageTicks + (tier == Tier.COMPETITIVE || tier == Tier.EXPERT ? 6 : 12);
                anchorStep = AnchorStep.DONE;
                targetAnchorPos = null;
                return false;
            }
            default -> {
                anchorStep = AnchorStep.DONE;
                targetAnchorPos = null;
                return false;
            }
        }
    }

    private BlockPos findBestAnchorPos() {
        BlockPos oppFeet = ((Entity) opponent).blockPosition();
        Vec3 botEye = ((Entity) bot).getEyePosition();
        double botEffHp = ((LivingEntity) bot).getHealth() + ((LivingEntity) bot).getAbsorptionAmount();
        boolean outOfTotems = isBotOutOfTotems();

        BlockPos[] candidates = {
                oppFeet.above(2),
                oppFeet.offset(1, 0, 0),
                oppFeet.offset(-1, 0, 0),
                oppFeet.offset(0, 0, 1),
                oppFeet.offset(0, 0, -1),
                oppFeet.offset(1, 1, 0),
                oppFeet.offset(-1, 1, 0),
                oppFeet.offset(0, 1, 1),
                oppFeet.offset(0, 1, -1)
        };

        BlockPos best = null;
        double bestScore = -999.0;
        for (BlockPos p : candidates) {
            boolean existing = level.getBlockState(p).getBlock() == Blocks.RESPAWN_ANCHOR;
            if (!existing) {
                if (!isPassable(level, p) || !hasSolidSupportFace(p) || hasBlockingEntityAtBlock(level, p)) continue;
            }
            Vec3 center = new Vec3(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
            if (center.distanceTo(botEye) > 4.5) continue;
            double oppDmg = calculateExplosionDamage(level, center, opponent, 10.0);
            double selfDmg = calculateExplosionDamage(level, center, bot, 10.0);
            double rawSelfDmg = calculateRawExplosionDamage(level, center, bot, 10.0);
            if (outOfTotems) {
                if (selfDmg > 5.0 || selfDmg >= (botEffHp - 5.5) || oppDmg < 6.0) continue;
            } else {
                boolean safeIFrames = hasSafeExplosionIFrames(bot, rawSelfDmg);
                double oppEffHp = ((LivingEntity) opponent).getHealth() + ((LivingEntity) opponent).getAbsorptionAmount();
                boolean lethalWin = opponentHasNoTotem && oppDmg >= oppEffHp;
                if (!safeIFrames && !lethalWin && selfDmg >= (botEffHp - 2.5)) continue;
                if (cautionResetTicks > 0 && !safeIFrames && selfDmg > 4.0) continue;
            }
            double score = oppDmg - (selfDmg * (outOfTotems ? 2.5 : 1.05)) + (existing ? 4.0 : 0.0);
            if (score > bestScore && oppDmg >= 4.0) {
                bestScore = score;
                best = p;
            }
        }
        return best;
    }

    private boolean hasSolidSupportFace(BlockPos pos) {
        for (Direction dir : Direction.values()) {
            if (isSolidFloor(level, pos.relative(dir))) return true;
        }
        return false;
    }

    // ==================== 7. PEARL ACTION (1:1 WITH PearlAction.java) ====================

    private boolean startPearlSequence() {
        int pearlSlot = findHotbarSlot(Items.ENDER_PEARL);
        if (pearlSlot < 0) return false;

        double bx = ((Entity) bot).getX();
        double bz = ((Entity) bot).getZ();
        double ox = ((Entity) opponent).getX();
        double oz = ((Entity) opponent).getZ();
        Vec3 oppVel = ((Entity) opponent).getDeltaMovement();
        boolean tightChase = isOpponentNoTotemReacted() || opponentRecentlyPoppedTicks > 0;
        boolean escapeMode = isBotOutOfTotems() || (cautionResetTicks > 0 && ((LivingEntity) bot).getHealth() <= 13.5f);

        double targetX;
        double targetZ;
        if (escapeMode) {
            double awayX = bx - ox;
            double awayZ = bz - oz;
            double len = Math.hypot(awayX, awayZ);
            if (len < 0.1) { awayX = 1.0; awayZ = 0.0; len = 1.0; }
            targetX = bx + (awayX / len) * 11.5;
            targetZ = bz + (awayZ / len) * 11.5;
        } else {
            double[] landing = computeSpacingPearlLandingOffset(bx, bz, ox, oz, oppVel.x, oppVel.z, tightChase);
            targetX = landing[0];
            targetZ = landing[1];
        }

        double dx = targetX - bx;
        double dy = ((Entity) opponent).getY() - ((Entity) bot).getEyeY();
        double dz = targetZ - bz;

        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = solvePearlPitch(dx, dy, dz, isEntityInHole(bot));
        if (Float.isNaN(pitch)) pitch = -25.0f;

        if (isHackerMode()) {
            selectHotbarSlot(pearlSlot);
            MojangModRuntime.setModLook(bot, yaw, pitch);
            bot.gameMode.useItem(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND);
            MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
            ticksSinceLastPearl = 0;
            nextPearlReadyTick = ageTicks + 25;
            if (tracker != null) tracker.getBotStats().recordPearlThrown();
            int sword = findSwordSlot();
            if (sword >= 0) selectHotbarSlot(sword);
            MojangModRuntime.broadcastModEquipment(bot);
            return true;
        }

        selectHotbarSlot(pearlSlot);
        MojangModRuntime.broadcastModEquipment(bot);
        this.plannedPearlYaw = yaw;
        this.plannedPearlPitch = pitch;
        this.pearlPhase = PearlPhase.AIM_HOLD;
        this.pearlPhaseTicks = (profile.getTier() == Tier.COMPETITIVE || profile.getTier() == Tier.EXPERT) ? 1 : 2;
        return true;
    }

    private boolean tickPearlSequence() {
        int pearlSlot = findHotbarSlot(Items.ENDER_PEARL);
        if (pearlSlot < 0) {
            pearlPhase = PearlPhase.IDLE;
            return false;
        }
        switch (pearlPhase) {
            case AIM_HOLD -> {
                if (pearlPhaseTicks > 0) {
                    pearlPhaseTicks--;
                    return true;
                }
                pearlPhase = PearlPhase.THROW;
                return true;
            }
            case THROW -> {
                selectHotbarSlot(pearlSlot);
                MojangModRuntime.setModLook(bot, plannedPearlYaw, plannedPearlPitch);
                bot.gameMode.useItem(bot, level, ((LivingEntity) bot).getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND);
                MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
                ticksSinceLastPearl = 0;
                int baseCd = (drillMode == DrillType.PEARL_DODGE)
                        ? Math.max(18, (int) Math.round(35.0 / drillIntensityMultiplier))
                        : 45;
                nextPearlReadyTick = ageTicks + baseCd;
                if (tracker != null) tracker.getBotStats().recordPearlThrown();
                pearlPhase = PearlPhase.SWAP_BACK;
                pearlPhaseTicks = 1;
                return true;
            }
            case SWAP_BACK -> {
                int readySlot = profile.getTier().isHighSkill() ? findHotbarSlot(Items.END_CRYSTAL) : -1;
                if (readySlot < 0) readySlot = findSwordSlot();
                if (readySlot >= 0) selectHotbarSlot(readySlot);
                MojangModRuntime.broadcastModEquipment(bot);
                pearlPhase = PearlPhase.IDLE;
                return false;
            }
            default -> {
                pearlPhase = PearlPhase.IDLE;
                return false;
            }
        }
    }

    private static boolean shouldTriggerGapClosePearl(Tier tier, double distance, boolean oppGainingDistance,
                                                      double botEffHp, boolean oppHotVulnerable, int ticksSinceLastPearl) {
        double minHp = (tier == Tier.HACKER) ? 6.5 : (oppHotVulnerable ? 8.0 : 11.0);
        if (botEffHp < minHp) return false;
        int casualMinGap = switch (tier) {
            case HACKER -> 20;
            case COMPETITIVE, CUSTOM -> 45;
            case EXPERT -> 52;
            case ADVANCED -> 62;
            default -> 75;
        };
        if (!oppHotVulnerable && ticksSinceLastPearl < casualMinGap) return false;
        return switch (tier) {
            case HACKER -> distance >= 5.2 || (distance >= 4.2 && (oppGainingDistance || oppHotVulnerable));
            case COMPETITIVE, CUSTOM -> distance >= 7.8 || (distance >= 5.8 && (oppGainingDistance || oppHotVulnerable));
            case EXPERT -> distance >= 8.8 || (distance >= 6.5 && (oppGainingDistance || oppHotVulnerable));
            case ADVANCED -> distance >= 10.2 || (distance >= 7.6 && oppGainingDistance);
            default -> distance >= 12.0;
        };
    }

    private static double[] computeSpacingPearlLandingOffset(double botX, double botZ, double oppX, double oppZ,
                                                             double oppVelX, double oppVelZ, boolean tightChase) {
        double toOppX = oppX - botX;
        double toOppZ = oppZ - botZ;
        double horiz = Math.hypot(toOppX, toOppZ);
        if (horiz < 0.5) return new double[]{oppX, oppZ};
        double leadX = oppX + oppVelX * 3.0;
        double leadZ = oppZ + oppVelZ * 3.0;
        double dirX = toOppX / horiz;
        double dirZ = toOppZ / horiz;
        double stopShort = tightChase ? Math.min(1.4, horiz * 0.22) : Math.min(2.45, Math.max(1.5, horiz * 0.28));
        return new double[]{leadX - dirX * stopShort, leadZ - dirZ * stopShort};
    }

    private static float solvePearlPitch(double dx, double dy, double dz, boolean highArc) {
        double horizDist = Math.hypot(dx, dz);
        if (horizDist < 0.001) return -90.0f;
        double v = 1.5;
        double g = 0.03;
        double v2 = v * v;
        double v4 = v2 * v2;
        double disc = v4 - g * (g * horizDist * horizDist + 2.0 * dy * v2);
        if (disc < 0) return -35.0f;
        double root = Math.sqrt(disc);
        double tanTheta = highArc ? (v2 + root) / (g * horizDist) : (v2 - root) / (g * horizDist);
        return (float) -Math.toDegrees(Math.atan(tanTheta));
    }

    // ==================== 8. HEAL, DEFENSIVE, COVER & MELEE ACTIONS ====================

    private boolean tickHealAction() {
        int appleSlot = findHotbarSlot(Items.ENCHANTED_GOLDEN_APPLE);
        if (appleSlot < 0) appleSlot = findHotbarSlot(Items.GOLDEN_APPLE);
        if (appleSlot < 0) {
            currentlyEating = false;
            return false;
        }
        double dist = Math.hypot(((Entity) opponent).getX() - ((Entity) bot).getX(),
                ((Entity) opponent).getZ() - ((Entity) bot).getZ());
        if (currentlyEating && dist < 3.2 && !botBehindCover) {
            ((LivingEntity) bot).stopUsingItem();
            currentlyEating = false;
            return false;
        }
        selectHotbarSlot(appleSlot);
        if (!currentlyEating) {
            ((LivingEntity) bot).startUsingItem(InteractionHand.MAIN_HAND);
            MojangModRuntime.broadcastModEquipment(bot);
            currentlyEating = true;
            return true;
        }
        if (((LivingEntity) bot).isUsingItem()) {
            return true;
        }
        currentlyEating = false;
        int swordSlot = findSwordSlot();
        if (swordSlot >= 0) selectHotbarSlot(swordSlot);
        MojangModRuntime.broadcastModEquipment(bot);
        return false;
    }

    private EndCrystal findSafeCounterCrystal() {
        double botHealth = ((LivingEntity) bot).getHealth() + ((LivingEntity) bot).getAbsorptionAmount();
        AABB box = ((Entity) bot).getBoundingBox().inflate(4.5);
        for (EndCrystal ec : level.getEntitiesOfClass(EndCrystal.class, box)) {
            if (!((Entity) ec).isAlive()) continue;
            Vec3 pos = ModVersionCompat.getPosition(ec);
            double selfDmg = calculateCrystalDamage(level, pos, bot);
            double oppDmg = calculateCrystalDamage(level, pos, opponent);
            if (selfDmg <= 3.5 && selfDmg < (botHealth - 5.5) && oppDmg >= 5.0) {
                return ec;
            }
        }
        return null;
    }

    private boolean hasDangerousCrystalNearby() {
        AABB box = ((Entity) bot).getBoundingBox().inflate(4.5);
        for (EndCrystal ec : level.getEntitiesOfClass(EndCrystal.class, box)) {
            if (((Entity) ec).isAlive() && calculateCrystalDamage(level, ModVersionCompat.getPosition(ec), bot) >= 4.5) {
                return true;
            }
        }
        return false;
    }

    private BlockPos findDefensiveShieldBlock() {
        BlockPos feet = ((Entity) bot).blockPosition();
        int dx = Integer.compare(((Entity) opponent).blockPosition().getX(), feet.getX());
        int dz = Integer.compare(((Entity) opponent).blockPosition().getZ(), feet.getZ());
        int[][] offsets = {
                {dx != 0 ? dx : 1, 0},
                {0, dz != 0 ? dz : 1},
                {1, 0}, {-1, 0}, {0, 1}, {0, -1}
        };
        for (int[] off : offsets) {
            BlockPos cand = feet.offset(off[0], 0, off[1]);
            if (isPassable(level, cand) && isSolidFloor(level, cand.below()) && !hasBlockingEntityAtBlock(level, cand)) {
                return cand;
            }
        }
        return null;
    }

    private boolean checkBehindCover(Vec3 botVec, Vec3 threatVec) {
        if (botVec == null || threatVec == null) return false;
        double dx = threatVec.x - botVec.x;
        double dz = threatVec.z - botVec.z;
        double len = Math.hypot(dx, dz);
        if (len < 0.25) return false;
        int sx = (int) Math.round(dx / len);
        int sz = (int) Math.round(dz / len);
        if (sx == 0 && sz == 0) return false;
        BlockPos coverPos = BlockPos.containing(botVec.x, botVec.y, botVec.z).offset(sx, 0, sz);
        return isSolidFloor(level, coverPos);
    }

    private Vec3 findBestAntiCrystalCoverSpot(Vec3 botVec, Vec3 oppVec, Vec3 threatVec) {
        BlockPos base = BlockPos.containing(botVec.x, botVec.y, botVec.z);
        double curScore = scoreCoverCandidate(base, botVec, oppVec, threatVec);
        Vec3 best = null;
        double bestScore = curScore + 2.0;

        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos cand = base.offset(dx, dy, dz);
                    if (!isPassable(level, cand) || !isPassable(level, cand.above()) || !isSolidFloor(level, cand.below())) {
                        continue;
                    }
                    double sc = scoreCoverCandidate(cand, botVec, oppVec, threatVec);
                    if (sc > bestScore) {
                        bestScore = sc;
                        best = new Vec3(cand.getX() + 0.5, cand.getY(), cand.getZ() + 0.5);
                    }
                }
            }
        }
        return best;
    }

    private double scoreCoverCandidate(BlockPos cand, Vec3 botVec, Vec3 oppVec, Vec3 threatVec) {
        Vec3 cVec = new Vec3(cand.getX() + 0.5, cand.getY(), cand.getZ() + 0.5);
        double score = 0.0;
        if (threatVec != null) {
            double yDiff = threatVec.y - cVec.y;
            if (yDiff >= 0.8) {
                score += Math.min(7.5, yDiff * 3.5);
            }
            double tdx = threatVec.x - cVec.x;
            double tdz = threatVec.z - cVec.z;
            double tLen = Math.hypot(tdx, tdz);
            if (tLen > 0.3) {
                int sx = (int) Math.round(tdx / tLen);
                int sz = (int) Math.round(tdz / tLen);
                if ((sx != 0 || sz != 0) && isSolidFloor(level, cand.offset(sx, 0, sz))) {
                    score += 7.5;
                }
            }
            if (tLen < 2.3) score -= 9.0;
            else if (tLen >= 3.0 && tLen <= 5.0) score += 1.5;
        }
        double oppDist = cVec.distanceTo(oppVec);
        if (oppDist > 7.5) score -= (oppDist - 7.5) * 1.5;
        score -= cVec.distanceTo(botVec) * 0.35;
        return score;
    }

    private boolean executeMeleeAttack(boolean useAxe) {
        if (useAxe) {
            int axeSlot = findHotbarSlot(Items.NETHERITE_AXE);
            if (axeSlot >= 0) selectHotbarSlot(axeSlot);
        } else {
            int swordSlot = findSwordSlot();
            if (swordSlot >= 0) selectHotbarSlot(swordSlot);
        }
        MojangModRuntime.broadcastModEquipment(bot);
        aimAtImmediate(((Entity) opponent).getEyePosition().subtract(0.0, 0.2, 0.0));

        Tier tier = profile.getTier();
        float cooldown = ((Player) bot).getAttackStrengthScale(0.5f);
        float threshold = useAxe ? 0.60f : getMeleeThreshold(tier);
        if (cooldown < threshold) {
            preparingCrit = false;
            return false;
        }

        // Jump crit only when pure meleeing (not when crystals are ready for fast hit-crystal chains — 1:1 with MeleeAction.java)
        boolean crystalsPreferred = settings.isEnableCrystals() && findHotbarSlot(Items.END_CRYSTAL) >= 0;
        boolean allowJumpCrit = (tier != Tier.BEGINNER && tier != Tier.NOVICE && !isBotOutOfTotems())
                && (!crystalsPreferred || isOpponentNoTotemReacted());
        double dist = Math.hypot(((Entity) opponent).getX() - ((Entity) bot).getX(),
                ((Entity) opponent).getZ() - ((Entity) bot).getZ());
        if (allowJumpCrit && !useAxe) {
            if (!preparingCrit && ((Entity) bot).onGround() && dist <= 3.0) {
                ((LivingEntity) bot).setJumping(true);
                preparingCrit = true;
                critTimeoutTicks = 0;
                return true;
            }
            if (preparingCrit) {
                critTimeoutTicks++;
                if (((Entity) bot).getDeltaMovement().y > 0.0 && critTimeoutTicks < 4) {
                    return true;
                }
                preparingCrit = false;
            }
        } else {
            preparingCrit = false;
        }

        if (tracker != null) {
            tracker.getBotStats().recordMeleeSwing();
        }
        double whiffChance = (tier == Tier.BEGINNER)
                ? profile.getMistakeChance() * 0.85
                : profile.getMistakeChance() * 0.6;
        if (timer.rollMistake(whiffChance)) {
            MojangModRuntime.swingModHand(bot, InteractionHand.MAIN_HAND);
            if (tier == Tier.BEGINNER) {
                nextMeleeTick = ageTicks + 18;
            }
            return false;
        }
        MojangModRuntime.attackModTarget(bot, opponent);
        if (tracker != null) {
            tracker.getBotStats().recordMeleeHit();
        }
        if (useAxe) {
            opponentShieldBrokenTicks = 100;
        }
        nextHitCrystalTick = ageTicks + (tier == Tier.HACKER ? 18 : 55);
        nextMeleeTick = ageTicks + (tier == Tier.HACKER ? 10 : (tier == Tier.BEGINNER ? 24 : (tier.isHighSkill() ? 24 : 12)));
        if (tier != Tier.BEGINNER) {
            sprintResetTicks = (tier == Tier.INTERMEDIATE || tier == Tier.NOVICE) ? 3 : 2;
        }
        return false;
    }

    private float getMeleeThreshold(Tier tier) {
        return switch (tier) {
            case BEGINNER -> 0.65f;
            case NOVICE -> 0.78f;
            case INTERMEDIATE -> 0.88f;
            default -> 0.94f;
        };
    }

    // ==================== 9. DAMAGE CALCULATION & RAYTRACING (1:1 WITH DamageCalc.java) ====================

    private static final class DamageResult {
        static final DamageResult ZERO = new DamageResult(0.0, 0.0);
        final double rawDamage;
        final double finalDamage;

        DamageResult(double rawDamage, double finalDamage) {
            this.rawDamage = rawDamage;
            this.finalDamage = finalDamage;
        }
    }

    private static final class ModDamageProfile {
        final LivingEntity entity;
        final double defense;
        final double toughnessDivisor;
        final double enchantFactor;
        final double resistanceFactor;
        final double diffMultiplier;
        final double minX, maxX, minY, maxY, minZ, maxZ, midX, midY, midZ;

        private ModDamageProfile(LivingEntity entity, double defense, double toughness, int epf,
                                 double resistanceFactor, double diffMultiplier, AABB box) {
            this.entity = entity;
            this.defense = defense;
            this.toughnessDivisor = 2.0 + toughness / 4.0;
            this.enchantFactor = 1.0 - (Math.min(20.0, epf) * 0.04);
            this.resistanceFactor = resistanceFactor;
            this.diffMultiplier = diffMultiplier;
            this.minX = box.minX; this.maxX = box.maxX;
            this.minY = box.minY; this.maxY = box.maxY;
            this.minZ = box.minZ; this.maxZ = box.maxZ;
            this.midX = (minX + maxX) * 0.5;
            this.midY = (minY + maxY) * 0.5;
            this.midZ = (minZ + maxZ) * 0.5;
        }

        static ModDamageProfile capture(ServerLevel level, LivingEntity entity) {
            double defense = getArmorDefense(entity);
            double toughness = getArmorToughness(entity);
            int epf = getBlastProtectionEpf(entity);
            double resFactor = 1.0;
            Holder<MobEffect> resEff = ModVersionCompat.getResistanceEffect();
            if (resEff != null && entity.hasEffect(resEff)) {
                MobEffectInstance eff = entity.getEffect(resEff);
                if (eff != null) {
                    resFactor = Math.max(0.0, 1.0 - ((eff.getAmplifier() + 1) * 0.20));
                }
            }
            double diffMult = (level != null && level.getDifficulty() == Difficulty.HARD) ? 1.5 : 1.0;
            return new ModDamageProfile(entity, defense, toughness, epf, resFactor, diffMult, ((Entity) entity).getBoundingBox());
        }

        double applyReductions(double rawDamage) {
            double effDefense = Math.max(defense * 0.2, defense - (rawDamage / toughnessDivisor));
            if (effDefense > 20.0) effDefense = 20.0;
            else if (effDefense < 0.0) effDefense = 0.0;
            double dmg = rawDamage * (1.0 - effDefense / 25.0) * enchantFactor * resistanceFactor;
            return dmg > 0.0 ? dmg : 0.0;
        }
    }

    private static double estimateMaxPossibleDamage(double dist, double maxRadius, ModDamageProfile profile) {
        if (dist > maxRadius) return 0.0;
        double impact = 1.0 - (dist / maxRadius);
        double rawMax = Math.floor((impact * impact + impact) * 42.0 + 1.0) * profile.diffMultiplier;
        return profile.applyReductions(rawMax);
    }

    private static DamageResult calculateDamageFast(ServerLevel level, Vec3 explosionVec, double dist,
                                                    ModDamageProfile profile, double maxRadius) {
        if (level == null || explosionVec == null || profile == null || dist > maxRadius) return DamageResult.ZERO;
        double exposure = calculateExposureFast(level, explosionVec, profile);
        if (exposure <= 0.0) return DamageResult.ZERO;
        double impact = (1.0 - (dist / maxRadius)) * exposure;
        double rawDamage = Math.floor((impact * impact + impact) * 42.0 + 1.0) * profile.diffMultiplier;
        return new DamageResult(rawDamage, profile.applyReductions(rawDamage));
    }

    private static double calculateExposureFast(ServerLevel level, Vec3 explosionVec, ModDamageProfile p) {
        int hits = 0;
        if (rayVisible(level, explosionVec, p.minX, p.minY, p.minZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.minX, p.minY, p.maxZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.minX, p.maxY, p.minZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.minX, p.maxY, p.maxZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.maxX, p.minY, p.minZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.maxX, p.minY, p.maxZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.maxX, p.maxY, p.minZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.maxX, p.maxY, p.maxZ, p.entity)) hits++;
        if (rayVisible(level, explosionVec, p.midX, p.midY, p.midZ, p.entity)) hits++;
        return hits / 9.0;
    }

    private static boolean rayVisible(ServerLevel level, Vec3 from, double tx, double ty, double tz, LivingEntity entity) {
        double dx = tx - from.x, dy = ty - from.y, dz = tz - from.z;
        if (dx * dx + dy * dy + dz * dz < 1e-6) return true;
        BlockHitResult res = level.clip(new ClipContext(from, new Vec3(tx, ty, tz), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
        return res.getType() == HitResult.Type.MISS;
    }

    public static double calculateCrystalDamage(ServerLevel level, Vec3 explosionVec, LivingEntity target) {
        return calculateExplosionDamage(level, explosionVec, target, 12.0);
    }

    public static double calculateRawExplosionDamage(ServerLevel level, Vec3 explosionVec, LivingEntity target, double maxRadius) {
        if (level == null || explosionVec == null || target == null || !((Entity) target).isAlive()) return 0.0;
        Vec3 targetPos = ModVersionCompat.getPosition(target);
        double dist = explosionVec.distanceTo(targetPos);
        if (dist > maxRadius) return 0.0;

        double exposure = calculateExposure(level, explosionVec, target);
        if (exposure <= 0.0) return 0.0;

        double impact = (1.0 - (dist / maxRadius)) * exposure;
        double rawDamage = Math.floor((impact * impact + impact) * 42.0 + 1.0);
        if (level.getDifficulty() == Difficulty.HARD) {
            rawDamage *= 1.5;
        }
        return rawDamage;
    }

    public static double calculateExplosionDamage(ServerLevel level, Vec3 explosionVec, LivingEntity target, double maxRadius) {
        if (level == null || explosionVec == null || target == null || !((Entity) target).isAlive()) return 0.0;
        Vec3 targetPos = ModVersionCompat.getPosition(target);
        double dist = explosionVec.distanceTo(targetPos);
        if (dist > maxRadius) return 0.0;

        double exposure = calculateExposure(level, explosionVec, target);
        if (exposure <= 0.0) return 0.0;

        double impact = (1.0 - (dist / maxRadius)) * exposure;
        double rawDamage = Math.floor((impact * impact + impact) * 42.0 + 1.0);

        if (level.getDifficulty() == Difficulty.HARD) {
            rawDamage *= 1.5;
        }

        double defense = getArmorDefense(target);
        double toughness = getArmorToughness(target);
        int blastProtEpf = getBlastProtectionEpf(target);

        double effDefense = Math.max(defense * 0.2, defense - (rawDamage / (2.0 + toughness / 4.0)));
        effDefense = Math.min(20.0, Math.max(0.0, effDefense));
        double damageAfterArmor = rawDamage * (1.0 - effDefense / 25.0);

        double epf = Math.min(20.0, blastProtEpf);
        double damageAfterEnchants = damageAfterArmor * (1.0 - (epf * 0.04));

        Holder<MobEffect> resEff = ModVersionCompat.getResistanceEffect();
        if (resEff != null && target.hasEffect(resEff)) {
            MobEffectInstance eff = target.getEffect(resEff);
            if (eff != null) {
                int amp = eff.getAmplifier() + 1;
                damageAfterEnchants *= Math.max(0.0, 1.0 - (amp * 0.20));
            }
        }
        return Math.max(0.0, damageAfterEnchants);
    }

    public static double calculateExposure(ServerLevel level, Vec3 explosionVec, LivingEntity target) {
        AABB box = ((Entity) target).getBoundingBox();
        double minX = box.minX, maxX = box.maxX;
        double minY = box.minY, maxY = box.maxY;
        double minZ = box.minZ, maxZ = box.maxZ;
        double midX = (minX + maxX) * 0.5, midY = (minY + maxY) * 0.5, midZ = (minZ + maxZ) * 0.5;

        Vec3[] points = {
                new Vec3(minX, minY, minZ),
                new Vec3(minX, minY, maxZ),
                new Vec3(minX, maxY, minZ),
                new Vec3(minX, maxY, maxZ),
                new Vec3(maxX, minY, minZ),
                new Vec3(maxX, minY, maxZ),
                new Vec3(maxX, maxY, minZ),
                new Vec3(maxX, maxY, maxZ),
                new Vec3(midX, midY, midZ)
        };

        int hitCount = 0;
        for (Vec3 pt : points) {
            if (pt.distanceToSqr(explosionVec) < 1e-6) {
                hitCount++;
                continue;
            }
            BlockHitResult res = level.clip(new ClipContext(explosionVec, pt, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target));
            if (res.getType() == HitResult.Type.MISS) {
                hitCount++;
            }
        }
        return (double) hitCount / points.length;
    }

    private static double getArmorDefense(LivingEntity entity) {
        double def = 0.0;
        ItemStack head = entity.getItemBySlot(EquipmentSlot.HEAD);
        if (!head.isEmpty()) {
            Item it = head.getItem();
            if (it == Items.NETHERITE_HELMET || it == Items.DIAMOND_HELMET) def += 3.0;
            else if (it == Items.IRON_HELMET || it == Items.CHAINMAIL_HELMET || it == Items.GOLDEN_HELMET) def += 2.0;
            else def += 1.0;
        }
        ItemStack chest = entity.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.isEmpty()) {
            Item it = chest.getItem();
            if (it == Items.NETHERITE_CHESTPLATE || it == Items.DIAMOND_CHESTPLATE) def += 8.0;
            else if (it == Items.IRON_CHESTPLATE) def += 6.0;
            else if (it == Items.CHAINMAIL_CHESTPLATE || it == Items.GOLDEN_CHESTPLATE) def += 5.0;
            else def += 3.0;
        }
        ItemStack legs = entity.getItemBySlot(EquipmentSlot.LEGS);
        if (!legs.isEmpty()) {
            Item it = legs.getItem();
            if (it == Items.NETHERITE_LEGGINGS || it == Items.DIAMOND_LEGGINGS) def += 6.0;
            else if (it == Items.IRON_LEGGINGS) def += 5.0;
            else if (it == Items.CHAINMAIL_LEGGINGS) def += 4.0;
            else if (it == Items.GOLDEN_LEGGINGS) def += 3.0;
            else def += 2.0;
        }
        ItemStack feet = entity.getItemBySlot(EquipmentSlot.FEET);
        if (!feet.isEmpty()) {
            Item it = feet.getItem();
            if (it == Items.NETHERITE_BOOTS || it == Items.DIAMOND_BOOTS) def += 3.0;
            else if (it == Items.IRON_BOOTS) def += 2.0;
            else def += 1.0;
        }
        return def;
    }

    private static double getArmorToughness(LivingEntity entity) {
        double tough = 0.0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack it = entity.getItemBySlot(slot);
            if (!it.isEmpty()) {
                Item item = it.getItem();
                if (item == Items.NETHERITE_HELMET || item == Items.NETHERITE_CHESTPLATE
                        || item == Items.NETHERITE_LEGGINGS || item == Items.NETHERITE_BOOTS) {
                    tough += 3.0;
                } else if (item == Items.DIAMOND_HELMET || item == Items.DIAMOND_CHESTPLATE
                        || item == Items.DIAMOND_LEGGINGS || item == Items.DIAMOND_BOOTS) {
                    tough += 2.0;
                }
            }
        }
        return tough;
    }

    private static int getBlastProtectionEpf(LivingEntity entity) {
        int epf = 0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack it = entity.getItemBySlot(slot);
            if (it == null || it.isEmpty()) continue;
            try {
                ItemEnchantments ench = it.getEnchantments();
                if (ench != null && !ench.isEmpty()) {
                    for (Holder<Enchantment> h : ench.keySet()) {
                        int lvl = ench.getLevel(h);
                        if (lvl <= 0) continue;
                        if (h.is(Enchantments.BLAST_PROTECTION)) {
                            epf += lvl * 2;
                        } else if (h.is(Enchantments.PROTECTION)) {
                            epf += lvl;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return Math.min(20, epf);
    }

    // ==================== 10. GEOMETRY, BFS & INVENTORY HELPERS ====================

    @FunctionalInterface
    private interface GridQuery {
        boolean test(int dx, int dy, int dz);
    }

    private static int[] findHoleEscapeStep(GridQuery walkable, GridQuery solidFloor,
                                            int radius, double targetDx, double targetDy, double targetDz,
                                            BfsScratch scratch) {
        int size = radius * 2 + 1;
        int minY = -1;
        int maxY = 2;
        int yLevels = maxY - minY + 1;
        int maxNodes = size * yLevels * size;

        int[] visitedStamp;
        int stamp;
        int[] qx, qy, qz, qStep, fx, fy, fz;
        if (scratch != null) {
            stamp = scratch.nextStamp(maxNodes);
            visitedStamp = scratch.visitedStamp;
            qx = scratch.qx; qy = scratch.qy; qz = scratch.qz; qStep = scratch.qStep;
            fx = scratch.fx; fy = scratch.fy; fz = scratch.fz;
        } else {
            stamp = 1;
            visitedStamp = new int[maxNodes];
            qx = new int[maxNodes]; qy = new int[maxNodes]; qz = new int[maxNodes]; qStep = new int[maxNodes];
            fx = new int[maxNodes]; fy = new int[maxNodes]; fz = new int[maxNodes];
        }

        int head = 0, tail = 0;
        visitedStamp[(radius * yLevels + (-minY)) * size + radius] = stamp;
        qx[0] = 0; qy[0] = 0; qz[0] = 0; qStep[0] = 0; fx[0] = 0; fy[0] = 0; fz[0] = 0;
        tail++;

        double startHorizDist = Math.hypot(targetDx, targetDz);
        int[] bestFirstStep = null;
        double bestScore = 0.25;

        while (head < tail) {
            int cx = qx[head], cy = qy[head], cz = qz[head], cStep = qStep[head];
            int cfx = fx[head], cfy = fy[head], cfz = fz[head];
            head++;

            if (cStep > 0) {
                double remHoriz = Math.hypot(targetDx - cx, targetDz - cz);
                double gainHoriz = startHorizDist - remHoriz;
                double heightGain = (targetDy > 0.5) ? Math.min(targetDy, Math.max(0.0, cy)) : (cy > 0 ? cy * 0.6 : 0.0);

                int openSides = 0;
                for (int[] d : CARDINAL_DIRS) {
                    if (walkable.test(cx + d[0], cy, cz + d[1]) && walkable.test(cx + d[0], cy + 1, cz + d[1])) {
                        openSides++;
                    }
                }
                boolean isClimbedRim = (cy >= 1) && (openSides >= 2 || gainHoriz >= -0.25);
                boolean isOpenSurfaceEscape = (cy == 0) && (openSides >= 3) && gainHoriz > 0.25;
                if (isClimbedRim || isOpenSurfaceEscape) {
                    double score = (gainHoriz * 1.6) + (heightGain * 2.5) + (isClimbedRim ? 3.8 : 2.8) - (cStep * 0.25);
                    if (score > bestScore) {
                        bestScore = score;
                        bestFirstStep = new int[]{cfx, cfy, cfz};
                    }
                }
            }
            if (cStep >= radius * 2) continue;

            for (int[] d : CARDINAL_DIRS) {
                int nx = cx + d[0], nz = cz + d[1];
                if (nx < -radius || nx > radius || nz < -radius || nz > radius) continue;
                for (int dyStep : Y_OFFSETS) {
                    int ny = cy + dyStep;
                    if (ny < minY || ny > maxY) continue;
                    int idx = ((nx + radius) * yLevels + (ny - minY)) * size + (nz + radius);
                    if (visitedStamp[idx] == stamp) continue;
                    if (dyStep > 0 && !walkable.test(cx, cy + 2, cz)) continue;
                    if (dyStep < 0 && !walkable.test(nx, cy + 1, nz)) continue;
                    if (!walkable.test(nx, ny, nz) || !walkable.test(nx, ny + 1, nz) || !solidFloor.test(nx, ny - 1, nz)) continue;

                    visitedStamp[idx] = stamp;
                    qx[tail] = nx; qy[tail] = ny; qz[tail] = nz; qStep[tail] = cStep + 1;
                    if (cStep == 0) { fx[tail] = nx; fy[tail] = ny; fz[tail] = nz; }
                    else { fx[tail] = cfx; fy[tail] = cfy; fz[tail] = cfz; }
                    tail++;
                }
            }
        }
        return bestFirstStep;
    }

    private static float[] computeLocalMovement(float yawDegrees, double desiredX, double desiredZ) {
        double len = Math.hypot(desiredX, desiredZ);
        if (len < 1e-5) return new float[]{0.0f, 0.0f};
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

    private float[] calculateHumanLookAngles(Vec3 toTarget, double accuracy, float maxTurnSpeed) {
        Vec3 fromEye = ((Entity) bot).getEyePosition();
        double dx = toTarget.x - fromEye.x;
        double dy = toTarget.y - fromEye.y;
        double dz = toTarget.z - fromEye.z;
        double distXZ = Math.hypot(dx, dz);

        float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float targetPitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(0.01, distXZ)));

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

        float curYaw = ((Entity) bot).getYRot();
        float curPitch = ((Entity) bot).getXRot();
        float ny = stepAngle(curYaw, targetYaw, maxTurnSpeed);
        float np = clampPitch(stepAngle(curPitch, targetPitch, maxTurnSpeed));
        return new float[]{ny, np};
    }

    private void aimAtImmediate(Vec3 targetVec) {
        float turnLimit = Math.max(75.0f, getMaxTurnSpeed(profile.getTier()) * 1.4f);
        float[] angles = calculateHumanLookAngles(targetVec, getEffectiveAccuracy(), turnLimit);
        MojangModRuntime.setModLook(bot, angles[0], angles[1]);
    }

    private static float stepAngle(float current, float target, float maxDelta) {
        float diff = (target - current) % 360.0f;
        if (diff >= 180.0f) diff -= 360.0f;
        if (diff < -180.0f) diff += 360.0f;
        float clamped = Math.max(-maxDelta, Math.min(maxDelta, diff));
        return current + clamped;
    }

    private static float clampPitch(float pitch) {
        return Math.max(-90.0f, Math.min(90.0f, pitch));
    }

    public static boolean isPassable(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        return st.isAir() || (!st.liquid() && (st.canBeReplaced() || st.getCollisionShape(level, pos).isEmpty()));
    }

    public static boolean isSolidFloor(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        return !st.isAir() && !st.liquid() && !st.getCollisionShape(level, pos).isEmpty();
    }

    private static boolean hasBlockingEntityAtBlock(ServerLevel level, BlockPos pos) {
        AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0, pos.getY() + 1.0, pos.getZ() + 1.0);
        for (Entity e : level.getEntities(null, box)) {
            if ((e instanceof LivingEntity || e instanceof EndCrystal) && e.isAlive()) {
                return true;
            }
        }
        return false;
    }

    private boolean isEntityInHole(ServerPlayer p) {
        BlockPos feet = ((Entity) p).blockPosition();
        int solidSides = 0;
        for (Direction d : HORIZONTAL_DIRS) {
            if (isSolidFloor(level, feet.relative(d))) solidSides++;
        }
        return solidSides >= 3;
    }

    private boolean hasLineOfSight(ServerPlayer from, ServerPlayer to) {
        BlockHitResult res = level.clip(new ClipContext(
                ((Entity) from).getEyePosition(),
                ((Entity) to).getEyePosition(),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                from
        ));
        return res.getType() == HitResult.Type.MISS;
    }

    private int findHotbarSlot(Item item) {
        Inventory inv = bot.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack st = inv.getItem(i);
            if (st != null && !st.isEmpty() && st.getItem() == item) {
                return i;
            }
        }
        return -1;
    }

    private int findSwordSlot() {
        Inventory inv = bot.getInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack st = inv.getItem(i);
            if (st != null && !st.isEmpty()) {
                Item it = st.getItem();
                if (it == Items.NETHERITE_SWORD || it == Items.DIAMOND_SWORD || it == Items.IRON_SWORD
                        || it == Items.STONE_SWORD || it == Items.WOODEN_SWORD || it == Items.GOLDEN_SWORD) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int countInventoryTotems(ServerPlayer p) {
        int count = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack st = inv.getItem(i);
            if (st != null && !st.isEmpty() && st.getItem() == Items.TOTEM_OF_UNDYING) {
                count += st.getCount();
            }
        }
        return count;
    }

    public void selectHotbarSlot(int slot) {
        ModVersionCompat.selectHotbarSlot(bot, slot);
    }
}
