package io.github.dmcstyles;

import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.BlocksAttacks;
import io.papermc.paper.datacomponent.item.UseEffects;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Adds a non-blocking native hold action; preserves the original component overrides across restarts. */
final class StyleItems {
    private final NamespacedKey backupKey;
    private final NamespacedKey focusKey;

    StyleItems(DmcStylesPlugin plugin) {
        backupKey = new NamespacedKey(plugin, "original_use_v1");
        focusKey = new NamespacedKey(plugin, "focus");
    }

    static boolean sword(ItemStack item) { return !item.isEmpty() && item.getType().name().endsWith("_SWORD"); }
    static boolean axe(ItemStack item) { return !item.isEmpty() && item.getType().name().endsWith("_AXE"); }

    static boolean sameWeapon(ItemStack current, ItemStack snapshot) {
        if (current == null || snapshot == null || current.isEmpty() || snapshot.isEmpty()) return false;
        ItemStack left = current.clone(), right = snapshot.clone();
        // Expected wear must not look like an equipment change during a multi-hit move.
        left.editMeta(meta -> { if (meta instanceof org.bukkit.inventory.meta.Damageable damage) damage.setDamage(0); });
        right.editMeta(meta -> { if (meta instanceof org.bukkit.inventory.meta.Damageable damage) damage.setDamage(0); });
        return left.isSimilar(right);
    }

    boolean supported(ItemStack item) {
        return sword(item) || axe(item) || item.getType() == Material.MACE
            || item.getPersistentDataContainer().has(focusKey, PersistentDataType.BYTE);
    }

    boolean prepared(ItemStack item) {
        return !item.isEmpty() && item.getPersistentDataContainer().has(backupKey, PersistentDataType.BYTE_ARRAY);
    }

    void prepare(ItemStack item) {
        if (!supported(item) || prepared(item)) return;
        byte[] original = item.serializeAsBytes();
        item.editPersistentDataContainer(pdc -> pdc.set(backupKey, PersistentDataType.BYTE_ARRAY, original));
        // Empty reductions mean this component itself never blocks damage or damages the weapon.
        item.setData(DataComponentTypes.BLOCKS_ATTACKS, BlocksAttacks.blocksAttacks()
            .blockDelaySeconds(0).disableCooldownScale(0).damageReductions(List.of()).build());
        item.setData(DataComponentTypes.USE_EFFECTS, UseEffects.useEffects()
            .canSprint(true).interactVibrations(false).speedMultiplier(1).build());
    }

    void restore(ItemStack item) {
        if (item == null || item.isEmpty()) return;
        byte[] bytes = item.getPersistentDataContainer().get(backupKey, PersistentDataType.BYTE_ARRAY);
        if (bytes == null) return;
        ItemStack original = ItemStack.deserializeBytes(bytes);
        restoreComponent(item, original, DataComponentTypes.BLOCKS_ATTACKS);
        restoreComponent(item, original, DataComponentTypes.USE_EFFECTS);
        item.editPersistentDataContainer(pdc -> pdc.remove(backupKey));
    }

    private <T> void restoreComponent(ItemStack item, ItemStack source, DataComponentType.Valued<T> type) {
        if (!source.isDataOverridden(type)) item.resetData(type);
        else if (source.hasData(type)) item.setData(type, source.getData(type));
        else item.unsetData(type);
    }

    void restoreInventory(Player p) {
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            ItemStack item = p.getInventory().getItem(i);
            if (item != null && prepared(item)) {
                restore(item);
            }
        }
        restore(p.getItemOnCursor());
    }

    void synchronize(Player p, boolean enabled) {
        int selected = p.getInventory().getHeldItemSlot();
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            ItemStack item = p.getInventory().getItem(i);
            if (item == null || item.isEmpty()) continue;
            if (enabled && i == selected && supported(item)) {
                if (!prepared(item)) prepare(item);
            } else if (prepared(item)) restore(item);
        }
    }
}
