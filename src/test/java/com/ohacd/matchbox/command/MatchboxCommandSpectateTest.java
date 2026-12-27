package com.ohacd.matchbox.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchboxCommandSpectateTest {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack source = mock(CommandSourceStack.class);
    private Location home;
    private Location arena;
    private final Player watcher = player("Watcher");
    private final Player contestant = player("Contestant");
    private final AtomicReference<GameMode> mode = new AtomicReference<>(GameMode.CREATIVE);
    private GameManager games;
    private SessionManager sessions;
    private Plugin plugin;
    private MockedConstruction<ItemStack> items;

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
        items = mockConstruction(ItemStack.class);
        var plugin = TestPluginFactory.getMockPlugin();
        this.plugin = plugin;
        MockBukkitFactory.registerMockPlayer(watcher);
        MockBukkitFactory.registerMockPlayer(contestant);
        games = plugin.getGameManager();
        sessions = plugin.getSessionManager();
        home = locationInLoadedWorld("lobby");
        arena = locationInLoadedWorld("arena");
        when(watcher.getLocation()).thenReturn(home);
        when(watcher.getGameMode()).thenAnswer(call -> mode.get());
        doAnswer(call -> {
            mode.set(call.getArgument(0));
            return null;
        }).when(watcher).setGameMode(any());
        when(watcher.teleport(arena)).thenReturn(true);
        when(watcher.teleport(home)).thenReturn(true);
        when(Bukkit.getServer().getPlayer(watcher.getUniqueId())).thenReturn(watcher);
        startSession("Arena", contestant, arena);
        sessions.createSession("Waiting");
        when(source.getSender()).thenReturn(watcher);
        dispatcher.getRoot().addChild(new MatchboxCommand(plugin, sessions, games, null).createCommand());
    }

    @AfterEach
    void tearDown() {
        items.close();
        TestPluginFactory.tearDownMockPlugin();
    }

    @Test
    void watchesAsANonParticipantAndLeavesToOriginalLocationAndMode() throws Exception {
        assertThat(dispatcher.execute("matchbox spectate arena", source)).isEqualTo(1);

        verify(watcher).teleport(arena);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.ADVENTURE);
        verify(watcher).setAllowFlight(true);
        verify(watcher).setFlying(true);
        verify(watcher).setCollidable(false);
        verify(contestant).hidePlayer(plugin, watcher);
        verify(watcher.getInventory()).clear();
        verify(watcher.getInventory()).setItem(8, items.constructed().getLast());
        assertThat(games.getSpectators().isGhost(watcher.getUniqueId())).isTrue();
        assertThat(sessions.getSession("Arena").getPlayerIds()).containsExactly(contestant.getUniqueId());
        assertThat(games.getContext("Arena").getGameState().getAllParticipatingPlayerIds()).containsExactly(contestant.getUniqueId());
        assertThat(games.getContextForPlayer(watcher.getUniqueId())).isNull();
        dispatcher.execute("matchbox join Waiting", source);
        assertThat(sessions.getSession("Waiting").getPlayerIds()).isEmpty();

        dispatcher.execute("matchbox leave", source);

        verify(watcher).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        verify(contestant).showPlayer(plugin, watcher);
        verify(watcher.getInventory()).setContents(any());
        verify(watcher).setCollidable(true);
        assertThat(games.isSpectating(watcher)).isFalse();
        assertThat(games.getSpectators().isGhost(watcher.getUniqueId())).isFalse();
    }

    @Test
    void suggestsOnlyRunningGamesAndRejectsWaitingSessionsMembersAndConsole() throws Exception {
        assertThat(dispatcher.getCompletionSuggestions(dispatcher.parse("matchbox spectate ", source))
                .join().getList()).extracting(Suggestion::getText).containsExactly("Arena");
        assertThat(dispatcher.execute("matchbox spectate Waiting", source)).isZero();
        verify(watcher).sendMessage("§cNo running session named 'Waiting'.");

        sessions.getSession("Waiting").addPlayer(watcher);
        dispatcher.execute("matchbox spectate Arena", source);
        verify(watcher).sendMessage("§cLeave your current game or waiting session before spectating.");
        verify(watcher, never()).teleport(any(Location.class));

        var console = mock(ConsoleCommandSender.class);
        when(source.getSender()).thenReturn(console);
        dispatcher.execute("matchbox spectate Arena", source);
        verify(console).sendMessage("§cThis command can only be used by players.");
    }

    @Test
    void disconnectAndStoppingTheWatchedGameRestoreSpectators() throws Exception {
        dispatcher.execute("matchbox spectate Arena", source);
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(watcher);
        games.getSpectators().onQuit(quit);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();

        dispatcher.execute("matchbox spectate Arena", source);
        startSession("Other", player("Other contestant"), locationInLoadedWorld("other-arena"));
        Player admin = player("Admin");
        when(admin.hasPermission("matchbox.admin")).thenReturn(true);
        when(source.getSender()).thenReturn(admin);
        dispatcher.execute("matchbox stop other", source);
        assertThat(games.getContext("Other")).isNull();
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.ADVENTURE);
        verify(watcher).teleport(home);

        dispatcher.execute("matchbox stop arena", source);
        verify(watcher, times(2)).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();
    }

    @Test
    void cancelledArenaTeleportRestoresModeWithoutStartingSpectating() throws Exception {
        when(watcher.teleport(arena)).thenReturn(false);
        dispatcher.execute("matchbox spectate Arena", source);

        verify(watcher).sendMessage("§cCould not teleport you to session 'Arena'.");
        verify(watcher, never()).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();
    }

    @Test
    void blockedReturnOnDisconnectCanBeRetriedOnJoin() throws Exception {
        when(watcher.teleport(home)).thenReturn(false, true);
        dispatcher.execute("matchbox spectate Arena", source);
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(watcher);
        games.getSpectators().onQuit(quit);
        assertThat(games.isSpectating(watcher)).isTrue();

        var join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(watcher);
        games.getSpectators().onJoin(join);

        verify(watcher, times(2)).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();
    }

    private void startSession(String name, Player player, Location spawn) {
        var running = sessions.createSession(name);
        running.addPlayer(player);
        running.setActive(true);
        games.startRound(List.of(player), List.of(spawn), null, name);
    }

    private static Location locationInLoadedWorld(String worldName) {
        var world = MockBukkitFactory.createMockWorld();
        when(world.getName()).thenReturn(worldName);
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return new Location(world, 10, 64, 20);
    }

    private static Player player(String name) {
        return MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
    }
}
