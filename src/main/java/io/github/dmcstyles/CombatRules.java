package io.github.dmcstyles;

/** Pure rules shared by runtime and boundary/physics tests. */
final class CombatRules {
    private CombatRules() {}

    static double guardMultiplier(int age, boolean held, int prepare, int perfectUntil, double normal) {
        if (!held || age < prepare) return 1.0;
        return age <= perfectUntil ? 0.0 : normal;
    }

    static boolean dashInvulnerable(long now, long start, int duration) {
        return now >= start && now < start + duration;
    }

    static long dashReadyAt(long start, int duration, int cooldown) {
        return start + duration + cooldown;
    }

    static int[] comboOffsets(int duration) {
        return new int[]{0, duration / 2, duration};
    }

    static org.bukkit.util.BoundingBox slamArea(org.bukkit.Location center, double width, double verticalReach) {
        // Inclusive boundary: feet exactly three blocks above the landing point must still count.
        return org.bukkit.util.BoundingBox.of(center, width / 2.0, verticalReach, width / 2.0).expand(1.0E-6);
    }

    static double apex(double initialVelocity, double gravity, double drag) {
        double y = 0;
        for (int i = 0; i < 1000 && initialVelocity > 0; i++) {
            y += initialVelocity;
            initialVelocity = (initialVelocity - gravity) * drag;
        }
        return y;
    }

    static double launchVelocity(double height, double gravity, double drag) {
        double low = 0, high = 4;
        for (int i = 0; i < 64; i++) {
            double middle = (low + high) / 2;
            if (apex(middle, gravity, drag) < height) low = middle;
            else high = middle;
        }
        return (low + high) / 2;
    }
}
