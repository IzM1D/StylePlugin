package io.github.dmcstyles;

import java.util.Locale;

enum Style {
    OFF("Off"), ROYALGUARD("Royalguard"), TRICKSTER("Trickster"), SWORDMASTER("Swordmaster");
    final String title;
    Style(String title) { this.title = title; }
    static Style parse(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "royalguard", "rg" -> ROYALGUARD;
            case "trickster", "tr" -> TRICKSTER;
            case "swordmaster", "sm" -> SWORDMASTER;
            case "off", "none" -> OFF;
            default -> null;
        };
    }
}
