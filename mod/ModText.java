package com.ultimatecpvp.mod;

/**
 * Pure zero-Bukkit MiniMessage -> legacy {@code §} formatting converter for Fabric, NeoForge, and Forge.
 * Guarantees zero references to {@code org.bukkit.*} or {@code net.kyori.adventure.*} inside mod JARs.
 */
public final class ModText {
    private ModText() {}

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

        s = s.replaceAll("<gradient:#ffd700:[^>]+>", "§6")
                .replaceAll("<gradient:#00b4db:[^>]+>", "§b")
                .replaceAll("<gradient:#00ff87:[^>]+>", "§a")
                .replaceAll("<gradient:#ff4500:[^>]+>", "§6")
                .replaceAll("<gradient:[^>]+>", "§6");

        s = s.replaceAll("</(black|dark_blue|dark_green|dark_aqua|dark_red|dark_purple|gold|gray|grey|dark_gray|dark_grey|blue|green|aqua|red|light_purple|yellow|white|bold|b|italic|i|underlined|u|strikethrough|obfuscated|gradient|color|click|hover)>", "");
        s = s.replaceAll("<(click|hover|color):[^>]+>", "");
        return s;
    }
}
