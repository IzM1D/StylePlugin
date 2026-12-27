package io.github.dmcstyles;

import java.util.function.Predicate;
import org.bukkit.FluidCollisionMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Allay;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sittable;
import org.bukkit.entity.Steerable;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;

/** Reserve native mounting, trading, owned-pet and utility interactions, not entire mob families. */
final class EntityInteractionPriority {
    private EntityInteractionPriority() {}

    static boolean functional(Player player, Entity entity) {
        // Pigs/striders implement Vehicle even without a saddle, when an empty hand or
        // combat weapon cannot mount them. Other living vehicles include horses/camels.
        if (entity instanceof Steerable mount) return mount.hasSaddle() && mount.isAdult();
        if (entity instanceof Vehicle || entity instanceof AbstractVillager || entity instanceof Allay
            || entity instanceof ArmorStand || entity instanceof Interaction) return true;
        if (entity instanceof Tameable pet && entity instanceof Sittable && pet.isTamed()
            && player.getUniqueId().equals(pet.getOwnerUniqueId())) return true;
        // Releasing a lead owned by this player is also a native empty-hand action.
        return entity instanceof LivingEntity living && living.isLeashed() && living.getLeashHolder() == player;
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
        if (hit == null || !functional(player, hit.getHitEntity())) return false;
        var block = player.getWorld().rayTraceBlocks(eye, direction, reach, FluidCollisionMode.NEVER, false);
        return block == null || block.getHitPosition().distanceSquared(eye.toVector())
            >= hit.getHitPosition().distanceSquared(eye.toVector());
    }
}
