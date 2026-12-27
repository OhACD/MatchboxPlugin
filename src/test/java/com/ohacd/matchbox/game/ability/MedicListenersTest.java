package com.ohacd.matchbox.game.ability;

import com.ohacd.matchbox.game.GameActionPort;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Medic abilities: the slot-27 cure window (once per round), curing by hitting a player, and the
 * slot-28 Healing Sight (once per round).
 */
class MedicListenersTest {
    private static final int CURE_SLOT = 27;
    private static final int SIGHT_SLOT = 28;

    private final List<Runnable> delayed = new ArrayList<>();
    private final GameActionPort port = mock(GameActionPort.class);
    private MockedConstruction<ItemStack> items;
    private SessionGameContext context;
    private Player medic;
    private Player spark;
    private Player innocent;
    private MedicAbilityListener cureActivation;
    private MedicHitListener cureHit;
    private MedicSightListener sight;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        when(Bukkit.getScheduler().runTaskLater(any(Plugin.class), any(Runnable.class), anyLong())).thenAnswer(call -> {
            delayed.add(call.getArgument(1));
            return mock(BukkitTask.class);
        });
        items = mockConstruction(ItemStack.class);
        Plugin plugin = mock(Plugin.class);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());

        medic = player("Medic");
        spark = player("Spark");
        innocent = player("Innocent");
        context = new SessionGameContext(plugin, "Arena");
        for (Player p : List.of(medic, spark, innocent)) {
            context.getGameState().addAlivePlayer(p);
        }
        context.getGameState().setRole(medic.getUniqueId(), Role.MEDIC);
        context.getGameState().setRole(spark.getUniqueId(), Role.SPARK);
        context.getGameState().setRole(innocent.getUniqueId(), Role.INNOCENT);
        context.getPhaseManager().setPhase(GamePhase.SWIPE);

        when(port.getContextForPlayer(any())).thenReturn(context);
        when(port.startCureWindow(any(), anyInt())).thenAnswer(call -> {
            Player p = call.getArgument(0);
            long expiry = System.currentTimeMillis() + call.<Integer>getArgument(1) * 1000L;
            context.getActiveCureWindow().put(p.getUniqueId(), expiry);
            return expiry;
        });
        cureActivation = new MedicAbilityListener(port, plugin);
        cureHit = new MedicHitListener(port);
        sight = new MedicSightListener(port);
    }

    @AfterEach
    void tearDown() {
        items.close();
        MockBukkitFactory.tearDownBukkitMocks();
    }

    @Nested
    class CureActivation {
        @Test
        void medicClickingCurePaperOpensWindowAndConsumesPaper() {
            InventoryClickEvent event = click(medic, CURE_SLOT, paper(), ClickType.LEFT);

            cureActivation.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isTrue();
            verify(port).startCureWindow(medic, 8);
            verify(medic.getInventory()).setItem(CURE_SLOT, items.constructed().getLast());
        }

        @Test
        void unusedCureWindowRestoresPaperButASuccessfulCureDoesNot() {
            cureActivation.handleInventoryClick(click(medic, CURE_SLOT, paper(), ClickType.RIGHT), context);
            delayed.getFirst().run();
            verify(port).endCureWindow(medic.getUniqueId());
            verify(port).restoreAbilityPaper(medic);

            cureActivation.handleInventoryClick(click(medic, CURE_SLOT, paper(), ClickType.RIGHT), context);
            context.getActiveCureWindow().clear();
            delayed.getLast().run();
            verify(port, org.mockito.Mockito.times(1)).restoreAbilityPaper(medic);
        }

        @Test
        void cureIsOncePerRound() {
            context.getGameState().markCured(medic.getUniqueId());

            cureActivation.handleInventoryClick(click(medic, CURE_SLOT, paper(), ClickType.RIGHT), context);
            hold(medic, CURE_SLOT, paper());
            cureActivation.handlePlayerInteract(interact(medic, Action.RIGHT_CLICK_AIR), context);

            verify(port, never()).startCureWindow(any(), anyInt());
        }

        @Test
        void sparkOrInnocentCannotOpenACureWindow() {
            cureActivation.handleInventoryClick(click(spark, CURE_SLOT, paper(), ClickType.RIGHT), context);
            cureActivation.handleInventoryClick(click(innocent, CURE_SLOT, paper(), ClickType.RIGHT), context);

            verify(port, never()).startCureWindow(any(), anyInt());
        }

        @Test
        void cannotActivateOutsideSwipePhase() {
            context.getPhaseManager().setPhase(GamePhase.VOTING);

            cureActivation.handleInventoryClick(click(medic, CURE_SLOT, paper(), ClickType.RIGHT), context);

            verify(port, never()).startCureWindow(any(), anyInt());
        }

        @Test
        void nonActivatingClickBlocksPaperMovementOnly() {
            InventoryClickEvent event = click(medic, CURE_SLOT, paper(), ClickType.DROP);

            cureActivation.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isTrue();
            verify(port, never()).startCureWindow(any(), anyInt());
        }

        @Test
        void refusedWindowKeepsPaper() {
            doReturn(null).when(port).startCureWindow(any(), anyInt());

            cureActivation.handleInventoryClick(click(medic, CURE_SLOT, paper(), ClickType.RIGHT), context);
            hold(medic, CURE_SLOT, paper());
            cureActivation.handlePlayerInteract(interact(medic, Action.RIGHT_CLICK_AIR), context);

            verify(medic.getInventory(), never()).setItem(anyInt(), any());
            assertThat(delayed).isEmpty();
        }

        @Test
        void heldCurePaperActivatesOnRightClickAndRestoresWhenUnused() {
            hold(medic, CURE_SLOT, paper());
            PlayerInteractEvent event = interact(medic, Action.RIGHT_CLICK_BLOCK);

            cureActivation.handlePlayerInteract(event, context);

            verify(event).setCancelled(true);
            verify(medic.getInventory()).setItem(CURE_SLOT, items.constructed().getLast());
            delayed.getFirst().run();
            verify(port).restoreAbilityPaper(medic);
        }

        @Test
        void heldPaperIgnoredForWrongRoleWrongPhaseOrLeftClick() {
            hold(medic, CURE_SLOT, paper());
            cureActivation.handlePlayerInteract(interact(medic, Action.LEFT_CLICK_BLOCK), context);
            hold(spark, CURE_SLOT, paper());
            cureActivation.handlePlayerInteract(interact(spark, Action.RIGHT_CLICK_AIR), context);
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
            cureActivation.handlePlayerInteract(interact(medic, Action.RIGHT_CLICK_AIR), context);

            verify(port, never()).startCureWindow(any(), anyInt());
        }
    }

    @Nested
    class CureHit {
        @Test
        void hittingAPlayerWithAnOpenCureWindowDelegatesTheCure() {
            when(port.isCureWindowActive(medic.getUniqueId())).thenReturn(true);
            PlayerInteractEntityEvent event = interactEntity(medic, innocent);

            cureHit.handlePlayerInteractEntity(event, context);

            verify(port).handleCure(medic, innocent);
            assertThat(event.isCancelled()).isTrue();
        }

        @Test
        void noWindowWrongPhaseOrNonPlayerTargetDoesNotCure() {
            cureHit.handlePlayerInteractEntity(interactEntity(medic, innocent), context);
            when(port.isCureWindowActive(medic.getUniqueId())).thenReturn(true);
            cureHit.handlePlayerInteractEntity(interactEntity(medic, mock(Entity.class)), context);
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
            cureHit.handlePlayerInteractEntity(interactEntity(medic, innocent), context);

            verify(port, never()).handleCure(any(), any());
        }
    }

    @Nested
    class HealingSight {
        @Test
        void medicClickActivatesHealingSightAndConsumesPaper() {
            InventoryClickEvent event = click(medic, SIGHT_SLOT, paper(), ClickType.RIGHT);

            sight.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isTrue();
            verify(port).activateHealingSight(medic);
            verify(medic.getInventory()).setItem(SIGHT_SLOT, items.constructed().getLast());
        }

        @Test
        void healingSightIsOncePerRound() {
            context.getGameState().markUsedHealingSight(medic.getUniqueId());

            sight.handleInventoryClick(click(medic, SIGHT_SLOT, paper(), ClickType.RIGHT), context);
            hold(medic, SIGHT_SLOT, paper());
            sight.handlePlayerInteract(interact(medic, Action.RIGHT_CLICK_AIR), context);

            verify(port, never()).activateHealingSight(any());
        }

        @Test
        void onlyMedicInSwipePhaseWithPaperInSightSlot() {
            sight.handleInventoryClick(click(spark, SIGHT_SLOT, paper(), ClickType.RIGHT), context);
            sight.handleInventoryClick(click(medic, CURE_SLOT, paper(), ClickType.RIGHT), context);
            sight.handleInventoryClick(click(medic, SIGHT_SLOT, item(Material.GRAY_DYE), ClickType.RIGHT), context);
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
            sight.handleInventoryClick(click(medic, SIGHT_SLOT, paper(), ClickType.RIGHT), context);

            verify(port, never()).activateHealingSight(any());
        }

        @Test
        void nonActivatingClickBlocksPaperMovementOnly() {
            InventoryClickEvent event = click(medic, SIGHT_SLOT, paper(), ClickType.SWAP_OFFHAND);

            sight.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isTrue();
            verify(port, never()).activateHealingSight(any());
        }

        @Test
        void heldSightPaperActivatesOnRightClick() {
            hold(medic, SIGHT_SLOT, paper());
            PlayerInteractEvent event = interact(medic, Action.RIGHT_CLICK_AIR);

            sight.handlePlayerInteract(event, context);

            verify(event).setCancelled(true);
            verify(port).activateHealingSight(medic);
            verify(medic.getInventory()).setItem(SIGHT_SLOT, items.constructed().getLast());
        }

        @Test
        void heldPaperIgnoredWhenNotTheSightPaperOrWrongRoleOrPhase() {
            ItemStack held = paper();
            ItemStack inSlot = paper();
            when(medic.getInventory().getItemInMainHand()).thenReturn(held);
            when(medic.getInventory().getItem(SIGHT_SLOT)).thenReturn(inSlot);
            sight.handlePlayerInteract(interact(medic, Action.RIGHT_CLICK_AIR), context);

            hold(spark, SIGHT_SLOT, paper());
            sight.handlePlayerInteract(interact(spark, Action.RIGHT_CLICK_AIR), context);

            hold(medic, SIGHT_SLOT, paper());
            sight.handlePlayerInteract(interact(medic, Action.LEFT_CLICK_AIR), context);
            context.getPhaseManager().setPhase(GamePhase.VOTING);
            sight.handlePlayerInteract(interact(medic, Action.RIGHT_CLICK_AIR), context);

            verify(port, never()).activateHealingSight(any());
        }
    }

    // ---- helpers ----

    private static Player player(String name) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getName()).thenReturn(name);
        when(player.isOnline()).thenReturn(true);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        return player;
    }

    private static ItemStack item(Material material) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(material);
        return item;
    }

    private static ItemStack paper() {
        return item(Material.PAPER);
    }

    private static void hold(Player player, int slot, ItemStack item) {
        when(player.getInventory().getItem(slot)).thenReturn(item);
        when(player.getInventory().getItemInMainHand()).thenReturn(item);
    }

    private static InventoryClickEvent click(Player player, int slot, ItemStack current, ClickType type) {
        InventoryClickEvent event = mock(InventoryClickEvent.class);
        AtomicBoolean cancelled = new AtomicBoolean();
        when(event.getWhoClicked()).thenReturn(player);
        when(event.getSlot()).thenReturn(slot);
        when(event.getRawSlot()).thenReturn(slot);
        when(event.getClickedInventory()).thenReturn(mock(Inventory.class));
        when(event.getSlotType()).thenReturn(InventoryType.SlotType.CONTAINER);
        when(event.getCurrentItem()).thenReturn(current);
        when(event.getClick()).thenReturn(type);
        when(event.isCancelled()).thenAnswer(call -> cancelled.get());
        doAnswer(call -> {
            cancelled.set(call.getArgument(0));
            return null;
        }).when(event).setCancelled(anyBoolean());
        return event;
    }

    private static PlayerInteractEvent interact(Player player, Action action) {
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getAction()).thenReturn(action);
        return event;
    }

    private static PlayerInteractEntityEvent interactEntity(Player actor, Entity target) {
        PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
        AtomicBoolean cancelled = new AtomicBoolean();
        when(event.getPlayer()).thenReturn(actor);
        when(event.getRightClicked()).thenReturn(target);
        when(event.isCancelled()).thenAnswer(call -> cancelled.get());
        doAnswer(call -> {
            cancelled.set(call.getArgument(0));
            return null;
        }).when(event).setCancelled(anyBoolean());
        return event;
    }
}
