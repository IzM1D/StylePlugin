package io.github.dmcstyles;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Zero-advance HUD glyph; the companion resource pack anchors it to the top right. */
final class StyleHud {
    // These exact RGB values also identify HUD vertices in resource-pack's text.vsh.
    static final TextColor SWORDMASTER = TextColor.color(254, 221, 72);
    static final TextColor TRICKSTER = TextColor.color(238, 65, 66);
    static final TextColor ROYALGUARD = TextColor.color(76, 230, 119);

    private StyleHud() {}

    static Component render(Style style, int charge) {
        return switch (style) {
            case OFF -> Component.empty();
            case SWORDMASTER -> glyph("S", "swordmaster", SWORDMASTER);
            case TRICKSTER -> glyph("T", "trickster", TRICKSTER);
            case ROYALGUARD -> glyph("R", "royalguard_" + Math.clamp(charge, 0, 4), ROYALGUARD);
        };
    }

    static Component renderIncoming(Style style, int charge, int frame) {
        Component letter = render(style, charge);
        if (style == Style.OFF || frame < 1 || frame > 5) return letter;
        // The burst is composited behind the letter, so it keeps the same zero advance
        // and cannot leave a separate glowing layer behind after an interrupted switch.
        return letter.font(Key.key("dmcstyles", letter.font().value() + "_hit_" + frame));
    }

    private static Component glyph(String letter, String font, TextColor color) {
        // The pack maps the trailing space to -65 px, cancelling the bitmap's advance.
        // Without the pack these remain ordinary readable S/T/R rather than missing glyphs.
        return Component.text(letter + " ", color)
            .font(Key.key("dmcstyles", font))
            .shadowColor(ShadowColor.none())
            .decoration(TextDecoration.BOLD, false)
            .decoration(TextDecoration.ITALIC, false);
    }
}
