package io.github.dmcstyles;

import java.util.Set;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/** Selects the first aimed block and validates the full standing body at its top surface. */
final class TeleportTargeting {
    record Target(Block block, Location destination, String problem) {
        boolean valid() { return destination != null && problem == null; }
    }
    private static final Set<Material> HAZARDS = Set.of(Material.LAVA, Material.FIRE, Material.SOUL_FIRE,
        Material.CACTUS, Material.MAGMA_BLOCK, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
        Material.POWDER_SNOW, Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE);

    private TeleportTargeting() {}

    static Target select(Player player, double range) {
        // The radius is measured from the player's feet to the destination, not from their eyes
        // to the ray hit. Extend the eye ray so ground points near the sphere's edge are reachable.
        double rayLength = range + player.getEyeLocation().distance(player.getLocation()) + 1;
        var ray = player.rayTraceBlocks(rayLength, FluidCollisionMode.ALWAYS);
        if (ray == null || ray.getHitBlock() == null) return new Target(null, null, "Нет блока под прицелом");
        return onBlock(player, ray.getHitBlock(), range);
    }

    static Target onBlock(Player player, Block block, double range) {
        return onBlock(player, block, range, player.getLocation());
    }

    static Target select(Player player, double range, Location view) {
        // PlayerMoveEvent runs before the player's stored yaw/pitch are updated. Trace from
        // the event destination so the frame follows this camera packet, not the previous one.
        Location eye = view.clone().add(0, player.getEyeHeight(), 0);
        var ray = view.getWorld().rayTraceBlocks(eye, view.getDirection(), range + player.getEyeHeight() + 1,
            FluidCollisionMode.ALWAYS, false);
        if (ray == null || ray.getHitBlock() == null) return new Target(null, null, "Нет блока под прицелом");
        return onBlock(player, ray.getHitBlock(), range, view);
    }

    private static Target onBlock(Player player, Block block, double range, Location origin) {
        if (block.isLiquid() || HAZARDS.contains(block.getType())) return new Target(block, null, "Опасный блок назначения");
        // Collision shapes use block-local coordinates. Only select a surface under the block
        // center, rather than a bounding-box maximum with nothing actually supporting the feet.
        double surface = block.getCollisionShape().getBoundingBoxes().stream()
            .filter(box -> box.getMinX() <= .5 && box.getMaxX() >= .5 && box.getMinZ() <= .5 && box.getMaxZ() >= .5)
            .mapToDouble(BoundingBox::getMaxY).max().orElse(Double.NaN);
        if (!Double.isFinite(surface) || surface <= 0) {
            return new Target(block, null, "У блока нет опорной поверхности");
        }
        Location destination = new Location(block.getWorld(), block.getX() + .5, block.getY() + surface,
            block.getZ() + .5, player.getYaw(), player.getPitch());
        if (destination.distanceSquared(origin) > range * range + 1.0E-9) {
            return new Target(block, null, "Точка дальше " + range + " блоков");
        }
        String problem = obstruction(player, destination);
        return new Target(block, problem == null ? destination : null, problem);
    }

    static String obstruction(Player player, Location destination) {
        var world = destination.getWorld();
        BoundingBox current = player.getBoundingBox();
        var scale = player.getAttribute(Attribute.SCALE);
        // A crouching preview must also leave room for the player to stand after teleporting.
        double height = Math.max(current.getHeight(), 1.8 * (scale == null ? 1 : scale.getValue()));
        double halfX = current.getWidthX() / 2, halfZ = current.getWidthZ() / 2;
        BoundingBox body = new BoundingBox(destination.getX() - halfX, destination.getY() + .001,
            destination.getZ() - halfZ, destination.getX() + halfX, destination.getY() + height, destination.getZ() + halfZ);
        if (body.getMinY() < world.getMinHeight() || body.getMaxY() > world.getMaxHeight()) return "За пределами высоты мира";
        var border = player.getWorldBorder() == null ? world.getWorldBorder() : player.getWorldBorder();
        if (!border.isInside(new Location(world, body.getMinX(), destination.getY(), body.getMinZ()))
            || !border.isInside(new Location(world, body.getMaxX(), destination.getY(), body.getMaxZ()))) return "За границей мира";
        for (int x = (int) Math.floor(body.getMinX()); x <= (int) Math.floor(body.getMaxX()); x++) {
            for (int z = (int) Math.floor(body.getMinZ()); z <= (int) Math.floor(body.getMaxZ()); z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) return "Точка ещё не загружена";
                for (int y = (int) Math.floor(body.getMinY()); y <= (int) Math.floor(body.getMaxY()); y++) {
                    var block = world.getBlockAt(x, y, z);
                    if (block.isLiquid() || HAZARDS.contains(block.getType())) return "Опасное место назначения";
                }
            }
        }
        if (world.hasCollisionsIn(body)) return "Недостаточно места для игрока";
        for (var entity : world.getNearbyEntities(body)) {
            if (entity != player && entity instanceof LivingEntity && !entity.isDead()
                && body.overlaps(entity.getBoundingBox())) return "Точка занята существом";
        }
        return null;
    }
}
