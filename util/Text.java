package com.ultimatecpvp.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

public final class Text {
    private static final class MiniMessageHolder {
        private static final MiniMessage INSTANCE = MiniMessage.miniMessage();
    }

    private Text() {}

    public static Component render(String message) {
        if (message == null || message.isEmpty()) {
            return Component.empty().decoration(TextDecoration.ITALIC, false);
        }
        // Strict MiniMessage parsing; disable default italics for Minecraft items
        return MiniMessageHolder.INSTANCE.deserialize(message).decoration(TextDecoration.ITALIC, false);
    }

    public static Component renderWithItalics(String message, boolean italic) {
        if (message == null || message.isEmpty()) {
            return Component.empty().decoration(TextDecoration.ITALIC, italic);
        }
        return MiniMessageHolder.INSTANCE.deserialize(message).decoration(TextDecoration.ITALIC, italic);
    }

    public static List<Component> renderList(List<String> lines) {
        List<Component> list = new ArrayList<>(lines.size());
        for (String line : lines) {
            list.add(render(line));
        }
        return list;
    }

    public static void send(CommandSender sender, String message) {
        if (message != null && !message.isEmpty()) {
            sender.sendMessage(render(message));
        }
    }

    /**
     * Converts MiniMessage tags (such as {@code <light_purple><bold>...</bold></light_purple>} or gradients)
     * into legacy {@code §} formatting codes for pure Mojang / Modded Component rendering.
     */
    public static String toLegacy(String input) {
        if (input == null || input.isEmpty()) return "";
        if (input.indexOf('<') < 0) return input;

        String s = input
                .replace("<black>", "§0")
                .replace("<dark_blue>", "§1")
                .replace("<dark_green>", "§2")
                .replace("<dark_aqua>", "§3")
                .replace("<dark_red>", "§4")
                .replace("<dark_purple>", "§5")
                .replace("<gold>", "§6")
                .replace("<gray>", "§7")
                .replace("<grey>", "§7")
                .replace("<dark_gray>", "§8")
                .replace("<dark_grey>", "§8")
                .replace("<blue>", "§9")
                .replace("<green>", "§a")
                .replace("<aqua>", "§b")
                .replace("<red>", "§c")
                .replace("<light_purple>", "§d")
                .replace("<yellow>", "§e")
                .replace("<white>", "§f")
                .replace("<bold>", "§l")
                .replace("<b>", "§l")
                .replace("<italic>", "§o")
                .replace("<i>", "§o")
                .replace("<underlined>", "§n")
                .replace("<u>", "§n")
                .replace("<strikethrough>", "§m")
                .replace("<obfuscated>", "§k")
                .replace("<reset>", "§r");

        // Map known gradients to clean legacy colors
        s = s.replaceAll("<gradient:#ffd700:[^>]+>", "§6")
                .replaceAll("<gradient:#00b4db:[^>]+>", "§b")
                .replaceAll("<gradient:#00ff87:[^>]+>", "§a")
                .replaceAll("<gradient:#ff4500:[^>]+>", "§6")
                .replaceAll("<gradient:[^>]+>", "§6");

        // Strip closing tags and click/hover wrappers cleanly
        s = s.replaceAll("</(black|dark_blue|dark_green|dark_aqua|dark_red|dark_purple|gold|gray|grey|dark_gray|dark_grey|blue|green|aqua|red|light_purple|yellow|white|bold|b|italic|i|underlined|u|strikethrough|obfuscated|gradient|color|click|hover)>", "");
        s = s.replaceAll("<(click|hover|color):[^>]+>", "");
        return s;
    }
}
