package com.ohacd.matchbox.game.session;

import com.ohacd.matchbox.utils.MockBukkitFactory;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SessionSpectatorsTest {
    private final Plugin plugin = MockBukkitFactory.createMockPlugin();
    private final List<Player> live = new ArrayList<>();
    private MockedConstruction<ItemStack> items;
    private SessionSpectators spectators;
    private Player ghost;
    private Player alive;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        items = mockConstruction(ItemStack.class);
        spectators = new SessionSpectators(plugin, session -> session.equals("Arena") ? List.copyOf(live) : List.of());
        ghost = player("Ghost");
        alive = player("Alive");
        live.add(alive);
    }

    @AfterEach
    void tearDown() {
        items.close();
        MockBukkitFactory.tearDownBukkitMocks();
    }

    @Test
    void eliminatedPlayerBecomesHiddenFlyingSpectatorUntilCleared() {
        assertThat(spectators.makeGhost(ghost, "Arena")).isTrue();

        assertThat(ghost.getGameMode()).isEqualTo(GameMode.ADVENTURE);
        assertThat(spectators.isGhost(ghost.getUniqueId())).isTrue();
        assertThat(spectators.contains(ghost.getUniqueId())).isFalse();
        verify(alive).hidePlayer(plugin, ghost);
        verify(ghost, never()).hidePlayer(plugin, ghost);
        verify(ghost).setAllowFlight(true);
        verify(ghost).setFlying(true);
        verify(ghost.getInventory()).setItem(SessionSpectators.COMPASS_SLOT, items.constructed().getLast());

        spectators.clearGhost(ghost);

        assertThat(spectators.isGhost(ghost.getUniqueId())).isFalse();
        verify(alive).showPlayer(plugin, ghost);
        verify(ghost).setAllowFlight(false);
        verify(ghost).setCollidable(true);
    }

    @Test
    void teleportsOnlyToLivePlayersOfTheWatchedSession() {
        spectators.makeGhost(ghost, "Arena");
        Location target = mock(Location.class);
        when(alive.getLocation()).thenReturn(target);
        when(ghost.teleport(target)).thenReturn(true);

        assertThat(spectators.teleportTo(ghost, "Other", alive.getUniqueId())).isFalse();
        assertThat(spectators.teleportTo(ghost, "Arena", alive.getUniqueId())).isTrue();
        verify(ghost).teleport(target);
        verify(ghost).sendMessage("§aTeleported to Alive.");

        live.clear();
        assertThat(spectators.teleportTo(ghost, "Arena", alive.getUniqueId())).isFalse();
        verify(ghost).sendMessage("§cThat player is no longer in the game.");
    }

    @Test
    void menuListsLivePlayersAndMapsSlotsToThem() {
        spectators.makeGhost(ghost, "Arena");
        Inventory menu = mock(Inventory.class);
        ArgumentCaptor<InventoryHolder> holder = ArgumentCaptor.forClass(InventoryHolder.class);
        when(Bukkit.getServer().createInventory(holder.capture(), eq(9), any(Component.class))).thenReturn(menu);

        spectators.openTeleportMenu(ghost);

        verify(menu).setItem(0, items.constructed().getLast());
        verify(ghost).openInventory(menu);
        var teleportMenu = (SessionSpectators.TeleportMenu) holder.getValue();
        assertThat(teleportMenu.getSessionName()).isEqualTo("Arena");
        assertThat(teleportMenu.getTarget(0)).isEqualTo(alive.getUniqueId());
        assertThat(teleportMenu.getTarget(1)).isNull();

        live.clear();
        spectators.openTeleportMenu(ghost);
        verify(ghost).sendMessage("§cThere are no live players to teleport to.");
        verify(Bukkit.getServer()).createInventory(any(InventoryHolder.class), anyInt(), any(Component.class));
    }

    @Test
    void ghostsStayHiddenAcrossReconnectsAndFromNewPlayers() {
        spectators.makeGhost(ghost, "Arena");
        PlayerQuitEvent quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(ghost);
        spectators.onQuit(quit);
        verify(alive).showPlayer(plugin, ghost);
        assertThat(spectators.isGhost(ghost.getUniqueId())).isTrue();

        PlayerJoinEvent rejoin = mock(PlayerJoinEvent.class);
        when(rejoin.getPlayer()).thenReturn(ghost);
        spectators.onJoin(rejoin);
        verify(alive, times(2)).hidePlayer(plugin, ghost);

        Player newcomer = player("Newcomer");
        PlayerJoinEvent join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(newcomer);
        spectators.onJoin(join);
        verify(newcomer).hidePlayer(plugin, ghost);
    }

    @Test
    void endingTheSessionClearsGhostsAndJoinRemovesStrayCompasses() {
        spectators.makeGhost(ghost, "Arena");
        spectators.endSession("Arena");
        assertThat(spectators.isGhost(ghost.getUniqueId())).isFalse();
        verify(alive).showPlayer(plugin, ghost);

        ItemStack stray = compass();
        when(alive.getInventory().getContents()).thenReturn(new ItemStack[] {null, stray});
        PlayerJoinEvent join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(alive);
        spectators.onJoin(join);
        verify(alive.getInventory()).setItem(1, null);
    }

    static ItemStack compass() {
        ItemStack compass = mock(ItemStack.class);
        PersistentDataContainerView data = mock(PersistentDataContainerView.class);
        when(compass.getType()).thenReturn(Material.COMPASS);
        when(compass.getPersistentDataContainer()).thenReturn(data);
        when(data.has(SessionSpectators.COMPASS_KEY, PersistentDataType.BOOLEAN)).thenReturn(true);
        return compass;
    }

    private static Player player(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        AtomicReference<GameMode> mode = new AtomicReference<>(GameMode.SURVIVAL);
        when(player.getGameMode()).thenAnswer(call -> mode.get());
        doAnswer(call -> {
            mode.set(call.getArgument(0));
            return null;
        }).when(player).setGameMode(any());
        MockBukkitFactory.registerMockPlayer(player);
        return player;
    }
}
