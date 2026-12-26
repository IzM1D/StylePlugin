package io.github.dmcstyles;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.meta.Damageable;

final class WeaponWear {
    private WeaponWear() {}

    static void apply(Player p, EquipmentSlot hand, int amount) {
        if (amount <= 0 || p.isDead() || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        var item = hand == EquipmentSlot.OFF_HAND ? p.getInventory().getItemInOffHand() : p.getInventory().getItemInMainHand();
        if (item.isEmpty() || !(item.getItemMeta() instanceof Damageable meta) || meta.isUnbreakable()) return;
        // Paper applies Unbreaking, item-damage/break events, equipment updates and break animation.
        p.damageItemStack(hand, amount);
    }
}
