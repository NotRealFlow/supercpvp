package com.ultimatecpvp.command;

import com.ultimatecpvp.bot.Tier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.util.StringUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class CpvpTabCompleter implements TabCompleter {
    private static final List<String> ROOT_COMMANDS = Arrays.asList(
            "menu", "tiers", "loadout", "custom", "enchants", "fight", "dummy", "1vx", "ffa", "refill", "leave", "drill", "kit", "reset", "stats", "help", "admin"
    );
    private static final List<String> DUMMY_ACTIONS = Arrays.asList(
            "menu", "fight", "stand", "wander", "strafe", "hop"
    );
    private static final List<String> DRILL_TYPES = Arrays.asList(
            "crystal", "anchor", "pearl", "totem", "hitcrystal", "hole", "doublehand", "settings"
    );
    private static final List<String> BOT_COUNTS = Arrays.asList(
            "1", "2", "3", "4", "5"
    );
    private static final List<String> KIT_ACTIONS = Arrays.asList(
            "edit", "enchants", "save", "cancel", "reset"
    );
    private static final List<String> FFA_ACTIONS = Arrays.asList(
            "start", "refill", "leave"
    );
    private static final List<String> ADMIN_ACTIONS = Arrays.asList(
            "reload", "stopall"
    );

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            StringUtil.copyPartialMatches(args[0], ROOT_COMMANDS, completions);
            Collections.sort(completions);
            return completions;
        }

        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            switch (sub) {
                case "fight" -> {
                    List<String> tierNames = new ArrayList<>();
                    for (Tier t : Tier.values()) {
                        tierNames.add(t.name().toLowerCase());
                    }
                    StringUtil.copyPartialMatches(args[1], tierNames, completions);
                }
                case "dummy" -> StringUtil.copyPartialMatches(args[1], DUMMY_ACTIONS, completions);
                case "1vx", "multibot" -> StringUtil.copyPartialMatches(args[1], BOT_COUNTS, completions);
                case "ffa" -> StringUtil.copyPartialMatches(args[1], FFA_ACTIONS, completions);
                case "drill" -> StringUtil.copyPartialMatches(args[1], DRILL_TYPES, completions);
                case "kit" -> StringUtil.copyPartialMatches(args[1], KIT_ACTIONS, completions);
                case "admin" -> {
                    if (sender.hasPermission("ucp.admin")) {
                        StringUtil.copyPartialMatches(args[1], ADMIN_ACTIONS, completions);
                    }
                }
            }
            Collections.sort(completions);
            return completions;
        }

        if (args.length == 3) {
            String sub = args[0].toLowerCase();
            if (sub.equals("fight")) {
                StringUtil.copyPartialMatches(args[2], BOT_COUNTS, completions);
            } else if (sub.equals("1vx") || sub.equals("multibot")) {
                List<String> tierNames = new ArrayList<>();
                for (Tier t : Tier.values()) {
                    tierNames.add(t.name().toLowerCase());
                }
                StringUtil.copyPartialMatches(args[2], tierNames, completions);
            }
            Collections.sort(completions);
            return completions;
        }

        return Collections.emptyList();
    }
}
