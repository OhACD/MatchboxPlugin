package com.ohacd.matchbox.game.utils.listeners;

import com.ohacd.matchbox.game.GameSessionQuery;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.utils.GamePhase;
import io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.function.Predicate;

/**
 * Prevents players from interacting with blocks during active games.
 * Only allows interactions with items (for abilities and voting), plus
 * sign-mode sign placement/removal during the SWIPE phase.
 */
public class BlockInteractionProtectionListener implements Listener {
    private final GameSessionQuery gameManager;
    private final Predicate<Material> interactableBlock;

    /**
     * Creates a listener that prevents block interactions during active games.
     *
     * @param gameManager the game session query used to check active sessions
     */
    public BlockInteractionProtectionListener(GameSessionQuery gameManager) {
        this(gameManager, BlockInteractionProtectionListener::isServerInteractable);
    }

    /**
     * Creates a listener with a custom check for blocks that have their own
     * right-click behaviour (containers, doors, signs, ...).
     *
     * @param gameManager       the game session query used to check active sessions
     * @param interactableBlock returns {@code true} for block types with a right-click interaction
     */
    BlockInteractionProtectionListener(GameSessionQuery gameManager, Predicate<Material> interactableBlock) {
        this.gameManager = gameManager;
        this.interactableBlock = interactableBlock;
    }

    /**
     * Prevents block interactions during active games.
     * Allows item interactions (for abilities and voting).
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        
        // Check if player is in an active game
        if (!isPlayerInActiveGame(player)) {
            return;
        }

        // Allow item interactions (abilities, voting papers, etc.)
        // These are handled by other listeners
        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_AIR) {
            return;
        }

        // Block all block interactions (right-click on blocks, left-click on blocks)
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK || event.getAction() == Action.LEFT_CLICK_BLOCK) {
            Block clickedBlock = event.getClickedBlock();

            // Allow right-click sign placement in sign mode during SWIPE phase, but only against
            // blocks without their own right-click behaviour. Vanilla runs the block interaction
            // (open container, take flower from pot, edit another player's sign, ...) before
            // placing the held item, so interactable blocks must stay fully protected.
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                    && event.getHand() == EquipmentSlot.HAND
                    && clickedBlock != null
                    && gameManager.isSignModeEnabled()
                    && isInSwipePhase(player)
                    && isHoldingSignModeSignItem(player)
                    && isValidSignSurface(clickedBlock.getType())) {
                return;
            }

            // Allow left-click sign breaking in sign mode during SWIPE phase
            if (event.getAction() == Action.LEFT_CLICK_BLOCK
                    && gameManager.isSignModeEnabled()
                    && isInSwipePhase(player)
                    && clickedBlock != null
                    && clickedBlock.getType().name().contains("SIGN")
                    && isHoldingSignModeAxe(player)) {
                return;
            }

            denyInteraction(event);
        }
    }

    /**
     * Second line of defence against the flower-pot duplication / item-loss bugs:
     * Paper fires this from inside the pot's own interaction logic, so it still
     * applies if another plugin un-cancels the {@link PlayerInteractEvent}.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFlowerPotManipulate(PlayerFlowerPotManipulateEvent event) {
        if (isPlayerInActiveGame(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    private void denyInteraction(PlayerInteractEvent event) {
        event.setCancelled(true);
        // setCancelled(true) already denies both results on Paper; set them explicitly so the
        // intent survives API changes and is observable in tests.
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
    }

    /**
     * Checks if a player is in an active game.
     */
    private boolean isPlayerInActiveGame(Player player) {
        if (player == null || !player.isOnline()) {
            return false;
        }

        SessionGameContext context = gameManager.getContextForPlayer(player.getUniqueId());
        if (context == null) {
            return false;
        }

        return context.getGameState().isGameActive();
    }

    /**
     * Returns {@code true} if the player is currently in the SWIPE phase.
     */
    private boolean isInSwipePhase(Player player) {
        SessionGameContext context = gameManager.getContextForPlayer(player.getUniqueId());
        if (context == null) return false;
        return context.getPhaseManager().getCurrentPhase() == GamePhase.SWIPE;
    }

    /**
     * Returns {@code true} if the item held in the player's main hand is a
     * sign-mode sign item (a sign marked as a game item via the sign-mode PDC
     * tag). The sign-mode axe carries the same tag, so the material is checked too.
     */
    private boolean isHoldingSignModeSignItem(Player player) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held == null || !isSignItem(held.getType())) return false;
        return gameManager.isSignModeItem(held);
    }

    /**
     * Returns {@code true} if the item held in the player's main hand is the
     * sign-mode wooden axe.
     */
    private boolean isHoldingSignModeAxe(Player player) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held == null || held.getType() != Material.WOODEN_AXE) return false;
        return gameManager.isSignModeItem(held);
    }

    private boolean isValidSignSurface(Material blockType) {
        if (blockType == null || isFlowerPot(blockType)) return false;
        // Fences only "interact" to tie leashed mobs, which sign-mode players never have.
        return isFence(blockType) || !interactableBlock.test(blockType);
    }

    private static boolean isFence(Material material) {
        return material.name().endsWith("_FENCE");
    }

    private static boolean isSignItem(Material material) {
        return material != null && material.name().endsWith("_SIGN");
    }

    // Paper computes this from whether the block overrides vanilla's right-click handlers,
    // which is exactly the set of blocks that must not be interacted with here. The
    // deprecation only warns that item-side interactions are not covered.
    @SuppressWarnings("deprecation")
    private static boolean isServerInteractable(Material material) {
        return material.isInteractable();
    }

    /**
     * Matches empty and occupied flower pot variants across supported versions.
     */
    private boolean isFlowerPot(Material material) {
        if (material == null) {
            return false;
        }
        return material == Material.FLOWER_POT || material.name().startsWith("POTTED_");
    }
}
