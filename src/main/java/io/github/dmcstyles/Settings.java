package io.github.dmcstyles;

import org.bukkit.configuration.file.FileConfiguration;

record Settings(int guardPrepare, int guardPerfectUntil, int guardRecovery, double guardDamage,
                double dashImpulse, double dashLift, double dashCarry, int dashDuration, int dashCooldown,
                double launcherHeight, double launcherDamage, int launcherCooldown,
                double axeHeight, double axeWidth, double axeVerticalReach, int axeStun, int dualDuration, int dualCooldown,
                boolean emptyHandEnabled, int emptyHandReleaseGrace, int launcherWear, int dualWear, int axeWear,
                ReleaseSettings release, TeleportSettings teleport) {
    static boolean migrate(FileConfiguration c) {
        int version = c.getInt("config-version", 1);
        if (version >= 10) return false;
        if (version < 3) {
            if (version < 2) {
                int previousPerfect = c.getInt("royalguard.perfect-until-ticks", 8);
                migrateDefault(c, "royalguard.prepare-ticks", 4, 1);
                migrateDefault(c, "royalguard.perfect-until-ticks", 8, 4);
                if (c.getInt("royalguard.perfect-until-ticks") < c.getInt("royalguard.prepare-ticks")
                    && previousPerfect >= c.getInt("royalguard.prepare-ticks")) {
                    c.set("royalguard.perfect-until-ticks", previousPerfect);
                }
                migrateDefault(c, "royalguard.recovery-ticks", 4, 1);
                migrateDefault(c, "trickster.duration-ticks", 10, 4);
                migrateDefault(c, "swordmaster.dual-duration-ticks", 40, 4);
            }
            migrateDefault(c, "swordmaster.dual-duration-ticks", 4, 14);
            if (!c.contains("debug", true)) c.set("debug", false);
        }
        if (!c.contains("swordmaster.axe-vertical-reach", true)) c.set("swordmaster.axe-vertical-reach", 3.0);
        if (!c.contains("trickster.impulse-strength", true)) {
            double oldDistance = c.getDouble("trickster.distance", 2.7);
            c.set("trickster.impulse-strength", Math.min(4, Math.max(.05, oldDistance / 3.0)));
        }
        if (!c.contains("trickster.vertical-boost", true)) c.set("trickster.vertical-boost", .22);
        if (!c.contains("trickster.momentum-retention", true)) c.set("trickster.momentum-retention", .5);
        if (!c.contains("swordmaster.launcher-durability-cost", true)) c.set("swordmaster.launcher-durability-cost", 2);
        if (!c.contains("swordmaster.dual-hit-durability-cost", true)) c.set("swordmaster.dual-hit-durability-cost", 2);
        if (!c.contains("swordmaster.axe-durability-cost", true)) c.set("swordmaster.axe-durability-cost", 3);
        c.set("trickster.distance", null);
        String release = "royalguard.release.";
        java.util.Map<String, Number> releaseDefaults = java.util.Map.ofEntries(
            java.util.Map.entry("impulse-strength", .9), java.util.Map.entry("vertical-boost", .22),
            java.util.Map.entry("momentum-retention", .5), java.util.Map.entry("duration-ticks", 10),
            java.util.Map.entry("parry-lock-ticks", 5), java.util.Map.entry("perfect-window-ms", 200),
            java.util.Map.entry("normal-damage", 6), java.util.Map.entry("perfect-damage", 16),
            java.util.Map.entry("full-charge-bonus", 8), java.util.Map.entry("self-damage", 10),
            java.util.Map.entry("armor-durability-cost", 1));
        releaseDefaults.forEach((key, value) -> { if (!c.contains(release + key, true)) c.set(release + key, value); });
        if (!c.contains("trickster.teleport.range", true)) c.set("trickster.teleport.range", 8.0);
        if (!c.contains("trickster.teleport.cooldown-seconds", true)) c.set("trickster.teleport.cooldown-seconds", 5.0);
        if (!c.contains("hud.enabled", true)) c.set("hud.enabled", true);
        if (!c.contains("style-hotkey.enabled", true)) {
            c.set("style-hotkey.enabled", c.getBoolean("style-menu.swap-key-enabled", true));
        }
        c.set("style-menu", null);
        c.set("config-version", 10);
        return true;
    }

    private static void migrateDefault(FileConfiguration c, String key, int oldValue, int next) {
        if (!c.contains(key, true) || c.getInt(key) == oldValue) c.set(key, next);
    }

    static Settings load(FileConfiguration c) {
        Settings s = new Settings(c.getInt("royalguard.prepare-ticks"), c.getInt("royalguard.perfect-until-ticks"),
            c.getInt("royalguard.recovery-ticks"), c.getDouble("royalguard.damage-multiplier"),
            c.getDouble("trickster.impulse-strength", .9), c.getDouble("trickster.vertical-boost", .22),
            c.getDouble("trickster.momentum-retention", .5), c.getInt("trickster.duration-ticks"), c.getInt("trickster.cooldown-after-ticks"),
            c.getDouble("swordmaster.launcher-height"), c.getDouble("swordmaster.launcher-damage-multiplier"),
            c.getInt("swordmaster.launcher-cooldown-ticks"), c.getDouble("swordmaster.axe-height"),
            c.getDouble("swordmaster.axe-area-width"), c.getDouble("swordmaster.axe-vertical-reach", 3.0), c.getInt("swordmaster.axe-stun-ticks"),
            c.getInt("swordmaster.dual-duration-ticks"), c.getInt("swordmaster.dual-cooldown-after-ticks"),
            c.getBoolean("empty-hand.enabled", true), c.getInt("empty-hand.release-grace-ticks", 5),
            c.getInt("swordmaster.launcher-durability-cost", 2), c.getInt("swordmaster.dual-hit-durability-cost", 2),
            c.getInt("swordmaster.axe-durability-cost", 3), ReleaseSettings.load(c), TeleportSettings.load(c));
        if (s.guardPrepare < 1 || s.guardPerfectUntil < s.guardPrepare || s.guardRecovery < 1
            || !unit(s.guardDamage) || !positive(s.dashImpulse, 4) || !unit(s.dashLift) || !unit(s.dashCarry)
            || s.dashDuration < 1 || s.dashDuration > 200
            || s.dashCooldown < 0 || !positive(s.launcherHeight, 16) || !unit(s.launcherDamage)
            || s.launcherCooldown < 0 || !positive(s.axeHeight, 16) || !positive(s.axeWidth, 16) || !positive(s.axeVerticalReach, 16)
            || s.axeStun < 1 || s.dualDuration < 2 || s.dualCooldown < 0 || s.emptyHandReleaseGrace < 5 || s.emptyHandReleaseGrace > 20
            || s.launcherWear < 0 || s.launcherWear > 100 || s.dualWear < 0 || s.dualWear > 100 || s.axeWear < 0 || s.axeWear > 100) {
            throw new IllegalArgumentException("Invalid DMCStyles timings, distances or damage multipliers in config.yml");
        }
        return s;
    }
    private static boolean positive(double v, double max) { return Double.isFinite(v) && v > 0 && v <= max; }
    private static boolean unit(double v) { return Double.isFinite(v) && v >= 0 && v <= 1; }
}
