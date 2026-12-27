package io.github.dmcstyles;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.joml.Matrix4f;

/** Private glowing wireframe; reuses displays and flushes changed positions to its owner. */
final class TeleportOutline implements AutoCloseable {
    enum Status {
        READY(Color.LIME, Material.LIME_CONCRETE), COOLDOWN(Color.YELLOW, Material.YELLOW_CONCRETE),
        BLOCKED(Color.RED, Material.RED_CONCRETE);
        final Color color;
        final Material material;
        Status(Color color, Material material) { this.color = color; this.material = material; }
    }
    private record Frame(UUID world, BoundingBox bounds, List<BlockDisplay> edges, Status status) {}
    private final Map<UUID, Frame> frames = new HashMap<>();
    private final DmcStylesPlugin plugin;
    private final OutlinePositionSender positions;

    TeleportOutline(DmcStylesPlugin plugin) { this(plugin, OutlinePositionSender.paper(plugin)); }

    TeleportOutline(DmcStylesPlugin plugin, OutlinePositionSender positions) {
        this.plugin = plugin;
        this.positions = positions;
    }

    void show(Player player, Block block, Status status) {
        if (block == null) { remove(player); return; }
        BoundingBox bounds = block.getBoundingBox();
        if (bounds.getVolume() <= 0) bounds = new BoundingBox(block.getX(), block.getY(), block.getZ(),
            block.getX() + 1, block.getY() + 1, block.getZ() + 1);
        // Restore the original 0.10.0 appearance, independently of target distance.
        bounds = bounds.clone().expand(.01);
        Frame frame = frames.get(player.getUniqueId());
        if (frame != null && frame.world().equals(block.getWorld().getUID())
            && frame.edges().stream().allMatch(BlockDisplay::isValid)) {
            if (!frame.bounds().equals(bounds)) {
                List<BoundingBox> geometry = edges(bounds);
                for (int i = 0; i < geometry.size(); i++) {
                    BoundingBox edge = geometry.get(i);
                    BlockDisplay display = frame.edges().get(i);
                    if (frame.bounds().getWidthX() != bounds.getWidthX()
                        || frame.bounds().getHeight() != bounds.getHeight()
                        || frame.bounds().getWidthZ() != bounds.getWidthZ()) transform(display, edge);
                    Location at = new Location(block.getWorld(), edge.getMinX(), edge.getMinY(), edge.getMinZ());
                    if (display.teleport(at)) positions.send(player, display, at);
                }
            }
            if (frame.status() != status) for (BlockDisplay edge : frame.edges()) color(edge, status);
            frames.put(player.getUniqueId(), new Frame(frame.world(), bounds, frame.edges(), status));
            return;
        }
        remove(player);
        List<BlockDisplay> displays = new ArrayList<>();
        try {
            for (BoundingBox edge : edges(bounds)) {
                Location at = new Location(block.getWorld(), edge.getMinX(), edge.getMinY(), edge.getMinZ());
                BlockDisplay display = block.getWorld().spawn(at, BlockDisplay.class, entity -> {
                    entity.setVisibleByDefault(false);
                    entity.setPersistent(false);
                    entity.setGravity(false);
                    entity.setSilent(true);
                    entity.setInvulnerable(true);
                    entity.setGlowing(true);
                    entity.setViewRange(2);
                    entity.setTeleportDuration(0);
                    entity.setInterpolationDuration(0);
                    entity.setInterpolationDelay(0);
                    entity.setBrightness(new Display.Brightness(15, 15));
                    transform(entity, edge);
                    color(entity, status);
                });
                displays.add(display);
                player.showEntity(plugin, display);
            }
            frames.put(player.getUniqueId(), new Frame(block.getWorld().getUID(), bounds, displays, status));
        } catch (RuntimeException error) {
            displays.forEach(BlockDisplay::remove);
            throw error;
        }
    }

    private static void color(BlockDisplay display, Status status) {
        display.setBlock(status.material.createBlockData());
        display.setGlowColorOverride(status.color);
    }

    private static void transform(BlockDisplay display, BoundingBox edge) {
        display.setTransformationMatrix(new Matrix4f().scaling((float) edge.getWidthX(),
            (float) edge.getHeight(), (float) edge.getWidthZ()));
    }

    static List<BoundingBox> edges(BoundingBox box) {
        double r = .008;
        List<BoundingBox> edges = new ArrayList<>(12);
        for (double y : new double[]{box.getMinY(), box.getMaxY()}) for (double z : new double[]{box.getMinZ(), box.getMaxZ()}) {
            edges.add(new BoundingBox(box.getMinX() - r, y - r, z - r, box.getMaxX() + r, y + r, z + r));
        }
        for (double x : new double[]{box.getMinX(), box.getMaxX()}) for (double z : new double[]{box.getMinZ(), box.getMaxZ()}) {
            edges.add(new BoundingBox(x - r, box.getMinY() - r, z - r, x + r, box.getMaxY() + r, z + r));
        }
        for (double x : new double[]{box.getMinX(), box.getMaxX()}) for (double y : new double[]{box.getMinY(), box.getMaxY()}) {
            edges.add(new BoundingBox(x - r, y - r, box.getMinZ() - r, x + r, y + r, box.getMaxZ() + r));
        }
        return edges;
    }

    void remove(Player player) {
        Frame frame = frames.remove(player.getUniqueId());
        if (frame != null) frame.edges().forEach(BlockDisplay::remove);
    }

    @Override public void close() {
        for (Frame frame : frames.values()) frame.edges().forEach(BlockDisplay::remove);
        frames.clear();
    }
}
