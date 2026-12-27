package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class ReleaseCollisionTest {
    private final BoundingBox body = new BoundingBox(-.3, 0, -.3, .3, 1.8, .3);

    @Test void catchesAnEnemyCrossedBetweenMovementEndpoints() {
        var enemy = new BoundingBox(-.3, 0, 1.7, .3, 1.8, 2.3);
        assertEquals(1.4, ReleaseCollision.distance(body, new Vector(0, 0, 4), enemy), 1.0E-9);
    }

    @Test void rejectsNearbyEntitiesOutsideTheActualBodySweep() {
        var sideways = new BoundingBox(.7, 0, 1, 1.3, 1.8, 1.6);
        assertEquals(Double.POSITIVE_INFINITY, ReleaseCollision.distance(body, new Vector(0, 0, 4), sideways));
        var above = new BoundingBox(-.3, 2, 1, .3, 3.8, 1.6);
        assertEquals(Double.POSITIVE_INFINITY, ReleaseCollision.distance(body, new Vector(0, 0, 4), above));
    }

    @Test void includesExistingOverlapButDoesNotHitEnemiesBehindTheMovement() {
        assertEquals(0, ReleaseCollision.distance(body, new Vector(), body));
        var behind = new BoundingBox(-.3, 0, -3, .3, 1.8, -2);
        assertEquals(Double.POSITIVE_INFINITY, ReleaseCollision.distance(body, new Vector(0, 0, 4), behind));
    }

    @Test void followsVerticalMotionAndPlayerDimensions() {
        var enemy = new BoundingBox(-.3, 2.5, 1.7, .3, 4.3, 2.3);
        assertTrue(Double.isFinite(ReleaseCollision.distance(body, new Vector(0, 3, 4), enemy)));
        assertEquals(Double.POSITIVE_INFINITY, ReleaseCollision.distance(body, new Vector(0, 0, 4), enemy));
    }
}
