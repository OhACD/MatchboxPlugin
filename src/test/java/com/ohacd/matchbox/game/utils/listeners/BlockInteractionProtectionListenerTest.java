package com.ohacd.matchbox.game.utils.listeners;

import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.state.GameState;
import com.ohacd.matchbox.game.phase.PhaseManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regressions for block interaction protection during active games, including the
 * flower-pot duplication bug and the sign-mode interaction bypass (containers / pots
 * reachable while holding sign-mode gear during SWIPE).
 */
class BlockInteractionProtectionListenerTest {

    /** Stand-in for {@code Material#isInteractable()}, which needs a running server. */
    private static final Set<Material> INTERACTABLE = EnumSet.of(
            Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL, Material.CRAFTING_TABLE,
            Material.FURNACE, Material.OAK_DOOR, Material.LEVER, Material.OAK_SIGN,
            Material.OAK_FENCE, Material.OAK_FENCE_GATE,
            Material.FLOWER_POT, Material.POTTED_DANDELION);

    private final GameManager gameManager = mock(GameManager.class);
    private final SessionGameContext context = mock(SessionGameContext.class);
    private final GameState gameState = mock(GameState.class);
    private final PhaseManager phaseManager = mock(PhaseManager.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);
    private final Player player = mock(Player.class);
    private final BlockInteractionProtectionListener listener =
            new BlockInteractionProtectionListener(gameManager, INTERACTABLE::contains);

    private void inGame(GamePhase phase, boolean signMode) {
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.getInventory()).thenReturn(inventory);
        when(gameManager.getContextForPlayer(id)).thenReturn(context);
        when(gameManager.isSignModeEnabled()).thenReturn(signMode);
        when(context.getGameState()).thenReturn(gameState);
        when(context.getPhaseManager()).thenReturn(phaseManager);
        when(gameState.isGameActive()).thenReturn(true);
        when(phaseManager.getCurrentPhase()).thenReturn(phase);
    }

    private void holding(Material material, boolean signModeItem) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(material);
        when(inventory.getItemInMainHand()).thenReturn(item);
        when(gameManager.isSignModeItem(item)).thenReturn(signModeItem);
    }

    private PlayerInteractEvent click(Action action, Material blockType, EquipmentSlot hand) {
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(blockType);
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getAction()).thenReturn(action);
        when(event.getClickedBlock()).thenReturn(block);
        when(event.getHand()).thenReturn(hand);
        listener.onPlayerInteract(event);
        return event;
    }

    private PlayerInteractEvent rightClick(Material blockType) {
        return click(Action.RIGHT_CLICK_BLOCK, blockType, EquipmentSlot.HAND);
    }

    private static void assertDenied(PlayerInteractEvent event) {
        verify(event).setCancelled(true);
        verify(event).setUseInteractedBlock(Event.Result.DENY);
        verify(event).setUseItemInHand(Event.Result.DENY);
    }

    private static void assertAllowed(PlayerInteractEvent event) {
        verify(event, never()).setCancelled(anyBoolean());
        verify(event, never()).setUseInteractedBlock(any());
        verify(event, never()).setUseItemInHand(any());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Material.class, names = {"FLOWER_POT", "POTTED_DANDELION"})
    @DisplayName("Right-clicking a flower pot with the sign-mode sign during SWIPE denies block and item use")
    void flowerPotWithSignModeSignIsDenied(Material pot) {
        inGame(GamePhase.SWIPE, true);
        holding(Material.OAK_SIGN, true);

        assertDenied(rightClick(pot));
    }

    @Test
    @DisplayName("Right-clicking a flower pot with the sign-mode axe during SWIPE denies block and item use")
    void flowerPotWithSignModeAxeIsDenied() {
        inGame(GamePhase.SWIPE, true);
        holding(Material.WOODEN_AXE, true);

        assertDenied(rightClick(Material.POTTED_DANDELION));
    }

    @Test
    @DisplayName("Right-clicking a potted flower variant outside sign mode is denied")
    void pottedVariantWithoutSignModeIsDenied() {
        inGame(GamePhase.DISCUSSION, false);
        holding(Material.AIR, false);

        assertDenied(rightClick(Material.POTTED_DANDELION));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Material.class, names = {"CHEST", "TRAPPED_CHEST", "BARREL", "CRAFTING_TABLE", "FURNACE", "OAK_DOOR", "LEVER", "OAK_FENCE_GATE"})
    @DisplayName("Interactable blocks cannot be used while holding the sign-mode sign during SWIPE")
    void interactableBlockWithSignModeSignIsDenied(Material block) {
        inGame(GamePhase.SWIPE, true);
        holding(Material.OAK_SIGN, true);

        assertDenied(rightClick(block));
    }

    @Test
    @DisplayName("Existing signs cannot be right-clicked (edited) while holding the sign-mode sign")
    void existingSignWithSignModeSignIsDenied() {
        inGame(GamePhase.SWIPE, true);
        holding(Material.OAK_SIGN, true);

        assertDenied(rightClick(Material.OAK_SIGN));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Material.class, names = {"STONE", "OAK_FENCE"})
    @DisplayName("Sign-mode sign can still be placed against plain blocks and fences during SWIPE")
    void signModeSignOnValidSurfaceIsAllowed(Material block) {
        inGame(GamePhase.SWIPE, true);
        holding(Material.OAK_SIGN, true);

        assertAllowed(rightClick(block));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Material.class, names = {"STONE", "OAK_LOG", "CHEST"})
    @DisplayName("Sign-mode axe does not get the sign-placement pass-through on right-click")
    void signModeAxeRightClickIsDenied(Material block) {
        inGame(GamePhase.SWIPE, true);
        holding(Material.WOODEN_AXE, true);

        assertDenied(rightClick(block));
    }

    @Test
    @DisplayName("Non sign-mode signs do not get the sign-placement pass-through")
    void foreignSignIsDenied() {
        inGame(GamePhase.SWIPE, true);
        holding(Material.OAK_SIGN, false);

        assertDenied(rightClick(Material.STONE));
    }

    @Test
    @DisplayName("Off-hand interaction is denied even when the main hand holds the sign-mode sign")
    void offHandInteractionIsDenied() {
        inGame(GamePhase.SWIPE, true);
        holding(Material.OAK_SIGN, true);

        assertDenied(click(Action.RIGHT_CLICK_BLOCK, Material.STONE, EquipmentSlot.OFF_HAND));
    }

    @Test
    @DisplayName("Sign placement is denied outside the SWIPE phase")
    void signPlacementOutsideSwipeIsDenied() {
        inGame(GamePhase.DISCUSSION, true);
        holding(Material.OAK_SIGN, true);

        assertDenied(rightClick(Material.STONE));
    }

    @Test
    @DisplayName("Sign placement is denied when sign mode is disabled")
    void signPlacementWithSignModeDisabledIsDenied() {
        inGame(GamePhase.SWIPE, false);
        holding(Material.OAK_SIGN, true);

        assertDenied(rightClick(Material.STONE));
    }

    @Test
    @DisplayName("Left-clicking a sign with the sign-mode axe during SWIPE is still allowed")
    void leftClickSignWithAxeIsAllowed() {
        inGame(GamePhase.SWIPE, true);
        holding(Material.WOODEN_AXE, true);

        assertAllowed(click(Action.LEFT_CLICK_BLOCK, Material.OAK_SIGN, EquipmentSlot.HAND));
    }

    @Test
    @DisplayName("Left-clicking a non-sign block with the sign-mode axe is denied")
    void leftClickNonSignWithAxeIsDenied() {
        inGame(GamePhase.SWIPE, true);
        holding(Material.WOODEN_AXE, true);

        assertDenied(click(Action.LEFT_CLICK_BLOCK, Material.CHEST, EquipmentSlot.HAND));
    }

    @Test
    @DisplayName("Right-clicking air is left to item listeners")
    void rightClickAirIsAllowed() {
        inGame(GamePhase.SWIPE, true);
        holding(Material.OAK_SIGN, true);

        assertAllowed(click(Action.RIGHT_CLICK_AIR, Material.AIR, EquipmentSlot.HAND));
    }

    @Test
    @DisplayName("Right-clicking blocks outside any active game is not cancelled")
    void rightClickWhenNotInGameIsAllowed() {
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(gameManager.getContextForPlayer(id)).thenReturn(null);

        assertAllowed(rightClick(Material.CHEST));
    }

    @Test
    @DisplayName("Flower pot manipulation is cancelled for players in an active game")
    void flowerPotManipulationInGameIsCancelled() {
        inGame(GamePhase.SWIPE, true);
        PlayerFlowerPotManipulateEvent event = mock(PlayerFlowerPotManipulateEvent.class);
        when(event.getPlayer()).thenReturn(player);

        listener.onFlowerPotManipulate(event);

        verify(event).setCancelled(true);
    }

    @Test
    @DisplayName("Flower pot manipulation is untouched for players outside a game")
    void flowerPotManipulationOutsideGameIsAllowed() {
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(gameManager.getContextForPlayer(id)).thenReturn(null);
        PlayerFlowerPotManipulateEvent event = mock(PlayerFlowerPotManipulateEvent.class);
        when(event.getPlayer()).thenReturn(player);

        listener.onFlowerPotManipulate(event);

        verify(event, never()).setCancelled(anyBoolean());
    }
}
