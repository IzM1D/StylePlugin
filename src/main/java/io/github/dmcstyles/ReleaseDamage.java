package io.github.dmcstyles;

import org.bukkit.entity.LivingEntity;
import org.bukkit.damage.DamageSource;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;

/** Native armor/protection calculation, with an explicit context for self-cost and debug totals. */
final class ReleaseDamage implements Listener {
    record Result(boolean accepted, double finalDamage) {}
    private static final class Hit {
        final LivingEntity victim;
        final DamageSource source;
        final boolean self;
        Result result = new Result(false, 0);
        Hit(LivingEntity victim, DamageSource source, boolean self) {
            this.victim = victim; this.source = source; this.self = self;
        }
    }
    private Hit current;

    Result apply(LivingEntity victim, DamageSource source, double amount, boolean self) {
        Hit previous = current;
        Hit hit = new Hit(victim, source, self);
        int immunity = victim.getNoDamageTicks();
        double lastDamage = victim.getLastDamage();
        current = hit;
        try {
            // A recent hostile hit is required for perfect Release, so its native hurt cooldown
            // must not silently eat the release hit or the normal release's self-damage.
            victim.setNoDamageTicks(0);
            victim.damage(amount, source);
        } finally {
            if (!hit.result.accepted()) {
                victim.setNoDamageTicks(immunity);
                victim.setLastDamage(lastDamage);
            }
            current = previous;
        }
        return hit.result;
    }

    boolean isSelfCost(EntityDamageEvent event) {
        return current != null && current.self && matches(event);
    }

    private boolean matches(EntityDamageEvent event) {
        return current != null && current.victim == event.getEntity()
            && current.source.getDamageType().equals(event.getDamageSource().getDamageType())
            && java.util.Objects.equals(current.source.getCausingEntity(), event.getDamageSource().getCausingEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void record(EntityDamageEvent event) {
        if (matches(event)) current.result = new Result(!event.isCancelled() && event.getDamage() > 0,
            event.isCancelled() ? 0 : Math.max(0, event.getFinalDamage()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void armor(PlayerItemDamageEvent event) {
        // The release already paid exactly one durability per equipped piece at launch. Keep
        // native armor mitigation for its self-hit without charging armor durability twice.
        if (current == null || !current.self || current.victim != event.getPlayer()) return;
        for (var item : event.getPlayer().getInventory().getArmorContents()) {
            if (item != null && !item.isEmpty() && item.equals(event.getItem())) { event.setCancelled(true); return; }
        }
    }
}
