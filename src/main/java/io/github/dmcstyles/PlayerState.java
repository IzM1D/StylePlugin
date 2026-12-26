package io.github.dmcstyles;

import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

final class PlayerState {
    Style style = Style.OFF;
    boolean guardHeld;
    long guardStart;
    long guardExitUntil;
    long stunUntil;
    Location anchor;
    long dashStart = -1;
    long dashReady;
    Vector dashDirection;
    long swordReady;
    long comboStart = -1;
    int comboIndex;
    int comboHits;
    java.util.UUID comboTarget;
    ItemStack mainSnapshot;
    ItemStack offSnapshot;
    long axeStart = -1;
    boolean leftGround;
    long fallSafeUntil;
    long feedbackUntil;
    long suppressKnockbackUntil = -1;
    boolean movementLocked;
    long emptyHandUntil;
    boolean emptyHandGuard;

    boolean hovering() { return comboStart >= 0; }
    boolean frozen(long tick) { return hovering() || guardHeld || tick < guardExitUntil || tick < stunUntil; }
    boolean busy(long tick) { return frozen(tick) || dashStart >= 0 || comboStart >= 0 || axeStart >= 0; }
}
