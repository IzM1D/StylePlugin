package io.github.dmcstyles;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;

/** Optional Paper 26.3 packet bridge: send only this owner's outline, without a tracker tick. */
@FunctionalInterface
interface OutlinePositionSender {
    void send(Player viewer, BlockDisplay display, Location destination);

    static OutlinePositionSender paper(DmcStylesPlugin plugin) {
        // Keep MockBukkit and other API-only runtimes usable without loading server internals.
        try {
            Class.forName("net.minecraft.server.level.ServerPlayer");
        } catch (ClassNotFoundException noServerRuntime) {
            return (viewer, display, destination) -> {};
        }
        try {
            return withFallback(plugin, new PaperSender());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            plugin.getLogger().warning("Immediate outline packets unavailable; using normal entity updates: " + error);
            return (viewer, display, destination) -> {};
        }
    }

    static OutlinePositionSender withFallback(DmcStylesPlugin plugin, OutlinePositionSender sender) {
        return new OutlinePositionSender() {
            private boolean disabled;

            @Override public void send(Player viewer, BlockDisplay display, Location destination) {
                if (disabled) return;
                try {
                    sender.send(viewer, display, destination);
                } catch (RuntimeException | LinkageError error) {
                    disabled = true;
                    plugin.getLogger().warning("Immediate outline packets disabled; using normal entity updates: " + error);
                }
            }
        };
    }

    final class PaperSender implements OutlinePositionSender {
        private final Method getHandle;
        private final Field connection;
        private final Method send;
        private final Constructor<?> vector;
        private final Constructor<?> position;
        private final Method teleport;
        private final Object zero;

        PaperSender() throws ReflectiveOperationException {
            Class<?> serverPlayer = Class.forName("net.minecraft.server.level.ServerPlayer");
            Class<?> craftPlayer = Class.forName("org.bukkit.craftbukkit.entity.CraftPlayer");
            Class<?> packet = Class.forName("net.minecraft.network.protocol.Packet");
            Class<?> vec = Class.forName("net.minecraft.world.phys.Vec3");
            Class<?> move = Class.forName("net.minecraft.world.entity.PositionMoveRotation");
            Class<?> teleportPacket = Class.forName("net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket");
            getHandle = craftPlayer.getMethod("getHandle");
            connection = serverPlayer.getField("connection");
            send = connection.getType().getMethod("send", packet);
            vector = vec.getConstructor(double.class, double.class, double.class);
            zero = vector.newInstance(0.0, 0.0, 0.0);
            position = move.getConstructor(vec, vec, float.class, float.class);
            teleport = teleportPacket.getMethod("teleport", int.class, move, Set.class, boolean.class);
        }

        @Override public void send(Player viewer, BlockDisplay display, Location destination) {
            try {
                Object xyz = vector.newInstance(destination.getX(), destination.getY(), destination.getZ());
                Object movement = position.newInstance(xyz, zero, 0f, 0f);
                // Absolute teleport updates the rendered position without resetting the
                // client's relative-movement codec base. The normal tracker keeps owning
                // that base, so its following relative packet still resolves correctly.
                Object packet = teleport.invoke(null, display.getEntityId(), movement, Set.of(), false);
                send.invoke(connection.get(getHandle.invoke(viewer)), packet);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Cannot send immediate outline position", error);
            }
        }
    }
}
