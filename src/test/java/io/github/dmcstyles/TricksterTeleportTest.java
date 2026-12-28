package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.WorldBorder;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.bukkit.util.VoxelShape;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.block.BlockMock;
import org.mockbukkit.mockbukkit.entity.BlockDisplayMock;

@SuppressWarnings({"deprecation", "removal"})
class TricksterTeleportTest {
    ServerMock server;
    DmcStylesPlugin plugin;
    TargetWorld world;
    TeleportPlayer player;
    AtomicLong millis = new AtomicLong(1_000_000);

    // Paper's ray traces, block shapes and default visibility are outside MockBukkit. Supply
    // explicit geometry and the visibility contract; the plugin still handles real events.
    static class GeometryBlock extends BlockMock {
        double top = 1;
        boolean support = true;
        GeometryBlock(Location at) { super(Material.AIR, at); }
        @Override public BoundingBox getBoundingBox() {
            double height = getType().isAir() ? 0 : top;
            return new BoundingBox(getX(), getY(), getZ(), getX() + 1, getY() + height, getZ() + 1);
        }
        @Override public VoxelShape getCollisionShape() {
            return new VoxelShape() {
                public java.util.Collection<BoundingBox> getBoundingBoxes() {
                    return !support || getType().isAir() ? List.of() : List.of(new BoundingBox(0, 0, 0, 1, top, 1));
                }
                public boolean overlaps(BoundingBox other) {
                    return getBoundingBoxes().stream().anyMatch(box -> box.overlaps(other));
                }
            };
        }
    }

    static class PrivateDisplay extends BlockDisplayMock {
        boolean visibleByDefault = true;
        PrivateDisplay(ServerMock server) { super(server, UUID.randomUUID()); }
        @Override public void setVisibleByDefault(boolean value) { visibleByDefault = value; }
        @Override public boolean isVisibleByDefault() { return visibleByDefault; }
    }

    static class TeleportPlayer extends CombatRegressionTest.TestPlayer {
        final Set<UUID> visible = new HashSet<>();
        TeleportPlayer(ServerMock server) { super(server); }
        @Override public WorldBorder getWorldBorder() { return null; }
        @Override public void showEntity(org.bukkit.plugin.Plugin plugin, Entity entity) {
            super.showEntity(plugin, entity);
            visible.add(entity.getUniqueId());
        }
        @Override public boolean canSee(Entity entity) {
            if (entity instanceof PrivateDisplay display && !display.isVisibleByDefault()) {
                return visible.contains(entity.getUniqueId()) && super.canSee(entity);
            }
            return super.canSee(entity);
        }
    }

    static class TargetWorld extends CombatRegressionTest.AimWorld {
        final Map<String, GeometryBlock> geometry = new HashMap<>();
        GeometryBlock target;
        boolean chunkLoaded = true;
        Vector lastRayDirection;
        int displaySpawns;
        @Override public GeometryBlock getBlockAt(int x, int y, int z) {
            return geometry.computeIfAbsent(x + ":" + y + ":" + z,
                ignored -> new GeometryBlock(new Location(this, x, y, z)));
        }
        GeometryBlock block(int x, int y, int z, Material type) {
            var block = getBlockAt(x, y, z);
            block.setType(type);
            return block;
        }
        @Override public boolean hasCollisionsIn(BoundingBox body) {
            return geometry.values().stream().anyMatch(block -> !block.getType().isAir()
                && block.support && body.overlaps(block.getBoundingBox()));
        }
        @Override public boolean isChunkLoaded(int x, int z) { return chunkLoaded; }
        @Override public RayTraceResult rayTraceBlocks(Location eye, Vector direction, double reach,
                FluidCollisionMode fluid, boolean ignorePassable) {
            lastRayDirection = direction.clone();
            if (target == null) return null;
            Vector hit = target.getBoundingBox().getCenter();
            if (eye.toVector().distance(hit) > reach) return null;
            return new RayTraceResult(hit, target, BlockFace.UP);
        }
        @Override public <T extends Entity> T spawn(Location at, Class<T> type,
                java.util.function.Consumer<? super T> init, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason,
                boolean randomize, boolean callEvent) {
            if (type != BlockDisplay.class) return super.spawn(at, type, init, reason, randomize, callEvent);
            displaySpawns++;
            var display = new PrivateDisplay(MockBukkit.getMock());
            display.setLocation(at);
            T entity = type.cast(display);
            if (init != null) init.accept(entity);
            return addEntity(entity);
        }
    }

    @BeforeEach void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(DmcStylesPlugin.class);
        plugin.teleportClock = millis::get;
        world = new TargetWorld();
        server.addWorld(world);
        player = new TeleportPlayer(server);
        server.addPlayer(player);
        player.teleport(new Location(world, .5, 65, .5, 37, -15));
        player.setOnGround(true);
        player.getInventory().setItemInMainHand(ItemStack.of(Material.WOODEN_SWORD));
        assertTrue(server.dispatchCommand(player, "style trickster"));
    }

    @AfterEach void stop() { MockBukkit.unmock(); }

    GeometryBlock aim(int z) { return world.target = world.block(0, 64, z, Material.STONE); }

    void sneak(boolean value) {
        server.getPluginManager().callEvent(new PlayerToggleSneakEvent(player, value));
        player.setSneaking(value);
    }

    PlayerInteractEvent click() {
        var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(), null, BlockFace.SELF, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);
        return event;
    }

    List<BlockDisplay> frames() { return new ArrayList<>(world.getEntitiesByClass(BlockDisplay.class)); }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {0, 2, 4, 20})
    void teleportsAtExactlyEightBlocksAndPreservesViewWhileClearingMomentum(int food) {
        aim(8);
        player.setFoodLevel(food);
        player.setVelocity(new Vector(.3, -.7, .2));
        player.setFallDistance(10);
        sneak(true);
        assertEquals(12, frames().size());
        click();
        assertEquals(new Location(world, .5, 65, 8.5, 37, -15), player.getLocation());
        assertEquals(Math.max(0, food - 4), player.getFoodLevel());
        assertEquals(new Vector(), player.getVelocity());
        assertEquals(0, player.getFallDistance());
        assertTrue(frames().isEmpty());
    }

    @Test void cooldownLastsFiveRealSecondsAndInvalidPointDoesNotSpendIt() {
        player.setFoodLevel(20);
        aim(9);
        sneak(true);
        Location original = player.getLocation();
        click();
        assertEquals(original, player.getLocation());
        assertEquals(20, player.getFoodLevel());
        aim(7);
        click();
        assertEquals(16, player.getFoodLevel());
        Location first = player.getLocation();
        aim(0);
        millis.addAndGet(4999);
        click();
        assertEquals(first, player.getLocation());
        assertEquals(16, player.getFoodLevel());
        millis.incrementAndGet();
        click();
        assertEquals(original, player.getLocation());
        assertEquals(12, player.getFoodLevel());
    }

    @Test void nativeTeleportCancellationDoesNotConsumeCooldown() {
        player.setFoodLevel(20);
        aim(6);
        sneak(true);
        boolean[] deny = {true};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGH) public void deny(PlayerTeleportEvent event) {
                if (deny[0]) event.setCancelled(true);
            }
        }, plugin);
        Location original = player.getLocation();
        click();
        assertEquals(original, player.getLocation());
        assertEquals(20, player.getFoodLevel());
        deny[0] = false;
        click();
        assertEquals(6.5, player.getLocation().getZ());
        assertEquals(16, player.getFoodLevel());
    }

    @Test void changedTeleportDestinationCannotEscapeTheEightBlockLimit() {
        aim(6);
        sneak(true);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGH) public void redirect(PlayerTeleportEvent event) {
                event.setTo(new Location(world, 100, 65, 100));
            }
        }, plugin);
        Location original = player.getLocation();
        click();
        assertEquals(original, player.getLocation());
    }

    @Test void outlineColorsFollowAvailabilityAndOnlyTheOwnerReceivesIt() {
        var observer = new TeleportPlayer(server);
        server.addPlayer(observer);
        observer.teleport(new Location(world, 4, 65, 0));
        aim(6);
        sneak(true);
        var first = frames();
        assertEquals(12, first.size());
        for (BlockDisplay display : first) {
            assertEquals(Color.LIME, display.getGlowColorOverride());
            assertFalse(display.isVisibleByDefault());
            assertFalse(display.isPersistent());
            assertTrue(display.isGlowing());
            assertEquals(0, display.getTeleportDuration());
            assertEquals(0, display.getInterpolationDuration());
            assertTrue(player.canSee(display));
            assertFalse(observer.canSee(display));
        }
        server.getScheduler().performTicks(2);
        assertEquals(new HashSet<>(first), new HashSet<>(frames())); // Stable target reuses its frame.
        aim(9);
        server.getScheduler().performTicks(1);
        assertEquals(new HashSet<>(first), new HashSet<>(frames()));
        assertTrue(frames().stream().allMatch(display -> Color.RED.equals(display.getGlowColorOverride())));
        aim(6);
        click();
        aim(0);
        server.getScheduler().performTicks(1);
        assertTrue(frames().stream().allMatch(display -> Color.YELLOW.equals(display.getGlowColorOverride())));
        millis.addAndGet(5000);
        server.getScheduler().performTicks(1);
        assertTrue(frames().stream().allMatch(display -> Color.LIME.equals(display.getGlowColorOverride())));
        sneak(false);
        assertTrue(frames().isEmpty());
    }

    @Test void targetMustHaveStandingHeadroomAndActualSupport() {
        var selected = aim(5);
        world.block(0, 66, 5, Material.STONE);
        assertFalse(TeleportTargeting.select(player, 8).valid());
        world.block(0, 66, 5, Material.AIR);
        selected.support = false;
        assertFalse(TeleportTargeting.select(player, 8).valid());
        selected.support = true;
        selected.top = .5;
        assertEquals(64.5, TeleportTargeting.select(player, 8).destination().getY());
    }

    @Test void targetIsRecheckedAtClickTimeInsteadOfTrustingTheGreenPreview() {
        aim(5);
        sneak(true);
        assertTrue(frames().stream().allMatch(display -> Color.LIME.equals(display.getGlowColorOverride())));
        world.block(0, 66, 5, Material.STONE);
        Location original = player.getLocation();
        click();
        assertEquals(original, player.getLocation());
        world.block(0, 66, 5, Material.AIR);
        click();
        assertEquals(5.5, player.getLocation().getZ());
    }

    @Test void functionalBlockUsesOrdinaryRmbButShiftRmbIsTheExplicitTeleportCommand() {
        var block = aim(5);
        block.setType(Material.CHEST);
        var ordinary = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
            player.getInventory().getItemInMainHand(), block, BlockFace.NORTH, EquipmentSlot.HAND);
        Location original = player.getLocation();
        server.getPluginManager().callEvent(ordinary);
        assertEquals(Event.Result.ALLOW, ordinary.useInteractedBlock());
        assertEquals(original, player.getLocation());
        sneak(true);
        var shifted = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
            player.getInventory().getItemInMainHand(), block, BlockFace.NORTH, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(shifted);
        assertEquals(Event.Result.DENY, shifted.useInteractedBlock());
        assertEquals(5.5, player.getLocation().getZ());
    }

    @Test void cancelledBlockInteractionCannotTriggerTeleport() {
        var block = aim(5);
        sneak(true);
        var denied = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
            player.getInventory().getItemInMainHand(), block, BlockFace.NORTH, EquipmentSlot.HAND);
        denied.setCancelled(true);
        Location original = player.getLocation();
        server.getPluginManager().callEvent(denied);
        assertEquals(original, player.getLocation());
        click();
        assertEquals(5.5, player.getLocation().getZ());
    }

    @Test void teleportCooldownSurvivesRelogAndStyleSwitchWithoutChangingDashCooldown() {
        aim(6);
        sneak(true);
        click();
        server.dispatchCommand(player, "style off");
        server.dispatchCommand(player, "style trickster");
        plugin.quit(new org.bukkit.event.player.PlayerQuitEvent(player, (String) null));
        plugin.join(new org.bukkit.event.player.PlayerJoinEvent(player, (String) null));
        aim(0);
        millis.addAndGet(2500);
        Location first = player.getLocation();
        click();
        assertEquals(first, player.getLocation());
        sneak(false);
        click();
        assertTrue(player.getVelocity().lengthSquared() > 0);
        server.getScheduler().performTicks(4);
        sneak(true);
        millis.addAndGet(2500);
        click();
        assertEquals(.5, player.getLocation().getZ());
    }

    @Test void emptyHandCanTeleportToABlockBeyondVanillaInteractionReach() {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        aim(8);
        sneak(true);
        server.getScheduler().performTicks(1);
        var sensor = world.getEntitiesByClass(org.bukkit.entity.Interaction.class).iterator().next();
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEntityEvent(player, sensor, EquipmentSlot.HAND));
        assertEquals(8.5, player.getLocation().getZ());
    }

    @Test void previewDisappearsOnStyleChangeExternalTeleportAndDisable() {
        aim(5);
        sneak(true);
        assertEquals(12, frames().size());
        server.dispatchCommand(player, "style off");
        assertTrue(frames().isEmpty());
        server.dispatchCommand(player, "style trickster");
        server.getScheduler().performTicks(1);
        assertEquals(12, frames().size());
        player.teleport(player.getLocation().add(1, 0, 0));
        assertTrue(frames().isEmpty());
        server.getScheduler().performTicks(1);
        assertEquals(12, frames().size());
        server.getPluginManager().disablePlugin(plugin);
        assertTrue(frames().isEmpty());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = Material.class,
        names = {"LAVA", "WATER", "MAGMA_BLOCK", "CACTUS", "POWDER_SNOW", "CAMPFIRE"})
    void liquidAndDangerousBlocksCannotBeTeleportSupports(Material hazard) {
        var block = aim(5);
        block.setType(hazard);
        assertFalse(TeleportTargeting.select(player, 8).valid());
    }

    @Test void rangeIsASphereAndOccupiedOrUnloadedDestinationsAreRejected() {
        world.target = world.block(0, 68, 7, Material.STONE);
        assertFalse(TeleportTargeting.select(player, 8).valid()); // sqrt(7^2 + 4^2) > 8.
        aim(5);
        var occupant = new CombatRegressionTest.HurtTarget(server);
        occupant.teleport(new Location(world, .5, 65, 5.5));
        world.addEntity(occupant);
        assertFalse(TeleportTargeting.select(player, 8).valid());
        occupant.remove();
        world.chunkLoaded = false;
        assertFalse(TeleportTargeting.select(player, 8).valid());
        world.chunkLoaded = true;
        assertTrue(TeleportTargeting.select(player, 8).valid());
        world.getWorldBorder().setCenter(0, 0);
        world.getWorldBorder().setSize(4);
        assertFalse(TeleportTargeting.select(player, 8).valid());
    }

    @Test void supportRemovedInsideTeleportEventCancelsWithoutSpendingCooldown() {
        var block = aim(5);
        sneak(true);
        boolean[] remove = {true};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGH) public void change(PlayerTeleportEvent event) {
                if (remove[0]) block.setType(Material.AIR);
            }
        }, plugin);
        Location original = player.getLocation();
        click();
        assertEquals(original, player.getLocation());
        remove[0] = false;
        block.setType(Material.STONE);
        click();
        assertEquals(5.5, player.getLocation().getZ());
    }

    @Test void invalidAimNeverFallsBackToTheNormalDashAndOffhandCannotTeleport() {
        sneak(true);
        Location original = player.getLocation();
        click();
        assertEquals(new Vector(), player.getVelocity());
        assertEquals(original, player.getLocation());
        var block = aim(5);
        var offhand = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
            player.getInventory().getItemInMainHand(), block, BlockFace.UP, EquipmentSlot.OFF_HAND);
        server.getPluginManager().callEvent(offhand);
        assertEquals(original, player.getLocation());
        player.getInventory().setItemInOffHand(ItemStack.of(Material.SHIELD));
        click();
        assertEquals(original, player.getLocation());
        player.getInventory().setItemInOffHand(ItemStack.empty());
        click();
        assertEquals(5.5, player.getLocation().getZ());
    }

    @Test void debugTeleportBarUsesRealMillisecondsAndDisablingDebugKeepsTheOutline() {
        plugin.getConfig().set("hud.enabled", false);
        player.setOp(true);
        server.dispatchCommand(player, "style debug on");
        aim(6);
        sneak(true);
        click();
        assertTrue(lastBar().contains("5.0 с"));
        aim(0);
        millis.addAndGet(2500);
        server.getScheduler().performTicks(1);
        String halfway = lastBar();
        assertTrue(halfway.contains("Телепорт"));
        assertTrue(halfway.contains("2.5 с"));
        assertTrue(halfway.contains("▰".repeat(10) + "▱".repeat(10)));
        server.dispatchCommand(player, "style debug off");
        assertEquals("", lastBar());
        server.getScheduler().performTicks(1);
        assertEquals(12, frames().size());
        assertNull(player.nextActionBar());
    }

    private String lastBar() {
        net.kyori.adventure.text.Component value, last = null;
        while ((value = player.nextActionBar()) != null) last = value;
        return last == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(last);
    }

    @Test void cameraRotationUpdatesFrameImmediatelyUsingNewYawWithoutRespawningDisplays() {
        aim(5);
        sneak(true);
        var original = frames();
        BlockDisplay tracked = original.stream().filter(edge -> edge.getTransformation().getScale().x > .5)
            .min(java.util.Comparator.comparingDouble(edge -> edge.getLocation().getY() + edge.getLocation().getZ())).orElseThrow();
        Location oldEdge = tracked.getLocation();
        aim(4);
        Location view = player.getLocation();
        view.setYaw(-90);
        view.setPitch(30);
        var event = new org.bukkit.event.player.PlayerMoveEvent(player, player.getLocation(), view);
        server.getPluginManager().callEvent(event); // No scheduler tick: handle this packet immediately.
        assertFalse(event.isCancelled());
        assertEquals(view.getDirection(), world.lastRayDirection);
        assertEquals(new HashSet<>(original), new HashSet<>(frames()));
        assertEquals(12, world.displaySpawns);
        assertEquals(4 - .018, tracked.getLocation().getZ(), 1.0E-9);
        assertEquals(64 - .018, tracked.getLocation().getY(), 1.0E-9);
        assertTrue(tracked.getLocation().getZ() < oldEdge.getZ());
        world.target = null;
        server.getPluginManager().callEvent(event);
        assertTrue(frames().isEmpty());
    }

    @Test void wireframeRestoresOriginalThickness() {
        var edges = TeleportOutline.edges(new BoundingBox(0, 0, 0, 1, 1, 1));
        assertEquals(12, edges.size());
        for (BoundingBox edge : edges) {
            double[] dimensions = {edge.getWidthX(), edge.getHeight(), edge.getWidthZ()};
            java.util.Arrays.sort(dimensions);
            assertEquals(.016, dimensions[0], 1.0E-9);
            assertEquals(.016, dimensions[1], 1.0E-9);
        }
    }

    @Test void approachingTheSameBlockKeepsOriginalThicknessAndGlowWithoutRespawning() {
        aim(8);
        sneak(true);
        var original = frames();
        BlockDisplay edge = original.stream().filter(display -> display.getTransformation().getScale().x > .5).findFirst().orElseThrow();
        double farThickness = edge.getTransformation().getScale().y;
        assertTrue(edge.isGlowing());
        assertEquals(.016, farThickness, 1.0E-7);
        var from = player.getLocation();
        var to = from.clone().add(0, 0, 7);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerMoveEvent(player, from, to));
        assertEquals(new HashSet<>(original), new HashSet<>(frames()));
        assertEquals(12, world.displaySpawns);
        assertTrue(edge.isGlowing());
        assertEquals(farThickness, edge.getTransformation().getScale().y, 1.0E-7);
        assertEquals(0, edge.getTeleportDuration());
        assertEquals(0, edge.getInterpolationDuration());
    }

    @Test void changedOutlinePositionsAreSentOnlyToTheirOwnerWithoutWaitingForATick() {
        var sent = new HashMap<BlockDisplay, Location>();
        try (var outline = new TeleportOutline(plugin, (viewer, edge, destination) -> {
            assertSame(player, viewer);
            assertEquals(edge.getLocation(), destination);
            sent.put(edge, destination.clone());
        })) {
            outline.show(player, aim(5), TeleportOutline.Status.READY);
            var original = frames();
            var oldPositions = new HashMap<BlockDisplay, Location>();
            original.forEach(edge -> oldPositions.put(edge, edge.getLocation().clone()));
            outline.show(player, aim(4), TeleportOutline.Status.READY);
            assertEquals(new HashSet<>(original), sent.keySet());
            assertEquals(12, world.displaySpawns);
            sent.forEach((edge, at) -> assertEquals(oldPositions.get(edge).getZ() - 1, at.getZ(), 1.0E-9));
            sent.clear();
            outline.show(player, world.target, TeleportOutline.Status.COOLDOWN);
            assertTrue(sent.isEmpty()); // Color alone must not resend positions.
            assertTrue(frames().stream().allMatch(edge -> edge.getGlowColorOverride().equals(Color.YELLOW)));
        }
        assertTrue(frames().isEmpty());
    }

    @Test void unavailableImmediatePacketsFallBackWithoutBreakingFurtherOutlineUpdates() {
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        var sender = OutlinePositionSender.withFallback(plugin, (viewer, edge, destination) -> {
            attempts.incrementAndGet();
            throw new LinkageError("Simulated incompatible server packet");
        });
        try (var outline = new TeleportOutline(plugin, sender)) {
            outline.show(player, aim(5), TeleportOutline.Status.READY);
            outline.show(player, aim(4), TeleportOutline.Status.READY);
            outline.show(player, aim(3), TeleportOutline.Status.COOLDOWN);
            assertEquals(1, attempts.get());
            assertEquals(12, frames().size());
            assertTrue(frames().stream().allMatch(edge -> edge.getLocation().getZ() < 5));
            assertTrue(frames().stream().allMatch(edge -> edge.getGlowColorOverride().equals(Color.YELLOW)));
        }
    }

    @Test void farthestSelectedBlocksRetainContrastingEdgesOutsideTheBlockFaces() {
        aim(9); // Outside teleport radius, still selected and outlined in red.
        sneak(true);
        assertEquals(12, frames().size());
        for (BlockDisplay edge : frames()) {
            assertTrue(edge.isGlowing());
            assertEquals(Color.RED, edge.getGlowColorOverride());
            assertEquals(15, edge.getBrightness().getBlockLight());
            assertEquals(15, edge.getBrightness().getSkyLight());
            assertTrue(edge.getViewRange() >= 1);
        }
        var first = frames().stream().filter(display -> display.getTransformation().getScale().x > .5)
            .min(java.util.Comparator.comparingDouble(display -> display.getLocation().getY())).orElseThrow();
        // The entire lower horizontal edge lies outside the support's bottom face.
        assertTrue(first.getLocation().getY() + first.getTransformation().getScale().y < 64);
    }

    @Test void previewIsRemovedOnDeathAndQuitWithoutLeavingEntities() {
        aim(5);
        sneak(true);
        assertEquals(12, frames().size());
        plugin.quit(new org.bukkit.event.player.PlayerQuitEvent(player, (String) null));
        assertTrue(frames().isEmpty());
        plugin.join(new org.bukkit.event.player.PlayerJoinEvent(player, (String) null));
        server.getScheduler().performTicks(1);
        assertEquals(12, frames().size());
        plugin.death(new org.bukkit.event.entity.PlayerDeathEvent(player,
            org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(),
            new ArrayList<>(), 0, (String) null));
        assertTrue(frames().isEmpty());
    }
}
