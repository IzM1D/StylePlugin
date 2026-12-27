package io.github.dmcstyles;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerItemBreakEvent;

/** An explicit ability cost: exactly one durability, independently of Unbreaking randomness. */
final class ReleaseArmorWear {
    private ReleaseArmorWear() {}

    static void apply(Player player, int cost) {
        if (cost == 0 || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item.isEmpty() || !(item.getItemMeta() instanceof Damageable damage) || damage.isUnbreakable()) continue;
            int max = damage.hasMaxDamage() ? damage.getMaxDamage() : item.getType().getMaxDurability();
            if (max <= 0) continue;
            var event = new PlayerItemDamageEvent(player, item, cost);
            if (!event.callEvent()) continue;
            int next = damage.getDamage() + Math.max(0, event.getDamage());
            if (next >= max) {
                player.getInventory().setItem(slot, ItemStack.empty());
                new PlayerItemBreakEvent(player, item).callEvent();
                player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_ITEM_BREAK, 1, 1);
            } else {
                damage.setDamage(next);
                item.setItemMeta(damage);
                player.getInventory().setItem(slot, item);
            }
        }
    }
}
