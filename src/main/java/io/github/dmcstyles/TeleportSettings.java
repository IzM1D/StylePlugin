package io.github.dmcstyles;

import org.bukkit.configuration.file.FileConfiguration;

record TeleportSettings(double range, long cooldownMillis) {
    static TeleportSettings load(FileConfiguration config) {
        double range = config.getDouble("trickster.teleport.range", 8);
        double seconds = config.getDouble("trickster.teleport.cooldown-seconds", 5);
        if (!Double.isFinite(range) || range < 1 || range > 32
            || !Double.isFinite(seconds) || seconds < .05 || seconds > 300) {
            throw new IllegalArgumentException("Invalid Trickster teleport settings in config.yml");
        }
        return new TeleportSettings(range, Math.round(seconds * 1000));
    }
}
