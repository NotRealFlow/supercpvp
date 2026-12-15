package com.ultimatecpvp.stats;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.kit.KitSlotCategory;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StatsRepository {
    private final UltimateCpvpPractice plugin;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Connection connection;

    public StatsRepository(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    public void initialize() {
        try {
            File folder = plugin.getDataFolder();
            if (!folder.exists()) folder.mkdirs();

            File dbFile = new File(folder, "data.db");
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());

            try (Statement st = connection.createStatement()) {
                st.executeUpdate("CREATE TABLE IF NOT EXISTS players (uuid TEXT PRIMARY KEY, username TEXT);");
                st.executeUpdate("CREATE TABLE IF NOT EXISTS tier_ratings (uuid TEXT, tier TEXT, elo INT, wins INT, losses INT, PRIMARY KEY (uuid, tier));");
                st.executeUpdate("CREATE TABLE IF NOT EXISTS fight_history (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT, tier TEXT, result TEXT, duration INT, player_pops INT, bot_pops INT, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP);");
                st.executeUpdate("CREATE TABLE IF NOT EXISTS kit_layouts (uuid TEXT PRIMARY KEY, layout TEXT);");
                st.executeUpdate("CREATE TABLE IF NOT EXISTS drill_scores (uuid TEXT, drill TEXT, score DOUBLE, PRIMARY KEY (uuid, drill));");
                st.executeUpdate("CREATE TABLE IF NOT EXISTS bot_settings (uuid TEXT PRIMARY KEY, data TEXT);");
                st.executeUpdate("CREATE TABLE IF NOT EXISTS player_streaks (uuid TEXT PRIMARY KEY, current_streak INT, best_streak INT);");
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public void close() {
        executor.shutdown();
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ignored) {}
    }

    public PlayerProfile loadOrCreateProfile(UUID uuid, String username) {
        PlayerProfile profile = new PlayerProfile(uuid, username);
        try {
            try (PreparedStatement ps = connection.prepareStatement("INSERT INTO players (uuid, username) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET username = ?;")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, username);
                ps.setString(3, username);
                ps.executeUpdate();
            }

            try (PreparedStatement ps = connection.prepareStatement("SELECT tier, elo, wins, losses FROM tier_ratings WHERE uuid = ?;")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Tier tier = Tier.fromString(rs.getString("tier"));
                        profile.setElo(tier, rs.getInt("elo"));
                        for (int i = 0; i < rs.getInt("wins"); i++) profile.addWin(tier);
                        for (int i = 0; i < rs.getInt("losses"); i++) profile.addLoss(tier);
                    }
                }
            }

            try (PreparedStatement ps = connection.prepareStatement("SELECT current_streak, best_streak FROM player_streaks WHERE uuid = ?;")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        profile.setCurrentStreak(rs.getInt("current_streak"));
                        profile.setBestStreak(rs.getInt("best_streak"));
                    }
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return profile;
    }

    public void saveStreaks(UUID uuid, int currentStreak, int bestStreak) {
        executor.submit(() -> {
            if (connection == null) return;
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO player_streaks (uuid, current_streak, best_streak) VALUES (?, ?, ?) " +
                            "ON CONFLICT(uuid) DO UPDATE SET current_streak = ?, best_streak = ?;")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, currentStreak);
                ps.setInt(3, bestStreak);
                ps.setInt(4, currentStreak);
                ps.setInt(5, bestStreak);
                ps.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public void saveTierRating(UUID uuid, Tier tier, int elo, int wins, int losses) {
        executor.submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO tier_ratings (uuid, tier, elo, wins, losses) VALUES (?, ?, ?, ?, ?) " +
                            "ON CONFLICT(uuid, tier) DO UPDATE SET elo = ?, wins = ?, losses = ?;")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, tier.name());
                ps.setInt(3, elo);
                ps.setInt(4, wins);
                ps.setInt(5, losses);
                ps.setInt(6, elo);
                ps.setInt(7, wins);
                ps.setInt(8, losses);
                ps.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public void recordFight(UUID uuid, Tier tier, FightTracker.Result result, FightTracker tracker) {
        executor.submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO fight_history (uuid, tier, result, duration, player_pops, bot_pops) VALUES (?, ?, ?, ?, ?, ?);")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, tier.name());
                ps.setString(3, result.name());
                ps.setInt(4, tracker.getDurationSeconds());
                ps.setInt(5, tracker.getPlayerTotemsPopped());
                ps.setInt(6, tracker.getBotTotemsPopped());
                ps.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public void saveKitLayout(UUID uuid, Map<Integer, KitSlotCategory> layout) {
        executor.submit(() -> {
            if (layout == null || layout.isEmpty()) {
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM kit_layouts WHERE uuid = ?;")) {
                    ps.setString(1, uuid.toString());
                    ps.executeUpdate();
                } catch (SQLException e) {
                    e.printStackTrace();
                }
                return;
            }

            StringBuilder sb = new StringBuilder();
            for (Map.Entry<Integer, KitSlotCategory> e : layout.entrySet()) {
                if (sb.length() > 0) sb.append(";");
                sb.append(e.getKey()).append(":").append(e.getValue().name());
            }

            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO kit_layouts (uuid, layout) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET layout = ?;")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, sb.toString());
                ps.setString(3, sb.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public Map<Integer, KitSlotCategory> loadKitLayout(UUID uuid) {
        Map<Integer, KitSlotCategory> layout = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT layout FROM kit_layouts WHERE uuid = ?;")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String str = rs.getString("layout");
                    if (str != null && !str.isEmpty()) {
                        for (String part : str.split(";")) {
                            String[] kv = part.split(":");
                            if (kv.length == 2) {
                                try {
                                    int slot = Integer.parseInt(kv[0]);
                                    KitSlotCategory cat = KitSlotCategory.valueOf(kv[1]);
                                    layout.put(slot, cat);
                                } catch (Exception ignored) {}
                            }
                        }
                    }
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return layout;
    }

    public void recordDrillScore(UUID uuid, DrillType type, double score) {
        executor.submit(() -> {
            String sql = (type == DrillType.TOTEM_SWAP)
                    ? "INSERT INTO drill_scores (uuid, drill, score) VALUES (?, ?, ?) ON CONFLICT(uuid, drill) DO UPDATE SET score = MIN(score, ?);"
                    : "INSERT INTO drill_scores (uuid, drill, score) VALUES (?, ?, ?) ON CONFLICT(uuid, drill) DO UPDATE SET score = MAX(score, ?);";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, type.name());
                ps.setDouble(3, score);
                ps.setDouble(4, score);
                ps.executeUpdate();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        });
    }

    public double getDrillHighScore(UUID uuid, DrillType type) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT score FROM drill_scores WHERE uuid = ? AND drill = ?;")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, type.name());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getDouble("score");
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return 0.0;
    }

    public BotSettings loadBotSettings(UUID uuid, Tier defaultTier) {
        if (connection == null) return new BotSettings(defaultTier);
        try (PreparedStatement ps = connection.prepareStatement("SELECT data FROM bot_settings WHERE uuid = ?;")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return BotSettings.deserialize(rs.getString("data"), defaultTier);
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return new BotSettings(defaultTier);
    }

    public void saveBotSettings(UUID uuid, BotSettings settings) {
        if (settings == null) return;
        String serialized = settings.serialize();
        executor.submit(() -> saveBotSettingsSync(uuid, serialized));
    }

    public void saveBotSettingsSync(UUID uuid, BotSettings settings) {
        if (settings == null) return;
        saveBotSettingsSync(uuid, settings.serialize());
    }

    private void saveBotSettingsSync(UUID uuid, String serialized) {
        if (connection == null) return;
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO bot_settings (uuid, data) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET data = ?;")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, serialized);
            ps.setString(3, serialized);
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
}
