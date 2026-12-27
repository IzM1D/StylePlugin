package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

@SuppressWarnings({"deprecation", "removal"})
class ReleaseTest {
    ServerMock server;
    DmcStylesPlugin plugin;
    CombatRegressionTest.TestPlayer player;
    CombatRegressionTest.AimWorld world;
    AtomicLong nanos = new AtomicLong(1_000_000_000);

    @BeforeEach void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(DmcStylesPlugin.class);
        plugin.releaseClock = nanos::get;
        world = new CombatRegressionTest.AimWorld();
        server.addWorld(world);
        player = new CombatRegressionTest.TestPlayer(server);
        server.addPlayer(player);
        player.teleport(new Location(world, 0, 65, 0));
        player.setOnGround(true);
        player.getAttribute(Attribute.MAX_HEALTH).setBaseValue(100);
        player.setHealth(100);
        player.getInventory().setItemInMainHand(ItemStack.of(Material.WOODEN_SWORD));
        assertTrue(server.dispatchCommand(player, "style off")); // Isolate charge/HUD timing from the default style's outgoing animation.
        assertTrue(server.dispatchCommand(player, "style royalguard"));
    }

    @AfterEach void stop() {
        for (var p : server.getOnlinePlayers()) for (var item : p.getInventory().getContents()) {
            if (item != null && !item.isEmpty()) item.editPersistentDataContainer(data ->
                data.remove(new NamespacedKey(plugin, "original_use_v1")));
        }
        MockBukkit.unmock();
    }

    void guard() {
        plugin.interact(new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR,
            player.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, EquipmentSlot.HAND));
        assertEquals(0, player.getWalkSpeed());
    }

    void forward(boolean value) {
        var input = new TestInput(value);
        server.getPluginManager().callEvent(new PlayerInputEvent(player, input));
        player.keyboard = input;
    }

    CombatRegressionTest.HurtTarget target(double x, double z) {
        var victim = new CombatRegressionTest.HurtTarget(server);
        victim.teleport(new Location(world, x, 65, z));
        victim.getAttribute(Attribute.MAX_HEALTH).setBaseValue(100);
        victim.setHealth(100);
        world.addEntity(victim);
        return victim;
    }

    void move(double x, double z) {
        var from = player.getLocation();
        var to = from.clone().add(x, 0, z);
        var move = new PlayerMoveEvent(player, from, to);
        server.getPluginManager().callEvent(move);
        assertFalse(move.isCancelled());
        player.setLocation(to);
    }

    EntityDamageByEntityEvent enemyHit(org.bukkit.entity.LivingEntity enemy) {
        var source = DamageSource.builder(DamageType.MOB_ATTACK).withCausingEntity(enemy).withDirectEntity(enemy).build();
        var event = new EntityDamageByEntityEvent(enemy, player, EntityDamageEvent.DamageCause.ENTITY_ATTACK, source, 8);
        server.getPluginManager().callEvent(event);
        return event;
    }

    int charge() { return player.getPersistentDataContainer().getOrDefault(new NamespacedKey(plugin, "release_charge"), PersistentDataType.INTEGER, 0); }

    private net.kyori.adventure.text.Component hud() {
        net.kyori.adventure.text.Component value, last = null;
        while ((value = player.nextActionBar()) != null) last = value;
        assertNotNull(last, "Expected a HUD update");
        return last.equals(net.kyori.adventure.text.Component.empty()) ? last : last.children().getFirst();
    }

    @Test void hudFollowsEveryRealParryAndClearsChargeAtRelease() {
        assertEquals(StyleHud.render(Style.ROYALGUARD, 0), hud());
        var attacker = target(5, 5);
        guard();
        server.getScheduler().performTicks(1);
        for (int step = 1; step <= 4; step++) {
            assertTrue(enemyHit(attacker).isCancelled());
            server.getScheduler().performTicks(1);
            assertEquals(step, charge());
            assertEquals(StyleHud.render(Style.ROYALGUARD, step), hud());
        }
        server.getScheduler().performTicks(5);
        forward(true);
        server.getScheduler().performTicks(1);
        assertEquals(0, charge());
        assertEquals(StyleHud.render(Style.ROYALGUARD, 0), hud());
    }

    void parry(int count) {
        var attacker = target(5, 5);
        guard();
        server.getScheduler().performTicks(1);
        for (int i = 0; i < count; i++) assertTrue(enemyHit(attacker).isCancelled());
    }

    @Test void ordinaryReleaseDealsThreeHeartsAndFiveSelfHeartsOnce() {
        var enemy = target(0, 2);
        guard();
        forward(true);
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(.9, player.getVelocity().getZ(), 1.0E-9);
        assertEquals(.22, player.getVelocity().getY(), 1.0E-9);
        move(0, 3);
        assertEquals(94, enemy.getHealth());
        assertEquals(90, player.getHealth());
        assertEquals(1, enemy.hits);
        server.getScheduler().performTicks(12);
        move(0, -3);
        assertEquals(1, enemy.hits);
    }

    @Test void holdingWBeforeBlockRequiresAReleaseAndNewPress() {
        forward(true);
        guard();
        forward(true);
        assertEquals(0, player.getWalkSpeed());
        forward(false);
        forward(true);
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(.9, player.getVelocity().getZ(), 1.0E-9);
    }

    @Test void eachParryAddsOneQuarterButOnlyFourCanBeStoredAndFiveTicksMustPass() {
        parry(6);
        assertEquals(4, charge());
        forward(true);
        assertEquals(0, player.getWalkSpeed());
        assertEquals(4, charge());
        server.getScheduler().performTicks(4);
        forward(false);
        forward(true);
        assertEquals(0, player.getWalkSpeed());
        server.getScheduler().performTicks(1);
        forward(false);
        forward(true);
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(0, charge());
    }

    @Test void fullyChargedOrdinaryReleaseDealsSevenHeartsAndStillCostsFiveSelfHearts() {
        var enemy = target(0, 2);
        parry(4);
        server.getScheduler().performTicks(5);
        forward(true);
        assertEquals(0, charge());
        move(0, 3);
        assertEquals(86, enemy.getHealth());
        assertEquals(90, player.getHealth());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"0,0,16", "4,199,24", "4,200,14"})
    void perfectReleaseUsesStrictRealTimeWindowAndCorrectChargeBonus(int stored, int elapsedMs, int expectedDamage) {
        var enemy = target(0, 2);
        if (stored > 0) { parry(stored); server.getScheduler().performTicks(5); }
        assertFalse(enemyHit(enemy).isCancelled());
        nanos.addAndGet(elapsedMs * 1_000_000L);
        if (stored == 0) guard();
        forward(true);
        move(0, 3);
        assertEquals(100 - expectedDamage, enemy.getHealth());
        assertEquals(elapsedMs < 200 ? 100 : 90, player.getHealth());
    }

    @Test void missesSpendAllChargeAndOneDurabilityOnEveryArmorSlotWithoutSelfDamage() {
        for (var slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            Material type = switch (slot) {
                case HEAD -> Material.DIAMOND_HELMET;
                case CHEST -> Material.DIAMOND_CHESTPLATE;
                case LEGS -> Material.DIAMOND_LEGGINGS;
                default -> Material.DIAMOND_BOOTS;
            };
            var item = ItemStack.of(type);
            item.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 10);
            player.getInventory().setItem(slot, item);
        }
        parry(4);
        server.getScheduler().performTicks(5);
        forward(true);
        assertEquals(0, charge());
        for (var item : player.getInventory().getArmorContents()) assertEquals(1, ((Damageable) item.getItemMeta()).getDamage());
        server.getScheduler().performTicks(10);
        assertEquals(100, player.getHealth());
        assertTrue(player.wornHands.isEmpty());
    }

    @Test void releaseStopsItsHitSweepAtWallsAndOnlyHitsTheFirstEnemy() {
        var near = target(0, 1);
        var far = target(0, 3);
        guard();
        forward(true);
        move(0, 4);
        assertEquals(1, near.hits);
        assertEquals(0, far.hits);
    }

    @Test void releaseCannotDamageThroughAWallOrTeleport() {
        var enemy = target(0, 3);
        guard();
        forward(true);
        world.wall = true;
        move(0, 4);
        assertEquals(0, enemy.hits);
        assertEquals(100, player.getHealth());
        world.wall = false;
        player.teleport(new Location(world, 0, 65, 0));
        move(0, 4);
        assertEquals(0, enemy.hits);
    }

    @Test void cancelledEnemyDamageDoesNotBypassProtectionOrChargeSelfDamage() {
        var enemy = target(0, 2);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST) public void deny(EntityDamageByEntityEvent event) {
                if (event.getEntity() == enemy) event.setCancelled(true);
            }
        }, plugin);
        guard();
        forward(true);
        move(0, 3);
        assertEquals(0, enemy.hits);
        assertEquals(100, enemy.getHealth());
        assertEquals(100, player.getHealth());
    }

    @Test void debugShowsChargeAndTheAcceptedDamageAfterOtherPluginsModifyIt() {
        player.setOp(true);
        server.dispatchCommand(player, "style debug on");
        var enemy = target(0, 2);
        parry(2);
        assertTrue(lastBar().contains("50%"));
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGH) public void mitigate(EntityDamageEvent event) {
                // Stand in for a server-side damage modifier. The plugin must report the accepted
                // damage rather than its requested value; vanilla armor itself needs a live server.
                if (event.getEntity() == enemy || event.getEntity() == player) event.setDamage(event.getDamage() / 2);
            }
        }, plugin);
        server.getScheduler().performTicks(5);
        forward(true);
        move(0, 3);
        assertEquals(95, enemy.getHealth()); // (6 + 4) / 2 health points.
        assertEquals(95, player.getHealth());
        String text = lastBar();
        assertTrue(text.contains("врагу 2.5 ♥"));
        assertTrue(text.contains("себе 2.5 ♥"));
        assertTrue(text.contains("потрачен заряд 50%"));
        assertTrue(text.contains("0%"));
    }

    private String lastBar() {
        net.kyori.adventure.text.Component last = null, value;
        while ((value = player.nextActionBar()) != null) last = value;
        return last == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(last);
    }

    @Test void armorCostIsOneEvenOnPerfectReleaseAndNativeSelfWearIsNotChargedTwice() {
        var helmet = ItemStack.of(Material.DIAMOND_HELMET);
        player.getInventory().setHelmet(helmet);
        var enemy = target(0, 2);
        assertFalse(enemyHit(enemy).isCancelled());
        guard();
        forward(true);
        move(0, 3);
        assertEquals(84, enemy.getHealth());
        assertEquals(100, player.getHealth());
        assertEquals(1, ((Damageable) player.getInventory().getHelmet().getItemMeta()).getDamage());
        // Model the extra native armor-damage event that Paper fires while resolving a self-hit.
        var damage = new ReleaseDamage();
        server.getPluginManager().registerEvents(damage, plugin);
        boolean[] cancelled = {false};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGH) public void nativeWear(EntityDamageEvent event) {
                if (event.getEntity() != player) return;
                var wear = new org.bukkit.event.player.PlayerItemDamageEvent(player, player.getInventory().getHelmet(), 2);
                server.getPluginManager().callEvent(wear);
                cancelled[0] = wear.isCancelled();
            }
        }, plugin);
        damage.apply(player, DamageSource.builder(DamageType.MOB_ATTACK).build(), 10, true);
        assertTrue(cancelled[0]);
    }

    @Test void armorCostHonorsCancellationUnbreakableAndBreakEvents() {
        var helmet = ItemStack.of(Material.LEATHER_HELMET);
        helmet.editMeta(meta -> ((Damageable) meta).setDamage(helmet.getType().getMaxDurability() - 1));
        player.getInventory().setHelmet(helmet);
        var boots = ItemStack.of(Material.LEATHER_BOOTS);
        boots.editMeta(meta -> meta.setUnbreakable(true));
        player.getInventory().setBoots(boots);
        player.getInventory().setLeggings(ItemStack.of(Material.LEATHER_LEGGINGS));
        int[] breaks = {0};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void breakItem(org.bukkit.event.player.PlayerItemBreakEvent event) { breaks[0]++; }
            @EventHandler public void protect(org.bukkit.event.player.PlayerItemDamageEvent event) {
                if (event.getItem().getType() == Material.LEATHER_LEGGINGS) event.setCancelled(true);
            }
        }, plugin);
        guard();
        forward(true);
        assertEquals(1, breaks[0]);
        assertTrue(player.getInventory().getHelmet().isEmpty());
        assertEquals(0, ((Damageable) player.getInventory().getBoots().getItemMeta()).getDamage());
        assertEquals(0, ((Damageable) player.getInventory().getLeggings().getItemMeta()).getDamage());
    }

    @Test void holdingForwardNeverReappliesTheImpulseAndPerfectInvulnerabilityExpiresAtTheDeadline() {
        var enemy = target(4, 4);
        enemyHit(enemy);
        guard();
        forward(true);
        int impulses = player.velocityUpdates;
        forward(true);
        player.setVelocity(new Vector(.1, -.4, .2));
        server.getScheduler().performTicks(5);
        forward(true);
        assertEquals(impulses + 1, player.velocityUpdates);
        assertEquals(new Vector(.1, -.4, .2), player.getVelocity());
        assertTrue(enemyHit(enemy).isCancelled());
        server.getScheduler().performTicks(5);
        assertFalse(enemyHit(enemy).isCancelled());
        assertEquals(new Vector(.1, -.4, .2), player.getVelocity());
    }

    @Test void emptyHandGuardCanStartReleaseAndFunctionalBlocksKeepPriority() {
        player.getInventory().setItemInMainHand(ItemStack.empty());
        guard();
        var block = world.getBlockAt(0, 65, 1);
        block.setType(Material.CHEST);
        world.aimedBlock = block;
        forward(true);
        assertEquals(0, player.getWalkSpeed());
        world.aimedBlock = null;
        forward(false);
        forward(true);
        assertEquals(.2f, player.getWalkSpeed());
        assertEquals(.9, player.getVelocity().getZ(), 1.0E-9);
    }

    @Test void cancelledHitsAndEnvironmentalDamageDoNotPrimePerfectRelease() {
        var enemy = target(0, 2);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGH) public void deny(EntityDamageByEntityEvent event) {
                if (event.getEntity() == player) event.setCancelled(true);
            }
        }, plugin);
        assertTrue(enemyHit(enemy).isCancelled());
        server.getPluginManager().callEvent(new EntityDamageEvent(player, EntityDamageEvent.DamageCause.FALL,
            DamageSource.builder(DamageType.FALL).build(), 5));
        guard();
        forward(true);
        move(0, 3);
        assertEquals(94, enemy.getHealth());
        assertEquals(90, player.getHealth());
    }

    @Test void releaseRespectsPvpSettingAndKeepsRealHurtCooldownOnRejectedDamage() {
        var enemy = new CombatRegressionTest.TestPlayer(server);
        server.addPlayer(enemy);
        enemy.teleport(new Location(world, 0, 65, 2));
        world.setPVP(false);
        guard();
        forward(true);
        move(0, 3);
        assertEquals(20, enemy.getHealth());
        assertEquals(100, player.getHealth());
        var target = target(0, 5);
        target.setNoDamageTicks(17);
        target.setLastDamage(15);
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler public void deny(EntityDamageByEntityEvent event) {
                if (event.getEntity() == target) event.setCancelled(true);
            }
        }, plugin);
        var damage = new ReleaseDamage();
        server.getPluginManager().registerEvents(damage, plugin);
        var result = damage.apply(target, DamageSource.builder(DamageType.PLAYER_ATTACK)
            .withCausingEntity(player).withDirectEntity(player).build(), 6, false);
        assertFalse(result.accepted());
        assertEquals(17, target.getNoDamageTicks());
        assertEquals(15, target.getLastDamage());
    }

    @Test void chargeSurvivesRelogButIsClearedOnDeath() {
        parry(3);
        assertEquals(3, charge());
        server.getScheduler().performTicks(1);
        assertEquals(StyleHud.render(Style.ROYALGUARD, 3), hud());
        // MockBukkit cannot restore item data components on quit. This test concerns charge persistence.
        player.getInventory().getItemInMainHand().editPersistentDataContainer(data ->
            data.remove(new NamespacedKey(plugin, "original_use_v1")));
        plugin.quit(new org.bukkit.event.player.PlayerQuitEvent(player, (String) null));
        plugin.join(new org.bukkit.event.player.PlayerJoinEvent(player, (String) null));
        assertEquals(3, charge());
        server.getScheduler().performTicks(1);
        assertEquals(StyleHud.render(Style.ROYALGUARD, 3), hud());
        player.getInventory().getItemInMainHand().editPersistentDataContainer(data ->
            data.remove(new NamespacedKey(plugin, "original_use_v1")));
        plugin.death(new org.bukkit.event.entity.PlayerDeathEvent(player, DamageSource.builder(DamageType.GENERIC).build(),
            new java.util.ArrayList<>(), 0, (String) null));
        assertEquals(0, charge());
        assertEquals(net.kyori.adventure.text.Component.empty(), hud());
        server.getScheduler().performTicks(1);
        assertEquals(StyleHud.render(Style.ROYALGUARD, 0), hud());
    }

    @Test void releaseRunsInTheHorizontalLookDirectionAndDoesNotResetFallingSpeed() {
        var at = player.getLocation();
        at.setYaw(90);
        at.setPitch(75);
        player.setLocation(at);
        player.setOnGround(false);
        player.setVelocity(new Vector(.3, -.7, .2));
        guard();
        forward(true);
        assertEquals(-.9, player.getVelocity().getX(), 1.0E-9);
        assertEquals(0, player.getVelocity().getZ(), 1.0E-9);
        assertEquals(-.48, player.getVelocity().getY(), 1.0E-9);
        assertTrue(player.hasGravity());
    }

    @Test void debugOffNeverShowsChargeOrDamageInformation() {
        var enemy = target(0, 2);
        parry(1);
        server.getScheduler().performTicks(5);
        forward(true);
        move(0, 3);
        assertEquals(92, enemy.getHealth());
        assertEquals("R ", lastBar());
        assertNull(player.nextMessage());
    }

    @Test void expiredCollisionWindowCannotDamageLateTargets() {
        var enemy = target(0, 2);
        guard();
        forward(true);
        server.getScheduler().performTicks(11);
        move(0, 3);
        assertEquals(0, enemy.hits);
        assertEquals(100, player.getHealth());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = EntityDamageEvent.DamageCause.class,
        names = {"ENTITY_ATTACK", "PROJECTILE", "FALL", "FIRE_TICK", "BLOCK_EXPLOSION", "MAGIC"})
    void perfectReleaseCancelsIncomingDamageWithoutChargingAnotherParry(EntityDamageEvent.DamageCause cause) {
        var enemy = target(5, 5);
        enemyHit(enemy);
        guard();
        forward(true);
        var damage = new EntityDamageEvent(player, cause, DamageSource.builder(DamageType.GENERIC).build(), 10);
        server.getPluginManager().callEvent(damage);
        assertTrue(damage.isCancelled());
        assertEquals(0, charge());
        server.getScheduler().performTicks(10);
        var after = new EntityDamageEvent(player, cause, DamageSource.builder(DamageType.GENERIC).build(), 10);
        server.getPluginManager().callEvent(after);
        assertFalse(after.isCancelled());
        assertFalse(player.isInvulnerable()); // No persistent native flag can be left behind.
    }

    @Test void ordinaryReleaseStillTakesIncomingDamage() {
        var enemy = target(5, 5);
        guard();
        forward(true);
        assertFalse(enemyHit(enemy).isCancelled());
        var fire = new EntityDamageEvent(player, EntityDamageEvent.DamageCause.FIRE_TICK,
            DamageSource.builder(DamageType.ON_FIRE).build(), 2);
        server.getPluginManager().callEvent(fire);
        assertFalse(fire.isCancelled());
    }

    @Test void perfectReleasePreventsKnockbackAndProtectsAgainstThornsWhileResolvingImpact() {
        var enemy = target(0, 2);
        enemyHit(enemy);
        guard();
        forward(true);
        var knockback = new io.papermc.paper.event.entity.EntityKnockbackEvent(player,
            io.papermc.paper.event.entity.EntityKnockbackEvent.Cause.ENTITY_ATTACK, new Vector(0, 0, -1));
        server.getPluginManager().callEvent(knockback);
        assertTrue(knockback.isCancelled());
        boolean[] protectedAtImpact = {false};
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler(priority = EventPriority.HIGH) public void thorns(EntityDamageByEntityEvent event) {
                if (event.getEntity() != enemy) return;
                var retaliation = new EntityDamageByEntityEvent(enemy, player, EntityDamageEvent.DamageCause.THORNS,
                    DamageSource.builder(DamageType.THORNS).withCausingEntity(enemy).withDirectEntity(enemy).build(), 4);
                server.getPluginManager().callEvent(retaliation);
                protectedAtImpact[0] = retaliation.isCancelled();
                // A nested movement callback during damage must not produce a second hit.
                server.getPluginManager().callEvent(new PlayerMoveEvent(player, player.getLocation(),
                    player.getLocation().add(0, 3, 0)));
            }
        }, plugin);
        move(0, 3);
        assertTrue(protectedAtImpact[0]);
        assertEquals(1, enemy.hits);
        assertEquals(84, enemy.getHealth());
        assertFalse(enemyHit(enemy).isCancelled()); // Impact completed the Release.
    }

    @Test void perfectReleaseProtectionEndsAtWallContactAndTeleport() {
        var enemy = target(5, 5);
        enemyHit(enemy);
        guard();
        forward(true);
        world.wall = true;
        move(0, 2);
        assertFalse(enemyHit(enemy).isCancelled());
        world.wall = false;
        forward(false);
        guard();
        forward(true);
        assertTrue(enemyHit(enemy).isCancelled());
        player.teleport(new Location(world, 10, 65, 0));
        assertFalse(enemyHit(enemy).isCancelled());
    }
}
