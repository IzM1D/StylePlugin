package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class SettingsTest {
    private YamlConfiguration defaults() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(Objects.requireNonNull(
            getClass().getResourceAsStream("/config.yml")), StandardCharsets.UTF_8));
    }

    @Test void bundledConfigurationHasRequestedTimings() {
        Settings s = Settings.load(defaults());
        assertEquals(1, s.guardPrepare());
        assertEquals(4, s.guardPerfectUntil());
        assertEquals(1, s.guardRecovery());
        assertEquals(.9, s.dashImpulse());
        assertEquals(.22, s.dashLift());
        assertEquals(.5, s.dashCarry());
        assertEquals(4, s.dashDuration());
        assertEquals(10, s.dashCooldown());
        assertEquals(30, s.axeStun());
        assertEquals(30, s.dualCooldown());
        assertEquals(14, s.dualDuration());
        assertEquals(5, s.emptyHandReleaseGrace());
        assertEquals(3, s.axeVerticalReach());
    }

    @Test void invalidConfigurationIsRejectedInsteadOfMakingAnUnboundedDash() {
        var c = defaults();
        c.set("trickster.duration-ticks", 0);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(c));
        c.set("trickster.duration-ticks", 10);
        c.set("royalguard.perfect-until-ticks", 0);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(c));
    }

    @Test void previousDefaultConfigIsMigratedButCustomValuesAreKept() {
        var old = defaults();
        old.set("config-version", null);
        old.set("royalguard.prepare-ticks", 4);
        old.set("royalguard.perfect-until-ticks", 8);
        old.set("royalguard.recovery-ticks", 4);
        old.set("trickster.duration-ticks", 10);
        old.set("swordmaster.dual-duration-ticks", 40);
        old.set("trickster.distance", 3.2);
        old.set("trickster.impulse-strength", null);
        assertTrue(Settings.migrate(old));
        Settings migrated = Settings.load(old);
        assertEquals(1, migrated.guardPrepare());
        assertEquals(4, migrated.guardPerfectUntil());
        assertEquals(1, migrated.guardRecovery());
        assertEquals(4, migrated.dashDuration());
        assertEquals(14, migrated.dualDuration());
        assertEquals(3.2 / 3, migrated.dashImpulse());
        assertFalse(Settings.migrate(old));
    }

    @Test void migratingCustomSlowGuardKeepsAValidPerfectWindow() {
        var old = defaults();
        old.set("config-version", 1);
        old.set("royalguard.prepare-ticks", 6);
        old.set("royalguard.perfect-until-ticks", 8);
        Settings.migrate(old);
        Settings migrated = Settings.load(old);
        assertEquals(6, migrated.guardPrepare());
        assertEquals(8, migrated.guardPerfectUntil());
    }

    @Test void previousFastComboMigratesToFourteenTicksAndDebugDefaultsOff() {
        var c = defaults();
        c.set("config-version", 2);
        c.set("swordmaster.dual-duration-ticks", 4);
        c.set("debug", null);
        assertTrue(Settings.migrate(c));
        assertEquals(14, Settings.load(c).dualDuration());
        assertFalse(c.getBoolean("debug"));
        assertEquals(10, c.getInt("config-version"));
        assertFalse(Settings.migrate(c));
    }

    @Test void previousConfigGetsVerticalReachWithoutChangingExistingTimings() {
        var c = defaults();
        c.set("config-version", 3);
        c.set("swordmaster.axe-vertical-reach", null);
        c.set("swordmaster.dual-duration-ticks", 4);
        assertTrue(Settings.migrate(c));
        assertEquals(3, Settings.load(c).axeVerticalReach());
        assertEquals(4, Settings.load(c).dualDuration());
        c.set("swordmaster.axe-vertical-reach", -1);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(c));
    }

    @Test void previousConfigGetsImpulseAndWearSettingsWithoutChangingProtectionDuration() {
        var c = defaults();
        c.set("config-version", 4);
        c.set("trickster.impulse-strength", null);
        c.set("trickster.vertical-boost", null);
        c.set("trickster.distance", 2.7);
        c.set("swordmaster.launcher-durability-cost", null);
        Settings.migrate(c);
        Settings migrated = Settings.load(c);
        assertEquals(.9, migrated.dashImpulse(), 1.0E-9);
        assertEquals(.22, migrated.dashLift());
        assertEquals(4, migrated.dashDuration());
        assertEquals(2, migrated.launcherWear());
        assertEquals(2, migrated.dualWear());
        assertEquals(3, migrated.axeWear());
        assertFalse(c.contains("trickster.distance", true));
        c.set("swordmaster.dual-hit-durability-cost", -1);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(c));
        c.set("swordmaster.dual-hit-durability-cost", 2);
        c.set("trickster.momentum-retention", 1.1);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(c));
    }

    @Test void releaseDefaultsConvertHeartsToDamagePointsAndScaleEveryQuarterCharge() {
        var release = Settings.load(defaults()).release();
        assertEquals(5, release.parryLock());
        assertEquals(200, release.perfectWindowMillis());
        assertEquals(10, release.selfDamage());
        assertEquals(1, release.armorCost());
        for (int charge = 0; charge <= 4; charge++) {
            assertEquals(6 + charge * 2, release.damage(false, charge));
            assertEquals(16 + charge * 2, release.damage(true, charge));
        }
    }

    @Test void releaseMigrationPreservesCustomSettingsAndRejectsInvalidValues() {
        var config = defaults();
        config.set("config-version", 5);
        config.set("royalguard.release", null);
        config.set("royalguard.release.normal-damage", 9.0);
        assertTrue(Settings.migrate(config));
        var result = Settings.load(config);
        assertEquals(9, result.release().normalDamage());
        assertEquals(200, result.release().perfectWindowMillis());
        assertEquals(14, result.dualDuration());
        assertFalse(Settings.migrate(config));
        config.set("royalguard.release.duration-ticks", 0);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(config));
    }

    @Test void teleportDefaultsAreEightBlocksAndFiveRealSeconds() {
        var teleport = Settings.load(defaults()).teleport();
        assertEquals(8, teleport.range());
        assertEquals(5000, teleport.cooldownMillis());
        var config = defaults();
        config.set("config-version", 6);
        config.set("trickster.teleport", null);
        config.set("trickster.teleport.range", 6.5);
        assertTrue(Settings.migrate(config));
        assertEquals(6.5, Settings.load(config).teleport().range());
        assertEquals(5000, Settings.load(config).teleport().cooldownMillis());
        assertEquals(10, config.getInt("config-version"));
        assertFalse(Settings.migrate(config));
    }

    @Test void teleportSettingsRejectInvalidRangeAndCooldown() {
        var config = defaults();
        config.set("trickster.teleport.range", Double.NaN);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(config));
        config.set("trickster.teleport.range", 8);
        config.set("trickster.teleport.cooldown-seconds", 0);
        assertThrows(IllegalArgumentException.class, () -> Settings.load(config));
    }

    @Test void hudMigrationAddsEnabledSettingAndPreservesAnExplicitOptOut() {
        var config = defaults();
        config.set("config-version", 7);
        config.set("hud", null);
        config.set("royalguard.release.normal-damage", 9);
        assertTrue(Settings.migrate(config));
        assertTrue(config.getBoolean("hud.enabled"));
        assertEquals(9, Settings.load(config).release().normalDamage());
        config.set("config-version", 7);
        config.set("hud.enabled", false);
        assertTrue(Settings.migrate(config));
        assertFalse(config.getBoolean("hud.enabled"));
        assertFalse(Settings.migrate(config));
    }

    @Test void hotkeyMigrationAddsCycleAndKeepsAnExplicitOptOut() {
        var config = defaults();
        config.set("config-version", 8);
        config.set("style-hotkey", null);
        assertTrue(Settings.migrate(config));
        assertTrue(config.getBoolean("style-hotkey.enabled"));
        config.set("config-version", 9);
        config.set("style-hotkey", null);
        config.set("style-menu.swap-key-enabled", false);
        assertTrue(Settings.migrate(config));
        assertFalse(config.getBoolean("style-hotkey.enabled"));
        assertFalse(config.contains("style-menu", true));
        config.set("config-version", 9);
        config.set("style-hotkey.enabled", false);
        config.set("style-menu.swap-key-enabled", true);
        assertTrue(Settings.migrate(config));
        assertFalse(config.getBoolean("style-hotkey.enabled"));
        assertFalse(Settings.migrate(config));
    }
}
