package io.github.dmcstyles;

import org.bukkit.configuration.file.FileConfiguration;

/** Damage values are health points (2 points = 1 heart). */
record ReleaseSettings(double impulse, double lift, double carry, int duration, int parryLock,
                       int perfectWindowMillis, double normalDamage, double perfectDamage,
                       double chargeBonus, double selfDamage, int armorCost) {
    static ReleaseSettings load(FileConfiguration config) {
        String path = "royalguard.release.";
        var result = new ReleaseSettings(config.getDouble(path + "impulse-strength", .9),
            config.getDouble(path + "vertical-boost", .22), config.getDouble(path + "momentum-retention", .5),
            config.getInt(path + "duration-ticks", 10), config.getInt(path + "parry-lock-ticks", 5),
            config.getInt(path + "perfect-window-ms", 200), config.getDouble(path + "normal-damage", 6),
            config.getDouble(path + "perfect-damage", 16), config.getDouble(path + "full-charge-bonus", 8),
            config.getDouble(path + "self-damage", 10), config.getInt(path + "armor-durability-cost", 1));
        if (!finiteBetween(result.impulse, .01, 4) || !finiteBetween(result.lift, 0, 1)
            || !finiteBetween(result.carry, 0, 1) || result.duration < 1 || result.duration > 100
            || result.parryLock < 0 || result.parryLock > 200 || result.perfectWindowMillis < 1
            || result.perfectWindowMillis > 5000 || !finiteBetween(result.normalDamage, 0, 100)
            || !finiteBetween(result.perfectDamage, 0, 100) || !finiteBetween(result.chargeBonus, 0, 100)
            || !finiteBetween(result.selfDamage, 0, 100) || result.armorCost < 0 || result.armorCost > 100) {
            throw new IllegalArgumentException("Invalid Royalguard Release settings in config.yml");
        }
        return result;
    }

    private static boolean finiteBetween(double value, double min, double max) {
        return Double.isFinite(value) && value >= min && value <= max;
    }

    double damage(boolean perfect, int charge) {
        return (perfect ? perfectDamage : normalDamage) + chargeBonus * Math.clamp(charge, 0, 4) / 4.0;
    }
}
