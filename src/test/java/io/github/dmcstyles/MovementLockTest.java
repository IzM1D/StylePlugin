package io.github.dmcstyles;

import static org.junit.jupiter.api.Assertions.*;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class MovementLockTest {
    ServerMock server;
    DmcStylesPlugin plugin;
    MovementPlayerMock player;
    MovementLock lock;

    @BeforeEach void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(DmcStylesPlugin.class);
        player = new MovementPlayerMock(server, "Walker");
        server.addPlayer(player);
        lock = new MovementLock(plugin);
    }

    @AfterEach void stop() { MockBukkit.unmock(); }

    @Test void zerosClientWalkingAndAdditiveBonusesWithoutOverwritingIndependentBase() {
        player.setWalkSpeed(.3f);
        var speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        speed.setBaseValue(.16);
        var bonus = new AttributeModifier(new NamespacedKey("other", "speed"), .05,
            AttributeModifier.Operation.ADD_NUMBER);
        speed.addTransientModifier(bonus);
        double before = speed.getValue();
        double jumpBefore = player.getAttribute(Attribute.JUMP_STRENGTH).getValue();
        lock.update(player, true);
        assertEquals(0, player.getWalkSpeed());
        assertEquals(0, speed.getValue());
        assertEquals(.16, speed.getBaseValue());
        assertEquals(0, player.getAttribute(Attribute.JUMP_STRENGTH).getValue());
        assertEquals(bonus, speed.getModifier(bonus.getKey()));
        lock.update(player, true); // Do not replace the saved value with our own zero.
        lock.update(player, false);
        assertEquals(.3f, player.getWalkSpeed());
        assertEquals(.16, speed.getBaseValue());
        assertEquals(before, speed.getValue());
        assertEquals(jumpBefore, player.getAttribute(Attribute.JUMP_STRENGTH).getValue());
    }

    @Test void preservesExternalBaseAndModifiersChangedDuringLock() {
        lock.update(player, true);
        var speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        speed.setBaseValue(.27);
        var bonus = new AttributeModifier(new NamespacedKey("other", "late_bonus"), .1,
            AttributeModifier.Operation.ADD_NUMBER);
        speed.addTransientModifier(bonus);
        lock.update(player, true);
        assertEquals(0, speed.getValue());
        lock.update(player, false);
        assertEquals(.27, speed.getBaseValue());
        assertEquals(.37, speed.getValue(), 1.0E-9);
        assertEquals(.2f, player.getWalkSpeed());
    }

    @Test void capturesAnExternalWalkSpeedChangeAndRestoresItAfterLock() {
        lock.update(player, true);
        player.setWalkSpeed(.4f);
        double base = player.getAttribute(Attribute.MOVEMENT_SPEED).getBaseValue();
        lock.update(player, true);
        assertEquals(0, player.getWalkSpeed());
        assertEquals(0, player.getAttribute(Attribute.MOVEMENT_SPEED).getValue());
        lock.update(player, false);
        assertEquals(.4f, player.getWalkSpeed());
        assertEquals(base, player.getAttribute(Attribute.MOVEMENT_SPEED).getBaseValue());
    }

    @Test void keepsExternalWalkSpeedChangedImmediatelyBeforeUnlock() {
        lock.update(player, true);
        player.setWalkSpeed(.35f);
        lock.update(player, false);
        assertEquals(.35f, player.getWalkSpeed());
        assertNull(player.getAttribute(Attribute.MOVEMENT_SPEED)
            .getModifier(new NamespacedKey(plugin, "movement_lock")));
    }

    @Test void recoversPersistedSpeedWithoutTheOriginalControllerInstance() {
        player.setWalkSpeed(.28f);
        lock.update(player, true);
        new MovementLock(plugin).update(player, false);
        assertEquals(.28f, player.getWalkSpeed());
        assertFalse(player.getPersistentDataContainer().has(new NamespacedKey(plugin, "original_walk_speed"),
            PersistentDataType.FLOAT));
        assertNull(player.getAttribute(Attribute.JUMP_STRENGTH)
            .getModifier(new NamespacedKey(plugin, "movement_lock")));
    }

    @Test void preservesAnAlreadyZeroWalkSpeed() {
        player.setWalkSpeed(0);
        lock.update(player, true);
        lock.update(player, false);
        assertEquals(0, player.getWalkSpeed());
    }
}
