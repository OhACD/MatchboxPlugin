package com.ohacd.matchbox.game.utils.Managers;

import com.ohacd.matchbox.game.GameActionPort;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.phase.PhaseManager;
import com.ohacd.matchbox.game.state.GameState;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.listeners.GameItemProtectionListener;
import com.ohacd.matchbox.game.utils.listeners.VotePaperListener;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryManagerVotingTest {
    @ParameterizedTest
    @ValueSource(ints = {3, 20, 22})
    @SuppressWarnings("deprecation")
    void laysOutPapersForOtherOnlinePlayersAndClearsThemAfterVoting(int onlinePlayerCount) {
        Plugin plugin = mock(Plugin.class);
        when(plugin.namespace()).thenReturn("matchbox");
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        InventoryManager manager = new InventoryManager(plugin);

        Player voter = player("Voter", true);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(voter.getInventory()).thenReturn(inventory);
        Map<Integer, ItemStack> slots = new LinkedHashMap<>();
        when(inventory.getItem(anyInt())).thenAnswer(call -> slots.get(call.<Integer>getArgument(0)));
        doAnswer(call -> {
            int slot = call.getArgument(0);
            ItemStack item = call.getArgument(1);
            if (item == null) {
                slots.remove(slot);
            } else {
                slots.put(slot, item);
            }
            return null;
        }).when(inventory).setItem(anyInt(), any());

        List<Player> candidates = new ArrayList<>();
        candidates.add(voter);
        candidates.add(player("Offline", false));
        for (int i = 1; i < onlinePlayerCount; i++) {
            candidates.add(player("Target" + i, true));
        }

        try (var items = mockConstruction(ItemStack.class, (item, construction) -> {
            ItemMeta meta = mock(ItemMeta.class);
            PersistentDataContainer data = mock(PersistentDataContainer.class);
            when(item.getType()).thenReturn((Material) construction.arguments().getFirst());
            when(item.getItemMeta()).thenReturn(meta);
            when(meta.getPersistentDataContainer()).thenReturn(data);
            doAnswer(call -> {
                when(meta.getDisplayName()).thenReturn(call.getArgument(0, String.class));
                return null;
            }).when(meta).setDisplayName(anyString());
            doAnswer(call -> {
                NamespacedKey key = call.getArgument(0);
                when(data.get(key, PersistentDataType.STRING)).thenReturn(call.getArgument(2, String.class));
                return null;
            }).when(data).set(any(NamespacedKey.class), eq(PersistentDataType.STRING), anyString());
        })) {
            manager.giveVotingPapers(voter, candidates);

            List<Integer> expectedSlots = switch (onlinePlayerCount) {
                case 3 -> List.of(0, 1);
                case 20 -> List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 27, 28, 29, 30, 31, 32, 33, 34, 35, 18);
                default -> List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 27, 28, 29, 30, 31, 32, 33, 34, 35, 18, 19);
            };
            assertThat(slots.keySet()).containsExactlyElementsOf(expectedSlots);
            assertThat(slots.values()).extracting(InventoryManager::getVotingPaperTargetId)
                    .containsExactlyElementsOf(candidates.subList(2, expectedSlots.size() + 2).stream().map(Player::getUniqueId).toList());

            if (onlinePlayerCount == 20) {
                castVote(voter, candidates.getLast(), slots.get(18));
                assertThat(slots.get(18).getType()).isEqualTo(Material.GRAY_DYE);
            }

            ItemStack unrelatedDye = mock(ItemStack.class);
            when(unrelatedDye.getType()).thenReturn(Material.GRAY_DYE);
            slots.put(17, unrelatedDye);
            manager.clearVotingPapers(voter);

            assertThat(slots).containsExactlyEntriesOf(Map.of(17, unrelatedDye));
        }
    }

    private static Player player(String name, boolean online) {
        Player player = mock(Player.class);
        when(player.getName()).thenReturn(name);
        when(player.isOnline()).thenReturn(online);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        return player;
    }

    private static void castVote(Player voter, Player target, ItemStack paper) {
        GameActionPort actions = mock(GameActionPort.class);
        SessionGameContext context = mock(SessionGameContext.class);
        GameState state = mock(GameState.class);
        PhaseManager phase = mock(PhaseManager.class);
        when(actions.getContextForPlayer(voter.getUniqueId())).thenReturn(context);
        when(context.getGameState()).thenReturn(state);
        when(context.getPhaseManager()).thenReturn(phase);
        when(state.isGameActive()).thenReturn(true);
        when(state.isAlive(voter.getUniqueId())).thenReturn(true);
        when(state.isAlive(target.getUniqueId())).thenReturn(true);
        when(phase.isPhase(GamePhase.VOTING)).thenReturn(true);
        when(actions.handleVote(voter, target)).thenReturn(true);

        InventoryClickEvent click = mock(InventoryClickEvent.class);
        when(click.getWhoClicked()).thenReturn(voter);
        when(click.getClick()).thenReturn(ClickType.LEFT);
        when(click.getCurrentItem()).thenReturn(paper);
        when(click.getSlot()).thenReturn(18);
        UUID targetId = target.getUniqueId();
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(targetId)).thenReturn(target);
            new VotePaperListener(actions).onInventoryClick(click);
        }

        verify(click).setCancelled(true);
        verify(actions).handleVote(voter, target);

        GameItemProtectionListener protection = new GameItemProtectionListener(actions);
        PlayerInventory inventory = voter.getInventory();
        ItemStack indicator = inventory.getItem(18);
        when(click.getClick()).thenReturn(ClickType.RIGHT);
        when(click.getCurrentItem()).thenReturn(indicator);
        protection.onInventoryClick(click);
        verify(click, times(2)).setCancelled(true);

        InventoryDragEvent drag = mock(InventoryDragEvent.class);
        InventoryView view = mock(InventoryView.class);
        when(drag.getWhoClicked()).thenReturn(voter);
        when(drag.getView()).thenReturn(view);
        when(drag.getRawSlots()).thenReturn(Set.of(63));
        when(view.getInventory(63)).thenReturn(inventory);
        when(view.convertSlot(63)).thenReturn(18);
        protection.onInventoryDrag(drag);
        verify(drag).setCancelled(true);
    }
}
