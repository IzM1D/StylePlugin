package io.github.dmcstyles;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;

final class ReleaseRun {
    final long endsAt;
    final boolean perfect;
    final int charge;
    final double damage;
    Location previous;
    BoundingBox body;
    boolean resolvingImpact;

    ReleaseRun(long endsAt, boolean perfect, int charge, double damage, Location previous, BoundingBox body) {
        this.endsAt = endsAt;
        this.perfect = perfect;
        this.charge = charge;
        this.damage = damage;
        this.previous = previous;
        this.body = body;
    }
}
