package io.github.dmcstyles;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** Debug-only view of the real ability timer; it never changes ability availability. */
final class CooldownDisplay {
    private static final int SEGMENTS = 20;
    private String name;
    private String phase;
    private long start;
    private long readyAt;

    void waiting(String name, String phase) {
        this.name = name;
        this.phase = phase;
    }

    void start(String name, long now, long readyAt) {
        this.name = name;
        this.phase = null;
        this.start = now;
        this.readyAt = Math.max(now, readyAt);
    }

    long messageUntil(long now) {
        // Do not leave a stale "recovering" notification next to the green ready indicator.
        return name != null && phase == null && now < readyAt ? Math.min(now + 20, readyAt) : now + 20;
    }

    Component render(long now) {
        if (name == null) return null;
        if (phase != null) return Component.text(name + " · " + phase, NamedTextColor.YELLOW);
        if (now >= readyAt + 20) return null;
        long remaining = Math.max(0, readyAt - now);
        int filled = remaining == 0 ? SEGMENTS
            : (int) (SEGMENTS * Math.max(0, now - start) / Math.max(1, readyAt - start));
        return Component.text(name + " [", NamedTextColor.GRAY)
            .append(Component.text("▰".repeat(filled), remaining == 0 ? NamedTextColor.GREEN : NamedTextColor.AQUA))
            .append(Component.text("▱".repeat(SEGMENTS - filled), NamedTextColor.DARK_GRAY))
            .append(Component.text("] ", NamedTextColor.GRAY))
            .append(Component.text(remaining == 0 ? "ГОТОВО" : String.format(Locale.ROOT, "%.1f с", remaining / 20.0),
                remaining == 0 ? NamedTextColor.GREEN : NamedTextColor.WHITE));
    }
}
