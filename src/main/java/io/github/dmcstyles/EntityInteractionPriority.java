package io.github.dmcstyles;

import java.util.function.Predicate;
import org.bukkit.FluidCollisionMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowman;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.WaterMob;

/** Preserve native mounting, trading, animal and utility-entity interactions before combat input. */
final class EntityInteractionPriority {
    private EntityInteractionPriority() {}

    static boolean functional(Entity entity) {
        return entity instanceof Animals || entity instanceof AbstractVillager || entity instanceof Vehicle
            || entity instanceof WaterMob || entity instanceof Allay || entity instanceof IronGolem
            || entity instanceof Snowman || entity instanceof ArmorStand || entity instanceof Interaction;
    }

    static boolean aimedAt(Player player, Predicate<Entity> ignored) {
        var attribute = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        double reach = Math.max(0, attribute == null ? 3 : attribute.getValue());
        var eye = player.getEyeLocation();
        var direction = eye.getDirection();
        // Trace the nearest visible entity, rather than looking through a combat target for
        // a functional mob behind it. Private empty-hand sensors are input helpers only.
        var hit = player.getWorld().rayTraceEntities(eye, direction, reach, 0,
            entity -> entity != player && !ignored.test(entity) && entity.isValid()
                && !entity.isDead() && player.canSee(entity));
        if (hit == null || !functional(hit.getHitEntity())) return false;
        var block = player.getWorld().rayTraceBlocks(eye, direction, reach, FluidCollisionMode.NEVER, false);
        return block == null || block.getHitPosition().distanceSquared(eye.toVector())
            >= hit.getHitPosition().distanceSquared(eye.toVector());
    }
}
