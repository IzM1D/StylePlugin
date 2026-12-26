package io.github.dmcstyles;

import org.bukkit.FluidCollisionMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Native block interactions take precedence over combat input, including a use-item fallback. */
final class BlockInteractionPriority {
    private BlockInteractionPriority() {}

    static boolean functional(Block block) {
        return block != null && block.getType().isInteractable();
    }

    static boolean aimedAt(Player player) {
        var attribute = player.getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        double reach = attribute == null ? 4.5 : attribute.getValue();
        var hit = player.rayTraceBlocks(Math.max(0, reach), FluidCollisionMode.NEVER);
        return hit != null && functional(hit.getHitBlock());
    }
}
