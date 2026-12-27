package io.github.dmcstyles;

import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

final class PlayerState {
    Style style = Style.SWORDMASTER;
    boolean guardHeld;
    long guardStart;
    long guardExitUntil;
    long stunUntil;
    long dashStart = -1;
    long dashReady;
    long teleportReadyAtMillis;
    boolean teleportInProgress;
    org.bukkit.Location teleportDestination;
    org.bukkit.block.Block teleportSupport;
    final CooldownDisplay teleportCooldown = new CooldownDisplay();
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
    long emptyHandUntil;
    boolean emptyHandGuard;
    boolean forwardHeld;
    int releaseCharge;
    long releaseBlockedUntil;
    long lastHostileHitNanos = Long.MIN_VALUE;
    ReleaseRun release;
    final java.util.Map<Style, CooldownDisplay> cooldowns = new java.util.EnumMap<>(Style.class);
    net.kyori.adventure.text.Component debugMessage;
    long debugMessageUntil;
    boolean debugBarVisible;
    net.kyori.adventure.text.Component lastOverlay;
    long overlaySentAt = Long.MIN_VALUE;
    final StyleHudTransition hudTransition = new StyleHudTransition();

    CooldownDisplay cooldown(Style style) { return cooldowns.computeIfAbsent(style, ignored -> new CooldownDisplay()); }

    boolean hovering() { return comboStart >= 0; }
    boolean perfectReleaseInvulnerable(long tick) {
        return release != null && release.perfect && tick < release.endsAt;
    }
    boolean frozen(long tick) { return hovering() || guardHeld || tick < guardExitUntil || tick < stunUntil; }
    boolean busy(long tick) { return frozen(tick) || dashStart >= 0 || comboStart >= 0 || axeStart >= 0 || release != null; }
    boolean equipmentLocked(long tick) {
        return hovering() || guardHeld || tick < guardExitUntil || dashStart >= 0 || axeStart >= 0 || release != null;
    }
}
