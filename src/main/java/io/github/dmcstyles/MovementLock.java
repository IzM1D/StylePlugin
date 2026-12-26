package io.github.dmcstyles;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/** Stops client-side ground input without position corrections or the speed-attribute FOV zoom. */
final class MovementLock {
    private final NamespacedKey modifierKey;
    private final NamespacedKey walkSpeedKey;

    MovementLock(DmcStylesPlugin plugin) {
        modifierKey = new NamespacedKey(plugin, "movement_lock");
        walkSpeedKey = new NamespacedKey(plugin, "original_walk_speed");
    }

    void update(Player player, boolean locked) {
        var data = player.getPersistentDataContainer();
        if (locked) {
            // Persist recovery data so a reconnect/restart can also recover an interrupted lock.
            if (!data.has(walkSpeedKey, PersistentDataType.FLOAT) || player.getWalkSpeed() != 0) {
                data.set(walkSpeedKey, PersistentDataType.FLOAT, player.getWalkSpeed());
            }
            if (player.getWalkSpeed() != 0) setWalkSpeedPreservingBase(player, 0);
        } else {
            Float original = data.get(walkSpeedKey, PersistentDataType.FLOAT);
            // A nonzero value was set by someone else after our last update: keep that newer value.
            if (original != null && player.getWalkSpeed() == 0) setWalkSpeedPreservingBase(player, original);
            data.remove(walkSpeedKey);
        }
        updateModifier(player.getAttribute(Attribute.MOVEMENT_SPEED), locked);
        updateModifier(player.getAttribute(Attribute.JUMP_STRENGTH), locked);
    }

    private void updateModifier(AttributeInstance attribute, boolean locked) {
        if (attribute == null) return;
        AttributeModifier existing = attribute.getModifier(modifierKey);
        if (locked && existing == null) {
            // The final multiplier also zeros additive bonuses without removing their modifiers.
            attribute.addTransientModifier(new AttributeModifier(modifierKey, -1,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        } else if (!locked && existing != null) attribute.removeModifier(existing);
    }

    private void setWalkSpeedPreservingBase(Player player, float value) {
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        double base = speed == null ? 0 : speed.getBaseValue();
        player.setWalkSpeed(value); // Sends abilities.walkingSpeed; zero skips the client's speed FOV factor.
        // CraftPlayer also overwrites the attribute base. Preserve independent/external base changes.
        if (speed != null) speed.setBaseValue(base);
    }
}
