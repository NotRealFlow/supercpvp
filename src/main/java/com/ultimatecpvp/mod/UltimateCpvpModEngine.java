package com.ultimatecpvp.mod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.stats.PlayerProfile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Multi-loader CPVP Practice Engine for Fabric, NeoForge, and Forge
 * across Minecraft 26.1.x and 26.x.
 *
 * Uses pure Brigadier (com.mojang.brigadier.*) for command tree registration
 * so command registration works cleanly across all Minecraft 26.x versions.
 */
public class UltimateCpvpModEngine {
    public static final String MOD_ID = "supercpvp";
    public static final boolean IS_ALPHA_BUILD = false;
    public static final String VERSION = "1.0.0.0";

    public static String formatAlphaNotice() {
        return "You are currently using an alpha build! You may run into numerous bugs with unfinished parts! (" + VERSION + ")";
    }

    private static final UltimateCpvpModEngine INSTANCE = new UltimateCpvpModEngine();

    public static UltimateCpvpModEngine getInstance() {
        return INSTANCE;
    }

    private final Map<Tier, TierProfile> tierProfiles = new EnumMap<>(Tier.class);
    private final Map<UUID, BotSettings> playerSettings = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerProfile> playerProfiles = new ConcurrentHashMap<>();
    private final Map<UUID, EnumMap<DrillType, Double>> drillHighScores = new ConcurrentHashMap<>();
    private final File configDir = new File("config", "supercpvp");
    private final File legacyConfigDir = new File("config", "ultimatecpvp");

    private volatile Boolean mojangRuntimeAvailable;
    private volatile Object mojangRuntimeInstance;
    private final ReflectiveModFallback fallbackRuntime;
    private ScheduledExecutorService backupTickExecutor;
    private volatile Object trackedServer;
    private volatile String latestUpdateVersion;
    private volatile boolean updateAvailable;
    private volatile boolean updateCheckStarted;
    private final Set<UUID> updateNotifiedPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> alphaNotifiedPlayers = ConcurrentHashMap.newKeySet();

    public Set<UUID> getAlphaNotifiedPlayers() {
        return alphaNotifiedPlayers;
    }

    private boolean initialized = false;

    private UltimateCpvpModEngine() {
        initDefaultTierProfiles();
        this.fallbackRuntime = new ReflectiveModFallback(this);
    }

    public void initDefaultTierProfiles() {
        tierProfiles.put(Tier.BEGINNER, new TierProfile(Tier.BEGINNER, "§aBeginner",
                "Very slow reactions, gentle movement, and infrequent crystals. Built for players brand new to CPvP.", 650, 700, 1050, 3, 16, 0.42, false, false, 24, 44, 0.35, 0.15));
        tierProfiles.put(Tier.NOVICE, new TierProfile(Tier.NOVICE, "§eNovice",
                "Consistent placement, basic strafing, and occasional pearl chasing.", 1100, 300, 450, 7, 6, 0.65, false, true, 8, 14, 0.12, 0.50));
        tierProfiles.put(Tier.INTERMEDIATE, new TierProfile(Tier.INTERMEDIATE, "§6Intermediate",
                "Solid timing, anchor traps, jump crits, and smart eating.", 1400, 200, 300, 9, 4, 0.78, true, true, 5, 8, 0.08, 0.70));
        tierProfiles.put(Tier.ADVANCED, new TierProfile(Tier.ADVANCED, "§bAdvanced",
                "Fast crystal combos, defensive pearling, W-taps, and anchor pressure.", 1700, 130, 190, 11, 4, 0.88, true, true, 4, 6, 0.03, 0.85));
        tierProfiles.put(Tier.EXPERT, new TierProfile(Tier.EXPERT, "§5Expert",
                "Fast human crystal combos, hole-anchor punishes, crisp retotem, shield breaking.", 2000, 120, 170, 12, 3, 0.93, true, true, 3, 5, 0.015, 0.92));
        tierProfiles.put(Tier.COMPETITIVE, new TierProfile(Tier.COMPETITIVE, "§c§lCompetitive",
                "Top-tier human tournament player. Realistic fast crystal chains, crisp retotem swaps, and smart pearls.", 2200, 95, 140, 14, 2, 0.96, true, true, 2, 4, 0.005, 0.96));
        tierProfiles.put(Tier.HACKER, new TierProfile(Tier.HACKER, "§4§l⚡ HACKER",
                "Blatant cheat client. Auto-totem, 0-tick crystal aura, extra speed, no-KB, killaura & silent pearls.", 2600, 0, 10, 20, 0, 1.00, true, true, 0, 0, 0.0, 1.00));
        tierProfiles.put(Tier.CUSTOM, new TierProfile(Tier.CUSTOM, "§d§l⚙ Custom Bot",
                "Standalone custom AI bot powered by your Custom Bot Studio settings.", 1600, 140, 140, 12, 2, 0.88, true, true, 3, 3, 0.02, 0.85));
        tierProfiles.put(Tier.DUMMY, new TierProfile(Tier.DUMMY, "§f§l🎯 Dummy Bot",
                "Customizable practice dummy (Stand Still / Wander / Strafe / Bunny-Hop & configurable totem speed).", 0, 0, 0, 0, 20, 1.0, false, false, 4, 4, 0.0, 0.0));
    }

    public TierProfile getEffectiveTierProfile(Tier tier, BotSettings settings) {
        if (tier == Tier.CUSTOM && settings != null) {
            return settings.buildCustomBotProfile(tierProfiles.get(Tier.CUSTOM));
        }
        if (tier == Tier.DUMMY && settings != null) {
            return settings.buildDummyBotProfile(tierProfiles.get(Tier.DUMMY));
        }
        return tierProfiles.getOrDefault(tier, tierProfiles.get(Tier.INTERMEDIATE));
    }

    public BotSettings getSettings(UUID uuid) {
        return playerSettings.computeIfAbsent(uuid, this::loadPlayerSettings);
    }

    public PlayerProfile getProfile(UUID uuid, String name) {
        return playerProfiles.computeIfAbsent(uuid, id -> loadPlayerProfile(id, name != null ? name : "Player"));
    }

    public void saveSettings(UUID uuid) {
        if (uuid == null) return;
        BotSettings s = playerSettings.get(uuid);
        if (s == null) return;
        try {
            if (!configDir.exists()) configDir.mkdirs();
            Properties props = new Properties();
            props.setProperty("data", s.serialize());
            try (FileOutputStream out = new FileOutputStream(new File(configDir, uuid + ".properties"))) {
                props.store(out, "Super CPVP Practice Settings");
            }
        } catch (Exception ignored) {}
    }

    private BotSettings loadPlayerSettings(UUID uuid) {
        File file = new File(configDir, uuid + ".properties");
        if (!file.exists()) file = new File(legacyConfigDir, uuid + ".properties");
        if (file.exists()) {
            try (FileInputStream in = new FileInputStream(file)) {
                Properties props = new Properties();
                props.load(in);
                return BotSettings.deserialize(props.getProperty("data", ""), Tier.INTERMEDIATE);
            } catch (Exception ignored) {}
        }
        return new BotSettings(Tier.INTERMEDIATE);
    }

    public void saveProfile(UUID uuid) {
        if (uuid == null) return;
        PlayerProfile prof = playerProfiles.get(uuid);
        if (prof == null) return;
        try {
            if (!configDir.exists()) configDir.mkdirs();
            Properties props = new Properties();
            props.setProperty("username", prof.getUsername() != null ? prof.getUsername() : "Player");
            props.setProperty("currentStreak", String.valueOf(prof.getCurrentStreak()));
            props.setProperty("bestStreak", String.valueOf(prof.getBestStreak()));
            for (Tier t : Tier.values()) {
                props.setProperty("elo_" + t.name(), String.valueOf(prof.getElo(t)));
                props.setProperty("wins_" + t.name(), String.valueOf(prof.getWins(t)));
                props.setProperty("losses_" + t.name(), String.valueOf(prof.getLosses(t)));
            }
            EnumMap<DrillType, Double> scores = drillHighScores.get(uuid);
            if (scores != null) {
                for (Map.Entry<DrillType, Double> entry : scores.entrySet()) {
                    props.setProperty("drill_" + entry.getKey().name(), String.valueOf(entry.getValue()));
                }
            }
            try (FileOutputStream out = new FileOutputStream(new File(configDir, uuid + ".stats.properties"))) {
                props.store(out, "Super CPVP Practice Career Stats & Drill Personal Bests");
            }
        } catch (Exception ignored) {}
    }

    private PlayerProfile loadPlayerProfile(UUID uuid, String name) {
        PlayerProfile prof = new PlayerProfile(uuid, name);
        EnumMap<DrillType, Double> dMap = drillHighScores.computeIfAbsent(uuid, k -> new EnumMap<>(DrillType.class));
        File file = new File(configDir, uuid + ".stats.properties");
        if (!file.exists()) file = new File(legacyConfigDir, uuid + ".stats.properties");
        if (file.exists()) {
            try (FileInputStream in = new FileInputStream(file)) {
                Properties props = new Properties();
                props.load(in);
                prof.setCurrentStreak(Integer.parseInt(props.getProperty("currentStreak", "0")));
                prof.setBestStreak(Integer.parseInt(props.getProperty("bestStreak", "0")));
                for (Tier t : Tier.values()) {
                    int elo = Integer.parseInt(props.getProperty("elo_" + t.name(), "1000"));
                    int wins = Integer.parseInt(props.getProperty("wins_" + t.name(), "0"));
                    int losses = Integer.parseInt(props.getProperty("losses_" + t.name(), "0"));
                    prof.setElo(t, elo);
                    for (int i = 0; i < wins; i++) prof.addWin(t);
                    for (int i = 0; i < losses; i++) prof.addLoss(t);
                }
                for (DrillType dt : DrillType.values()) {
                    String raw = props.getProperty("drill_" + dt.name());
                    if (raw != null) {
                        try {
                            dMap.put(dt, Double.parseDouble(raw));
                        } catch (NumberFormatException ignored) {}
                    }
                }
            } catch (Exception ignored) {}
        }
        return prof;
    }

    public double getDrillHighScore(UUID uuid, DrillType type) {
        getProfile(uuid, "Player");
        EnumMap<DrillType, Double> map = drillHighScores.get(uuid);
        return map != null ? map.getOrDefault(type, 0.0) : 0.0;
    }

    public boolean recordDrillScore(UUID uuid, DrillType type, double score) {
        if (uuid == null || type == null || score <= 0.0) return false;
        getProfile(uuid, "Player");
        EnumMap<DrillType, Double> map = drillHighScores.computeIfAbsent(uuid, k -> new EnumMap<>(DrillType.class));
        double prev = map.getOrDefault(type, 0.0);
        boolean isNewBest;
        if (type == DrillType.TOTEM_SWAP) {
            isNewBest = score < 9000.0 && (prev <= 0.0 || prev >= 9000.0 || score < prev);
        } else {
            isNewBest = score > prev;
        }
        if (isNewBest) {
            map.put(type, score);
            saveProfile(uuid);
        }
        return isNewBest;
    }

    public void saveCustomKitData(UUID uuid, String layoutData) {
        if (uuid == null) return;
        File file = new File(configDir, uuid + ".kit.properties");
        if (layoutData == null || layoutData.isEmpty()) {
            if (file.exists()) file.delete();
            return;
        }
        try {
            if (!configDir.exists()) configDir.mkdirs();
            Properties props = new Properties();
            props.setProperty("kit", layoutData);
            try (FileOutputStream out = new FileOutputStream(file)) {
                props.store(out, "Super CPVP Practice Custom Kit Layout");
            }
        } catch (Exception ignored) {}
    }

    public String loadCustomKitData(UUID uuid) {
        if (uuid == null) return null;
        File file = new File(configDir, uuid + ".kit.properties");
        if (!file.exists()) file = new File(legacyConfigDir, uuid + ".kit.properties");
        if (!file.exists()) return null;
        try (FileInputStream in = new FileInputStream(file)) {
            Properties props = new Properties();
            props.load(in);
            return props.getProperty("kit");
        } catch (Exception ignored) {
            return null;
        }
    }

    public void resetPlayerToFlagship(UUID uuid) {
        BotSettings s = getSettings(uuid);
        s.resetToFlagshipDefaults(Tier.INTERMEDIATE);
        saveSettings(uuid);
        saveCustomKitData(uuid, null);
    }

    private final Set<Object> commandCheckedServers = Collections.newSetFromMap(new IdentityHashMap<>());

    private static boolean hasRuntimeClass(String className) {
        try {
            Class.forName(className, false, UltimateCpvpModEngine.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isMojangRuntimeAvailable() {
        Boolean cached = mojangRuntimeAvailable;
        if (cached != null) return cached;
        synchronized (this) {
            if (mojangRuntimeAvailable != null) return mojangRuntimeAvailable;
            boolean hasMojang = hasRuntimeClass("net.minecraft.server.level.ServerPlayer");
            if (!hasMojang) {
                mojangRuntimeAvailable = false;
                return false;
            }
            try {
                Class<?> rtClass = Class.forName("com.ultimatecpvp.mod.MojangModRuntime");
                Method supported = rtClass.getMethod("isRuntimeSupported");
                Object ok = supported.invoke(null);
                if (!Boolean.TRUE.equals(ok)) {
                    mojangRuntimeAvailable = false;
                    return false;
                }
                Object inst = rtClass.getConstructor(UltimateCpvpModEngine.class).newInstance(this);
                if (inst instanceof ModRuntimeBridge) {
                    mojangRuntimeInstance = inst;
                    mojangRuntimeAvailable = true;
                    System.out.println("[SuperCPVP] Loaded Mojang-mapped runtime backend.");
                    return true;
                }
            } catch (Throwable t) {
                System.err.println("[SuperCPVP] Failed loading Mojang runtime backend: " + t);
            }
            mojangRuntimeAvailable = false;
            return false;
        }
    }

    private ModRuntimeBridge getMojangRuntime() {
        if (!isMojangRuntimeAvailable()) return null;
        return (ModRuntimeBridge) mojangRuntimeInstance;
    }

    public synchronized void ensureTickSchedulerRunning(Object server) {
        this.trackedServer = server;
        if (backupTickExecutor != null) return;
        backupTickExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SuperCPVP-TickScheduler");
            t.setDaemon(true);
            return t;
        });
        backupTickExecutor.scheduleAtFixedRate(() -> {
            Object srv = this.trackedServer;
            if (srv == null) return;
            try {
                ModRuntimeBridge mr = getMojangRuntime();
                if (mr != null && mr.hasActiveSessions()) {
                    Method exec = srv.getClass().getMethod("execute", Runnable.class);
                    exec.setAccessible(true);
                    exec.invoke(srv, (Runnable) () -> onRawServerTick(srv));
                }
            } catch (Throwable ignored) {}
        }, 50L, 50L, TimeUnit.MILLISECONDS);
    }

    // ==================== LOADER & MIXIN INITIALIZATION HOOKS ====================

    public synchronized void initializeFabric() {
        if (initialized) return;
        initialized = true;
        System.out.println("[SuperCPVP] Initializing Fabric mod v" + VERSION + "...");
        if (IS_ALPHA_BUILD) {
            System.out.println("[SuperCPVP] [ALPHA] " + formatAlphaNotice());
        }

        try {
            Class<?> cmdCallbackClass = Class.forName("net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback");
            Field eventField = cmdCallbackClass.getField("EVENT");
            eventField.setAccessible(true);
            Object cmdEvent = eventField.get(null);

            Object cmdListener = Proxy.newProxyInstance(
                    cmdCallbackClass.getClassLoader(),
                    new Class<?>[]{cmdCallbackClass},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return handleObjectMethod(proxy, method, args);
                        }
                        if (args != null && args.length >= 1 && args[0] instanceof CommandDispatcher<?> disp) {
                            registerBrigadierCommands(disp);
                        }
                        return null;
                    }
            );
            invokeFabricEventRegister(cmdEvent, cmdListener);
            System.out.println("[SuperCPVP] Fabric CommandRegistrationCallback registered!");
        } catch (Throwable t) {
            System.out.println("[SuperCPVP] Fabric CommandRegistrationCallback note (Mixin fallback active): " + t);
        }

        try {
            Class<?> tickEventsClass = Class.forName("net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents");
            Class<?> endTickInterface = Class.forName("net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents$EndTick");
            Field endTickField = tickEventsClass.getField("END_SERVER_TICK");
            endTickField.setAccessible(true);
            Object endTickEvent = endTickField.get(null);

            Object tickListener = Proxy.newProxyInstance(
                    endTickInterface.getClassLoader(),
                    new Class<?>[]{endTickInterface},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return handleObjectMethod(proxy, method, args);
                        }
                        if (args != null && args.length == 1 && args[0] != null) {
                            onRawServerTick(args[0]);
                        }
                        return null;
                    }
            );
            invokeFabricEventRegister(endTickEvent, tickListener);
            System.out.println("[SuperCPVP] Fabric ServerTickEvents registered!");
        } catch (Throwable t) {
            System.out.println("[SuperCPVP] Fabric ServerTickEvents note (Mixin/scheduler fallback active): " + t);
        }
        checkForUpdatesAsync(com.ultimatecpvp.update.ModrinthUpdateCore.MOD_LOADER_FABRIC);
    }

    private static void invokeFabricEventRegister(Object eventObj, Object listener) throws Exception {
        try {
            Class<?> eventClass = Class.forName("net.fabricmc.fabric.api.event.Event", false, eventObj.getClass().getClassLoader());
            Method regMethod = eventClass.getMethod("register", Object.class);
            regMethod.setAccessible(true);
            regMethod.invoke(eventObj, listener);
            return;
        } catch (Throwable ignored) {}

        Method regMethod = eventObj.getClass().getMethod("register", Object.class);
        regMethod.setAccessible(true);
        regMethod.invoke(eventObj, listener);
    }

    private static Object handleObjectMethod(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "toString" -> "UltimateCpvpFabricListener@" + Integer.toHexString(System.identityHashCode(proxy));
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> (args != null && args.length == 1 && proxy == args[0]);
            default -> null;
        };
    }

    public synchronized void initializeNeoForge() {
        if (initialized) return;
        initialized = true;
        System.out.println("[SuperCPVP] Initializing NeoForge mod v" + VERSION + "...");
        if (IS_ALPHA_BUILD) {
            System.out.println("[SuperCPVP] [ALPHA] " + formatAlphaNotice());
        }
        registerBusListeners("net.neoforged.neoforge.common.NeoForge",
                "net.neoforged.neoforge.event.RegisterCommandsEvent",
                "net.neoforged.neoforge.event.tick.ServerTickEvent$Post");
        checkForUpdatesAsync(com.ultimatecpvp.update.ModrinthUpdateCore.MOD_LOADER_NEOFORGE);
    }

    public synchronized void initializeForge() {
        if (initialized) return;
        initialized = true;
        System.out.println("[SuperCPVP] Initializing Forge mod v" + VERSION + "...");
        if (IS_ALPHA_BUILD) {
            System.out.println("[SuperCPVP] [ALPHA] " + formatAlphaNotice());
        }
        registerBusListeners("net.minecraftforge.common.MinecraftForge",
                "net.minecraftforge.event.RegisterCommandsEvent",
                "net.minecraftforge.event.TickEvent$ServerTickEvent");
        registerForgeModernBus("net.minecraftforge.event.RegisterCommandsEvent",
                "net.minecraftforge.event.TickEvent$ServerTickEvent");
        checkForUpdatesAsync(com.ultimatecpvp.update.ModrinthUpdateCore.MOD_LOADER_FORGE);
    }

    public void checkForUpdatesAsync(Set<String> allowedLoaders) {
        if (updateCheckStarted) return;
        updateCheckStarted = true;
        final Set<String> loaderFilter = (allowedLoaders != null && !allowedLoaders.isEmpty())
                ? Set.copyOf(allowedLoaders)
                : com.ultimatecpvp.update.ModrinthUpdateCore.MOD_LOADER_FABRIC;
        Thread t = new Thread(() -> {
            try {
                com.ultimatecpvp.update.ModrinthUpdateCore.CheckResult res =
                        com.ultimatecpvp.update.ModrinthUpdateCore.fetchUpdateStatus(VERSION, loaderFilter);
                if (res.errorMessage() != null) {
                    System.out.println("[SuperCPVP] Modrinth update check skipped: " + res.errorMessage());
                    return;
                }
                int status = res.statusCode();
                if (status == 404) {
                    System.out.println("[SuperCPVP] Modrinth update check skipped: project page is not live yet (HTTP 404).");
                    return;
                }
                if (status < 200 || status >= 300) {
                    System.out.println("[SuperCPVP] Could not check Modrinth for updates (HTTP " + status + ").");
                    return;
                }
                String latest = res.latestVersion();
                if (latest == null || latest.isBlank()) {
                    this.updateAvailable = false;
                    System.out.println("[SuperCPVP] Modrinth update check: no newer mod release found for " + loaderFilter + " (running " + VERSION + ").");
                    return;
                }
                this.latestUpdateVersion = latest;
                if (res.updateAvailable()) {
                    this.updateAvailable = true;
                    System.out.println("============================================================");
                    System.out.println(" A new update for Super CPVP Practice is available!");
                    System.out.println(" Current version : " + VERSION);
                    System.out.println(" Update to       : " + latest + " (Latest)");
                    System.out.println(" Download at     : " + com.ultimatecpvp.update.ModrinthUpdateCore.MODRINTH_PAGE_URL);
                    System.out.println("============================================================");
                } else {
                    this.updateAvailable = false;
                    System.out.println("[SuperCPVP] You are running the latest version of Super CPVP Practice (" + VERSION + ").");
                }
            } catch (Throwable ex) {
                System.out.println("[SuperCPVP] Modrinth update check note: " + ex.getMessage());
            }
        }, "SuperCPVP-UpdateChecker");
        t.setDaemon(true);
        t.start();
    }

    public boolean isUpdateAvailable() { return updateAvailable; }
    public String getLatestUpdateVersion() { return latestUpdateVersion; }

    private void notifyAlphaIfNeeded(Object source) {
        if (!IS_ALPHA_BUILD || source == null) return;
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) {
                mr.notifyAlphaIfNeeded(source, formatAlphaNotice(), alphaNotifiedPlayers);
                return;
            }
        } catch (Throwable ignored) {}
        UUID uuid = fallbackRuntime.extractUuid(fallbackRuntime.extractPlayer(source));
        if (uuid != null && alphaNotifiedPlayers.add(uuid)) {
            fallbackRuntime.sendMessage(source, "§6§l[ALPHA] §e" + formatAlphaNotice());
        }
    }

    private void notifyUpdateIfAvailable(Object source) {
        notifyAlphaIfNeeded(source);
        if (!updateAvailable || latestUpdateVersion == null || source == null) return;
        if (!hasAdminPermission(source)) return;
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) {
                mr.notifyUpdateAvailable(source, VERSION, latestUpdateVersion,
                        com.ultimatecpvp.update.ModrinthUpdateCore.MODRINTH_PAGE_URL, updateNotifiedPlayers);
            }
        } catch (Throwable ignored) {}
    }

    private void registerBusListeners(String busHolderClassName, String regCmdEventName, String tickEventName) {
        try {
            Class<?> holder = Class.forName(busHolderClassName);
            Field busField = holder.getField("EVENT_BUS");
            busField.setAccessible(true);
            Object eventBus = busField.get(null);
            Class<?> regCmdClass = Class.forName(regCmdEventName);

            Consumer<Object> cmdConsumer = ev -> {
                try {
                    Method getDisp = ev.getClass().getMethod("getDispatcher");
                    getDisp.setAccessible(true);
                    Object disp = getDisp.invoke(ev);
                    if (disp instanceof CommandDispatcher<?> d) {
                        registerBrigadierCommands(d);
                    }
                } catch (Throwable ignored) {}
            };

            Consumer<Object> tickConsumer = ev -> {
                try {
                    Method getServer = ev.getClass().getMethod("getServer");
                    getServer.setAccessible(true);
                    Object srv = getServer.invoke(ev);
                    if (srv != null) {
                        onRawServerTick(srv);
                    }
                } catch (Throwable ignored) {}
            };

            for (Method m : eventBus.getClass().getMethods()) {
                if ("addListener".equals(m.getName()) && m.getParameterCount() == 2
                        && m.getParameterTypes()[0] == Class.class && m.getParameterTypes()[1] == Consumer.class) {
                    m.setAccessible(true);
                    m.invoke(eventBus, regCmdClass, cmdConsumer);
                    try {
                        Class<?> tickClass = Class.forName(tickEventName);
                        m.invoke(eventBus, tickClass, tickConsumer);
                    } catch (Throwable ignored) {}
                    break;
                }
            }
            System.out.println("[SuperCPVP] Event bus hooks registered for " + busHolderClassName);
        } catch (Throwable t) {
            System.out.println("[SuperCPVP] Event bus init note (Mixin fallback active): " + t.getMessage());
        }
    }

    private void registerForgeModernBus(String regCmdEventName, String tickEventName) {
        try {
            Class<?> regCmdClass = Class.forName(regCmdEventName);
            Field busField = regCmdClass.getField("BUS");
            busField.setAccessible(true);
            Object bus = busField.get(null);
            Consumer<Object> cmdConsumer = ev -> {
                try {
                    Method getDisp = ev.getClass().getMethod("getDispatcher");
                    getDisp.setAccessible(true);
                    Object disp = getDisp.invoke(ev);
                    if (disp instanceof CommandDispatcher<?> d) {
                        registerBrigadierCommands(d);
                    }
                } catch (Throwable ignored) {}
            };
            invokeEventBusAddListener(bus, cmdConsumer);
        } catch (Throwable ignored) {}

        for (String tickClassName : new String[]{tickEventName + "$Post", tickEventName}) {
            try {
                Class<?> tickClass = Class.forName(tickClassName);
                Field busField = tickClass.getField("BUS");
                busField.setAccessible(true);
                Object bus = busField.get(null);
                Consumer<Object> tickConsumer = ev -> {
                    try {
                        Method getServer = ev.getClass().getMethod("getServer");
                        getServer.setAccessible(true);
                        Object srv = getServer.invoke(ev);
                        if (srv != null) {
                            onRawServerTick(srv);
                        }
                    } catch (Throwable ignored) {}
                };
                if (invokeEventBusAddListener(bus, tickConsumer)) {
                    break;
                }
            } catch (Throwable ignored) {}
        }
    }

    private static boolean invokeEventBusAddListener(Object bus, Consumer<Object> consumer) {
        if (bus == null) return false;
        try {
            for (Method m : bus.getClass().getMethods()) {
                if ("addListener".equals(m.getName()) && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isAssignableFrom(Consumer.class)) {
                    m.setAccessible(true);
                    m.invoke(bus, consumer);
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public void onCommandsConstructed(Object commandsInstance) {
        if (commandsInstance == null) return;
        try {
            for (Field f : commandsInstance.getClass().getDeclaredFields()) {
                if (CommandDispatcher.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object disp = f.get(commandsInstance);
                    if (disp instanceof CommandDispatcher<?> cd) {
                        registerBrigadierCommands(cd);
                    }
                }
            }
        } catch (Throwable t) {
            System.out.println("[SuperCPVP] onCommandsConstructed note: " + t.getMessage());
        }
    }

    public void onRawServerTick(Object server) {
        if (server == null) return;
        this.trackedServer = server;
        ModRuntimeBridge mr = getMojangRuntime();
        if (mr != null) {
            boolean alreadyChecked;
            synchronized (commandCheckedServers) {
                alreadyChecked = !commandCheckedServers.add(server);
            }
            if (!alreadyChecked) {
                mr.ensureCommandsRegistered(server);
            }
            try {
                mr.onServerTick(server);
            } catch (Throwable t) {
                System.err.println("[SuperCPVP] Error in server tick: " + t.getMessage());
                t.printStackTrace();
            }
        }
    }

    public void onPlayerDisconnect(Object player) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.onPlayerDisconnect(player);
        } catch (Throwable ignored) {}
    }

    public void onPlayerListenerDisconnect(Object packetListener) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.onPlayerListenerDisconnect(packetListener);
        } catch (Throwable ignored) {}
    }

    public void onServerStopping() {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.stopAllSessions();
        } catch (Throwable ignored) {}
    }

    // ==================== MIXIN EVENT FORWARDERS ====================

    public boolean onContainerClick(Object packetListener, Object packet) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onContainerClick(packetListener, packet);
        } catch (Throwable ignored) {}
        return false;
    }

    public void onContainerClose(Object packetListener, Object packet) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.onContainerClose(packetListener, packet);
        } catch (Throwable ignored) {}
    }

    public boolean onUseItemOn(Object packetListener, Object packet) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onUseItemOn(packetListener, packet);
        } catch (Throwable ignored) {}
        return false;
    }

    public boolean onUseItem(Object packetListener, Object packet) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onUseItem(packetListener, packet);
        } catch (Throwable ignored) {}
        return false;
    }

    public boolean onInteract(Object packetListener, Object packet) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onInteract(packetListener, packet);
        } catch (Throwable ignored) {}
        return false;
    }

    public boolean onPlayerAction(Object packetListener, Object packet) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onPlayerAction(packetListener, packet);
        } catch (Throwable ignored) {}
        return false;
    }

    public void onPlayerSwing(Object packetListener) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.onPlayerSwing(packetListener);
        } catch (Throwable ignored) {}
    }

    public boolean onEntityPreHurt(Object entity, Object damageSource, float amount) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onEntityPreHurt(entity, damageSource, amount);
        } catch (Throwable ignored) {}
        return false;
    }

    public boolean onTotemOrLethalCheck(Object entity, Object damageSource, boolean poppedTotem) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onTotemOrLethalCheck(entity, damageSource, poppedTotem);
        } catch (Throwable ignored) {}
        return false;
    }

    public void onCompleteUsingItem(Object entity) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.onCompleteUsingItem(entity);
        } catch (Throwable ignored) {}
    }

    public boolean onCrystalPreHurt(Object crystal, Object damageSource, float amount) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onCrystalPreHurt(crystal, damageSource, amount);
        } catch (Throwable ignored) {}
        return false;
    }

    public boolean onPlayerAttack(Object player, Object target) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onPlayerAttack(player, target);
        } catch (Throwable ignored) {}
        return false;
    }

    public void onExplosionBlocks(Object level, Object center, Object blocks, boolean isFire) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.onExplosionBlocks(level, center, blocks, isFire);
        } catch (Throwable ignored) {}
    }

    public void onServerExplosionBlocks(Object explosion, Object blocks, boolean isFire) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) mr.onServerExplosionBlocks(explosion, blocks, isFire);
        } catch (Throwable ignored) {}
    }

    public boolean onPreDestroyBlock(Object player, Object level, Object pos) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onPreDestroyBlock(player, level, pos);
        } catch (Throwable ignored) {}
        return false;
    }

    public boolean onPreDestroyBlockFromGameMode(Object gameMode, Object pos) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.onPreDestroyBlockFromGameMode(gameMode, pos);
        } catch (Throwable ignored) {}
        return false;
    }

    // ==================== MAPPING-INDEPENDENT BRIGADIER COMMAND REGISTRATION ====================

    @SuppressWarnings({"unchecked", "rawtypes"})
    public synchronized void registerBrigadierCommands(CommandDispatcher<?> rawDispatcher) {
        if (rawDispatcher == null) return;
        if (rawDispatcher.getRoot().getChild("cpvp") != null) {
            return;
        }

        CommandDispatcher<Object> dispatcher = (CommandDispatcher<Object>) rawDispatcher;
        List<String> tierNames = List.of("beginner", "novice", "intermediate", "advanced", "expert", "competitive", "hacker", "custom", "dummy");
        List<String> drillNames = List.of("crystal", "anchor", "pearl", "totem", "hitcrystal", "hole", "doublehand", "settings");
        List<String> dummyActions = List.of("menu", "fight", "stand", "wander", "strafe", "hop");

        for (String rootName : new String[]{"cpvp", "scp", "ucp", "cpvpbot"}) {
            LiteralArgumentBuilder<Object> root = LiteralArgumentBuilder.literal(rootName)
                    .executes(ctx -> {
                        executeOpenMainMenu(ctx.getSource());
                        return 1;
                    })
                    .then(LiteralArgumentBuilder.literal("menu").executes(ctx -> {
                        executeOpenMainMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("tiers").executes(ctx -> {
                        executeOpenTierMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("tier").executes(ctx -> {
                        executeOpenTierMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("loadout").executes(ctx -> {
                        executeOpenLoadoutMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("presets").executes(ctx -> {
                        executeOpenLoadoutMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("custom").executes(ctx -> {
                        executeOpenTuningMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("tuning").executes(ctx -> {
                        executeOpenTuningMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("studio").executes(ctx -> {
                        executeOpenTuningMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("enchants").executes(ctx -> {
                        executeOpenArmorEnchantMenu(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("refill").executes(ctx -> {
                        executeRefill(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("fight")
                            .executes(ctx -> {
                                executeStartFight(ctx.getSource(), null, 0);
                                return 1;
                            })
                            .then(RequiredArgumentBuilder.argument("tier", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        for (String tn : tierNames) builder.suggest(tn);
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        Tier t = Tier.fromString(StringArgumentType.getString(ctx, "tier"));
                                        executeStartFight(ctx.getSource(), t, 0);
                                        return 1;
                                    })
                                    .then(RequiredArgumentBuilder.argument("count", IntegerArgumentType.integer(1, 5))
                                            .executes(ctx -> {
                                                Tier t = Tier.fromString(StringArgumentType.getString(ctx, "tier"));
                                                int c = IntegerArgumentType.getInteger(ctx, "count");
                                                executeStartFight(ctx.getSource(), t, c);
                                                return 1;
                                            }))));

            for (String multiAlias : new String[]{"1vx", "multibot"}) {
                root.then(LiteralArgumentBuilder.literal(multiAlias)
                        .executes(ctx -> {
                            executeOpenMultiBotMenu(ctx.getSource());
                            return 1;
                        })
                        .then(RequiredArgumentBuilder.argument("count", IntegerArgumentType.integer(1, 5))
                                .executes(ctx -> {
                                    int c = IntegerArgumentType.getInteger(ctx, "count");
                                    executeStartFight(ctx.getSource(), null, c);
                                    return 1;
                                })
                                .then(RequiredArgumentBuilder.argument("tier", StringArgumentType.word())
                                        .suggests((ctx, builder) -> {
                                            for (String tn : tierNames) builder.suggest(tn);
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> {
                                            int c = IntegerArgumentType.getInteger(ctx, "count");
                                            Tier t = Tier.fromString(StringArgumentType.getString(ctx, "tier"));
                                            executeStartFight(ctx.getSource(), t, c);
                                            return 1;
                                        }))));
            }

            root.then(LiteralArgumentBuilder.literal("dummy")
                            .executes(ctx -> {
                                executeOpenDummyMenu(ctx.getSource());
                                return 1;
                            })
                            .then(RequiredArgumentBuilder.argument("action", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        for (String da : dummyActions) builder.suggest(da);
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        String act = StringArgumentType.getString(ctx, "action").toLowerCase();
                                        switch (act) {
                                            case "fight", "start", "spawn" -> executeStartFight(ctx.getSource(), Tier.DUMMY, 0);
                                            case "stand", "still", "stand_still" -> executeSetDummyMovement(ctx.getSource(), BotSettings.DummyMovement.STAND_STILL);
                                            case "wander", "mindless", "roam" -> executeSetDummyMovement(ctx.getSource(), BotSettings.DummyMovement.WANDER);
                                            case "strafe", "circle" -> executeSetDummyMovement(ctx.getSource(), BotSettings.DummyMovement.STRAFE);
                                            case "hop", "bunny", "bunny_hop", "jump" -> executeSetDummyMovement(ctx.getSource(), BotSettings.DummyMovement.BUNNY_HOP);
                                            default -> executeOpenDummyMenu(ctx.getSource());
                                        }
                                        return 1;
                                    })))
                    .then(LiteralArgumentBuilder.literal("ffa")
                            .executes(ctx -> {
                                executeStartFfa(ctx.getSource());
                                return 1;
                            })
                            .then(LiteralArgumentBuilder.literal("start").executes(ctx -> {
                                executeStartFfa(ctx.getSource());
                                return 1;
                            }))
                            .then(LiteralArgumentBuilder.literal("refill").executes(ctx -> {
                                executeFfaRefill(ctx.getSource());
                                return 1;
                            }))
                            .then(LiteralArgumentBuilder.literal("leave").executes(ctx -> {
                                executeLeaveSession(ctx.getSource());
                                return 1;
                            }))
                            .then(LiteralArgumentBuilder.literal("quit").executes(ctx -> {
                                executeLeaveSession(ctx.getSource());
                                return 1;
                            }))
                            .then(LiteralArgumentBuilder.literal("stop").executes(ctx -> {
                                executeLeaveSession(ctx.getSource());
                                return 1;
                            })))
                    .then(LiteralArgumentBuilder.literal("drill")
                            .executes(ctx -> {
                                executeOpenDrillMenu(ctx.getSource());
                                return 1;
                            })
                            .then(RequiredArgumentBuilder.argument("type", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        for (String dn : drillNames) builder.suggest(dn);
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        String arg = StringArgumentType.getString(ctx, "type").toLowerCase();
                                        if (arg.equals("settings") || arg.equals("custom") || arg.equals("config")) {
                                            executeOpenDrillSettingsMenu(ctx.getSource());
                                            return 1;
                                        }
                                        DrillType dt = switch (arg) {
                                            case "crystal", "crystalspeed" -> DrillType.CRYSTAL_SPEED;
                                            case "anchor", "anchortrainer" -> DrillType.ANCHOR_TRAINER;
                                            case "pearl", "pearldodge" -> DrillType.PEARL_DODGE;
                                            case "totem", "totemswap" -> DrillType.TOTEM_SWAP;
                                            case "hitcrystal", "combo" -> DrillType.HIT_CRYSTAL;
                                            case "hole", "holefight", "surround" -> DrillType.HOLE_FIGHT;
                                            case "doublehand", "double" -> DrillType.DOUBLE_HAND;
                                            default -> null;
                                        };
                                        if (dt == null) {
                                            executeSendMessage(ctx.getSource(), "§cUnknown drill! Available: crystal, anchor, pearl, totem, hitcrystal, hole, doublehand");
                                            return 1;
                                        }
                                        executeStartDrill(ctx.getSource(), dt);
                                        return 1;
                                    })))
                    .then(LiteralArgumentBuilder.literal("kit")
                            .executes(ctx -> {
                                executeKitAction(ctx.getSource(), "edit");
                                return 1;
                            })
                            .then(RequiredArgumentBuilder.argument("action", StringArgumentType.word())
                                    .suggests((ctx, builder) -> {
                                        for (String an : List.of("edit", "enchants", "save", "cancel", "reset", "loadout")) builder.suggest(an);
                                        return builder.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        String act = StringArgumentType.getString(ctx, "action").toLowerCase();
                                        executeKitAction(ctx.getSource(), act);
                                        return 1;
                                    })))
                    .then(LiteralArgumentBuilder.literal("reset").executes(ctx -> {
                        executeGlobalReset(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("stats")
                            .executes(ctx -> {
                                executeStats(ctx.getSource(), false);
                                return 1;
                            })
                            .then(LiteralArgumentBuilder.literal("text").executes(ctx -> {
                                executeStats(ctx.getSource(), true);
                                return 1;
                            })))
                    .then(LiteralArgumentBuilder.literal("top").executes(ctx -> {
                        executeSendMessage(ctx.getSource(), "§eUse §6/cpvp stats §eto view your personal performance and ratings!");
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("leaderboard").executes(ctx -> {
                        executeSendMessage(ctx.getSource(), "§eUse §6/cpvp stats §eto view your personal performance and ratings!");
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("leave").executes(ctx -> {
                        executeLeaveSession(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("forfeit").executes(ctx -> {
                        executeLeaveSession(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("quit").executes(ctx -> {
                        executeLeaveSession(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("help").executes(ctx -> {
                        executeHelp(ctx.getSource());
                        return 1;
                    }))
                    .then(LiteralArgumentBuilder.literal("admin")
                            .executes(ctx -> {
                                if (!hasAdminPermission(ctx.getSource())) {
                                    executeSendMessage(ctx.getSource(), "§cYou do not have permission for admin commands.");
                                    return 1;
                                }
                                executeSendMessage(ctx.getSource(), "§eUsage: /cpvp admin <reload|stopall>");
                                return 1;
                            })
                            .then(LiteralArgumentBuilder.literal("stopall").executes(ctx -> {
                                if (!hasAdminPermission(ctx.getSource())) {
                                    executeSendMessage(ctx.getSource(), "§cYou do not have permission for admin commands.");
                                    return 1;
                                }
                                executeAdminStopAll(ctx.getSource());
                                return 1;
                            }))
                            .then(LiteralArgumentBuilder.literal("reload").executes(ctx -> {
                                if (!hasAdminPermission(ctx.getSource())) {
                                    executeSendMessage(ctx.getSource(), "§cYou do not have permission for admin commands.");
                                    return 1;
                                }
                                executeAdminReload(ctx.getSource());
                                return 1;
                            })));

            dispatcher.register(root);
        }
        if (rawDispatcher.getRoot().getChild("refill") == null) {
            dispatcher.register(LiteralArgumentBuilder.literal("refill").executes(ctx -> {
                executeRefill(ctx.getSource());
                return 1;
            }));
        }
        System.out.println("[SuperCPVP] Registered /cpvp, /scp, /ucp, /cpvpbot, and /refill commands!");
    }

    private boolean hasAdminPermission(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) return mr.hasAdminPermission(source);
        } catch (Throwable ignored) {}
        return true;
    }

    private void executeSendMessage(Object source, String msg) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) {
                mr.sendSourceMessageBridge(source, msg);
                return;
            }
        } catch (Throwable ignored) {}
        fallbackRuntime.sendMessage(source, msg);
    }

    // ==================== COMMAND ACTION DISPATCHERS ====================

    private void executeOpenMainMenu(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenMainMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeOpenTierMenu(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenTierMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeOpenLoadoutMenu(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenLoadoutMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeOpenTuningMenu(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenTuningMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeOpenArmorEnchantMenu(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenArmorEnchantMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeRefill(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleRefill(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.sendMessage(source, "§c/refill can only be used during FFA Sandbox, Dummy Bot fights, or Custom Bot fights!");
    }

    private void executeOpenDummyMenu(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenDummyMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeSetDummyMovement(Object source, BotSettings.DummyMovement movement) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleSetDummyMovement(source, movement)) return;
        } catch (Throwable ignored) {}
        UUID uuid = fallbackRuntime.extractUuid(fallbackRuntime.extractPlayer(source));
        BotSettings s = getSettings(uuid);
        s.setDummyMovement(movement);
        saveSettings(uuid);
        fallbackRuntime.sendMessage(source, "§aDummy Bot movement set to §f" + movement.getLabel() + "§a.");
    }

    private void executeOpenMultiBotMenu(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenMultiBotMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeOpenDrillMenu(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenDrillMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeOpenDrillSettingsMenu(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleOpenDrillSettingsMenu(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.showHub(source);
    }

    private void executeStartFight(Object source, Tier tier, int count) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleStartFight(source, tier, count)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.handleFight(source, tier, count);
    }

    private void executeStartDrill(Object source, DrillType type) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleStartDrill(source, type)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.handleDrill(source, type);
    }

    private void executeStartFfa(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleStartFfa(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.handleFfa(source);
    }

    private void executeFfaRefill(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleFfaRefill(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.sendMessage(source, "§a§l✔ §7FFA Kit & Armor refilled!");
    }

    private void executeKitAction(Object source, String act) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleKitAction(source, act)) return;
        } catch (Throwable ignored) {}
        UUID uuid = fallbackRuntime.extractUuid(fallbackRuntime.extractPlayer(source));
        if ("reset".equals(act)) {
            saveCustomKitData(uuid, null);
            fallbackRuntime.sendMessage(source, "§eKit layout reset to default.");
        } else {
            fallbackRuntime.showHub(source);
        }
    }

    private void executeGlobalReset(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleGlobalReset(source)) return;
        } catch (Throwable ignored) {}
        UUID uuid = fallbackRuntime.extractUuid(fallbackRuntime.extractPlayer(source));
        resetPlayerToFlagship(uuid);
        fallbackRuntime.sendMessage(source, "§a§l✔ GLOBAL RESET COMPLETE! §7All settings, kits, custom AI, and drills restored to flagship defaults!");
    }

    private void executeStats(Object source, boolean textOnly) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleStats(source, textOnly)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.handleStats(source);
    }

    private void executeLeaveSession(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleLeaveSession(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.handleLeave(source);
    }

    private void executeHelp(Object source) {
        notifyUpdateIfAvailable(source);
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null && mr.handleHelp(source)) return;
        } catch (Throwable ignored) {}
        fallbackRuntime.handleHelp(source);
    }

    private void executeAdminStopAll(Object source) {
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) {
                mr.stopAllSessions();
                mr.sendSourceMessageBridge(source, "§a[SuperCPVP] Stopped all active fights, drills, and FFA sessions.");
                return;
            }
        } catch (Throwable ignored) {}
        fallbackRuntime.sendMessage(source, "§a[SuperCPVP] Stopped all active fights, drills, and FFA sessions.");
    }

    private void executeAdminReload(Object source) {
        initDefaultTierProfiles();
        try {
            ModRuntimeBridge mr = getMojangRuntime();
            if (mr != null) {
                mr.sendSourceMessageBridge(source, "§a[SuperCPVP] Configuration reloaded!");
                return;
            }
        } catch (Throwable ignored) {}
        fallbackRuntime.sendMessage(source, "§a[SuperCPVP] Configuration reloaded!");
    }
}
