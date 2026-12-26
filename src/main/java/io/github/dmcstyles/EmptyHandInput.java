package io.github.dmcstyles;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/** Experimental vanilla-client RMB sensor. Exists only for an empty hand looking at empty space. */
final class EmptyHandInput implements AutoCloseable {
    private final DmcStylesPlugin plugin;
    private final NamespacedKey key;
    private final Map<UUID, Interaction> sensors = new HashMap<>();

    EmptyHandInput(DmcStylesPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "empty_hand_sensor");
    }

    boolean isSensor(Entity entity) {
        return entity instanceof Interaction && entity.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    boolean owns(Player p, Entity entity) {
        return isSensor(entity) && p.getUniqueId().toString().equals(entity.getPersistentDataContainer().get(key, PersistentDataType.STRING));
    }

    void update(Player p, boolean enabled) {
        if (!enabled || !clearAim(p)) { remove(p); return; }
        Location at = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(.6)).subtract(0, .75, 0);
        Interaction sensor = sensors.get(p.getUniqueId());
        if (sensor == null || !sensor.isValid() || !sensor.getWorld().equals(p.getWorld())) {
            remove(p);
            sensor = p.getWorld().spawn(at, Interaction.class, entity -> {
                entity.setVisibleByDefault(false);
                entity.setPersistent(false);
                entity.setGravity(false);
                entity.setSilent(true);
                entity.setInvulnerable(true);
                entity.setInteractionWidth(1.5f);
                entity.setInteractionHeight(1.5f);
                entity.setResponsive(false);
                entity.getPersistentDataContainer().set(key, PersistentDataType.STRING, p.getUniqueId().toString());
            });
            sensors.put(p.getUniqueId(), sensor);
            p.showEntity(plugin, sensor);
        } else sensor.teleport(at);
    }

    private boolean clearAim(Player p) {
        Location eye = p.getEyeLocation();
        var direction = eye.getDirection();
        var blockReach = p.getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        double blocks = blockReach == null ? 4.5 : blockReach.getValue();
        if (p.getWorld().rayTraceBlocks(eye, direction, Math.min(16, blocks), FluidCollisionMode.NEVER, true) != null) return false;
        var entityReach = p.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        double entities = entityReach == null ? 3 : entityReach.getValue();
        return p.getWorld().rayTraceEntities(eye, direction, Math.min(16, entities), .05,
            entity -> entity != p && !isSensor(entity) && entity.isValid() && p.canSee(entity)) == null;
    }

    void remove(Player p) {
        Interaction sensor = sensors.remove(p.getUniqueId());
        if (sensor != null) sensor.remove();
    }

    @Override public void close() {
        for (Interaction sensor : sensors.values()) sensor.remove();
        sensors.clear();
    }
}
