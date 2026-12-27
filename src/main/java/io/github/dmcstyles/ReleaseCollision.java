package io.github.dmcstyles;

import org.bukkit.World;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** Sweeps the player's body through a movement segment, rather than testing only its endpoint. */
final class ReleaseCollision {
    private ReleaseCollision() {}

    static double distance(BoundingBox body, Vector motion, BoundingBox target) {
        if (body.overlaps(target)) return 0;
        double length = motion.length();
        if (length < 1.0E-9) return Double.POSITIVE_INFINITY;
        BoundingBox expanded = target.clone().expand(body.getWidthX() / 2, body.getHeight() / 2, body.getWidthZ() / 2);
        var result = expanded.rayTrace(body.getCenter(), motion.clone().multiply(1 / length), length);
        return result == null ? Double.POSITIVE_INFINITY : result.getHitPosition().distance(body.getCenter());
    }

    static double wallDistance(World world, BoundingBox body, Vector motion) {
        // Check the volume, including shoulder/feet collisions; an eye ray alone can hit through
        // low walls. Slightly shrink the body to avoid counting the floor as an obstruction.
        BoundingBox inner = body.clone().expand(-.001);
        double length = motion.length();
        if (world.hasCollisionsIn(inner)) return 0;
        int steps = Math.max(1, (int) Math.ceil(length / .1));
        for (int step = 1; step <= steps; step++) {
            if (world.hasCollisionsIn(inner.clone().shift(motion.clone().multiply((double) step / steps)))) {
                return length * (step - 1) / steps;
            }
        }
        return Double.POSITIVE_INFINITY;
    }
}
