package com.ultimatecpvp.command;

import com.ultimatecpvp.UltimateCpvpPractice;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.fight.Fight;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.gui.MainMenu;
import com.ultimatecpvp.gui.MyStatsMenu;
import com.ultimatecpvp.stats.PlayerProfile;
import com.ultimatecpvp.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class CpvpCommand implements CommandExecutor {
    private final UltimateCpvpPractice plugin;

    public CpvpCommand(UltimateCpvpPractice plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // Allow console to run administrative commands
        if (!(sender instanceof Player player)) {
            if (args.length >= 2 && args[0].equalsIgnoreCase("admin")) {
                String adminAction = args[1].toLowerCase();
                if (adminAction.equals("reload")) {
                    plugin.reload();
                    sender.sendMessage("[SuperCPVP] Configuration reloaded successfully!");
                    return true;
                } else if (adminAction.equals("stopall")) {
                    plugin.getFightManager().stopAll();
                    plugin.getDrillManager().stopAll();
                    plugin.getFfaManager().stopAll();
                    sender.sendMessage("[SuperCPVP] Stopped all active bot fights, drills, and FFA sessions.");
                    return true;
                }
            }
            sender.sendMessage("[SuperCPVP] Console usage: /cpvp admin <reload|stopall>");
            return true;
        }

        if (command.getName().equalsIgnoreCase("refill")) {
            handleRefill(player);
            return true;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("menu")) {
            new MainMenu(plugin, player).open();
            return true;
        }

        String sub = args[0].toLowerCase();

        switch (sub) {
            case "refill" -> {
                handleRefill(player);
                return true;
            }
            case "tiers", "tier" -> {
                new com.ultimatecpvp.gui.TierMenu(plugin, player).open();
                return true;
            }
            case "loadout", "presets" -> {
                new com.ultimatecpvp.gui.LoadoutMenu(plugin, player).open();
                return true;
            }
            case "custom", "tuning", "studio" -> {
                new com.ultimatecpvp.gui.TuningMenu(plugin, player).open();
                return true;
            }
            case "enchants", "armor" -> {
                new com.ultimatecpvp.gui.ArmorEnchantMenu(plugin, player, plugin.getKitEditorSession().isEditing(player)).open();
                return true;
            }
            case "fight" -> {
                Tier tier = null;
                int botCount = 0;
                if (args.length > 1) {
                    tier = Tier.fromString(args[1]);
                }
                if (args.length > 2) {
                    try {
                        botCount = Math.max(1, Math.min(5, Integer.parseInt(args[2])));
                    } catch (NumberFormatException ignored) {}
                }
                plugin.getFightManager().startFight(player, tier, botCount);
                return true;
            }
            case "dummy" -> {
                if (args.length < 2) {
                    new com.ultimatecpvp.gui.DummyMenu(plugin, player).open();
                    return true;
                }
                String act = args[1].toLowerCase();
                var s = plugin.getPlayerSettings(player);
                switch (act) {
                    case "fight", "start", "spawn" -> plugin.getFightManager().startFight(player, Tier.DUMMY, 0);
                    case "stand", "still", "stand_still" -> {
                        s.setDummyMovement(com.ultimatecpvp.bot.BotSettings.DummyMovement.STAND_STILL);
                        plugin.savePlayerSettings(player);
                        Text.send(player, "<green>Dummy Bot movement set to <white>Stand Still</white>.</green>");
                    }
                    case "wander", "mindless", "roam" -> {
                        s.setDummyMovement(com.ultimatecpvp.bot.BotSettings.DummyMovement.WANDER);
                        plugin.savePlayerSettings(player);
                        Text.send(player, "<green>Dummy Bot movement set to <white>Mindless Wander</white>.</green>");
                    }
                    case "strafe", "circle" -> {
                        s.setDummyMovement(com.ultimatecpvp.bot.BotSettings.DummyMovement.STRAFE);
                        plugin.savePlayerSettings(player);
                        Text.send(player, "<green>Dummy Bot movement set to <white>Circle Strafe</white>.</green>");
                    }
                    case "hop", "bunny", "bunny_hop", "jump" -> {
                        s.setDummyMovement(com.ultimatecpvp.bot.BotSettings.DummyMovement.BUNNY_HOP);
                        plugin.savePlayerSettings(player);
                        Text.send(player, "<green>Dummy Bot movement set to <white>Erratic Bunny-Hop</white>.</green>");
                    }
                    default -> new com.ultimatecpvp.gui.DummyMenu(plugin, player).open();
                }
                return true;
            }
            case "1vx", "multibot" -> {
                if (args.length < 2) {
                    new com.ultimatecpvp.gui.MultiBotMenu(plugin, player).open();
                    return true;
                }
                int count = 2;
                try {
                    count = Math.max(1, Math.min(5, Integer.parseInt(args[1])));
                } catch (NumberFormatException ignored) {}
                Tier tier = args.length > 2 ? Tier.fromString(args[2]) : null;
                plugin.getFightManager().startFight(player, tier, count);
                return true;
            }
            case "reset" -> {
                plugin.resetPlayerToFlagship(player);
                player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
                Text.send(player, "<green><bold>✔ GLOBAL RESET COMPLETE!</bold></green> <gray>All kit layouts, armor enchants, bot settings, custom AI, and drills have been restored to flagship defaults!</gray>");
                return true;
            }
            case "ffa" -> {
                if (args.length > 1) {
                    String ffaAction = args[1].toLowerCase();
                    if (ffaAction.equals("leave") || ffaAction.equals("quit") || ffaAction.equals("stop")) {
                        if (plugin.getFfaManager().isInFfa(player)) {
                            plugin.getFfaManager().getSession(player).end("<yellow>You left FFA Sandbox mode. Arena & inventory restored!</yellow>");
                        } else {
                            Text.send(player, "<red>You are not in an FFA session.</red>");
                        }
                        return true;
                    }
                    if (ffaAction.equals("refill")) {
                        plugin.getFfaManager().refillKit(player);
                        return true;
                    }
                }
                plugin.getFfaManager().startFfa(player);
                return true;
            }
            case "leave", "forfeit", "quit" -> {
                if (plugin.getFightManager().isInFight(player)) {
                    Fight fight = plugin.getFightManager().getFight(player);
                    fight.end(FightTracker.Result.FORFEIT);
                    Text.send(player, "<yellow>You left the fight.</yellow>");
                    return true;
                }
                if (plugin.getDrillManager().isInDrill(player)) {
                    plugin.getDrillManager().getSession(player).cancel();
                    return true;
                }
                if (plugin.getFfaManager().isInFfa(player)) {
                    plugin.getFfaManager().getSession(player).end("<yellow>You left FFA Sandbox mode. Arena & inventory restored!</yellow>");
                    return true;
                }
                Text.send(player, "<red>You are not in a fight, drill, or FFA session.</red>");
                return true;
            }
            case "drill" -> {
                if (args.length < 2) {
                    new com.ultimatecpvp.gui.DrillMenu(plugin, player).open();
                    return true;
                }
                if (args[1].equalsIgnoreCase("settings") || args[1].equalsIgnoreCase("custom") || args[1].equalsIgnoreCase("config")) {
                    new com.ultimatecpvp.gui.DrillSettingsMenu(plugin, player).open();
                    return true;
                }
                DrillType type = switch (args[1].toLowerCase()) {
                    case "crystal", "crystalspeed" -> DrillType.CRYSTAL_SPEED;
                    case "anchor", "anchortrainer" -> DrillType.ANCHOR_TRAINER;
                    case "pearl", "pearldodge" -> DrillType.PEARL_DODGE;
                    case "totem", "totemswap" -> DrillType.TOTEM_SWAP;
                    case "hitcrystal", "combo" -> DrillType.HIT_CRYSTAL;
                    case "hole", "holefight", "surround" -> DrillType.HOLE_FIGHT;
                    case "doublehand", "double" -> DrillType.DOUBLE_HAND;
                    default -> null;
                };
                if (type == null) {
                    Text.send(player, "<red>Unknown drill! Available: crystal, anchor, pearl, totem, hitcrystal, hole, doublehand</red>");
                    return true;
                }
                plugin.getDrillManager().startDrill(player, type);
                return true;
            }
            case "kit" -> {
                if (args.length < 2) {
                    plugin.getKitEditorSession().startEditing(player);
                    return true;
                }
                String action = args[1].toLowerCase();
                switch (action) {
                    case "edit", "gui" -> plugin.getKitEditorSession().startEditing(player);
                    case "enchants", "armor" -> new com.ultimatecpvp.gui.ArmorEnchantMenu(plugin, player, plugin.getKitEditorSession().isEditing(player)).open();
                    case "save" -> plugin.getKitEditorSession().save(player);
                    case "cancel" -> plugin.getKitEditorSession().cancel(player);
                    case "reset" -> {
                        plugin.getKitService().resetLayout(player);
                        if (plugin.getKitEditorSession().isEditing(player)) {
                            plugin.getKitEditorSession().refreshDefaultKit(player);
                        }
                        Text.send(player, "<yellow>Kit layout reset to default.</yellow>");
                    }
                    default -> Text.send(player, "<red>Unknown action. Use edit, enchants, save, cancel, or reset.</red>");
                }
                return true;
            }
            case "top", "leaderboard" -> {
                Text.send(player, "<yellow>Use <gold>/cpvp stats</gold> to view your personal performance and ratings!</yellow>");
                return true;
            }
            case "stats" -> {
                if (args.length > 1 && args[1].equalsIgnoreCase("text")) {
                    PlayerProfile profile = plugin.getPlayerProfile(player);
                    Text.send(player, "<gradient:#ff4500:#ff8c00><bold>Your CPVP Ratings:</bold></gradient>");
                    for (Tier t : Tier.values()) {
                        if (!t.isRanked()) continue;
                        Text.send(player, String.format("  %s: <gold>%d ELO</gold> <green>(%dW - %dL)</green>",
                                t.getFormattedName(), profile.getElo(t), profile.getWins(t), profile.getLosses(t)));
                    }
                } else {
                    new MyStatsMenu(plugin, player).open();
                }
                return true;
            }
            case "admin" -> {
                if (!player.hasPermission("ucp.admin")) {
                    Text.send(player, "<red>You do not have permission for admin commands.</red>");
                    return true;
                }
                if (args.length < 2) {
                    Text.send(player, "<yellow>Usage: /cpvp admin <reload|stopall></yellow>");
                    return true;
                }
                String adminAction = args[1].toLowerCase();
                if (adminAction.equals("reload")) {
                    plugin.reload();
                    Text.send(player, "<green>Super CPVP Practice configuration reloaded!</green>");
                } else if (adminAction.equals("stopall")) {
                    plugin.getFightManager().stopAll();
                    plugin.getDrillManager().stopAll();
                    plugin.getFfaManager().stopAll();
                    Text.send(player, "<green>Stopped all active bot fights, drills, and FFA sessions.</green>");
                } else {
                    Text.send(player, "<red>Unknown admin action. Use reload or stopall.</red>");
                }
                return true;
            }
            case "help" -> {
                sendHelp(player);
                return true;
            }
            default -> {
                new MainMenu(plugin, player).open();
                return true;
            }
        }
    }

    private void handleRefill(Player player) {
        if (plugin.getFfaManager().isInFfa(player)) {
            var session = plugin.getFfaManager().getSession(player);
            if (session != null && session.getState() == com.ultimatecpvp.ffa.FfaSession.State.COUNTDOWN) {
                Text.send(player, "<yellow>Wait for the countdown to finish before using /refill!</yellow>");
                return;
            }
            plugin.getFfaManager().refillKit(player);
            return;
        }
        if (plugin.getFightManager().isInFight(player)) {
            Fight fight = plugin.getFightManager().getFight(player);
            if (fight != null) {
                if (fight.getState() == Fight.State.COUNTDOWN) {
                    Text.send(player, "<yellow>Wait for the countdown to finish before using /refill!</yellow>");
                    return;
                }
                if (fight.isRefillAllowed()) {
                    Fight.resetPlayerVitals(player, false);
                    plugin.getKitService().giveKit(player, plugin.getPlayerSettings(player), true, true);
                    fight.resetLowItemMonitor();
                    player.playSound(player.getLocation(), org.bukkit.Sound.ITEM_ARMOR_EQUIP_NETHERITE, 0.8f, 1.25f);
                    Text.send(player, "<green><bold>✔ KIT REFILLED!</bold></green> <gray>Your kit, totems & health have been restored.</gray>");
                    return;
                }
            }
        }
        Text.send(player, "<red>/refill can only be used during FFA Sandbox, Dummy Bot fights, or Custom Bot fights!</red>");
    }

    public static void sendHelp(Player player) {
        String ver = UltimateCpvpPractice.getInstance() != null
                ? UltimateCpvpPractice.getInstance().getPluginMeta().getVersion()
                : UltimateCpvpPractice.BUILD_VERSION;
        Text.send(player, "<gradient:#ff4500:#ff8c00><bold>═══ Super CPVP Practice v" + ver + " Guide ═══</bold></gradient>");
        Text.send(player,
                "<click:run_command:'/cpvp'><hover:show_text:'<yellow>Open Main Hub</yellow>'><gold><bold>[Hub]</bold></gold></click> "
                        + "<click:run_command:'/cpvp tiers'><hover:show_text:'<yellow>Select Bot Tier</yellow>'><yellow><bold>[Tiers]</bold></yellow></click> "
                        + "<click:run_command:'/cpvp loadout'><hover:show_text:'<aqua>Edit Loadout & Presets</aqua>'><aqua><bold>[Loadout]</bold></aqua></click> "
                        + "<click:run_command:'/cpvp custom'><hover:show_text:'<light_purple>Custom Bot Studio</light_purple>'><light_purple><bold>[Custom]</bold></light_purple></click> "
                        + "<click:run_command:'/cpvp dummy'><hover:show_text:'<white>Dummy Bot Studio</white>'><white><bold>[Dummy]</bold></white></click> "
                        + "<click:run_command:'/cpvp drill'><hover:show_text:'<aqua>Practice Drills</aqua>'><green><bold>[Drills]</bold></green></click> "
                        + "<click:run_command:'/cpvp kit'><hover:show_text:'<gold>Kit & Inventory Editor</gold>'><gold><bold>[Kit]</bold></gold></click>");
        Text.send(player, " <gold>/cpvp</gold> <gray>- Open main CPVP hub menu (or <white>/cpvp tiers|loadout|custom|dummy|enchants</white>)</gray>");
        Text.send(player, " <gold>/cpvp fight [tier] [1..5]</gold> <gray>- Fight a bot (beginner..competitive, hacker, custom, dummy)</gray>");
        Text.send(player, " <gold>/refill</gold> <gray>- Refill your kit & health (FFA, Dummy Bot & Custom Bot fights only)</gray>");
        Text.send(player, " <gold>/cpvp dummy [fight|stand|wander|strafe|hop]</gold> <gray>- Open Dummy Bot Studio or spawn Dummy</gray>");
        Text.send(player, " <gold>/cpvp 1vx [2..5] [tier]</gold> <gray>- Open 1vX Multi-Bot menu or launch a 1vX fight</gray>");
        Text.send(player, " <gold>/cpvp ffa [start|refill|leave]</gold> <gray>- Free-For-All & Sandbox kit mode (3s timer)</gray>");
        Text.send(player, " <gold>/cpvp drill [type|settings]</gold> <gray>- Practice drills & Drill Customization Studio</gray>");
        Text.send(player, " <gold>/cpvp kit [edit|enchants|save|reset]</gold> <gray>- Open GUI Kit, Inventory & Armor Enchant Editor</gray>");
        Text.send(player, " <gold>/cpvp reset</gold> <gray>- Global Reset: restore ALL settings & kits to flagship defaults</gray>");
        Text.send(player, " <gold>/cpvp stats</gold> <gray>- View ELO ratings, win streaks, and drill Personal Bests</gray>");
        Text.send(player, " <gold>/cpvp leave</gold> <gray>- Leave fight/drill/FFA & safely restore world/inventory</gray>");
    }
}
