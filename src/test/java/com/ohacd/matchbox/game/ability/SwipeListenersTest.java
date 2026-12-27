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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Spark swipe: activating the slot-27 paper opens a window, the window is spent by hitting a player,
 * and an unused window restores the paper when it expires.
 */
class SwipeListenersTest {
    private static final int SWIPE_SLOT = 27;

    private final List<Runnable> delayed = new ArrayList<>();
    private final List<Long> delayTicks = new ArrayList<>();
    private final GameActionPort port = mock(GameActionPort.class);
    private Plugin plugin;
    private MockedConstruction<ItemStack> items;
    private SessionGameContext context;
    private Player spark;
    private Player medic;
    private Player innocent;
    private SwipeActivationListener activation;
    private SwipeHitListener hit;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        when(Bukkit.getScheduler().runTaskLater(any(Plugin.class), any(Runnable.class), anyLong())).thenAnswer(call -> {
            delayed.add(call.getArgument(1));
            delayTicks.add(call.getArgument(2));
            return mock(BukkitTask.class);
        });
        items = mockConstruction(ItemStack.class);
        plugin = mock(Plugin.class);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());

        spark = player("Spark");
        medic = player("Medic");
        innocent = player("Innocent");
        context = new SessionGameContext(plugin, "Arena");
        for (Player p : List.of(spark, medic, innocent)) {
            context.getGameState().addAlivePlayer(p);
        }
        context.getGameState().setRole(spark.getUniqueId(), Role.SPARK);
        context.getGameState().setRole(medic.getUniqueId(), Role.MEDIC);
        context.getGameState().setRole(innocent.getUniqueId(), Role.INNOCENT);
        context.getPhaseManager().setPhase(GamePhase.SWIPE);

        when(port.getContextForPlayer(any())).thenReturn(context);
        when(port.startSwipeWindow(any(), anyInt())).thenAnswer(call -> {
            Player p = call.getArgument(0);
            long expiry = System.currentTimeMillis() + call.<Integer>getArgument(1) * 1000L;
            context.getActiveSwipeWindow().put(p.getUniqueId(), expiry);
            return expiry;
        });
        activation = new SwipeActivationListener(port, plugin);
        hit = new SwipeHitListener(port);
    }

    @AfterEach
    void tearDown() {
        items.close();
        MockBukkitFactory.tearDownBukkitMocks();
    }

    @Nested
    class InventoryActivation {
        @Test
        void sparkClickingSwipePaperOpensEightSecondWindowAndConsumesPaper() {
            InventoryClickEvent event = click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT);

            activation.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isTrue();
            verify(port).startSwipeWindow(spark, 8);
            verify(spark.getInventory()).setItem(SWIPE_SLOT, items.constructed().getLast());
            verify(spark).updateInventory();
            assertThat(delayTicks).containsExactly(160L);
        }

        @Test
        void leftClickAlsoActivates() {
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, paper(), ClickType.LEFT), context);

            verify(port).startSwipeWindow(spark, 8);
        }

        @Test
        void unusedWindowRestoresThePaperWhenItExpires() {
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT), context);

            delayed.getFirst().run();

            verify(port).endSwipeWindow(spark.getUniqueId());
            verify(port).restoreAbilityPaper(spark);
        }

        @Test
        void successfulSwipeKeepsThePaperConsumedForTheRound() {
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT), context);
            context.getActiveSwipeWindow().remove(spark.getUniqueId());

            delayed.getFirst().run();

            verify(port, never()).restoreAbilityPaper(any());
        }

        @Test
        void staleExpiryTaskDoesNotCloseANewerWindow() {
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT), context);
            context.getActiveSwipeWindow().put(spark.getUniqueId(), System.currentTimeMillis() + 60_000L);

            delayed.getFirst().run();

            verify(port, never()).endSwipeWindow(any());
            verify(port, never()).restoreAbilityPaper(any());
        }

        @Test
        void expiryTaskSkipsPlayersWhoLeftOrWhoseSessionEnded() {
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT), context);
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT), context);
            when(port.getContextForPlayer(spark.getUniqueId())).thenReturn(null);
            delayed.get(0).run();
            when(spark.isOnline()).thenReturn(false);
            delayed.get(1).run();

            verify(port, never()).restoreAbilityPaper(any());
        }

        @Test
        void nonSparkCannotActivateSwipe() {
            InventoryClickEvent event = click(medic, SWIPE_SLOT, paper(), ClickType.RIGHT);

            activation.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isFalse();
            verify(port, never()).startSwipeWindow(any(), anyInt());
        }

        @Test
        void cannotActivateOutsideSwipePhase() {
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
            InventoryClickEvent event = click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT);

            activation.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isFalse();
            verify(port, never()).startSwipeWindow(any(), anyInt());
        }

        @Test
        void usedIndicatorOrOtherSlotsDoNotActivate() {
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, item(Material.GRAY_DYE), ClickType.RIGHT), context);
            activation.handleInventoryClick(click(spark, 5, paper(), ClickType.RIGHT), context);
            activation.handleInventoryClick(click(spark, SWIPE_SLOT, null, ClickType.RIGHT), context);

            verify(port, never()).startSwipeWindow(any(), anyInt());
        }

        @Test
        void otherClickTypesAreBlockedSoThePaperCannotBeMovedButDoNotActivate() {
            InventoryClickEvent event = click(spark, SWIPE_SLOT, paper(), ClickType.NUMBER_KEY);

            activation.handleInventoryClick(event, context);

            assertThat(event.isCancelled()).isTrue();
            verify(port, never()).startSwipeWindow(any(), anyInt());
        }

        @Test
        void paperIsKeptWhenTheWindowIsRefused() {
            doReturn(null).when(port).startSwipeWindow(any(), anyInt());

            activation.handleInventoryClick(click(spark, SWIPE_SLOT, paper(), ClickType.RIGHT), context);

            verify(spark.getInventory(), never()).setItem(anyInt(), any());
            assertThat(delayed).isEmpty();
        }
    }

    @Nested
    class HeldActivation {
        @Test
        void rightClickingWhileHoldingTheSwipePaperOpensWindowAndConsumesIt() {
            ItemStack paper = paper();
            hold(spark, SWIPE_SLOT, paper);
            PlayerInteractEvent event = interact(spark, Action.RIGHT_CLICK_AIR);

            activation.handlePlayerInteract(event, context);

            verify(event).setCancelled(true);
            verify(port).startSwipeWindow(spark, 8);
            verify(spark.getInventory()).setItem(SWIPE_SLOT, items.constructed().getLast());
            delayed.getFirst().run();
            verify(port).restoreAbilityPaper(spark);
        }

        @Test
        void leftClickOrADifferentPaperDoesNothing() {
            hold(spark, SWIPE_SLOT, paper());
            activation.handlePlayerInteract(interact(spark, Action.LEFT_CLICK_AIR), context);

            ItemStack otherPaper = paper();
            when(spark.getInventory().getItemInMainHand()).thenReturn(otherPaper);
            activation.handlePlayerInteract(interact(spark, Action.RIGHT_CLICK_BLOCK), context);

            verify(port, never()).startSwipeWindow(any(), anyInt());
        }

        @Test
        void requiresSparkInSwipePhase() {
            hold(medic, SWIPE_SLOT, paper());
            activation.handlePlayerInteract(interact(medic, Action.RIGHT_CLICK_AIR), context);

            hold(spark, SWIPE_SLOT, paper());
            context.getPhaseManager().setPhase(GamePhase.VOTING);
            activation.handlePlayerInteract(interact(spark, Action.RIGHT_CLICK_AIR), context);

            verify(port, never()).startSwipeWindow(any(), anyInt());
        }

        @Test
        void refusedWindowKeepsHeldPaper() {
            doReturn(null).when(port).startSwipeWindow(any(), anyInt());
            hold(spark, SWIPE_SLOT, paper());

            activation.handlePlayerInteract(interact(spark, Action.RIGHT_CLICK_AIR), context);

            verify(spark.getInventory(), never()).setItem(anyInt(), any());
        }
    }

    @Nested
    class Hit {
        @Test
        void hittingAPlayerWithAnOpenWindowDelegatesTheSwipe() {
            when(port.isSwipeWindowActive(spark.getUniqueId())).thenReturn(true);
            PlayerInteractEntityEvent event = interactEntity(spark, innocent);

            hit.handlePlayerInteractEntity(event, context);

            verify(port).handleSwipe(spark, innocent);
            assertThat(event.isCancelled()).isTrue();
        }

        @Test
        void withoutAnOpenWindowTheInteractionPassesThrough() {
            PlayerInteractEntityEvent event = interactEntity(spark, innocent);

            hit.handlePlayerInteractEntity(event, context);

            verify(port, never()).handleSwipe(any(), any());
            assertThat(event.isCancelled()).isFalse();
        }

        @Test
        void ignoredOutsideSwipePhaseAndForNonPlayerTargets() {
            when(port.isSwipeWindowActive(spark.getUniqueId())).thenReturn(true);
            hit.handlePlayerInteractEntity(interactEntity(spark, mock(Entity.class)), context);
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
            hit.handlePlayerInteractEntity(interactEntity(spark, innocent), context);

            verify(port, never()).handleSwipe(any(), any());
        }
    }

    @Test
    void nonPlayerClickersAreIgnored() {
        InventoryClickEvent event = mock(InventoryClickEvent.class);
        when(event.getWhoClicked()).thenReturn(mock(org.bukkit.entity.HumanEntity.class));

        activation.handleInventoryClick(event, context);

        verifyNoInteractions(port);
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
