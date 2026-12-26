package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class CombatRulesTest {
    @Test void guardHasStartupThenPerfectWindowThenHalfDamage() {
        assertEquals(1, CombatRules.guardMultiplier(0, true, 1, 4, .5));
        for (int tick = 1; tick <= 4; tick++) assertEquals(0, CombatRules.guardMultiplier(tick, true, 1, 4, .5));
        assertEquals(.5, CombatRules.guardMultiplier(5, true, 1, 4, .5));
        assertEquals(.5, CombatRules.guardMultiplier(500, true, 1, 4, .5));
        assertEquals(1, CombatRules.guardMultiplier(2, false, 1, 4, .5));
    }

    @Test void dashHasFourTickProtectionAndHalfSecondGap() {
        for (long tick = 100; tick < 104; tick++) assertTrue(CombatRules.dashInvulnerable(tick, 100, 4));
        assertFalse(CombatRules.dashInvulnerable(99, 100, 4));
        assertFalse(CombatRules.dashInvulnerable(104, 100, 4));
        assertEquals(114, CombatRules.dashReadyAt(100, 4, 10));
    }

    @Test void launchReachesFiveAndThreeBlocksInStandardAir() {
        for (double height : new double[]{3, 5}) {
            double velocity = CombatRules.launchVelocity(height, .08, .98);
            assertTrue(velocity > 0 && velocity < 2);
            assertEquals(height, CombatRules.apex(velocity, .08, .98), 1.0E-9);
        }
    }

    @Test void slamUsesThreeByThreeFootprintWithThreeBlockVerticalReachAndHitboxOverlap() {
        var area = CombatRules.slamArea(new org.bukkit.Location(null, 0, 65, 0), 3, 3);
        assertTrue(area.overlaps(new org.bukkit.util.BoundingBox(1.4, 68, -.3, 2, 69.8, .3)));
        assertTrue(area.overlaps(new org.bukkit.util.BoundingBox(-.3, 60.2, -.3, .3, 62, .3)));
        assertFalse(area.overlaps(new org.bukkit.util.BoundingBox(1.51, 65, -.3, 2.11, 66.8, .3)));
        assertFalse(area.overlaps(new org.bukkit.util.BoundingBox(-.3, 68.01, -.3, .3, 69.81, .3)));
        assertFalse(area.overlaps(new org.bukkit.util.BoundingBox(-.3, 60, -.3, .3, 61.99, .3)));
    }

    @Test void dualComboHasSevenTickIntervals() { assertArrayEquals(new int[]{0, 7, 14}, CombatRules.comboOffsets(14)); }
}
