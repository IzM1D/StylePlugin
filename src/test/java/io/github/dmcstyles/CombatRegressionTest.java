package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.InteractionMock;
import org.mockbukkit.mockbukkit.entity.ZombieMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

@SuppressWarnings({"deprecation", "removal"})
class CombatRegressionTest {
    ServerMock server;
    DmcStylesPlugin plugin;
    TestPlayer player;
    AimWorld world;

    // Ray tracing and raw keyboard state are outside MockBukkit's implementation. These stubs
    // supply explicit aim/input; the tests exercise the plugin's actual events and scheduled state.
    static class TestPlayer extends MovementPlayerMock {
        int velocityUpdates;
        int flightUpdates;
        org.bukkit.attribute.AttributeInstance entityReach;
        final java.util.List<EquipmentSlot> swings = new java.util.ArrayList<>();
        final java.util.List<Integer> swingDurations = new java.util.ArrayList<>();
        final java.util.List<EquipmentSlot> wornHands = new java.util.ArrayList<>();
        final java.util.List<Integer> wearAmounts = new java.util.ArrayList<>();
        TestPlayer(ServerMock server) { super(server, "Fighter"); }
        @Override public org.bukkit.attribute.AttributeInstance getAttribute(Attribute attribute) {
            // MockBukkit does not yet register the entity-interaction-range default.
            return attribute == Attribute.ENTITY_INTERACTION_RANGE && entityReach != null ? entityReach : super.getAttribute(attribute);
        }
        @Override public void setFlySpeed(float value) { super.setFlySpeed(value); flightUpdates++; }
        @Override public void setAllowFlight(boolean value) { super.setAllowFlight(value); flightUpdates++; }
        @Override public void setFlying(boolean value) { super.setFlying(value); flightUpdates++; }
        @Override public void setVelocity(Vector velocity) { super.setVelocity(velocity); velocityUpdates++; }
        @Override public double getGravity() { return hasGravity() ? .08 : 0; }
        @Override public float getAirDrag() { return .98f; }
        @Override public RayTraceResult rayTraceBlocks(double reach, FluidCollisionMode fluid) {
            return getWorld().rayTraceBlocks(getEyeLocation(), getEyeLocation().getDirection(), reach, fluid, false);
        }
        @Override public void damageItemStack(EquipmentSlot slot, int amount) {
            // MockBukkit does not implement this Paper call. Record requests and model plain
            // unenchanted durability so the combo can be tested across real item-meta changes.
            wornHands.add(slot);
            wearAmounts.add(amount);
            ItemStack item = getInventory().getItem(slot);
            var event = new org.bukkit.event.player.PlayerItemDamageEvent(this, item, amount);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) return;
            var meta = (org.bukkit.inventory.meta.Damageable) item.getItemMeta();
            int damage = meta.getDamage() + event.getDamage();
            if (damage >= item.getType().getMaxDurability()) getInventory().setItem(slot, ItemStack.empty());
            else {
                meta.setDamage(damage);
                item.setItemMeta(meta);
                getInventory().setItem(slot, item);
            }
        }
        @Override public void swingHand(EquipmentSlot hand, io.papermc.paper.datacomponent.item.SwingAnimation animation) {
            swings.add(hand);
            swingDurations.add(animation.duration());
        }
        @Override public Input getCurrentInput() {
            return keyboard;
        }
    }

    static class AimWorld extends WorldMock {
        LivingEntity aimed;
        boolean solidAim;
        boolean wall;
        org.bukkit.block.Block aimedBlock;
        @Override public java.util.Collection<Entity> getNearbyEntities(BoundingBox area) {
            // Paper queries overlapping entity AABBs; MockBukkit normally tests only the foot point.
            return getEntities().stream().filter(entity -> area.overlaps(entity.getBoundingBox())).toList();
        }
        @Override public <T extends Entity> T spawn(Location at, Class<T> type,
                java.util.function.Consumer<? super T> init, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason,
                boolean randomize, boolean callEvent) {
            if (type != Interaction.class) return super.spawn(at, type, init, reason, randomize, callEvent);
            var mock = new SensorMock(MockBukkit.getMock());
            mock.setLocation(at);
            T sensor = type.cast(mock);
            if (init != null) init.accept(sensor);
            return addEntity(sensor);
        }
        @Override public RayTraceResult rayTraceBlocks(Location eye, Vector direction, double reach,
                FluidCollisionMode fluid, boolean ignorePassable) {
            if (aimedBlock != null) return new RayTraceResult(eye.toVector().add(direction), aimedBlock, org.bukkit.block.BlockFace.NORTH);
            return solidAim ? new RayTraceResult(eye.toVector().add(direction)) : null;
        }
        @Override public RayTraceResult rayTraceEntities(Location eye, Vector direction, double reach,
                double size, Predicate<? super Entity> filter) {
            return aimed != null && filter.test(aimed) ? new RayTraceResult(aimed.getLocation().toVector(), aimed) : null;
        }
        @Override public RayTraceResult rayTrace(Location eye, Vector direction, double reach,
                FluidCollisionMode fluid, boolean ignorePassable, double size, Predicate<? super Entity> filter) {
            return rayTraceEntities(eye, direction, reach, size, filter);
        }
        @Override public boolean hasCollisionsIn(BoundingBox box) { return wall && box.getMaxZ() > 1.4; }
        @Override public boolean isChunkLoaded(int x, int z) { return true; }
    }

    static class SensorMock extends InteractionMock {
        boolean visible = true;
        SensorMock(ServerMock server) { super(server, UUID.randomUUID()); }
        @Override public void setVisibleByDefault(boolean value) { visible = value; }
        @Override public boolean isVisibleByDefault() { return visible; }
    }

    /** Independent unarmored hurt-cooldown model: repeated equal vanilla attacks are suppressed. */
    static class HurtTarget extends ZombieMock {
        double last;
        int hits;
        HurtTarget(ServerMock server) { super(server, UUID.randomUUID()); }
        @Override public double getGravity() { return hasGravity() ? .08 : 0; }
        @Override public float getAirDrag() { return .98f; }
        @Override public double getLastDamage() { return last; }
        @Override public void setLastDamage(double damage) { last = damage; }
        @Override public void damage(double amount, DamageSource source) {
            if (getNoDamageTicks() > 10 && amount <= last) return;
            double applied = getNoDamageTicks() > 10 ? amount - last : amount;
            var event = new EntityDamageByEntityEvent(source.getCausingEntity(), this,
                EntityDamageEvent.DamageCause.ENTITY_ATTACK, source, applied);
            Bukkit.getPluginManager().callEvent(event);
            if (!event.isCancelled()) {
                setHealth(getHealth() - event.getFinalDamage());
                setNoDamageTicks(20);
                last = amount;
                hits++;
            }
        }
    }

    @BeforeEach void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(DmcStylesPlugin.class);
        world = new AimWorld();
        server.addWorld(world);
        player = new TestPlayer(server);
        server.addPlayer(player);
        player.teleport(new Location(world, 0, 65, 0));
        player.getInventory().setItemInMainHand(ItemStack.of(Material.WOODEN_SWORD));
    }

    @AfterEach void stop() {
        for (var p : server.getOnlinePlayers()) for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && !item.isEmpty()) item.editPersistentDataContainer(data ->
                data.remove(new NamespacedKey(plugin, "original_use_v1")));
        }
        MockBukkit.unmock();
    }

    void choose(String style) { assertTrue(server.dispatchCommand(player, "style " + style)); }
    void click() {
        plugin.interact(new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, EquipmentSlot.HAND));
    }
    EntityDamageEvent hit() {
        var e = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.ENTITY_ATTACK,
            DamageSource.builder(DamageType.MACE_SMASH).build(), 12);
        plugin.damage(e);
        return e;
    }
    Interaction sensor() {
        return world.getEntitiesByClass(Interaction.class).stream().findFirst().orElseThrow();
    }
    void sensorClick(Interaction sensor) {
        plugin.interactEntity(new PlayerInteractEntityEvent(player, sensor, EquipmentSlot.HAND));
    }

    @Test void dashAfterPreviousHitSurvivesMovementAndEndsAfterFourTicks() {
        assertFalse(hit().isCancelled());
        player.setNoDamageTicks(18);
        choose("trickster");
        player.setFoodLevel(20);
        click();
        assertEquals(19, player.getFoodLevel());
        assertEquals(.9, player.getVelocity().getZ(), 1.0E-6);
        Location initial = player.getLocation();
        assertTrue(hit().isCancelled());
        for (int i = 0; i < 4; i++) {
            PlayerMoveEvent movement = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(.1, 0, 0));
            server.getPluginManager().callEvent(movement);
            assertFalse(movement.isCancelled());
            assertTrue(hit().isCancelled());
            server.getScheduler().performTicks(1);
        }
        // The mock has no client physics: the plugin must not change coordinates itself.
        assertEquals(initial, player.getLocation());
        assertEquals(.9, player.getVelocity().getZ(), 1.0E-6);
        assertFalse(hit().isCancelled());
        click(); // The half-second recovery is still active.
        assertEquals(19, player.getFoodLevel());
        assertFalse(hit().isCancelled());
        server.getScheduler().performTicks(10);
        click();
        assertEquals(18, player.getFoodLevel());
        assertTrue(hit().isCancelled());
    }

    @Test void dashDoesNotReapplyVelocityAfterVanillaCollisionsStopThePlayer() {
        world.wall = true;
        choose("trickster");
        click();
        player.setLocation(new Location(world, 0, 65, 1.1));
        player.setVelocity(new Vector()); // Simulated native collision with the wall.
        server.getScheduler().performTicks(3);
        assertTrue(hit().isCancelled());
        assertEquals(0, player.getVelocity().getZ(), .001);
        server.getScheduler().performTicks(1);
        assertFalse(hit().isCancelled());
    }

    @Test void emptyHandGuardUsesPrivateSensorAndExpiresAfterHeartbeatStops() {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        choose("royalguard");
        server.getScheduler().performTicks(1);
        Interaction first = sensor();
        assertFalse(first.isVisibleByDefault());
        assertFalse(first.isPersistent());
        sensorClick(first);
        server.getScheduler().performTicks(4);
        sensorClick(first);
        server.getScheduler().performTicks(2);
        assertEquals(6, hit().getFinalDamage());
        assertEquals(0, player.getWalkSpeed());
        assertEquals(0, player.getAttribute(Attribute.MOVEMENT_SPEED).getValue());
        server.getScheduler().performTicks(3);
        assertEquals(12, hit().getFinalDamage());
        server.getScheduler().performTicks(1);
        assertTrue(player.getAttribute(Attribute.MOVEMENT_SPEED).getValue() > 0);
        assertTrue(player.getInventory().getItemInMainHand().isEmpty());
    }

    @Test void sensorIsRemovedWhenAimingAtBlockAndCreatedAgainInAir() {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        choose("royalguard");
        server.getScheduler().performTicks(1);
        assertNotNull(sensor());
        world.solidAim = true;
        server.getScheduler().performTicks(1);
        assertTrue(world.getEntitiesByClass(Interaction.class).isEmpty());
        world.solidAim = false;
        server.getScheduler().performTicks(1);
        assertNotNull(sensor());
    }

    @Test void holdingEmptyHandDoesNotAutomaticallyRestartTricksterWhenCooldownEnds() {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        choose("trickster");
        server.getScheduler().performTicks(1);
        sensorClick(sensor());
        assertTrue(hit().isCancelled());
        for (int i = 1; i <= 16; i++) {
            server.getScheduler().performTicks(1);
            if (i % 4 == 0) sensorClick(sensor());
        }
        assertFalse(hit().isCancelled());
        server.getScheduler().performTicks(5);
        sensorClick(sensor());
        assertTrue(hit().isCancelled());
    }

    @Test void fastDualComboDealsAllThreeHitsDespiteVanillaHurtCooldown() {
        var victim = new HurtTarget(server);
        victim.teleport(new Location(world, 0, 65, 2));
        world.addEntity(victim);
        world.aimed = victim;
        player.getInventory().setItemInOffHand(ItemStack.of(Material.WOODEN_SWORD));
        player.registerAttribute(Attribute.ATTACK_DAMAGE);
        player.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(4);
        choose("swordmaster");
        click();
        assertEquals(1, victim.hits);
        assertEquals(16, victim.getHealth());
        assertFalse(player.hasActiveItem());
        server.getScheduler().performTicks(6);
        assertEquals(1, victim.hits);
        server.getScheduler().performTicks(1);
        assertEquals(2, victim.hits);
        server.getScheduler().performTicks(7);
        assertEquals(3, victim.hits);
        assertEquals(8, victim.getHealth());
        assertEquals(java.util.List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HAND), player.swings);
        assertEquals(java.util.List.of(6, 6, 6), player.swingDurations);
        assertEquals(java.util.List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HAND), player.wornHands);
        assertEquals(java.util.List.of(2, 2, 2), player.wearAmounts);
        assertEquals(4, ((org.bukkit.inventory.meta.Damageable) player.getInventory().getItemInMainHand().getItemMeta()).getDamage());
        assertEquals(2, ((org.bukkit.inventory.meta.Damageable) player.getInventory().getItemInOffHand().getItemMeta()).getDamage());
        click();
        assertEquals(3, victim.hits);
    }

    @Test void dashUsesOneImpulseAddsLiftAndFiresNoTeleportEvents() {
        int[] teleports = {0};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void teleport(org.bukkit.event.player.PlayerTeleportEvent e) {
                if (e.getPlayer() == player) teleports[0]++;
            }
        }, plugin);
        choose("trickster");
        player.setVelocity(new Vector(0, -.4, 0));
        player.setFallDistance(4);
        click();
        assertEquals(-.18, player.getVelocity().getY(), 1.0E-6);
        // A later velocity change (gravity, drag, collision) must survive all timer updates.
        player.setVelocity(new Vector(.1, -.3, .6));
        for (int i = 0; i < 4; i++) {
            server.getScheduler().performTicks(1);
            assertEquals(new Vector(.1, -.3, .6), player.getVelocity());
            assertEquals(4, player.getFallDistance());
        }
        assertEquals(0, teleports[0]);
    }

    private HurtTarget startAirCombo() {
        return startCombo(false);
    }

    private HurtTarget startCombo(boolean onGround) {
        var victim = new HurtTarget(server);
        victim.teleport(new Location(world, 0, 65, 2));
        world.addEntity(victim);
        world.aimed = victim;
        player.getInventory().setItemInOffHand(ItemStack.of(Material.WOODEN_SWORD));
        player.setOnGround(onGround);
        player.setVelocity(new Vector(.2, -.6, .1));
        choose("swordmaster");
        click();
        return victim;
    }

    @Test void dualComboLocksAllMovementAndEquipmentWhileHoveringThenRestoresGravity() {
        player.setFallDistance(4);
        startAirCombo();
        assertFalse(player.hasGravity());
        assertEquals(new Vector(), player.getVelocity());
        assertEquals(0, player.getWalkSpeed());
        assertEquals(0, player.getAttribute(Attribute.MOVEMENT_SPEED).getValue());
        assertNull(player.getVehicle());
        assertTrue(player.getAllowFlight());
        assertTrue(player.isFlying());
        assertEquals(0, player.getFlySpeed());
        var move = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(1, -1, 1));
        move.getTo().setYaw(80);
        server.getPluginManager().callEvent(move);
        assertFalse(move.isCancelled());
        assertEquals(80, move.getTo().getYaw());
        var held = new org.bukkit.event.player.PlayerItemHeldEvent(player, 0, 1);
        plugin.held(held);
        assertTrue(held.isCancelled());
        var swap = new org.bukkit.event.player.PlayerSwapHandItemsEvent(player,
            player.getInventory().getItemInOffHand(), player.getInventory().getItemInMainHand());
        plugin.swap(swap);
        assertTrue(swap.isCancelled());
        server.getScheduler().performTicks(13);
        assertFalse(player.hasGravity());
        assertEquals(new Vector(), player.getVelocity());
        server.getScheduler().performTicks(1);
        assertTrue(player.hasGravity());
        assertFalse(player.isInsideVehicle());
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertTrue(player.getAttribute(Attribute.MOVEMENT_SPEED).getValue() > 0);
        assertEquals(4, player.getFallDistance());
        var after = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(0, -.1, 0));
        server.getPluginManager().callEvent(after);
        assertFalse(after.isCancelled());
    }

    @Test void teleportInterruptsComboAndRestoresGravityImmediately() {
        startAirCombo();
        assertFalse(player.hasGravity());
        player.teleport(new Location(world, 5, 66, 0));
        assertEquals(new Location(world, 5, 66, 0), player.getLocation());
        assertFalse(player.isInsideVehicle());
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertTrue(player.hasGravity());
        assertTrue(player.getAttribute(Attribute.MOVEMENT_SPEED).getValue() > 0);
        assertFalse(player.getPersistentDataContainer().has(new NamespacedKey(plugin, "combo_original_gravity")));
    }

    @Test void comboPreservesAlreadyDisabledGravityAndCleansUpOnCompletion() {
        player.setGravity(false);
        startAirCombo();
        server.getScheduler().performTicks(14);
        assertFalse(player.hasGravity());
        assertFalse(player.getPersistentDataContainer().has(new NamespacedKey(plugin, "combo_original_gravity")));
    }

    @Test void disablingPluginDuringComboRestoresGravityAndMovement() {
        startAirCombo();
        assertFalse(player.hasGravity());
        server.getPluginManager().disablePlugin(plugin);
        assertTrue(player.hasGravity());
        assertTrue(player.getAttribute(Attribute.MOVEMENT_SPEED).getValue() > 0);
        assertEquals(.2f, player.getWalkSpeed());
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertFalse(player.isInsideVehicle());
    }

    private HurtTarget targetAt(double x, double y, double z) {
        var victim = new HurtTarget(server);
        victim.teleport(new Location(world, x, y, z));
        world.addEntity(victim);
        return victim;
    }

    private void startAxe() {
        startAxe(true);
    }

    private void startAxe(boolean onGround) {
        player.getInventory().setItemInMainHand(ItemStack.of(Material.IRON_AXE));
        player.setOnGround(onGround);
        player.registerAttribute(Attribute.ATTACK_DAMAGE);
        player.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(9);
        choose("swordmaster");
        click();
        assertTrue(player.getVelocity().getY() > 0);
    }

    private void completeAxeLanding() {
        player.setOnGround(false);
        player.setLocation(new Location(world, 0, 68, 0));
        server.getScheduler().performTicks(3);
        player.setLocation(new Location(world, 0, 65, 0));
        player.setVelocity(new Vector());
        player.setOnGround(true);
        server.getScheduler().performTicks(1);
    }

    @Test void axeLandsOnceAndHitsElevatedLowerAndEdgeHitboxesAtFullDamage() {
        var elevated = targetAt(0, 68, .6);
        var lower = targetAt(0, 62, -.6);
        var edge = targetAt(1.7, 65, 0);
        var outsideWidth = targetAt(1.9, 65, 0);
        var outsideHeight = targetAt(0, 68.01, 0);
        var outsideBelow = targetAt(0, 59, 0);
        startAxe();
        assertEquals(0, elevated.hits);
        completeAxeLanding();
        for (HurtTarget target : java.util.List.of(elevated, lower, edge)) {
            assertEquals(1, target.hits);
            assertEquals(11, target.getHealth());
        }
        for (HurtTarget target : java.util.List.of(outsideWidth, outsideHeight, outsideBelow)) {
            assertEquals(0, target.hits);
        }
        assertEquals(java.util.List.of(3), player.wearAmounts); // One area impact, not one cost per victim.
        server.getScheduler().performTicks(30);
        assertEquals(1, elevated.hits);
        assertTrue(player.getAttribute(Attribute.MOVEMENT_SPEED).getValue() > 0);
    }

    @Test void axeImpactIgnoresHurtCooldownButRespectsCancelledDamageAndRestoresImmunity() {
        var freshHit = targetAt(0, 65, 1);
        freshHit.setNoDamageTicks(20);
        freshHit.setLastDamage(15);
        var protectedTarget = targetAt(0, 65, -1);
        protectedTarget.setNoDamageTicks(20);
        protectedTarget.setLastDamage(15);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST)
            public void protect(EntityDamageByEntityEvent event) {
                if (event.getEntity() == protectedTarget) event.setCancelled(true);
            }
        }, plugin);
        startAxe();
        completeAxeLanding();
        assertEquals(1, freshHit.hits);
        assertEquals(11, freshHit.getHealth());
        assertEquals(0, protectedTarget.hits);
        assertEquals(20, protectedTarget.getHealth());
        assertEquals(15, protectedTarget.getLastDamage());
        assertTrue(protectedTarget.getNoDamageTicks() > 10);
    }

    @Test void staleGroundFlagDoesNotDetonateAxeWhileAscending() {
        var victim = targetAt(0, 65, 1);
        startAxe();
        // No client movement packet has updated onGround, while the launch impulse is still positive.
        server.getScheduler().performTicks(5);
        assertEquals(0, victim.hits);
        completeAxeLanding();
        assertEquals(1, victim.hits);
    }

    @Test void blockedAxeLaunchHasAnImpactFallbackInsteadOfWaitingTenSeconds() {
        var victim = targetAt(0, 65, 1);
        startAxe();
        player.setVelocity(new Vector()); // e.g. an immediate low ceiling blocked the jump.
        server.getScheduler().performTicks(9);
        assertEquals(0, victim.hits);
        server.getScheduler().performTicks(1);
        assertEquals(1, victim.hits);
    }

    @Test void launcherConsumesTwoDurabilityOnlyForAcceptedHit() {
        var victim = targetAt(0, 65, 2);
        world.aimed = victim;
        player.registerAttribute(Attribute.ATTACK_DAMAGE);
        player.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(4);
        choose("swordmaster");
        click();
        assertEquals(java.util.List.of(2), player.wearAmounts);
        assertEquals(2, ((org.bukkit.inventory.meta.Damageable) player.getInventory().getItemInMainHand().getItemMeta()).getDamage());
    }

    @Test void cancelledDamageDoesNotConsumeWeaponDurability() {
        var victim = targetAt(0, 65, 2);
        world.aimed = victim;
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST) public void protect(EntityDamageByEntityEvent event) {
                if (event.getEntity() == victim) event.setCancelled(true);
            }
        }, plugin);
        choose("swordmaster");
        click();
        assertEquals(0, victim.hits);
        assertTrue(player.wearAmounts.isEmpty());
    }

    @Test void brokenSwordStopsComboAndReleasesHoverImmediately() {
        ItemStack almostBroken = ItemStack.of(Material.WOODEN_SWORD);
        almostBroken.editMeta(meta -> ((org.bukkit.inventory.meta.Damageable) meta)
            .setDamage(Material.WOODEN_SWORD.getMaxDurability() - 1));
        player.getInventory().setItemInMainHand(almostBroken);
        var victim = startAirCombo();
        assertTrue(player.getInventory().getItemInMainHand().isEmpty());
        assertTrue(player.hasGravity());
        server.getScheduler().performTicks(14);
        assertEquals(1, victim.hits);
        assertEquals(java.util.List.of(2), player.wearAmounts);
    }

    @Test void unbreakableAndCreativeWeaponsSkipNativeWearRequest() {
        player.getInventory().getItemInMainHand().editMeta(meta -> meta.setUnbreakable(true));
        WeaponWear.apply(player, EquipmentSlot.HAND, 2);
        assertTrue(player.wearAmounts.isEmpty());
        player.getInventory().setItemInMainHand(ItemStack.of(Material.WOODEN_SWORD));
        player.setGameMode(org.bukkit.GameMode.CREATIVE);
        WeaponWear.apply(player, EquipmentSlot.HAND, 2);
        assertTrue(player.wearAmounts.isEmpty());
    }

    @Test void durabilityEventCancellationIsHonouredAndDoesNotCancelCombo() {
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void protect(org.bukkit.event.player.PlayerItemDamageEvent event) { event.setCancelled(true); }
        }, plugin);
        var victim = startAirCombo();
        server.getScheduler().performTicks(14);
        assertEquals(3, victim.hits);
        assertEquals(0, ((org.bukkit.inventory.meta.Damageable) player.getInventory().getItemInMainHand().getItemMeta()).getDamage());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {0, 1, 20})
    void tricksterAddsOneDirectionalImpulseAndRetainsSubsequentVelocity(int food) {
        choose("trickster");
        player.setFoodLevel(food);
        player.setVelocity(new Vector(.4, -.6, .2));
        click();
        assertEquals(Math.max(0, food - 1), player.getFoodLevel());
        assertEquals(new Vector(.2, -.38, 1.0), player.getVelocity());
        player.setVelocity(new Vector(.08, -.7, .35)); // Simulated gravity/drag after the initial push.
        server.getScheduler().performTicks(15);
        assertEquals(new Vector(.08, -.7, .35), player.getVelocity());
        assertFalse(hit().isCancelled());
    }

    @Test void stunStopsClientWalkingWithoutCorrectionsAndRestoresExternalSpeed() {
        var speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        speed.setBaseValue(.16);
        var external = new org.bukkit.attribute.AttributeModifier(new NamespacedKey("external", "bonus"),
            .02, org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER);
        speed.addTransientModifier(external);
        double before = speed.getValue();
        targetAt(0, 65, 1);
        startAxe();
        completeAxeLanding();
        assertEquals(.16, speed.getBaseValue());
        assertEquals(0, speed.getValue());
        assertEquals(0, player.getWalkSpeed());
        assertNotNull(speed.getModifier(external.getKey()));
        var move = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(1, 0, 0));
        server.getPluginManager().callEvent(move);
        assertFalse(move.isCancelled());
        server.getScheduler().performTicks(30);
        assertEquals(before, speed.getValue());
        assertNotNull(speed.getModifier(external.getKey()));
    }

    @Test void groundedStunDoesNotResendVelocityOrCorrectMovementAndLookPackets() {
        startAxe();
        completeAxeLanding();
        int velocityUpdates = player.velocityUpdates;
        int[] teleports = {0};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void teleport(org.bukkit.event.player.PlayerTeleportEvent event) {
                if (event.getPlayer() == player) teleports[0]++;
            }
        }, plugin);
        for (int i = 0; i < 29; i++) {
            var destination = player.getLocation();
            destination.setYaw(i * 12);
            destination.setPitch(i - 15);
            var look = new PlayerMoveEvent(player, player.getLocation(), destination);
            server.getPluginManager().callEvent(look);
            assertFalse(look.isCancelled());
            assertEquals(destination, look.getTo());
            server.getScheduler().performTicks(1);
            assertEquals(0, player.getWalkSpeed());
        }
        assertEquals(velocityUpdates, player.velocityUpdates);
        assertEquals(0, teleports[0]);
        server.getScheduler().performTicks(1);
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void hoveringDoesNotResendVelocityOrAbilitiesAndCannotToggleFlightOff() {
        player.setFallDistance(7);
        startAirCombo();
        int velocityUpdates = player.velocityUpdates;
        int flightUpdates = player.flightUpdates;
        var toggle = new org.bukkit.event.player.PlayerToggleFlightEvent(player, false);
        server.getPluginManager().callEvent(toggle);
        assertTrue(toggle.isCancelled());
        server.getScheduler().performTicks(13);
        assertEquals(velocityUpdates, player.velocityUpdates);
        assertEquals(flightUpdates, player.flightUpdates);
        assertNull(player.getVehicle());
        player.setFallDistance(0); // Vanilla flight resets fall distance; the saved distance must survive.
        server.getScheduler().performTicks(1);
        assertFalse(player.isInsideVehicle());
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertEquals(7, player.getFallDistance());
    }

    @Test void comboDoesNotUseMountEventsEvenWhenAnotherPluginDisallowsVehicles() {
        int[] mounts = {0};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void mount(org.bukkit.event.entity.EntityMountEvent event) {
                if (event.getEntity() == player) { mounts[0]++; event.setCancelled(true); }
            }
        }, plugin);
        HurtTarget victim = startAirCombo();
        assertEquals(1, victim.hits);
        assertEquals(0, mounts[0]);
        assertFalse(player.isInsideVehicle());
        assertFalse(player.hasGravity());
        assertEquals(0, player.getWalkSpeed());
        assertTrue(world.getEntities().stream().noneMatch(entity -> entity instanceof org.bukkit.entity.ArmorStand));
        server.getScheduler().performTicks(14);
        assertEquals(3, victim.hits);
        assertFalse(player.isInsideVehicle());
    }

    @Test void gameModeChangeInterruptsComboAndRestoresMovementInsteadOfCorrectingPosition() {
        HurtTarget victim = startAirCombo();
        var change = new org.bukkit.event.player.PlayerGameModeChangeEvent(player, org.bukkit.GameMode.CREATIVE);
        server.getPluginManager().callEvent(change);
        assertFalse(player.isInsideVehicle());
        assertTrue(player.hasGravity());
        assertEquals(.2f, player.getWalkSpeed());
        server.getScheduler().performTicks(14);
        assertEquals(1, victim.hits);
    }

    @Test void cancelledTeleportKeepsHoverUntilComboActuallyEnds() {
        startAirCombo();
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void teleport(org.bukkit.event.player.PlayerTeleportEvent event) {
                if (event.getPlayer() == player) event.setCancelled(true);
            }
        }, plugin);
        assertFalse(player.teleport(new Location(world, 5, 66, 0)));
        assertNull(player.getVehicle());
        assertTrue(player.isFlying());
        assertFalse(player.hasGravity());
        server.getScheduler().performTicks(14);
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertTrue(player.hasGravity());
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void deathDuringHoverRestoresFlightAndSpeedWithoutMovingThePlayer() {
        startAirCombo();
        Location location = player.getLocation();
        plugin.death(new org.bukkit.event.entity.PlayerDeathEvent(player,
            DamageSource.builder(DamageType.GENERIC).build(), new java.util.ArrayList<>(), 0, (String) null));
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertFalse(player.isInsideVehicle());
        assertTrue(player.hasGravity());
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(location, player.getLocation());
    }

    @Test void comboExitNeedsNoTeleportAndPreservesLookAndSavedFallDistance() {
        player.setFallDistance(9);
        startAirCombo();
        Location look = player.getLocation();
        look.setYaw(135);
        look.setPitch(-25);
        player.setLocation(look);
        int[] teleports = {0};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void teleport(org.bukkit.event.player.PlayerTeleportEvent event) {
                if (event.getPlayer() == player) teleports[0]++;
            }
        }, plugin);
        player.setFallDistance(0);
        server.getScheduler().performTicks(13);
        assertEquals(0, teleports[0]);
        server.getScheduler().performTicks(1);
        assertEquals(0, teleports[0]);
        assertEquals(look, player.getLocation());
        assertEquals(9, player.getFallDistance());
        assertTrue(player.hasGravity());
        assertEquals(.2f, player.getWalkSpeed());
        assertFalse(player.isInsideVehicle());
    }

    @Test void axeCanLaunchInMidairOnceAndStillImpactsOnlyWhenLanding() {
        var victim = targetAt(0, 65, 1);
        player.setVelocity(new Vector(.15, -.7, .2));
        player.setFallDistance(8);
        startAxe(false);
        assertEquals(.15, player.getVelocity().getX());
        assertEquals(.2, player.getVelocity().getZ());
        assertTrue(player.getVelocity().getY() > 0);
        int updates = player.velocityUpdates;
        click();
        assertEquals(updates, player.velocityUpdates); // No repeated aerial boosts while the move is active.
        server.getScheduler().performTicks(5);
        assertEquals(0, victim.hits);
        assertFalse(player.isInsideVehicle());
        completeAxeLanding();
        assertEquals(1, victim.hits);
        assertEquals(0, player.getWalkSpeed());
        server.getScheduler().performTicks(30);
        assertEquals(1, victim.hits);
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void axeStunAllowsSlotHandAndInventoryChangesButKeepsMovementAndJumpLocked() {
        // With the style hotkey disabled, native offhand swap remains available during axe stun.
        plugin.getConfig().set("style-hotkey.enabled", false);
        startAxe();
        var airborneSlot = new org.bukkit.event.player.PlayerItemHeldEvent(player, 0, 1);
        server.getPluginManager().callEvent(airborneSlot);
        assertTrue(airborneSlot.isCancelled());
        completeAxeLanding();
        var held = new org.bukkit.event.player.PlayerItemHeldEvent(player, 0, 1);
        server.getPluginManager().callEvent(held);
        assertFalse(held.isCancelled());
        var swap = new org.bukkit.event.player.PlayerSwapHandItemsEvent(player,
            ItemStack.of(Material.SHIELD), player.getInventory().getItemInMainHand());
        server.getPluginManager().callEvent(swap);
        assertFalse(swap.isCancelled());
        var view = new org.mockbukkit.mockbukkit.inventory.PlayerInventoryViewMock(player,
            server.createInventory(player, 9));
        var inventory = new org.bukkit.event.inventory.InventoryClickEvent(view,
            org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, 9,
            org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(inventory);
        assertFalse(inventory.isCancelled());
        player.getInventory().setItemInMainHand(ItemStack.of(Material.DIAMOND_SWORD));
        var jump = new com.destroystokyo.paper.event.player.PlayerJumpEvent(player,
            player.getLocation(), player.getLocation().add(0, .42, 0));
        server.getPluginManager().callEvent(jump);
        assertTrue(jump.isCancelled());
        click(); // Switching equipment cannot start a second ability in the remaining stun.
        assertTrue(player.swings.isEmpty());
        assertEquals(0, player.getWalkSpeed());
        server.getScheduler().performTicks(29);
        assertEquals(0, player.getWalkSpeed());
        server.getScheduler().performTicks(1);
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void comboNeverCreatesAVehicleForThePlayerOrAnyObserver() {
        var observer = new TestPlayer(server);
        server.addPlayer(observer);
        observer.teleport(player.getLocation().clone().add(2, 0, 0));
        startAirCombo();
        assertNull(player.getVehicle());
        assertTrue(world.getEntities().stream().noneMatch(entity -> entity instanceof org.bukkit.entity.ArmorStand));
        assertTrue(observer.canSee((Entity) player));
        var lateObserver = new TestPlayer(server);
        server.addPlayer(lateObserver);
        assertTrue(lateObserver.canSee((Entity) player));
        server.getScheduler().performTicks(14);
        assertNull(player.getVehicle());
        assertTrue(world.getEntities().stream().noneMatch(entity -> entity instanceof org.bukkit.entity.ArmorStand));
    }

    private void enableDebug() {
        player.setOp(true);
        assertTrue(server.dispatchCommand(player, "style debug on"));
    }

    private String lastActionBar() {
        net.kyori.adventure.text.Component last = null, message;
        while ((message = player.nextActionBar()) != null) last = message;
        return last == null ? null : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(last);
    }

    @Test void debugDashBarFillsAtActualCooldownAndDisappearsAfterReady() {
        plugin.getConfig().set("hud.enabled", false);
        enableDebug();
        choose("trickster");
        click();
        assertTrue(lastActionBar().contains("▱".repeat(20)));
        server.getScheduler().performTicks(7);
        String half = lastActionBar();
        assertTrue(half.contains("▰".repeat(10) + "▱".repeat(10)));
        assertFalse(half.contains("ГОТОВО"));
        click(); // Rejected activation shows a warning without erasing or restarting the bar.
        assertTrue(lastActionBar().contains("▰".repeat(10) + "▱".repeat(10)));
        server.getScheduler().performTicks(7);
        String ready = lastActionBar();
        assertTrue(ready.contains("ГОТОВО"));
        assertFalse(ready.contains("восстановление"));
        server.getScheduler().performTicks(20);
        assertEquals("", lastActionBar());
        click();
        assertTrue(lastActionBar().contains("▱".repeat(20)));
    }

    @Test void debugAxeBarWaitsForLandingThenTracksStunEvenAfterSwitchingItem() {
        enableDebug();
        startAxe(false);
        assertTrue(lastActionBar().contains("до приземления"));
        server.getScheduler().performTicks(8);
        assertTrue(lastActionBar().contains("до приземления"));
        completeAxeLanding();
        assertTrue(lastActionBar().contains("▱".repeat(20)));
        player.getInventory().setItemInMainHand(ItemStack.of(Material.DIAMOND_SWORD));
        server.getScheduler().performTicks(15);
        assertTrue(lastActionBar().contains("▰".repeat(10) + "▱".repeat(10)));
        assertEquals(0, player.getWalkSpeed());
        server.getScheduler().performTicks(15);
        assertTrue(lastActionBar().contains("ГОТОВО"));
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void debugComboBarIncludesRecoveryAndOffStopsAllUpdates() {
        plugin.getConfig().set("hud.enabled", false);
        enableDebug();
        startAirCombo();
        assertTrue(lastActionBar().contains("Два меча"));
        server.getScheduler().performTicks(14);
        assertTrue(player.hasGravity());
        String afterCombo = lastActionBar();
        assertTrue(afterCombo.contains("1.5 с"));
        assertFalse(afterCombo.contains("ГОТОВО"));
        server.getScheduler().performTicks(30);
        assertTrue(lastActionBar().contains("ГОТОВО"));
        server.dispatchCommand(player, "style debug off");
        assertEquals("", lastActionBar());
        server.getScheduler().performTicks(25);
        assertNull(lastActionBar());
    }

    @Test void debugCanBeEnabledDuringCooldownAndStyleSwitchKeepsOriginalTimer() {
        plugin.getConfig().set("hud.enabled", false);
        choose("trickster");
        click();
        server.getScheduler().performTicks(4);
        assertNull(lastActionBar());
        enableDebug();
        server.getScheduler().performTicks(1);
        assertTrue(lastActionBar().contains("Trickster"));
        choose("off");
        assertEquals("", lastActionBar());
        server.getScheduler().performTicks(2);
        choose("trickster");
        assertTrue(lastActionBar().contains("▰".repeat(10) + "▱".repeat(10)));
    }

    @Test void debugSingleSwordReachesReadyAtItsActualTwentyTickCooldown() {
        enableDebug();
        world.aimed = targetAt(0, 65, 2);
        choose("swordmaster");
        click();
        assertTrue(lastActionBar().contains("Меч ["));
        server.getScheduler().performTicks(19);
        assertFalse(lastActionBar().contains("ГОТОВО"));
        server.getScheduler().performTicks(1);
        assertTrue(lastActionBar().contains("ГОТОВО"));
    }

    @Test void debugRoyalguardWaitsForReleaseThenTracksItsRecovery() {
        enableDebug();
        choose("royalguard");
        click();
        assertTrue(lastActionBar().contains("Royalguard · блок"));
        server.getScheduler().performTicks(5);
        assertFalse(lastActionBar().contains("ГОТОВО"));
        plugin.release(new io.papermc.paper.event.player.PlayerStopUsingItemEvent(player,
            player.getInventory().getItemInMainHand(), 5));
        assertTrue(lastActionBar().contains("▱".repeat(20)));
        server.getScheduler().performTicks(1);
        assertTrue(lastActionBar().contains("ГОТОВО"));
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void groundedComboDoesNotEnableFlightOrCreateAPassengerPose() {
        int updates = player.flightUpdates;
        startCombo(true);
        assertNull(player.getVehicle());
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertEquals(0, player.getWalkSpeed());
        server.getScheduler().performTicks(13);
        assertEquals(updates, player.flightUpdates);
        assertFalse(player.isFlying());
        server.getScheduler().performTicks(1);
        assertFalse(player.getAllowFlight());
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void groundedComboSwitchesToZeroSpeedFlightIfItBecomesAirborne() {
        startCombo(true);
        assertFalse(player.isFlying());
        player.setOnGround(false); // e.g. a supporting block was removed while hovering.
        server.getScheduler().performTicks(1);
        assertTrue(player.isFlying());
        assertEquals(0, player.getFlySpeed());
        assertNull(player.getVehicle());
        player.setOnGround(true);
        server.getScheduler().performTicks(1);
        assertFalse(player.isFlying());
        assertEquals(0, player.getWalkSpeed());
        server.getScheduler().performTicks(12);
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
    }

    @Test void hoveringRestoresAnExistingFlightPermissionAndCustomFlightSpeed() {
        player.setAllowFlight(true);
        player.setFlySpeed(.35f);
        startAirCombo();
        assertTrue(player.isFlying());
        assertEquals(0, player.getFlySpeed());
        server.getScheduler().performTicks(14);
        assertTrue(player.getAllowFlight());
        assertFalse(player.isFlying());
        assertEquals(.35f, player.getFlySpeed());
        assertFalse(player.getPersistentDataContainer().has(new NamespacedKey(plugin, "combo_original_fly_speed")));
    }

    @Test void quitDuringHoverRestoresFlightAndGravityWithoutAPositionChange() {
        player.setFlySpeed(.3f);
        startAirCombo();
        Location before = player.getLocation();
        plugin.quit(new org.bukkit.event.player.PlayerQuitEvent(player, (String) null));
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertEquals(.3f, player.getFlySpeed());
        assertTrue(player.hasGravity());
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(before, player.getLocation());
    }

    @Test void persistedHoverAbilitiesCanBeRecoveredAfterTheControllerIsLost() {
        player.setOnGround(false);
        player.setFlySpeed(.25f);
        player.setFallDistance(11);
        var interrupted = new ComboHover(plugin);
        assertTrue(interrupted.begin(player));
        assertTrue(player.isFlying());
        player.setFallDistance(0);
        var recovered = new ComboHover(plugin);
        recovered.restore(player);
        assertFalse(player.isFlying());
        assertFalse(player.getAllowFlight());
        assertEquals(.25f, player.getFlySpeed());
        assertEquals(11, player.getFallDistance());
        recovered.restore(player);
        assertEquals(.25f, player.getFlySpeed());
        assertFalse(player.getPersistentDataContainer().has(new NamespacedKey(plugin, "combo_original_allow_flight")));
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> blockPriorityCases() {
        return java.util.stream.Stream.of("trickster", "royalguard", "swordmaster")
            .flatMap(style -> java.util.stream.Stream.of(Material.AIR, Material.WOODEN_SWORD, Material.IRON_AXE)
                .filter(item -> !style.equals("swordmaster") || item != Material.AIR)
                .map(item -> org.junit.jupiter.params.provider.Arguments.of(style, item)));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("blockPriorityCases")
    void functionalEntitiesKeepBothNativeInteractionEventsAcrossStylesAndHands(String style, Material item) {
        player.getInventory().setItemInMainHand(item == Material.AIR ? ItemStack.empty() : ItemStack.of(item));
        choose(style);
        int velocityUpdates = player.velocityUpdates;
        for (var type : java.util.List.of(org.bukkit.entity.EntityType.HORSE, org.bukkit.entity.EntityType.DONKEY,
            org.bukkit.entity.EntityType.CAMEL, org.bukkit.entity.EntityType.LLAMA, org.bukkit.entity.EntityType.STRIDER,
            org.bukkit.entity.EntityType.HAPPY_GHAST, org.bukkit.entity.EntityType.VILLAGER,
            org.bukkit.entity.EntityType.WANDERING_TRADER, org.bukkit.entity.EntityType.WOLF, org.bukkit.entity.EntityType.CAT,
            org.bukkit.entity.EntityType.ALLAY, org.bukkit.entity.EntityType.ARMOR_STAND,
            org.bukkit.entity.EntityType.OAK_BOAT, org.bukkit.entity.EntityType.MINECART,
            org.bukkit.entity.EntityType.INTERACTION)) {
            var entity = world.spawnEntity(new Location(world, 0, 65, 2), type);
            if (entity instanceof org.bukkit.entity.Steerable mount) mount.setSaddle(true);
            if (entity instanceof org.bukkit.entity.Tameable pet && !(entity instanceof org.bukkit.entity.Vehicle)) pet.setOwner(player);
            for (boolean sneaking : new boolean[]{false, true}) {
                player.setSneaking(sneaking);
                for (var hand : java.util.List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND)) {
                    var at = new org.bukkit.event.player.PlayerInteractAtEntityEvent(player, entity, new Vector(), hand);
                    var interact = new PlayerInteractEntityEvent(player, entity, hand);
                    server.getPluginManager().callEvent(at);
                    server.getPluginManager().callEvent(interact);
                    assertFalse(at.isCancelled(), type + " must preserve precise native interaction");
                    assertFalse(interact.isCancelled(), type + " must preserve native interaction");
                    assertEquals(velocityUpdates, player.velocityUpdates);
                    assertEquals(.2f, player.getWalkSpeed());
                    assertFalse(hit().isCancelled());
                    assertTrue(player.swings.isEmpty());
                }
            }
            entity.remove();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("blockPriorityCases")
    void entityUseItemFallbackDoesNotActivateOrSpendTheStyleCooldown(String style, Material item) {
        player.getInventory().setItemInMainHand(item == Material.AIR ? ItemStack.empty() : ItemStack.of(item));
        choose(style);
        world.aimed = (LivingEntity) world.spawnEntity(new Location(world, 0, 65, 2), org.bukkit.entity.EntityType.HORSE);
        for (boolean sneaking : new boolean[]{false, true}) {
            player.setSneaking(sneaking);
            var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR,
                player.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, EquipmentSlot.HAND);
            server.getPluginManager().callEvent(event);
            assertEquals(Event.Result.DENY, event.useItemInHand());
            assertFalse(hit().isCancelled());
            assertEquals(.2f, player.getWalkSpeed());
            assertEquals(new Vector(), player.getVelocity());
            assertTrue(player.swings.isEmpty());
        }
        player.setSneaking(false);
        world.aimed = style.equals("swordmaster") && item == Material.WOODEN_SWORD ? targetAt(0, 65, 2) : null;
        click();
        if (style.equals("royalguard")) assertEquals(0, player.getWalkSpeed());
        else if (style.equals("trickster")) assertTrue(hit().isCancelled());
        else if (item == Material.IRON_AXE) assertTrue(player.getVelocity().getY() > 0);
        else assertTrue(world.aimed.getVelocity().getY() > 0);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"trickster", "royalguard"})
    void staleEmptyHandSensorCannotStartAnAbilityWhenAimingAtAHorse(String style) {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        choose(style);
        server.getScheduler().performTicks(1);
        Interaction stale = sensor();
        world.aimed = (LivingEntity) world.spawnEntity(new Location(world, 0, 65, 2), org.bukkit.entity.EntityType.HORSE);
        sensorClick(stale);
        assertFalse(stale.isValid());
        assertFalse(hit().isCancelled());
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(new Vector(), player.getVelocity());
    }

    @Test void entityPriorityDoesNotCancelProtectionOrStartAbilitiesOnDeniedInteractions() {
        choose("trickster");
        var horse = world.spawnEntity(new Location(world, 0, 65, 2), org.bukkit.entity.EntityType.HORSE);
        for (var entity : java.util.List.of(horse, targetAt(0, 65, 2))) {
            var event = new PlayerInteractEntityEvent(player, entity, EquipmentSlot.HAND);
            event.setCancelled(true);
            server.getPluginManager().callEvent(event);
            assertTrue(event.isCancelled());
            assertFalse(hit().isCancelled());
            assertEquals(new Vector(), player.getVelocity());
        }
    }

    @Test void combatEntityStillAcceptsRightClickAbilities() {
        choose("trickster");
        var event = new PlayerInteractEntityEvent(player, targetAt(0, 65, 2), EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);
        assertTrue(event.isCancelled());
        assertTrue(hit().isCancelled());
        assertTrue(player.getVelocity().getZ() > 0);
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> golemAbilityCases() {
        return java.util.stream.Stream.of(false, true).flatMap(snow -> blockPriorityCases().flatMap(args ->
            java.util.stream.Stream.of("entity", "precise", "fallback").map(input ->
                org.junit.jupiter.params.provider.Arguments.of(args.get()[0], args.get()[1], snow, input))));
    }

    private LivingEntity golem(boolean snow) {
        LivingEntity target = snow ? new org.mockbukkit.mockbukkit.entity.SnowmanMock(server, UUID.randomUUID()) {
            @Override public double getGravity() { return .08; }
            @Override public float getAirDrag() { return .98f; }
            @Override public double getLastDamage() { return 0; }
            @Override public void setLastDamage(double value) {}
            @Override public void damage(double amount, DamageSource source) { simpleHit(this, amount, source); }
        } : new org.mockbukkit.mockbukkit.entity.IronGolemMock(server, UUID.randomUUID()) {
            @Override public double getGravity() { return .08; }
            @Override public float getAirDrag() { return .98f; }
            @Override public double getLastDamage() { return 0; }
            @Override public void setLastDamage(double value) {}
            @Override public void damage(double amount, DamageSource source) { simpleHit(this, amount, source); }
        };
        target.teleport(new Location(world, 0, 65, 2));
        world.addEntity(target);
        return target;
    }

    private void simpleHit(LivingEntity target, double amount, DamageSource source) {
        var event = new EntityDamageByEntityEvent(source.getCausingEntity(), target,
            EntityDamageEvent.DamageCause.ENTITY_ATTACK, source, amount);
        server.getPluginManager().callEvent(event);
        if (!event.isCancelled()) target.setHealth(Math.max(0, target.getHealth() - event.getFinalDamage()));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("golemAbilityCases")
    void golemsAcceptAbilitiesAcrossStylesWeaponsAndAllInputPaths(String style, Material item, boolean snow, String input) {
        player.getInventory().setItemInMainHand(item == Material.AIR ? ItemStack.empty() : ItemStack.of(item));
        choose(style);
        player.setOnGround(true);
        world.aimed = golem(snow);
        assertFalse(EntityInteractionPriority.functional(player, world.aimed));
        if (input.equals("fallback")) click();
        else {
            PlayerInteractEntityEvent event = input.equals("precise")
                ? new org.bukkit.event.player.PlayerInteractAtEntityEvent(player, world.aimed, new Vector(), EquipmentSlot.HAND)
                : new PlayerInteractEntityEvent(player, world.aimed, EquipmentSlot.HAND);
            server.getPluginManager().callEvent(event);
            assertTrue(event.isCancelled());
        }
        if (style.equals("trickster")) { assertTrue(hit().isCancelled()); assertTrue(player.getVelocity().getZ() > 0); }
        else if (style.equals("royalguard")) assertEquals(0, player.getWalkSpeed());
        else if (item == Material.IRON_AXE) assertTrue(player.getVelocity().getY() > 0);
        else { assertTrue(world.aimed.getHealth() < world.aimed.getMaxHealth()); assertTrue(world.aimed.getVelocity().getY() > 0); }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"trickster", "royalguard"})
    void emptyHandSensorMayHandOffToAGolemWithoutBlockingTheAbility(String style) {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        choose(style);
        server.getScheduler().performTicks(1);
        Interaction stale = sensor();
        world.aimed = golem(false);
        sensorClick(stale);
        if (style.equals("royalguard")) assertEquals(0, player.getWalkSpeed());
        else assertTrue(hit().isCancelled());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"swordmaster", "trickster", "royalguard"})
    void repairFeedAndShearItemsKeepNativeEntityInteractions(String style) {
        for (var pair : java.util.Map.of(Material.IRON_INGOT, org.bukkit.entity.EntityType.IRON_GOLEM,
            Material.SHEARS, org.bukkit.entity.EntityType.SNOW_GOLEM, Material.WHEAT, org.bukkit.entity.EntityType.COW).entrySet()) {
            player.getInventory().setItemInMainHand(ItemStack.of(pair.getKey()));
            choose(style);
            var mob = world.spawnEntity(new Location(world, 0, 65, 2), pair.getValue());
            for (var hand : java.util.List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND)) {
                var event = new PlayerInteractEntityEvent(player, mob, hand);
                server.getPluginManager().callEvent(event);
                assertFalse(event.isCancelled());
            }
            assertEquals(new Vector(), player.getVelocity());
            assertEquals(.2f, player.getWalkSpeed());
        }
    }

    @Test void offhandFeedItemIsNotBlockedByAnUnavailableMainHandAbility() {
        choose("trickster");
        player.getInventory().setItemInOffHand(ItemStack.of(Material.WHEAT));
        var cow = world.spawnEntity(new Location(world, 0, 65, 2), org.bukkit.entity.EntityType.COW);
        var event = new PlayerInteractEntityEvent(player, cow, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);
        assertFalse(event.isCancelled());
        assertFalse(hit().isCancelled());
        assertEquals(new Vector(), player.getVelocity());
    }

    @Test void idleAnimalsAndWildPetsAreCombatTargetsButOwnedPetsAndSaddledMountsKeepNativeUse() {
        for (var type : java.util.List.of(org.bukkit.entity.EntityType.COW, org.bukkit.entity.EntityType.SHEEP,
            org.bukkit.entity.EntityType.DOLPHIN, org.bukkit.entity.EntityType.ZOMBIE, org.bukkit.entity.EntityType.PIG,
            org.bukkit.entity.EntityType.STRIDER, org.bukkit.entity.EntityType.WOLF, org.bukkit.entity.EntityType.CAT)) {
            var mob = world.spawnEntity(new Location(world, 0, 65, 2), type);
            assertFalse(EntityInteractionPriority.functional(player, mob), type.toString());
            if (mob instanceof org.bukkit.entity.Tameable pet) {
                pet.setOwner(player);
                assertTrue(EntityInteractionPriority.functional(player, mob));
            }
            if (mob instanceof org.bukkit.entity.Steerable mount) {
                mount.setSaddle(true);
                assertTrue(EntityInteractionPriority.functional(player, mob));
            }
        }
    }

    @Test void functionalEntityAimRespectsReachVisibilityAndBlockingGeometry() {
        // Model the ray's reach explicitly: WorldMock has no real entity ray tracer.
        world = new AimWorld() {
            @Override public RayTraceResult rayTraceEntities(Location eye, Vector direction, double reach,
                    double size, Predicate<? super Entity> filter) {
                return aimed != null && eye.distance(aimed.getLocation()) <= reach
                    ? super.rayTraceEntities(eye, direction, reach, size, filter) : null;
            }
        };
        server.addWorld(world);
        player.teleport(new Location(world, 0, 65, 0));
        world.aimed = (LivingEntity) world.spawnEntity(new Location(world, 0, 65, 2), org.bukkit.entity.EntityType.HORSE);
        assertTrue(EntityInteractionPriority.aimedAt(player, entity -> false));
        assertFalse(EntityInteractionPriority.aimedAt(player, entity -> entity == world.aimed));
        world.solidAim = true;
        assertFalse(EntityInteractionPriority.aimedAt(player, entity -> false));
        world.solidAim = false;
        player.hideEntity(plugin, world.aimed);
        assertFalse(EntityInteractionPriority.aimedAt(player, entity -> false));
        player.showEntity(plugin, world.aimed);
        world.aimed.teleport(new Location(world, 0, 65, 4));
        assertFalse(EntityInteractionPriority.aimedAt(player, entity -> false));
        player.entityReach = new org.mockbukkit.mockbukkit.attribute.AttributeInstanceMock(Attribute.ENTITY_INTERACTION_RANGE, 6);
        assertTrue(EntityInteractionPriority.aimedAt(player, entity -> false));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("blockPriorityCases")
    void functionalBlocksHavePriorityAcrossStylesItemsAndSneaking(String style, Material item) {
        player.getInventory().setItemInMainHand(item == Material.AIR ? ItemStack.empty() : ItemStack.of(item));
        choose(style);
        var block = world.getBlockAt(0, 65, 1);
        int velocityUpdates = player.velocityUpdates;
        for (Material type : java.util.List.of(Material.CHEST, Material.ENDER_CHEST, Material.BARREL,
            Material.CRAFTING_TABLE, Material.FURNACE, Material.OAK_DOOR, Material.OAK_TRAPDOOR,
            Material.STONE_BUTTON, Material.LEVER, Material.ANVIL, Material.OAK_SIGN)) {
            block.setType(type);
            for (boolean sneak : new boolean[]{false, true}) {
                // Trickster's new explicit Shift+RMB command teleports instead; covered separately.
                if (style.equals("trickster") && sneak) continue;
                player.setSneaking(sneak);
                var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                    player.getInventory().getItemInMainHand(), block, org.bukkit.block.BlockFace.NORTH, EquipmentSlot.HAND);
                Event.Result nativePermission = event.useInteractedBlock();
                server.getPluginManager().callEvent(event);
                assertEquals(nativePermission, event.useInteractedBlock(), type + " must keep its native block action");
                assertEquals(Event.Result.DENY, event.useItemInHand(), type + " must not start native sword holding");
                assertEquals(velocityUpdates, player.velocityUpdates);
                assertEquals(.2f, player.getWalkSpeed());
                assertFalse(hit().isCancelled());
                assertTrue(player.swings.isEmpty());
            }
        }
        // None of those clicks must spend a cooldown or an empty-hand press heartbeat.
        player.setSneaking(false);
        if (style.equals("swordmaster") && item == Material.WOODEN_SWORD) world.aimed = targetAt(0, 65, 2);
        click();
        if (style.equals("royalguard")) assertEquals(0, player.getWalkSpeed());
        else if (style.equals("trickster")) assertTrue(hit().isCancelled());
        else if (item == Material.IRON_AXE) assertTrue(player.getVelocity().getY() > 0);
        else assertTrue(world.aimed.getVelocity().getY() > 0);
    }

    @Test void functionalBlockPriorityPreservesProtectionDenialsForBothHands() {
        choose("trickster");
        var block = world.getBlockAt(0, 65, 1);
        block.setType(Material.CHEST);
        for (EquipmentSlot hand : java.util.List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND)) {
            var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                player.getInventory().getItemInMainHand(), block, org.bukkit.block.BlockFace.NORTH, hand);
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
            server.getPluginManager().callEvent(event);
            assertEquals(Event.Result.DENY, event.useInteractedBlock());
            assertEquals(Event.Result.DENY, event.useItemInHand());
            assertFalse(hit().isCancelled());
            assertEquals(new Vector(), player.getVelocity());
        }
    }

    @Test void airUseFallbackWhileAimingAtFunctionalBlockCannotTriggerTheStyle() {
        choose("trickster");
        var block = world.getBlockAt(0, 65, 1);
        block.setType(Material.CRAFTING_TABLE);
        world.aimedBlock = block;
        click();
        assertFalse(hit().isCancelled());
        assertEquals(new Vector(), player.getVelocity());
        world.aimedBlock = null;
        click();
        assertTrue(hit().isCancelled());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"trickster", "royalguard"})
    void staleEmptyHandSensorCannotActivateAbilityAfterTurningToFunctionalBlock(String style) {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        choose(style);
        server.getScheduler().performTicks(1);
        Interaction stale = sensor();
        var block = world.getBlockAt(0, 65, 1);
        block.setType(Material.CHEST);
        world.aimedBlock = block; // Camera turned before the next sensor update.
        sensorClick(stale);
        assertFalse(stale.isValid());
        assertFalse(hit().isCancelled());
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(new Vector(), player.getVelocity());
        world.aimedBlock = null;
        click();
        if (style.equals("royalguard")) assertEquals(0, player.getWalkSpeed());
        else assertTrue(hit().isCancelled());
    }

    @Test void ordinaryStoneBlockStillAllowsCombatActivation() {
        choose("trickster");
        var block = world.getBlockAt(0, 65, 1);
        block.setType(Material.STONE);
        var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
            player.getInventory().getItemInMainHand(), block, org.bukkit.block.BlockFace.NORTH, EquipmentSlot.HAND);
        server.getPluginManager().callEvent(event);
        assertEquals(Event.Result.DENY, event.useInteractedBlock());
        assertTrue(hit().isCancelled());
        assertTrue(player.getVelocity().getZ() > 0);
    }
}
