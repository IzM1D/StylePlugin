package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.EnumMap;
import java.util.Map;
import com.google.common.base.Function;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

@SuppressWarnings("deprecation")
class PluginTest {
    ServerMock server;
    DmcStylesPlugin plugin;
    MovementPlayerMock player;

    @BeforeEach void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(DmcStylesPlugin.class);
        player = new MovementPlayerMock(server, "Fighter");
        server.addPlayer(player);
        // Native ray tracing is not implemented by WorldMock. These hold/timing tests
        // explicitly aim at empty space; entity-priority tests supply actual ray hits.
        var world = new CombatRegressionTest.AimWorld();
        server.addWorld(world);
        player.teleport(new Location(world, 0, 65, 0));
        player.setOnGround(true);
        player.getInventory().setItemInMainHand(ItemStack.of(Material.WOODEN_SWORD));
    }

    @AfterEach void stop() {
        // MockBukkit 26.3 has no resetData implementation. Native component restoration is a live-server check.
        if (server != null) for (var p : server.getOnlinePlayers()) {
            for (ItemStack item : p.getInventory().getContents()) if (item != null && !item.isEmpty()) {
                item.editPersistentDataContainer(data -> data.remove(new org.bukkit.NamespacedKey(plugin, "original_use_v1")));
            }
        }
        MockBukkit.unmock();
    }

    private PlayerInteractEvent click() {
        PlayerInteractEvent e = new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, EquipmentSlot.HAND);
        plugin.interact(e);
        if (e.useItemInHand() == Event.Result.ALLOW) {
            // MockBukkit's startUsingItem reads the base entity equipment, not PlayerInventory.
            try {
                var equipment = org.mockbukkit.mockbukkit.entity.LivingEntityMock.class.getDeclaredField("equipment");
                equipment.setAccessible(true);
                ((org.bukkit.inventory.EntityEquipment) equipment.get(player)).setItemInMainHand(player.getInventory().getItemInMainHand());
            } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
            player.startUsingItem(EquipmentSlot.HAND);
            assertTrue(player.hasActiveItem());
        }
        return e;
    }

    private void select(String style) {
        assertTrue(server.dispatchCommand(player, "style " + style));
    }

    @Test void commandSelectsStyleAndPreparesNativeHoldWithoutChangingWeaponDamage() {
        player.getInventory().setItemInMainHand(ItemStack.of(Material.WOODEN_SWORD));
        var attributes = player.getInventory().getItemInMainHand().getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        select("royalguard");
        ItemStack weapon = player.getInventory().getItemInMainHand();
        assertTrue(weapon.hasData(DataComponentTypes.BLOCKS_ATTACKS));
        assertTrue(weapon.getData(DataComponentTypes.BLOCKS_ATTACKS).damageReductions().isEmpty());
        assertEquals(attributes, weapon.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS));
    }

    @Test void offhandBlockStopsAbilityAndCooldown() {
        player.getInventory().setItemInMainHand(ItemStack.of(Material.WOODEN_SWORD));
        player.getInventory().setItemInOffHand(ItemStack.of(Material.STONE));
        select("royalguard");
        assertEquals(Event.Result.DENY, click().useItemInHand());
        PlayerMoveEvent movement = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(1, 0, 0));
        server.getPluginManager().callEvent(movement);
        assertNotEquals(movement.getFrom().getX(), movement.getTo().getX());
    }

    @Test void guardFreezesTranslationButAllowsLookingAndCannotBeCancelledWithStyleCommand() {
        select("royalguard");
        assertEquals(Event.Result.ALLOW, click().useItemInHand());
        Location desired = player.getLocation().add(1, 0, 1);
        desired.setYaw(75);
        PlayerMoveEvent movement = new PlayerMoveEvent(player, player.getLocation(), desired);
        server.getPluginManager().callEvent(movement);
        assertFalse(movement.isCancelled());
        assertEquals(desired, movement.getTo());
        assertEquals(75, movement.getTo().getYaw());
        assertEquals(0, player.getWalkSpeed());
        assertEquals(0, player.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED).getValue());
        select("trickster");
        assertTrue(player.getPersistentDataContainer().get(new org.bukkit.NamespacedKey(plugin, "style"),
            org.bukkit.persistence.PersistentDataType.STRING).equals("ROYALGUARD"));
    }

    @Test void blockedDamageIsExactlyHalfAfterArmorAndResistance() {
        Map<EntityDamageEvent.DamageModifier, Double> values = new EnumMap<>(EntityDamageEvent.DamageModifier.class);
        Map<EntityDamageEvent.DamageModifier, Function<Double, Double>> functions = new EnumMap<>(EntityDamageEvent.DamageModifier.class);
        values.put(EntityDamageEvent.DamageModifier.BASE, 20.0);
        values.put(EntityDamageEvent.DamageModifier.ARMOR, -9.0);
        values.put(EntityDamageEvent.DamageModifier.RESISTANCE, -2.0);
        values.put(EntityDamageEvent.DamageModifier.MAGIC, -1.0);
        values.put(EntityDamageEvent.DamageModifier.ABSORPTION, -2.0);
        values.keySet().forEach(key -> functions.put(key, ignored -> 0.0));
        EntityDamageEvent event = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.ENTITY_ATTACK,
            DamageSource.builder(DamageType.PLAYER_ATTACK).build(), values, functions);
        assertEquals(6, event.getFinalDamage());
        DmcStylesPlugin.scaleDamage(event, .5);
        assertEquals(3, event.getFinalDamage());
    }

    @Test void choosingAStyleWithEmptyHandDoesNotGiveAnyItem() {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        select("royalguard");
        assertTrue(player.getInventory().getItemInMainHand().isEmpty());
        assertFalse(player.getInventory().contains(Material.FEATHER));
    }

    private EntityDamageEvent incoming() {
        return new EntityDamageEvent(player, EntityDamageEvent.DamageCause.ENTITY_ATTACK,
            DamageSource.builder(DamageType.MACE_SMASH).build(), 20);
    }

    @Test void guardActuallyParriesMaceOnlyInTheConfiguredWindow() {
        select("royalguard");
        click();
        EntityDamageEvent early = incoming();
        plugin.damage(early);
        assertFalse(early.isCancelled());
        assertEquals(20, early.getDamage());
        server.getScheduler().performTicks(1);
        EntityDamageEvent perfect = incoming();
        plugin.damage(perfect);
        assertTrue(perfect.isCancelled());
        server.getScheduler().performTicks(4);
        EntityDamageEvent late = incoming();
        plugin.damage(late);
        assertFalse(late.isCancelled());
        assertEquals(10, late.getFinalDamage());
    }

    private boolean movementFrozen() {
        PlayerMoveEvent movement = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(1, 0, 0));
        server.getPluginManager().callEvent(movement);
        assertFalse(movement.isCancelled());
        return player.getWalkSpeed() == 0
            && player.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED).getValue() == 0;
    }

    @Test void releasingDuringStartupStillPaysStartupAndRecoveryAndHasNoParry() {
        select("royalguard");
        click();
        plugin.release(new PlayerStopUsingItemEvent(player, player.getInventory().getItemInMainHand(), 0));
        player.clearActiveItem();
        server.getScheduler().performTicks(1);
        assertTrue(movementFrozen());
        EntityDamageEvent damage = incoming();
        plugin.damage(damage);
        assertFalse(damage.isCancelled());
        assertEquals(20, damage.getDamage());
        server.getScheduler().performTicks(1);
        assertFalse(movementFrozen());
    }

    @Test void regularReleaseHasOneTickOfRecoveryWithoutDamageReduction() {
        select("royalguard");
        click();
        server.getScheduler().performTicks(9);
        plugin.release(new PlayerStopUsingItemEvent(player, player.getInventory().getItemInMainHand(), 9));
        player.clearActiveItem();
        assertTrue(movementFrozen());
        EntityDamageEvent damage = incoming();
        plugin.damage(damage);
        assertFalse(damage.isCancelled());
        assertEquals(20, damage.getDamage());
        server.getScheduler().performTicks(1);
        assertFalse(movementFrozen());
    }

    @Test void damageAndWalkingCannotCancelGuardAndItemUsageIsNotTheGuardState() {
        EntityDamageEvent before = incoming();
        plugin.damage(before);
        assertFalse(before.isCancelled());
        player.setNoDamageTicks(18);
        select("royalguard");
        click();
        for (int i = 0; i < 6; i++) {
            assertTrue(movementFrozen());
            server.getScheduler().performTicks(1);
        }
        // A server-side active-item reset is not an explicit mouse-button release.
        player.clearActiveItem();
        server.getScheduler().performTicks(4);
        EntityDamageEvent protectedHit = incoming();
        plugin.damage(protectedHit);
        assertEquals(10, protectedHit.getFinalDamage());
        assertTrue(movementFrozen());
    }

    @Test void fallingGuardPreservesVerticalVelocityAndDoesNotCancelDescent() {
        player.setOnGround(false);
        player.setVelocity(new org.bukkit.util.Vector(.3, -.7, .2));
        player.setFallDistance(6);
        select("royalguard");
        click();
        assertEquals(-.7, player.getVelocity().getY());
        assertEquals(0, player.getVelocity().getX());
        server.getScheduler().performTicks(1);
        PlayerMoveEvent falling = new PlayerMoveEvent(player, player.getLocation(), player.getLocation().add(0, -.7, 0));
        server.getPluginManager().callEvent(falling);
        assertFalse(falling.isCancelled());
        assertEquals(6, player.getFallDistance());
        assertEquals(-.7, player.getVelocity().getY());
        plugin.release(new PlayerStopUsingItemEvent(player, player.getInventory().getItemInMainHand(), 1));
        server.getPluginManager().callEvent(falling);
        assertFalse(falling.isCancelled());
    }

    @Test void releasingThenPressingDuringRecoveryRestartsThePerfectWindow() {
        select("royalguard");
        click();
        server.getScheduler().performTicks(7);
        EntityDamageEvent ordinary = incoming();
        plugin.damage(ordinary);
        assertEquals(10, ordinary.getFinalDamage());
        plugin.release(new PlayerStopUsingItemEvent(player, player.getInventory().getItemInMainHand(), 7));
        player.clearActiveItem();
        EntityDamageEvent released = incoming();
        plugin.damage(released);
        assertEquals(20, released.getDamage());
        assertEquals(Event.Result.ALLOW, click().useItemInHand());
        EntityDamageEvent startup = incoming();
        plugin.damage(startup);
        assertFalse(startup.isCancelled());
        server.getScheduler().performTicks(1);
        EntityDamageEvent reparry = incoming();
        plugin.damage(reparry);
        assertTrue(reparry.isCancelled());
    }

    @Test void repeatedUseWithoutReleaseDoesNotRefreshParryWindow() {
        select("royalguard");
        click();
        server.getScheduler().performTicks(7);
        click();
        server.getScheduler().performTicks(1);
        EntityDamageEvent hit = incoming();
        plugin.damage(hit);
        assertFalse(hit.isCancelled());
        assertEquals(10, hit.getFinalDamage());
    }

    @Test void debugOffSuppressesChatAndActionBarsAndDebugCanBeToggled() {
        assertFalse(plugin.getConfig().getBoolean("debug"));
        select("royalguard");
        click();
        server.getScheduler().performTicks(1);
        plugin.damage(incoming());
        server.dispatchCommand(player, "style status");
        assertNull(player.nextMessage());
        assertNull(player.nextActionBar());
        player.setOp(true);
        server.dispatchCommand(player, "style debug on");
        assertNotNull(player.nextMessage());
        assertTrue(plugin.getConfig().getBoolean("debug"));
        plugin.damage(incoming());
        assertNotNull(player.nextActionBar());
        server.dispatchCommand(player, "style debug off");
        assertEquals(net.kyori.adventure.text.Component.empty(), player.nextActionBar());
        assertNull(player.nextMessage());
        plugin.damage(incoming());
        server.dispatchCommand(player, "style status");
        assertNull(player.nextMessage());
        assertNull(player.nextActionBar());
    }
}
