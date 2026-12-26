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
import org.mockbukkit.mockbukkit.entity.PlayerMock;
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
    static class TestPlayer extends PlayerMock {
        final java.util.List<EquipmentSlot> swings = new java.util.ArrayList<>();
        final java.util.List<Integer> swingDurations = new java.util.ArrayList<>();
        final java.util.List<EquipmentSlot> wornHands = new java.util.ArrayList<>();
        final java.util.List<Integer> wearAmounts = new java.util.ArrayList<>();
        TestPlayer(ServerMock server) { super(server, "Fighter"); }
        @Override public double getGravity() { return hasGravity() ? .08 : 0; }
        @Override public float getAirDrag() { return .98f; }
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
            return new Input() {
                public boolean isForward() { return false; }
                public boolean isBackward() { return false; }
                public boolean isLeft() { return false; }
                public boolean isRight() { return false; }
                public boolean isJump() { return false; }
                public boolean isSneak() { return false; }
                public boolean isSprint() { return false; }
            };
        }
    }

    static class AimWorld extends WorldMock {
        LivingEntity aimed;
        boolean solidAim;
        boolean wall;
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
        click();
        assertEquals(.9, player.getVelocity().getZ(), 1.0E-6);
        Location initial = player.getLocation();
        assertTrue(hit().isCancelled());
        for (int i = 0; i < 4; i++) {
            PlayerMoveEvent movement = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(.1, 0, 0));
            plugin.move(movement);
            assertFalse(movement.isCancelled());
            assertTrue(hit().isCancelled());
            server.getScheduler().performTicks(1);
        }
        // The mock has no client physics: the plugin must not change coordinates itself.
        assertEquals(initial, player.getLocation());
        assertEquals(.9, player.getVelocity().getZ(), 1.0E-6);
        assertFalse(hit().isCancelled());
        click(); // The half-second recovery is still active.
        assertFalse(hit().isCancelled());
        server.getScheduler().performTicks(10);
        click();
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
        assertEquals(player.getAttribute(Attribute.MOVEMENT_SPEED).getBaseValue(), player.getAttribute(Attribute.MOVEMENT_SPEED).getValue());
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
        var victim = new HurtTarget(server);
        victim.teleport(new Location(world, 0, 65, 2));
        world.addEntity(victim);
        world.aimed = victim;
        player.getInventory().setItemInOffHand(ItemStack.of(Material.WOODEN_SWORD));
        player.setOnGround(false);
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
        assertEquals(player.getAttribute(Attribute.MOVEMENT_SPEED).getBaseValue(), player.getAttribute(Attribute.MOVEMENT_SPEED).getValue());
        var move = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(1, -1, 1));
        move.getTo().setYaw(80);
        plugin.move(move);
        assertTrue(move.isCancelled());
        assertEquals(80, move.getFrom().getYaw());
        assertEquals(player.getLocation().getY(), move.getFrom().getY());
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
        assertTrue(player.getAttribute(Attribute.MOVEMENT_SPEED).getValue() > 0);
        assertEquals(4, player.getFallDistance());
        var after = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(0, -.1, 0));
        plugin.move(after);
        assertFalse(after.isCancelled());
    }

    @Test void teleportInterruptsComboAndRestoresGravityImmediately() {
        startAirCombo();
        assertFalse(player.hasGravity());
        player.teleport(new Location(world, 5, 66, 0));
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
    }

    private HurtTarget targetAt(double x, double y, double z) {
        var victim = new HurtTarget(server);
        victim.teleport(new Location(world, x, y, z));
        world.addEntity(victim);
        return victim;
    }

    private void startAxe() {
        player.getInventory().setItemInMainHand(ItemStack.of(Material.IRON_AXE));
        player.setOnGround(true);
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

    @Test void tricksterAddsOneDirectionalImpulseAndRetainsSubsequentVelocity() {
        choose("trickster");
        player.setVelocity(new Vector(.4, -.6, .2));
        click();
        assertEquals(new Vector(.2, -.38, 1.0), player.getVelocity());
        player.setVelocity(new Vector(.08, -.7, .35)); // Simulated gravity/drag after the initial push.
        server.getScheduler().performTicks(15);
        assertEquals(new Vector(.08, -.7, .35), player.getVelocity());
        assertFalse(hit().isCancelled());
    }

    @Test void stunKeepsMovementSpeedAndExternalModifiersUnchangedWithoutAllowingWalking() {
        var speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        speed.setBaseValue(.16);
        var external = new org.bukkit.attribute.AttributeModifier(new NamespacedKey("external", "bonus"),
            .02, org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER);
        speed.addTransientModifier(external);
        double before = speed.getValue();
        targetAt(0, 65, 1);
        startAxe();
        completeAxeLanding();
        assertEquals(before, speed.getValue());
        assertNull(speed.getModifier(new NamespacedKey(plugin, "movement_lock")));
        var move = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(1, 0, 0));
        plugin.move(move);
        assertTrue(move.isCancelled());
        server.getScheduler().performTicks(30);
        assertEquals(before, speed.getValue());
        assertNotNull(speed.getModifier(external.getKey()));
    }
}
