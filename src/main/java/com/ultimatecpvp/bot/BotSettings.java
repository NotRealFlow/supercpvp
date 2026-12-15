package com.ultimatecpvp.bot;

public class BotSettings {
    public enum ArmorTier {
        NONE, LEATHER, CHAINMAIL, IRON, GOLD, DIAMOND, NETHERITE;

        public ArmorTier next() {
            ArmorTier[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public ArmorTier previous() {
            ArmorTier[] vals = values();
            return vals[(ordinal() - 1 + vals.length) % vals.length];
        }
    }

    public enum SwordTier {
        WOODEN, STONE, IRON, GOLDEN, DIAMOND, NETHERITE;

        public SwordTier next() {
            SwordTier[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public SwordTier previous() {
            SwordTier[] vals = values();
            return vals[(ordinal() - 1 + vals.length) % vals.length];
        }
    }

    public enum DrillIntensity {
        RELAXED(0.75, "Relaxed (0.75x)"),
        NORMAL(1.0, "Normal (1.0x)"),
        INTENSE(1.35, "Intense (1.35x)"),
        EXTREME(1.75, "Extreme (1.75x)");

        private final double multiplier;
        private final String label;

        DrillIntensity(double multiplier, String label) {
            this.multiplier = multiplier;
            this.label = label;
        }

        public double getMultiplier() { return multiplier; }
        public String getLabel() { return label; }

        public DrillIntensity next() {
            DrillIntensity[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public DrillIntensity previous() {
            DrillIntensity[] vals = values();
            return vals[(ordinal() - 1 + vals.length) % vals.length];
        }
    }

    public enum DummyMovement {
        STAND_STILL("Stand Still", "Stands planted in place for pure crystal & anchor speed drills."),
        WANDER("Mindless Wander", "Roams mindlessly around the arena with random turns & pauses."),
        STRAFE("Circle Strafe", "Continuously weaves side-to-side around you for tracking practice."),
        BUNNY_HOP("Erratic Bunny-Hop", "Wanders mindlessly while jumping randomly for aerial crystal pops.");

        private final String label;
        private final String description;

        DummyMovement(String label, String description) {
            this.label = label;
            this.description = description;
        }

        public String getLabel() { return label; }
        public String getDescription() { return description; }

        public DummyMovement next() {
            DummyMovement[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public DummyMovement previous() {
            DummyMovement[] vals = values();
            return vals[(ordinal() - 1 + vals.length) % vals.length];
        }
    }

    public enum DummyTotemMode {
        NONE("No Totems (0)", "Spawns with 0 totems — great for testing 1-shot & damage combos."),
        USE_LOADOUT("Use Loadout Count", "Uses your Bot Loadout totem count until drained."),
        INFINITE("Infinite Totems", "Endlessly replenishes totems for non-stop combo chains.");

        private final String label;
        private final String description;

        DummyTotemMode(String label, String description) {
            this.label = label;
            this.description = description;
        }

        public String getLabel() { return label; }
        public String getDescription() { return description; }

        public DummyTotemMode next() {
            DummyTotemMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        public DummyTotemMode previous() {
            DummyTotemMode[] vals = values();
            return vals[(ordinal() - 1 + vals.length) % vals.length];
        }
    }

    private Tier tier = Tier.INTERMEDIATE;
    private int botCount = 1;
    private int totemsCount = 24;
    private boolean infiniteTotems = false;
    private ArmorTier armorTier = ArmorTier.NETHERITE;
    private SwordTier swordTier = SwordTier.NETHERITE;
    private int swordSharpness = 5;
    private boolean enableAxe = true;
    private boolean enableCrystals = true;
    private boolean enableAnchors = true;
    private boolean enablePearls = true;
    private boolean enableGapples = true;
    private boolean enablePotions = true;
    private boolean mirrorKitToPlayer = true;
    private boolean enableCombatHud = true;

    // Diamond & Netherite Armor Enchantment Customizations (v0.2.0.0)
    private boolean blastProtHelmet = false;
    private boolean blastProtChestplate = false;
    private boolean blastProtLeggings = true;
    private boolean blastProtBoots = false;
    private boolean armorUnbreaking = true;
    private boolean armorMending = true;
    private boolean bootsFeatherFalling = true;
    private boolean bootsDepthStrider = true;
    private boolean leggingsSwiftSneak = true;
    private boolean helmetAquaRespiration = true;
    private boolean armorThorns = false;

    // Standalone Custom Bot Studio parameters (applied to Tier.CUSTOM)
    private Integer customReactionMs = null;
    private Integer customCps = null;
    private Double customAccuracy = null;
    private Integer customCrystalSpeedTicks = null;
    private Integer customRetotemDelayTicks = null;
    private boolean customSpeedBoost = false;
    private boolean customNoKnockback = false;

    // Drill Customizations (v0.2.1.0)
    private int drillCustomSeconds = 0; // 0 = use each drill's default duration
    private Tier drillBotTier = Tier.EXPERT;
    private DrillIntensity drillIntensity = DrillIntensity.NORMAL;
    private int drillTotemRounds = 5;
    private boolean drillInfiniteTotems = true;

    // Dummy Bot Studio Settings (v1.1.1.0 / v0.1.1.0) — also integrates with Custom Bot Studio!
    private DummyMovement dummyMovement = DummyMovement.STAND_STILL;
    private DummyTotemMode dummyTotemMode = DummyTotemMode.INFINITE;
    private int dummyRetotemTicks = 4; // 0 = instant 0t auto-totem, up to 60 ticks
    private boolean dummyLookAtPlayer = true;
    private boolean dummyAutoHeal = false;
    private boolean dummyEatGapples = false;
    private boolean dummySpawnInHole = false;
    private boolean dummyNoKnockback = false;
    private boolean dummySpeedBoost = false;
    private boolean customBotDummyMode = false; // Custom Bot Studio integration: turn Custom Bot into passive dummy!

    public BotSettings() {}

    public BotSettings(Tier defaultTier) {
        if (defaultTier != null) {
            this.tier = defaultTier;
        }
    }

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        sb.append("tier=").append(tier.name()).append(";");
        sb.append("totems=").append(totemsCount).append(";");
        sb.append("infiniteTotems=").append(infiniteTotems).append(";");
        sb.append("armor=").append(armorTier.name()).append(";");
        sb.append("sword=").append(swordTier.name()).append(";");
        sb.append("sharpness=").append(swordSharpness).append(";");
        sb.append("axe=").append(enableAxe).append(";");
        sb.append("crystals=").append(enableCrystals).append(";");
        sb.append("anchors=").append(enableAnchors).append(";");
        sb.append("pearls=").append(enablePearls).append(";");
        sb.append("gapples=").append(enableGapples).append(";");
        sb.append("potions=").append(enablePotions).append(";");
        sb.append("mirror=").append(mirrorKitToPlayer).append(";");
        sb.append("hud=").append(enableCombatHud).append(";");
        sb.append("react=").append(customReactionMs != null ? customReactionMs : "null").append(";");
        sb.append("cps=").append(customCps != null ? customCps : "null").append(";");
        sb.append("acc=").append(customAccuracy != null ? customAccuracy : "null").append(";");
        sb.append("cspeed=").append(customCrystalSpeedTicks != null ? customCrystalSpeedTicks : "null").append(";");
        sb.append("retotem=").append(customRetotemDelayTicks != null ? customRetotemDelayTicks : "null").append(";");
        sb.append("bpHelm=").append(blastProtHelmet).append(";");
        sb.append("bpChest=").append(blastProtChestplate).append(";");
        sb.append("bpLegs=").append(blastProtLeggings).append(";");
        sb.append("bpBoots=").append(blastProtBoots).append(";");
        sb.append("aUnb=").append(armorUnbreaking).append(";");
        sb.append("aMend=").append(armorMending).append(";");
        sb.append("bFF=").append(bootsFeatherFalling).append(";");
        sb.append("bDS=").append(bootsDepthStrider).append(";");
        sb.append("lSS=").append(leggingsSwiftSneak).append(";");
        sb.append("hAR=").append(helmetAquaRespiration).append(";");
        sb.append("aThorns=").append(armorThorns).append(";");
        sb.append("bots=").append(botCount).append(";");
        sb.append("cSpeed=").append(customSpeedBoost).append(";");
        sb.append("cNoKb=").append(customNoKnockback).append(";");
        sb.append("dSec=").append(drillCustomSeconds).append(";");
        sb.append("dTier=").append(drillBotTier.name()).append(";");
        sb.append("dInt=").append(drillIntensity.name()).append(";");
        sb.append("dRounds=").append(drillTotemRounds).append(";");
        sb.append("dInfTot=").append(drillInfiniteTotems).append(";");
        sb.append("dumMove=").append(dummyMovement.name()).append(";");
        sb.append("dumTotMode=").append(dummyTotemMode.name()).append(";");
        sb.append("dumRetot=").append(dummyRetotemTicks).append(";");
        sb.append("dumLook=").append(dummyLookAtPlayer).append(";");
        sb.append("dumHeal=").append(dummyAutoHeal).append(";");
        sb.append("dumGap=").append(dummyEatGapples).append(";");
        sb.append("dumHole=").append(dummySpawnInHole).append(";");
        sb.append("dumNoKb=").append(dummyNoKnockback).append(";");
        sb.append("dumSpd=").append(dummySpeedBoost).append(";");
        sb.append("cDummy=").append(customBotDummyMode);
        return sb.toString();
    }

    public static BotSettings deserialize(String data, Tier fallbackTier) {
        BotSettings s = new BotSettings(fallbackTier != null ? fallbackTier : Tier.INTERMEDIATE);
        if (data == null || data.isBlank()) {
            return s;
        }
        for (String part : data.split(";")) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2) continue;
            String k = kv[0].trim();
            String v = kv[1].trim();
            try {
                switch (k) {
                    case "tier" -> s.setTier(Tier.fromString(v));
                    case "totems" -> s.setTotemsCount(Integer.parseInt(v));
                    case "infiniteTotems" -> s.setInfiniteTotems(Boolean.parseBoolean(v));
                    case "armor" -> s.setArmorTier(ArmorTier.valueOf(v));
                    case "sword" -> s.setSwordTier(SwordTier.valueOf(v));
                    case "sharpness" -> s.setSwordSharpness(Integer.parseInt(v));
                    case "axe" -> s.setEnableAxe(Boolean.parseBoolean(v));
                    case "crystals" -> s.setEnableCrystals(Boolean.parseBoolean(v));
                    case "anchors" -> s.setEnableAnchors(Boolean.parseBoolean(v));
                    case "pearls" -> s.setEnablePearls(Boolean.parseBoolean(v));
                    case "gapples" -> s.setEnableGapples(Boolean.parseBoolean(v));
                    case "potions" -> s.setEnablePotions(Boolean.parseBoolean(v));
                    case "mirror" -> s.setMirrorKitToPlayer(Boolean.parseBoolean(v));
                    case "hud" -> s.setEnableCombatHud(Boolean.parseBoolean(v));
                    case "react" -> s.setCustomReactionMs("null".equals(v) ? null : Integer.parseInt(v));
                    case "cps" -> s.setCustomCps("null".equals(v) ? null : Integer.parseInt(v));
                    case "acc" -> s.setCustomAccuracy("null".equals(v) ? null : Double.parseDouble(v));
                    case "cspeed" -> s.setCustomCrystalSpeedTicks("null".equals(v) ? null : Integer.parseInt(v));
                    case "retotem" -> s.setCustomRetotemDelayTicks("null".equals(v) ? null : Integer.parseInt(v));
                    case "bpHelm" -> s.setBlastProtHelmet(Boolean.parseBoolean(v));
                    case "bpChest" -> s.setBlastProtChestplate(Boolean.parseBoolean(v));
                    case "bpLegs" -> s.setBlastProtLeggings(Boolean.parseBoolean(v));
                    case "bpBoots" -> s.setBlastProtBoots(Boolean.parseBoolean(v));
                    case "aUnb" -> s.setArmorUnbreaking(Boolean.parseBoolean(v));
                    case "aMend" -> s.setArmorMending(Boolean.parseBoolean(v));
                    case "bFF" -> s.setBootsFeatherFalling(Boolean.parseBoolean(v));
                    case "bDS" -> s.setBootsDepthStrider(Boolean.parseBoolean(v));
                    case "lSS" -> s.setLeggingsSwiftSneak(Boolean.parseBoolean(v));
                    case "hAR" -> s.setHelmetAquaRespiration(Boolean.parseBoolean(v));
                    case "aThorns" -> s.setArmorThorns(Boolean.parseBoolean(v));
                    case "bots" -> s.setBotCount(Integer.parseInt(v));
                    case "cSpeed" -> s.setCustomSpeedBoost(Boolean.parseBoolean(v));
                    case "cNoKb" -> s.setCustomNoKnockback(Boolean.parseBoolean(v));
                    case "dSec" -> s.setDrillCustomSeconds(Integer.parseInt(v));
                    case "dTier" -> s.setDrillBotTier(Tier.fromString(v));
                    case "dInt" -> s.setDrillIntensity(DrillIntensity.valueOf(v));
                    case "dRounds" -> s.setDrillTotemRounds(Integer.parseInt(v));
                    case "dInfTot" -> s.setDrillInfiniteTotems(Boolean.parseBoolean(v));
                    case "dumMove" -> s.setDummyMovement(DummyMovement.valueOf(v));
                    case "dumTotMode" -> s.setDummyTotemMode(DummyTotemMode.valueOf(v));
                    case "dumRetot" -> s.setDummyRetotemTicks(Integer.parseInt(v));
                    case "dumLook" -> s.setDummyLookAtPlayer(Boolean.parseBoolean(v));
                    case "dumHeal" -> s.setDummyAutoHeal(Boolean.parseBoolean(v));
                    case "dumGap" -> s.setDummyEatGapples(Boolean.parseBoolean(v));
                    case "dumHole" -> s.setDummySpawnInHole(Boolean.parseBoolean(v));
                    case "dumNoKb" -> s.setDummyNoKnockback(Boolean.parseBoolean(v));
                    case "dumSpd" -> s.setDummySpeedBoost(Boolean.parseBoolean(v));
                    case "cDummy" -> s.setCustomBotDummyMode(Boolean.parseBoolean(v));
                }
            } catch (Exception ignored) {}
        }
        return s;
    }

    public BotSettings clone() {
        BotSettings s = new BotSettings();
        s.tier = this.tier;
        s.botCount = this.botCount;
        s.totemsCount = this.totemsCount;
        s.infiniteTotems = this.infiniteTotems;
        s.armorTier = this.armorTier;
        s.swordTier = this.swordTier;
        s.swordSharpness = this.swordSharpness;
        s.enableAxe = this.enableAxe;
        s.enableCrystals = this.enableCrystals;
        s.enableAnchors = this.enableAnchors;
        s.enablePearls = this.enablePearls;
        s.enableGapples = this.enableGapples;
        s.enablePotions = this.enablePotions;
        s.mirrorKitToPlayer = this.mirrorKitToPlayer;
        s.enableCombatHud = this.enableCombatHud;
        s.blastProtHelmet = this.blastProtHelmet;
        s.blastProtChestplate = this.blastProtChestplate;
        s.blastProtLeggings = this.blastProtLeggings;
        s.blastProtBoots = this.blastProtBoots;
        s.armorUnbreaking = this.armorUnbreaking;
        s.armorMending = this.armorMending;
        s.bootsFeatherFalling = this.bootsFeatherFalling;
        s.bootsDepthStrider = this.bootsDepthStrider;
        s.leggingsSwiftSneak = this.leggingsSwiftSneak;
        s.helmetAquaRespiration = this.helmetAquaRespiration;
        s.armorThorns = this.armorThorns;
        s.customReactionMs = this.customReactionMs;
        s.customCps = this.customCps;
        s.customAccuracy = this.customAccuracy;
        s.customCrystalSpeedTicks = this.customCrystalSpeedTicks;
        s.customRetotemDelayTicks = this.customRetotemDelayTicks;
        s.customSpeedBoost = this.customSpeedBoost;
        s.customNoKnockback = this.customNoKnockback;
        s.drillCustomSeconds = this.drillCustomSeconds;
        s.drillBotTier = this.drillBotTier;
        s.drillIntensity = this.drillIntensity;
        s.drillTotemRounds = this.drillTotemRounds;
        s.drillInfiniteTotems = this.drillInfiniteTotems;
        s.dummyMovement = this.dummyMovement;
        s.dummyTotemMode = this.dummyTotemMode;
        s.dummyRetotemTicks = this.dummyRetotemTicks;
        s.dummyLookAtPlayer = this.dummyLookAtPlayer;
        s.dummyAutoHeal = this.dummyAutoHeal;
        s.dummyEatGapples = this.dummyEatGapples;
        s.dummySpawnInHole = this.dummySpawnInHole;
        s.dummyNoKnockback = this.dummyNoKnockback;
        s.dummySpeedBoost = this.dummySpeedBoost;
        s.customBotDummyMode = this.customBotDummyMode;
        return s;
    }

    public boolean isCustomTuned() {
        return customReactionMs != null || customCps != null || customAccuracy != null
                || customCrystalSpeedTicks != null || customRetotemDelayTicks != null
                || customSpeedBoost || customNoKnockback || customBotDummyMode;
    }

    public void resetCustomTuning() {
        this.customReactionMs = null;
        this.customCps = null;
        this.customAccuracy = null;
        this.customCrystalSpeedTicks = null;
        this.customRetotemDelayTicks = null;
        this.customSpeedBoost = false;
        this.customNoKnockback = false;
        this.customBotDummyMode = false;
    }

    public void resetDummySettings() {
        this.dummyMovement = DummyMovement.STAND_STILL;
        this.dummyTotemMode = DummyTotemMode.INFINITE;
        this.dummyRetotemTicks = 4;
        this.dummyLookAtPlayer = true;
        this.dummyAutoHeal = false;
        this.dummyEatGapples = false;
        this.dummySpawnInHole = false;
        this.dummyNoKnockback = false;
        this.dummySpeedBoost = false;
    }

    /**
     * Copies Custom Bot Studio's retotem speed, speed boost, and anti-knockback into Dummy Bot Studio.
     */
    public void syncDummyFromCustomStudio() {
        if (this.customRetotemDelayTicks != null) {
            setDummyRetotemTicks(this.customRetotemDelayTicks);
        } else {
            setDummyRetotemTicks(3);
        }
        this.dummySpeedBoost = this.customSpeedBoost;
        this.dummyNoKnockback = this.customNoKnockback;
    }

    /**
     * Builds a dedicated TierProfile for Tier.DUMMY from the player's Dummy Bot settings.
     */
    public TierProfile buildDummyBotProfile(TierProfile baseFallback) {
        int retot = Math.max(0, Math.min(60, dummyRetotemTicks));
        return new TierProfile(
                Tier.DUMMY,
                "<white><bold>🎯 Dummy Bot</bold></white>",
                "Customizable practice dummy (" + dummyMovement.getLabel() + ", " + dummyTotemMode.getLabel() + ").",
                0,
                0,
                0,
                0,
                20,
                1.0,
                false,
                false,
                retot,
                retot,
                0.0,
                dummyMovement == DummyMovement.STRAFE ? 0.85 : 0.0
        );
    }

    /**
     * Returns a copy of these settings with Dummy Bot totem overrides applied for spawning a Dummy Bot
     * (without altering the player's own kit!).
     */
    public BotSettings createBotKitSettingsForTier(Tier activeTier) {
        BotSettings copy = this.clone();
        if (activeTier == Tier.DUMMY || (activeTier == Tier.CUSTOM && this.customBotDummyMode)) {
            switch (this.dummyTotemMode) {
                case NONE -> {
                    copy.setInfiniteTotems(false);
                    copy.setTotemsCount(0);
                }
                case INFINITE -> copy.setInfiniteTotems(true);
                case USE_LOADOUT -> { /* keep player's loadout totem settings as-is */ }
            }
        }
        return copy;
    }

    public void applyDummyPunchingBagPreset() {
        this.dummyMovement = DummyMovement.STAND_STILL;
        this.dummyTotemMode = DummyTotemMode.INFINITE;
        this.dummyRetotemTicks = 2;
        this.dummyLookAtPlayer = true;
        this.dummyAutoHeal = false;
        this.dummyEatGapples = false;
        this.dummySpawnInHole = false;
        this.dummyNoKnockback = true;
        this.dummySpeedBoost = false;
    }

    public void applyDummyMindlessTargetPreset() {
        this.dummyMovement = DummyMovement.WANDER;
        this.dummyTotemMode = DummyTotemMode.INFINITE;
        this.dummyRetotemTicks = 6;
        this.dummyLookAtPlayer = false;
        this.dummyAutoHeal = false;
        this.dummyEatGapples = false;
        this.dummySpawnInHole = false;
        this.dummyNoKnockback = false;
        this.dummySpeedBoost = false;
    }

    public void applyDummyDamageTesterPreset() {
        this.dummyMovement = DummyMovement.STAND_STILL;
        this.dummyTotemMode = DummyTotemMode.NONE;
        this.dummyRetotemTicks = 4;
        this.dummyLookAtPlayer = true;
        this.dummyAutoHeal = true;
        this.dummyEatGapples = false;
        this.dummySpawnInHole = false;
        this.dummyNoKnockback = true;
        this.dummySpeedBoost = false;
    }

    public void applyDummyHoleAnchorPreset() {
        this.dummyMovement = DummyMovement.STAND_STILL;
        this.dummyTotemMode = DummyTotemMode.INFINITE;
        this.dummyRetotemTicks = 4;
        this.dummyLookAtPlayer = true;
        this.dummyAutoHeal = false;
        this.dummyEatGapples = false;
        this.dummySpawnInHole = true;
        this.dummyNoKnockback = true;
        this.dummySpeedBoost = false;
    }

    public void resetDrillSettings() {
        this.drillCustomSeconds = 0;
        this.drillBotTier = Tier.EXPERT;
        this.drillIntensity = DrillIntensity.NORMAL;
        this.drillTotemRounds = 5;
        this.drillInfiniteTotems = true;
    }

    /**
     * Resets EVERY setting (tier, bot count, loadout, armor enchantments, custom AI tuning,
     * dummy bot settings, and drill customizations) back to flagship defaults.
     */
    public void resetToFlagshipDefaults(Tier defaultTier) {
        this.tier = defaultTier != null ? defaultTier : Tier.INTERMEDIATE;
        this.botCount = 1;
        applyStandardMetaPreset();
        this.mirrorKitToPlayer = true;
        this.enableCombatHud = true;
        this.blastProtHelmet = false;
        this.blastProtChestplate = false;
        this.blastProtLeggings = true;
        this.blastProtBoots = false;
        this.armorUnbreaking = true;
        this.armorMending = true;
        this.bootsFeatherFalling = true;
        this.bootsDepthStrider = true;
        this.leggingsSwiftSneak = true;
        this.helmetAquaRespiration = true;
        this.armorThorns = false;
        resetCustomTuning();
        resetDummySettings();
        resetDrillSettings();
    }

    /**
     * Builds a dedicated TierProfile for the standalone Custom Bot (Tier.CUSTOM)
     * from the player's Custom Bot Studio settings.
     */
    public TierProfile buildCustomBotProfile(TierProfile baseFallback) {
        int baseReact = baseFallback != null ? (baseFallback.getReactionMinMs() + baseFallback.getReactionMaxMs()) / 2 : 140;
        int react = customReactionMs != null ? customReactionMs : baseReact;
        int cps = customCps != null ? customCps : (baseFallback != null ? baseFallback.getCps() : 12);
        double acc = customAccuracy != null ? customAccuracy : (baseFallback != null ? baseFallback.getAimAccuracy() : 0.88);
        int cSpeed = customCrystalSpeedTicks != null ? customCrystalSpeedTicks : (baseFallback != null ? baseFallback.getCrystalSpeedTicks() : 2);
        int retotem = customRetotemDelayTicks != null ? customRetotemDelayTicks
                : (baseFallback != null ? (baseFallback.getRetotemMinTicks() + baseFallback.getRetotemMaxTicks()) / 2 : 3);
        double mistake = acc >= 0.96 ? 0.002 : (acc >= 0.85 ? 0.02 : 0.08);
        double strafe = cps >= 15 ? 0.95 : 0.80;

        return new TierProfile(
                Tier.CUSTOM,
                "<light_purple><bold>⚙ Custom Bot</bold></light_purple>",
                "Your standalone custom-tuned AI bot.",
                1600,
                react,
                react,
                cps,
                cSpeed,
                acc,
                enableAnchors,
                enablePearls,
                retotem,
                retotem,
                mistake,
                strafe
        );
    }

    // Getters and Setters
    public Tier getTier() { return tier; }
    public void setTier(Tier tier) { this.tier = tier; }
    public int getBotCount() { return botCount; }
    public void setBotCount(int botCount) { this.botCount = Math.max(1, Math.min(5, botCount)); }
    public int getTotemsCount() { return totemsCount; }
    public void setTotemsCount(int totemsCount) { this.totemsCount = Math.max(0, Math.min(64, totemsCount)); }
    public boolean isInfiniteTotems() { return infiniteTotems; }
    public void setInfiniteTotems(boolean infiniteTotems) { this.infiniteTotems = infiniteTotems; }
    public ArmorTier getArmorTier() { return armorTier; }
    public void setArmorTier(ArmorTier armorTier) { this.armorTier = armorTier; }
    public SwordTier getSwordTier() { return swordTier; }
    public void setSwordTier(SwordTier swordTier) { this.swordTier = swordTier; }
    public int getSwordSharpness() { return swordSharpness; }
    public void setSwordSharpness(int swordSharpness) { this.swordSharpness = Math.max(0, Math.min(5, swordSharpness)); }
    public boolean isEnableAxe() { return enableAxe; }
    public void setEnableAxe(boolean enableAxe) { this.enableAxe = enableAxe; }
    public boolean isEnableCrystals() { return enableCrystals; }
    public void setEnableCrystals(boolean enableCrystals) { this.enableCrystals = enableCrystals; }
    public boolean isEnableAnchors() { return enableAnchors; }
    public void setEnableAnchors(boolean enableAnchors) { this.enableAnchors = enableAnchors; }
    public boolean isEnablePearls() { return enablePearls; }
    public void setEnablePearls(boolean enablePearls) { this.enablePearls = enablePearls; }
    public boolean isEnableGapples() { return enableGapples; }
    public void setEnableGapples(boolean enableGapples) { this.enableGapples = enableGapples; }
    public boolean isEnablePotions() { return enablePotions; }
    public void setEnablePotions(boolean enablePotions) { this.enablePotions = enablePotions; }
    public void applyStandardMetaPreset() {
        this.totemsCount = 24;
        this.infiniteTotems = false;
        this.armorTier = ArmorTier.NETHERITE;
        this.swordTier = SwordTier.NETHERITE;
        this.swordSharpness = 5;
        this.enableAxe = true;
        this.enableCrystals = true;
        this.enableAnchors = true;
        this.enablePearls = true;
        this.enableGapples = true;
        this.enablePotions = true;
    }

    public void applyFlatCrystalPreset() {
        applyStandardMetaPreset();
        this.enableAnchors = false;
    }

    public void applyEndurancePreset() {
        applyStandardMetaPreset();
        this.totemsCount = 48;
    }

    public void applySwordPearlPreset() {
        this.totemsCount = 8;
        this.infiniteTotems = false;
        this.armorTier = ArmorTier.DIAMOND;
        this.swordTier = SwordTier.DIAMOND;
        this.swordSharpness = 5;
        this.enableAxe = true;
        this.enableCrystals = false;
        this.enableAnchors = false;
        this.enablePearls = true;
        this.enableGapples = true;
        this.enablePotions = true;
    }

    public boolean isMirrorKitToPlayer() { return mirrorKitToPlayer; }
    public void setMirrorKitToPlayer(boolean mirrorKitToPlayer) { this.mirrorKitToPlayer = mirrorKitToPlayer; }
    public boolean isEnableCombatHud() { return enableCombatHud; }
    public void setEnableCombatHud(boolean enableCombatHud) { this.enableCombatHud = enableCombatHud; }

    public Integer getCustomReactionMs() { return customReactionMs; }
    public void setCustomReactionMs(Integer customReactionMs) { this.customReactionMs = customReactionMs; }
    public Integer getCustomCps() { return customCps; }
    public void setCustomCps(Integer customCps) { this.customCps = customCps; }
    public Double getCustomAccuracy() { return customAccuracy; }
    public void setCustomAccuracy(Double customAccuracy) { this.customAccuracy = customAccuracy; }
    public Integer getCustomCrystalSpeedTicks() { return customCrystalSpeedTicks; }
    public void setCustomCrystalSpeedTicks(Integer customCrystalSpeedTicks) { this.customCrystalSpeedTicks = customCrystalSpeedTicks; }
    public Integer getCustomRetotemDelayTicks() { return customRetotemDelayTicks; }
    public void setCustomRetotemDelayTicks(Integer customRetotemDelayTicks) { this.customRetotemDelayTicks = customRetotemDelayTicks; }

    public boolean isBlastProtHelmet() { return blastProtHelmet; }
    public void setBlastProtHelmet(boolean blastProtHelmet) { this.blastProtHelmet = blastProtHelmet; }
    public boolean isBlastProtChestplate() { return blastProtChestplate; }
    public void setBlastProtChestplate(boolean blastProtChestplate) { this.blastProtChestplate = blastProtChestplate; }
    public boolean isBlastProtLeggings() { return blastProtLeggings; }
    public void setBlastProtLeggings(boolean blastProtLeggings) { this.blastProtLeggings = blastProtLeggings; }
    public boolean isBlastProtBoots() { return blastProtBoots; }
    public void setBlastProtBoots(boolean blastProtBoots) { this.blastProtBoots = blastProtBoots; }
    public boolean isArmorUnbreaking() { return armorUnbreaking; }
    public void setArmorUnbreaking(boolean armorUnbreaking) { this.armorUnbreaking = armorUnbreaking; }
    public boolean isArmorMending() { return armorMending; }
    public void setArmorMending(boolean armorMending) { this.armorMending = armorMending; }
    public boolean isBootsFeatherFalling() { return bootsFeatherFalling; }
    public void setBootsFeatherFalling(boolean bootsFeatherFalling) { this.bootsFeatherFalling = bootsFeatherFalling; }
    public boolean isBootsDepthStrider() { return bootsDepthStrider; }
    public void setBootsDepthStrider(boolean bootsDepthStrider) { this.bootsDepthStrider = bootsDepthStrider; }
    public boolean isLeggingsSwiftSneak() { return leggingsSwiftSneak; }
    public void setLeggingsSwiftSneak(boolean leggingsSwiftSneak) { this.leggingsSwiftSneak = leggingsSwiftSneak; }
    public boolean isHelmetAquaRespiration() { return helmetAquaRespiration; }
    public void setHelmetAquaRespiration(boolean helmetAquaRespiration) { this.helmetAquaRespiration = helmetAquaRespiration; }
    public boolean isArmorThorns() { return armorThorns; }
    public void setArmorThorns(boolean armorThorns) { this.armorThorns = armorThorns; }

    public boolean isCustomSpeedBoost() { return customSpeedBoost; }
    public void setCustomSpeedBoost(boolean customSpeedBoost) { this.customSpeedBoost = customSpeedBoost; }
    public boolean isCustomNoKnockback() { return customNoKnockback; }
    public void setCustomNoKnockback(boolean customNoKnockback) { this.customNoKnockback = customNoKnockback; }

    public int getDrillCustomSeconds() { return drillCustomSeconds; }
    public void setDrillCustomSeconds(int drillCustomSeconds) { this.drillCustomSeconds = Math.max(0, Math.min(300, drillCustomSeconds)); }
    public Tier getDrillBotTier() { return drillBotTier != null ? drillBotTier : Tier.EXPERT; }
    public void setDrillBotTier(Tier drillBotTier) { this.drillBotTier = drillBotTier != null ? drillBotTier : Tier.EXPERT; }
    public DrillIntensity getDrillIntensity() { return drillIntensity != null ? drillIntensity : DrillIntensity.NORMAL; }
    public void setDrillIntensity(DrillIntensity drillIntensity) { this.drillIntensity = drillIntensity != null ? drillIntensity : DrillIntensity.NORMAL; }
    public int getDrillTotemRounds() { return drillTotemRounds; }
    public void setDrillTotemRounds(int drillTotemRounds) { this.drillTotemRounds = Math.max(1, Math.min(50, drillTotemRounds)); }
    public boolean isDrillInfiniteTotems() { return drillInfiniteTotems; }
    public void setDrillInfiniteTotems(boolean drillInfiniteTotems) { this.drillInfiniteTotems = drillInfiniteTotems; }

    public DummyMovement getDummyMovement() { return dummyMovement != null ? dummyMovement : DummyMovement.STAND_STILL; }
    public void setDummyMovement(DummyMovement dummyMovement) { this.dummyMovement = dummyMovement != null ? dummyMovement : DummyMovement.STAND_STILL; }
    public DummyTotemMode getDummyTotemMode() { return dummyTotemMode != null ? dummyTotemMode : DummyTotemMode.INFINITE; }
    public void setDummyTotemMode(DummyTotemMode dummyTotemMode) { this.dummyTotemMode = dummyTotemMode != null ? dummyTotemMode : DummyTotemMode.INFINITE; }
    public int getDummyRetotemTicks() { return dummyRetotemTicks; }
    public void setDummyRetotemTicks(int dummyRetotemTicks) { this.dummyRetotemTicks = Math.max(0, Math.min(60, dummyRetotemTicks)); }
    public boolean isDummyLookAtPlayer() { return dummyLookAtPlayer; }
    public void setDummyLookAtPlayer(boolean dummyLookAtPlayer) { this.dummyLookAtPlayer = dummyLookAtPlayer; }
    public boolean isDummyAutoHeal() { return dummyAutoHeal; }
    public void setDummyAutoHeal(boolean dummyAutoHeal) { this.dummyAutoHeal = dummyAutoHeal; }
    public boolean isDummyEatGapples() { return dummyEatGapples; }
    public void setDummyEatGapples(boolean dummyEatGapples) { this.dummyEatGapples = dummyEatGapples; }
    public boolean isDummySpawnInHole() { return dummySpawnInHole; }
    public void setDummySpawnInHole(boolean dummySpawnInHole) { this.dummySpawnInHole = dummySpawnInHole; }
    public boolean isDummyNoKnockback() { return dummyNoKnockback; }
    public void setDummyNoKnockback(boolean dummyNoKnockback) { this.dummyNoKnockback = dummyNoKnockback; }
    public boolean isDummySpeedBoost() { return dummySpeedBoost; }
    public void setDummySpeedBoost(boolean dummySpeedBoost) { this.dummySpeedBoost = dummySpeedBoost; }
    public boolean isCustomBotDummyMode() { return customBotDummyMode; }
    public void setCustomBotDummyMode(boolean customBotDummyMode) { this.customBotDummyMode = customBotDummyMode; }
}
