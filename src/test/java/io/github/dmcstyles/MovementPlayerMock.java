package io.github.dmcstyles;

import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** MockBukkit derives walk speed from the effective attribute, unlike Paper's separate abilities. */
class MovementPlayerMock extends PlayerMock {
    private float walkingSpeed = .2f;
    private double lastDamage;
    org.bukkit.util.RayTraceResult aimedBlock;
    org.bukkit.Input keyboard = new TestInput(false);

    MovementPlayerMock(ServerMock server, String name) {
        super(server, name);
        // MockBukkit does not register the player's jump attribute by default.
        registerAttribute(org.bukkit.attribute.Attribute.JUMP_STRENGTH);
        getAttribute(org.bukkit.attribute.Attribute.JUMP_STRENGTH).setBaseValue(.42);
    }

    @Override public float getWalkSpeed() { return walkingSpeed; }
    @Override public org.bukkit.Input getCurrentInput() { return keyboard; }
    @Override public double getLastDamage() { return lastDamage; }
    @Override public void setLastDamage(double value) { lastDamage = value; }

    // MockBukkit does not implement client aim/ray tracing. Tests supply explicit block hits.
    @Override public org.bukkit.util.RayTraceResult rayTraceBlocks(double reach, org.bukkit.FluidCollisionMode fluid) {
        return aimedBlock;
    }

    @Override public void setWalkSpeed(float value) {
        super.setWalkSpeed(value); // Like CraftPlayer, also changes the movement attribute base.
        walkingSpeed = value;
    }
}
