package io.github.dmcstyles;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/** A short, player-local transition. Only an actual change between active styles starts it. */
final class StyleHudTransition {
    static final int POP_TICKS = 10;
    static final int FADE_TICKS = 6;
    private Style previous = Style.OFF;
    private Style selected = Style.OFF;
    private int previousCharge;
    private int previousFrame;
    private long startedAt = -1;

    void switchStyle(Style from, Style to, int charge, long tick) {
        if (from == to) return;
        if (from == Style.OFF || to == Style.OFF) {
            clear();
            return;
        }
        // A rapid second switch fades the most recent letter at its current size.
        previousFrame = startedAt >= 0 && selected == from ? frame(tick) : POP_TICKS;
        previous = from;
        previousCharge = Math.clamp(charge, 0, 4);
        selected = to;
        startedAt = tick;
    }

    Component render(Style style, int charge, long tick) {
        if (startedAt < 0 || selected != style) return StyleHud.render(style, charge);
        int frame = frame(tick);
        if (frame >= POP_TICKS) {
            clear();
            return StyleHud.render(style, charge);
        }
        Component layers = Component.empty();
        if (frame < FADE_TICKS) {
            // Reserved color protocol, decoded by text.vsh: B=16+sourceFrame*8+fadeFrame.
            int code = 16 + previousFrame * 8 + frame;
            layers = layers.append(StyleHud.render(previous, previousCharge).color(marker(code)));
        }
        return layers.append(StyleHud.renderIncoming(style, charge, frame).color(marker(frame)));
    }

    void clear() {
        startedAt = -1;
        previous = selected = Style.OFF;
    }

    private int frame(long tick) { return (int) Math.clamp(tick - startedAt, 0, POP_TICKS); }

    private static TextColor marker(int code) { return TextColor.color(253, 254, code); }
}
