package com.ultimatecpvp;

import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.command.CpvpCommand;
import com.ultimatecpvp.command.CpvpTabCompleter;
import com.ultimatecpvp.drill.DrillManager;
import com.ultimatecpvp.ffa.FfaManager;
import com.ultimatecpvp.fight.FightManager;
import com.ultimatecpvp.fight.SnapshotListener;
import com.ultimatecpvp.gui.MenuListener;
import com.ultimatecpvp.kit.KitEditorListener;
import com.ultimatecpvp.kit.KitEditorSession;
import com.ultimatecpvp.kit.KitService;
import com.ultimatecpvp.stats.EloService;
import com.ultimatecpvp.stats.PlayerProfile;
import com.ultimatecpvp.stats.StatsRepository;
import com.ultimatecpvp.update.UpdateChecker;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class UltimateCpvpPractice extends JavaPlugin {
    public static final boolean IS_ALPHA_BUILD = false;
    public static final String BUILD_VERSION = "1.1.1.1";
    private static UltimateCpvpPractice instance;

    public static String formatAlphaNotice(String versionAndBuild) {
        return "You are currently using an alpha build! You may run into numerous bugs with unfinished parts! (" + versionAndBuild + ")";
    }

    private FileConfiguration messagesConfig;
    private final Map<Tier, TierProfile> tierProfiles = new EnumMap<>(Tier.class);
    private final Map<UUID, BotSettings> playerSettings = new HashMap<>();
    private final Map<UUID, PlayerProfile> playerProfiles = new HashMap<>();

    private StatsRepository statsRepository;
    private EloService eloService;
    private KitService kitService;
    private KitEditorSession kitEditorSession;
    private FightManager fightManager;
    private DrillManager drillManager;
    private FfaManager ffaManager;
    private UpdateChecker updateChecker;

    public static boolean isSupportedPaperVersion(String mcVer) {
        if (mcVer == null || mcVer.isBlank()) return false;
        String v = mcVer.trim();
        return v.equals("26.2") || v.startsWith("26.2.")
                || v.equals("26.3") || v.startsWith("26.3.");
    }

    @Override
    public void onEnable() {
        instance = this;

        String detectedMcVer = Bukkit.getMinecraftVersion();
        if (!isSupportedPaperVersion(detectedMcVer)) {
            getLogger().severe("Super CPVP Practice for Paper only supports Minecraft 26.2 and 26.3 (detected: "
                    + (detectedMcVer == null ? "unknown" : detectedMcVer) + "). Disabling plugin.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        saveDefaultConfig();
        loadConfigurations();

        // Initialize SQLite repository
        statsRepository = new StatsRepository(this);
        statsRepository.initialize();

        // Initialize core services
        eloService = new EloService(this);
        kitService = new KitService(this);
        kitEditorSession = new KitEditorSession(this);
        fightManager = new FightManager(this);
        drillManager = new DrillManager(this);
        ffaManager = new FfaManager(this);

        // Register commands
        CpvpCommand cpvpExecutor = new CpvpCommand(this);
        var cpvpCmd = getCommand("cpvp");
        if (cpvpCmd != null) {
            cpvpCmd.setExecutor(cpvpExecutor);
            cpvpCmd.setTabCompleter(new CpvpTabCompleter());
        }
        var refillCmd = getCommand("refill");
        if (refillCmd != null) {
            refillCmd.setExecutor(cpvpExecutor);
        }

        // Register listeners
        Bukkit.getPluginManager().registerEvents(fightManager, this);
        Bukkit.getPluginManager().registerEvents(drillManager, this);
        Bukkit.getPluginManager().registerEvents(ffaManager, this);
        Bukkit.getPluginManager().registerEvents(new MenuListener(), this);
        Bukkit.getPluginManager().registerEvents(new KitEditorListener(this), this);
        Bukkit.getPluginManager().registerEvents(new SnapshotListener(this), this);

        updateChecker = new UpdateChecker(this);
        if (getConfig().getBoolean("update-checker.enabled", true)) {
            updateChecker.checkForUpdatesAsync();
        }

        String mcVer = Bukkit.getMinecraftVersion();
        if (mcVer == null || mcVer.isBlank()) {
            mcVer = getPluginMeta().getAPIVersion();
        }
        String runningVersion = getPluginMeta().getVersion();
        getLogger().info("Super CPVP Practice v" + runningVersion + " enabled successfully for Paper " + mcVer + "!");
        if (IS_ALPHA_BUILD) {
            getLogger().warning("========================================================================");
            getLogger().warning(formatAlphaNotice(runningVersion));
            getLogger().warning("========================================================================");
        }
    }

    @Override
    public void onDisable() {
        if (fightManager != null) {
            fightManager.stopAll();
        }
        if (drillManager != null) {
            drillManager.stopAll();
        }
        if (ffaManager != null) {
            ffaManager.stopAll();
        }
        if (kitEditorSession != null) {
            kitEditorSession.cancelAll();
        }
        if (statsRepository != null) {
            for (Map.Entry<UUID, BotSettings> entry : playerSettings.entrySet()) {
                statsRepository.saveBotSettingsSync(entry.getKey(), entry.getValue());
            }
            statsRepository.close();
        }
        getLogger().info("Super CPVP Practice disabled cleanly.");
    }

    public void reload() {
        reloadConfig();
        loadConfigurations();
    }

    private void saveResourceSafely(String resourceName) {
        File file = new File(getDataFolder(), resourceName);
        if (!file.exists()) {
            file.getParentFile().mkdirs();
            saveResource(resourceName, false);
        }
    }

    private FileConfiguration loadConfigWithDefaults(String resourceName) {
        saveResourceSafely(resourceName);
        File file = new File(getDataFolder(), resourceName);
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = getResource(resourceName)) {
            if (in != null) {
                try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    YamlConfiguration defConfig = YamlConfiguration.loadConfiguration(reader);
                    config.setDefaults(defConfig);
                }
            }
        } catch (Exception e) {
            getLogger().warning("Could not merge defaults for " + resourceName + ": " + e.getMessage());
        }
        return config;
    }

    private void loadConfigurations() {
        messagesConfig = loadConfigWithDefaults("messages.yml");

        // Migrate tiers.yml if older than config-version 5
        File tiersFile = new File(getDataFolder(), "tiers.yml");
        if (tiersFile.exists()) {
            YamlConfiguration existingTiers = YamlConfiguration.loadConfiguration(tiersFile);
            if (existingTiers.getInt("config-version", 1) < 5) {
                File backupFile = new File(getDataFolder(), "tiers.yml.old-v4");
                if (backupFile.exists()) backupFile.delete();
                if (tiersFile.renameTo(backupFile)) {
                    getLogger().info("Backed up outdated tiers.yml to tiers.yml.old-v4 and upgraded to v5 defaults (true Beginner pacing).");
                }
                saveResource("tiers.yml", true);
            }
        }
        FileConfiguration tiersConfig = loadConfigWithDefaults("tiers.yml");

        tierProfiles.clear();
        for (Tier tier : Tier.values()) {
            ConfigurationSection sec = tiersConfig.getConfigurationSection(tier.name());
            if (sec != null) {
                int cSpeed = sec.getInt("crystal-speed-ticks", 4);
                int rMin = sec.getInt("retotem-min-ticks", 4);
                int rMax = sec.getInt("retotem-max-ticks", 8);
                if (tier != Tier.HACKER && tier != Tier.CUSTOM && tier != Tier.DUMMY) {
                    cSpeed = Math.max(2, cSpeed);
                    rMin = Math.max(2, rMin);
                    rMax = Math.max(rMin, rMax);
                }
                tierProfiles.put(tier, new TierProfile(
                        tier,
                        sec.getString("name", tier.getDisplayName()),
                        sec.getString("description", ""),
                        sec.getInt("bot-rating", 1000),
                        sec.getInt("reaction-min-ms", 250),
                        sec.getInt("reaction-max-ms", 350),
                        sec.getInt("cps", 9),
                        cSpeed,
                        sec.getDouble("aim-accuracy", 0.75),
                        sec.getBoolean("use-anchors", true),
                        sec.getBoolean("use-pearls", true),
                        rMin,
                        rMax,
                        sec.getDouble("mistake-chance", 0.05),
                        sec.getDouble("strafe-frequency", 0.70)
                ));
            } else {
                // Default fallback
                tierProfiles.put(tier, new TierProfile(
                        tier, tier.getDisplayName(), "", 1000,
                        250, 350, 9, 4, 0.75, true, true, 4, 8, 0.05, 0.70
                ));
            }
        }
    }

    public Tier getDefaultTier() {
        String def = getConfig().getString("bot.default-tier", "INTERMEDIATE");
        return Tier.fromString(def);
    }

    public BotSettings getPlayerSettings(Player player) {
        return playerSettings.computeIfAbsent(player.getUniqueId(),
                uuid -> statsRepository != null
                        ? statsRepository.loadBotSettings(uuid, getDefaultTier())
                        : new BotSettings(getDefaultTier()));
    }

    public void savePlayerSettings(Player player) {
        if (player == null || statsRepository == null) return;
        BotSettings settings = playerSettings.get(player.getUniqueId());
        if (settings != null) {
            statsRepository.saveBotSettings(player.getUniqueId(), settings);
        }
    }

    public void saveAndUnloadPlayerSettings(UUID uuid) {
        if (uuid == null) return;
        BotSettings settings = playerSettings.remove(uuid);
        if (settings != null && statsRepository != null) {
            statsRepository.saveBotSettings(uuid, settings);
        }
        playerProfiles.remove(uuid);
    }

    public PlayerProfile getPlayerProfile(Player player) {
        return playerProfiles.computeIfAbsent(player.getUniqueId(), k -> statsRepository.loadOrCreateProfile(player.getUniqueId(), player.getName()));
    }

    public TierProfile getTierProfile(Tier tier) {
        return tierProfiles.getOrDefault(tier, tierProfiles.get(Tier.INTERMEDIATE));
    }

    public TierProfile getEffectiveTierProfile(Tier tier, BotSettings settings) {
        if (tier == Tier.CUSTOM && settings != null) {
            return settings.buildCustomBotProfile(getTierProfile(Tier.CUSTOM));
        }
        if (tier == Tier.DUMMY && settings != null) {
            return settings.buildDummyBotProfile(getTierProfile(Tier.DUMMY));
        }
        return getTierProfile(tier);
    }

    /**
     * Performs a complete factory reset of a player's CPVP settings, custom AI tuning,
     * armor enchantments, drill customizations, and custom kit layout back to flagship defaults.
     */
    public void resetPlayerToFlagship(Player player) {
        if (player == null) return;
        BotSettings settings = getPlayerSettings(player);
        settings.resetToFlagshipDefaults(getDefaultTier());
        savePlayerSettings(player);
        if (kitService != null) {
            kitService.resetLayout(player);
        }
    }

    public static UltimateCpvpPractice getInstance() { return instance; }
    public FileConfiguration getMessages() { return messagesConfig; }
    public StatsRepository getStatsRepository() { return statsRepository; }
    public EloService getEloService() { return eloService; }
    public KitService getKitService() { return kitService; }
    public KitEditorSession getKitEditorSession() { return kitEditorSession; }
    public FightManager getFightManager() { return fightManager; }
    public DrillManager getDrillManager() { return drillManager; }
    public FfaManager getFfaManager() { return ffaManager; }
    public UpdateChecker getUpdateChecker() { return updateChecker; }
}
