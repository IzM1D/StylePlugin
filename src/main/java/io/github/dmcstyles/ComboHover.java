package io.github.dmcstyles;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.persistence.PersistentDataType;

/** Zero-speed flight blocks vanilla air input without creating a vehicle or its seated pose. */
final class ComboHover implements Listener {
    private final Set<UUID> active = new HashSet<>();
    private final NamespacedKey allowFlightKey;
    private final NamespacedKey flyingKey;
    private final NamespacedKey flySpeedKey;
    private final NamespacedKey fallKey;

    ComboHover(DmcStylesPlugin plugin) {
        allowFlightKey = new NamespacedKey(plugin, "combo_original_allow_flight");
        flyingKey = new NamespacedKey(plugin, "combo_original_flying");
        flySpeedKey = new NamespacedKey(plugin, "combo_original_fly_speed");
        fallKey = new NamespacedKey(plugin, "combo_original_fall_distance");
    }

    boolean begin(Player player) {
        if (active.contains(player.getUniqueId()) || player.isInsideVehicle() || player.isFlying()
            || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) return false;
        var data = player.getPersistentDataContainer();
        data.set(allowFlightKey, PersistentDataType.BYTE, (byte) (player.getAllowFlight() ? 1 : 0));
        data.set(flyingKey, PersistentDataType.BYTE, (byte) (player.isFlying() ? 1 : 0));
        data.set(flySpeedKey, PersistentDataType.FLOAT, player.getFlySpeed());
        data.set(fallKey, PersistentDataType.FLOAT, player.getFallDistance());
        active.add(player.getUniqueId());
        // Grounded players need only the walking/jump lock. Vanilla automatically switches
        // flight off on ground contact, so enable flight only when actually airborne.
        if (!player.isOnGround()) enableAirLock(player);
        return true;
    }

    boolean update(Player player) {
        if (!active.contains(player.getUniqueId()) || player.isInsideVehicle()
            || player.getGameMode() == GameMode.SPECTATOR) return false;
        if (player.isOnGround()) {
            // Match vanilla's landing transition instead of fighting its automatic flight-off.
            if (player.isFlying()) player.setFlying(false);
        } else {
            // Only send changed abilities, never per-tick teleports or velocity corrections.
            if (player.getFlySpeed() != 0 || !player.getAllowFlight() || !player.isFlying()) enableAirLock(player);
        }
        return true;
    }

    private void enableAirLock(Player player) {
        if (player.getFlySpeed() != 0) player.setFlySpeed(0);
        if (!player.getAllowFlight()) player.setAllowFlight(true);
        if (!player.isFlying()) player.setFlying(true);
    }

    void restore(Player player) {
        active.remove(player.getUniqueId());
        var data = player.getPersistentDataContainer();
        Byte allowFlight = data.get(allowFlightKey, PersistentDataType.BYTE);
        Byte flying = data.get(flyingKey, PersistentDataType.BYTE);
        Float flySpeed = data.get(flySpeedKey, PersistentDataType.FLOAT);
        Float fallDistance = data.get(fallKey, PersistentDataType.FLOAT);
        // Clear before touching player state: restoration can be called again on quit/disable.
        data.remove(allowFlightKey);
        data.remove(flyingKey);
        data.remove(flySpeedKey);
        data.remove(fallKey);
        if (allowFlight != null && flying != null && flySpeed != null) {
            if (player.isFlying()) player.setFlying(false);
            player.setFlySpeed(flySpeed);
            player.setAllowFlight(allowFlight != 0);
            if (flying != 0 && allowFlight != 0) player.setFlying(true);
        }
        // Vanilla flight resets fall distance. Restore after all ability updates.
        if (fallDistance != null) player.setFallDistance(Math.max(fallDistance, player.getFallDistance()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void toggleFlight(PlayerToggleFlightEvent event) {
        if (active.contains(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void mount(EntityMountEvent event) {
        if (active.contains(event.getEntity().getUniqueId())) event.setCancelled(true);
    }
}
