package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class StyleCycleTest {
    ServerMock server;
    DmcStylesPlugin plugin;
    MovementPlayerMock player;

    @BeforeEach void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(DmcStylesPlugin.class);
        var world = new CombatRegressionTest.AimWorld();
        server.addWorld(world);
        player = new MovementPlayerMock(server, "CyclingFighter");
        server.addPlayer(player);
        player.teleport(new Location(world, 0, 65, 0));
        player.setOnGround(true);
        // A neutral item keeps these tests independent of native component restoration,
        // which is not implemented in MockBukkit.
        player.getInventory().setItemInMainHand(ItemStack.of(Material.STICK));
    }

    @AfterEach void stop() { MockBukkit.unmock(); }

    @SuppressWarnings("unchecked") PlayerState state() throws Exception {
        var field = DmcStylesPlugin.class.getDeclaredField("states");
        field.setAccessible(true);
        return ((Map<UUID, PlayerState>) field.get(plugin)).get(player.getUniqueId());
    }

    PlayerSwapHandItemsEvent press() {
        var event = new PlayerSwapHandItemsEvent(player, player.getInventory().getItemInOffHand(), player.getInventory().getItemInMainHand());
        server.getPluginManager().callEvent(event);
        return event;
    }

    Style saved() {
        return Style.parse(player.getPersistentDataContainer().getOrDefault(new NamespacedKey(plugin, "style"), PersistentDataType.STRING, "swordmaster"));
    }

    @Test void newPlayerStartsWithSwordmasterAndFirstPressChoosesTrickster() throws Exception {
        assertEquals(Style.SWORDMASTER, new PlayerState().style);
        assertEquals(Style.SWORDMASTER, state().style);
        server.getScheduler().performTicks(1);
        var overlay = player.nextActionBar();
        assertNotNull(overlay);
        assertEquals(StyleHud.render(Style.SWORDMASTER, 0), overlay.children().getFirst());
        assertTrue(press().isCancelled());
        assertEquals(Style.TRICKSTER, state().style);
        assertEquals(Style.TRICKSTER, saved());
    }

    @Test void repeatedPressesCycleInOrderWithoutOpeningAScreenOrExchangingItems() throws Exception {
        player.getInventory().setItemInOffHand(ItemStack.of(Material.IRON_NUGGET));
        Style[] expected = {Style.TRICKSTER, Style.ROYALGUARD, Style.SWORDMASTER,
            Style.TRICKSTER, Style.ROYALGUARD, Style.SWORDMASTER};
        for (Style style : expected) {
            assertTrue(press().isCancelled());
            assertEquals(style, state().style);
            assertEquals(style, saved());
            assertEquals(InventoryType.CRAFTING, player.getOpenInventory().getType());
            assertEquals(Material.STICK, player.getInventory().getItemInMainHand().getType());
            assertEquals(Material.IRON_NUGGET, player.getInventory().getItemInOffHand().getType());
        }
        assertNull(player.nextMessage());
        server.getScheduler().performTicks(1);
        assertEquals(Style.SWORDMASTER, state().style); // No scheduled duplicate change.
    }

    @Test void everyBusyPhaseRejectsThePressAndDoesNotQueueIt() throws Exception {
        for (int phase = 0; phase < 7; phase++) {
            var s = state();
            switch (phase) {
                case 0 -> s.guardHeld = true;
                case 1 -> s.guardExitUntil = 10;
                case 2 -> s.stunUntil = 10;
                case 3 -> s.dashStart = 0;
                case 4 -> s.comboStart = 0;
                case 5 -> s.axeStart = 0;
                case 6 -> s.release = new ReleaseRun(10, false, 0, 0, player.getLocation(), player.getBoundingBox());
            }
            assertTrue(press().isCancelled());
            assertEquals(Style.SWORDMASTER, s.style);
            s.guardHeld = false;
            s.guardExitUntil = s.stunUntil = 0;
            s.dashStart = s.comboStart = s.axeStart = -1;
            s.release = null;
        }
        server.getScheduler().performTicks(12);
        assertEquals(Style.SWORDMASTER, state().style);
        press();
        assertEquals(Style.TRICKSTER, state().style);
    }

    @Test void cyclePreservesCooldownsChargeAndHudAnimation() throws Exception {
        var s = state();
        s.releaseCharge = 3;
        s.dashReady = 500;
        s.swordReady = 600;
        s.teleportReadyAtMillis = Long.MAX_VALUE;
        press();
        assertEquals(Style.TRICKSTER, s.style);
        assertEquals(3, s.releaseCharge);
        assertEquals(500, s.dashReady);
        assertEquals(600, s.swordReady);
        assertEquals(Long.MAX_VALUE, s.teleportReadyAtMillis);
        var layers = s.lastOverlay.children().getFirst().children();
        assertEquals(2, layers.size());
        assertEquals(net.kyori.adventure.key.Key.key("dmcstyles:swordmaster"), layers.getFirst().font());
        assertEquals(net.kyori.adventure.key.Key.key("dmcstyles:trickster"), layers.getLast().font());
    }

    @Test void previousChoiceSurvivesRelogAndInvalidSavedValuesUseSwordmaster() throws Exception {
        press();
        press();
        assertEquals(Style.ROYALGUARD, saved());
        plugin.quit(new org.bukkit.event.player.PlayerQuitEvent(player, (String) null));
        plugin.join(new org.bukkit.event.player.PlayerJoinEvent(player, (String) null));
        assertEquals(Style.ROYALGUARD, state().style);
        press();
        assertEquals(Style.SWORDMASTER, state().style);
        plugin.quit(new org.bukkit.event.player.PlayerQuitEvent(player, (String) null));
        player.getPersistentDataContainer().set(new NamespacedKey(plugin, "style"), PersistentDataType.STRING, "invalid");
        plugin.join(new org.bukkit.event.player.PlayerJoinEvent(player, (String) null));
        assertEquals(Style.SWORDMASTER, state().style);
    }

    @Test void explicitOffIsSavedAndNextPressEnablesSwordmaster() throws Exception {
        server.dispatchCommand(player, "style off");
        plugin.quit(new org.bukkit.event.player.PlayerQuitEvent(player, (String) null));
        plugin.join(new org.bukkit.event.player.PlayerJoinEvent(player, (String) null));
        assertEquals(Style.OFF, state().style);
        assertTrue(press().isCancelled());
        assertEquals(Style.SWORDMASTER, state().style);
        press();
        assertEquals(Style.TRICKSTER, state().style);
    }

    @Test void cancelledEventAndPermissionDenialDoNotChangeStyle() throws Exception {
        var event = new PlayerSwapHandItemsEvent(player, ItemStack.empty(), ItemStack.empty());
        event.setCancelled(true);
        server.getPluginManager().callEvent(event);
        assertEquals(Style.SWORDMASTER, state().style);
        player.addAttachment(plugin, "dmcstyles.use", false);
        assertFalse(press().isCancelled());
        assertEquals(Style.SWORDMASTER, state().style);
    }

    @Test void disabledHotkeyReturnsTheOriginalHandSwapBehavior() throws Exception {
        plugin.getConfig().set("style-hotkey.enabled", false);
        assertFalse(press().isCancelled());
        assertEquals(Style.SWORDMASTER, state().style);
        state().guardHeld = true;
        assertTrue(press().isCancelled()); // Original equipment lock still applies.
        state().guardHeld = false;
    }
}
