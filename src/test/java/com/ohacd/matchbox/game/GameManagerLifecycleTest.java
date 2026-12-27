package com.ohacd.matchbox.game;

import com.ohacd.matchbox.game.nick.NickManager;
import com.ohacd.matchbox.game.session.GameSession;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.sign.SignModeManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behavior of {@link GameManager#startRound} / {@link GameManager#endGame} and the
 * round transition that follows a finished voting phase.
 */
class GameManagerLifecycleTest {
    private GameManager games;
    private SessionManager sessions;
    private MockedConstruction<ItemStack> items;
    private Location spawn;

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
        items = mockConstruction(ItemStack.class);
        games = TestPluginFactory.getMockGameManager();
        sessions = TestPluginFactory.getMockSessionManager();
        spawn = locationInLoadedWorld("arena");
    }

    @AfterEach
    void tearDown() {
        items.close();
        TestPluginFactory.tearDownMockPlugin();
    }

    // ------------------------------------------------------------------ endGame

    @Test
    void endGameRestoresOnlinePlayersFromTheirPreGameBackup() {
        Player first = player("First");
        Player second = player("Second");
        start("Arena", first, second);
        Location firstHome = first.getLocation();

        games.endGame("Arena");

        verify(first).teleport(firstHome);
        verify(first).setGameMode(GameMode.CREATIVE);
        verify(first.getInventory()).setContents(any());
        verify(second).setGameMode(GameMode.CREATIVE);
    }

    @Test
    void endGameFallsBackToSurvivalWhenTheBackupCannotBeApplied() {
        Player first = player("First");
        Player second = player("Second");
        start("Arena", first, second);
        // PlayerBackup#restore reports failure when the inventory cannot be written.
        PlayerInventory inventory = first.getInventory();
        doAnswer(call -> { throw new IllegalStateException("inventory locked"); })
                .when(inventory).setContents(any());

        games.endGame("Arena");

        verify(first).setGameMode(GameMode.SURVIVAL);
        verify(first, never()).setGameMode(GameMode.CREATIVE);
        verify(second).setGameMode(GameMode.CREATIVE);
        assertThat(games.getContextForPlayer(first.getUniqueId())).isNull();
    }

    @Test
    void endGameSetsEndedPhaseBeforePlayersAreRestored() {
        Player first = player("First");
        Player second = player("Second");
        start("Arena", first, second);
        List<GamePhase> phaseDuringRestore = new ArrayList<>();
        doAnswer(call -> {
            if (call.getArgument(0) == GameMode.CREATIVE) {
                phaseDuringRestore.add(games.getContext("Arena").getPhaseManager().getCurrentPhase());
            }
            return null;
        }).when(first).setGameMode(any());

        games.endGame("Arena");

        assertThat(phaseDuringRestore).containsExactly(GamePhase.ENDED);
    }

    @Test
    void endGameClearsGhostsSignsContextIndexAndSession() {
        Player first = player("First");
        Player second = player("Second");
        Player third = player("Third");
        start("Arena", first, second, third);
        SignModeManager signs = mock(SignModeManager.class);
        games.setSignModeManager(signs);
        games.getContext("Arena").setWinCheckDeferred(true);
        games.eliminatePlayer("Arena", third);
        assertThat(games.getSpectators().isGhost(third.getUniqueId())).isTrue();

        games.endGame("Arena");

        assertThat(games.getSpectators().isGhost(third.getUniqueId())).isFalse();
        verify(third).setGameMode(GameMode.CREATIVE);
        verify(signs).clearSessionSigns("Arena");
        assertThat(games.getContext("Arena")).isNull();
        assertThat(games.getActiveSessionNames()).doesNotContain("Arena");
        assertThat(sessions.getSession("Arena")).isNull();
        for (Player p : List.of(first, second, third)) {
            assertThat(games.getContextForPlayer(p.getUniqueId())).isNull();
            assertThat(games.canPlayerJoinSession(p.getUniqueId(), "Other")).isTrue();
        }
    }

    @Test
    void endGameIsIdempotentAndIgnoresUnknownSessions() {
        Player first = player("First");
        Player second = player("Second");
        start("Arena", first, second);
        SignModeManager signs = mock(SignModeManager.class);
        games.setSignModeManager(signs);

        games.endGame("Arena");
        games.endGame("Arena");
        games.endGame("NeverExisted");

        verify(first, times(1)).setGameMode(GameMode.CREATIVE);
        verify(signs, times(1)).clearSessionSigns(any());
        assertThat(sessions.getSession("Arena")).isNull();
    }

    @Test
    void endGameLeavesOfflineParticipantsUntouched() {
        Player online = player("Online");
        Player offline = player("Offline");
        start("Arena", online, offline);
        when(offline.isOnline()).thenReturn(false);

        games.endGame("Arena");

        verify(online).setGameMode(GameMode.CREATIVE);
        verify(offline, never()).setGameMode(GameMode.CREATIVE);
        verify(offline, never()).setGameMode(GameMode.SURVIVAL);
        assertThat(games.getContextForPlayer(offline.getUniqueId())).isNull();
    }

    @Test
    void endGameOnlyAffectsTheEndedSession() {
        Player a1 = player("A1");
        Player a2 = player("A2");
        Player b1 = player("B1");
        Player b2 = player("B2");
        start("A", a1, a2);
        start("B", b1, b2);

        games.endGame("A");

        assertThat(games.getContext("B")).isNotNull();
        assertThat(games.getContext("B").getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        assertThat(games.getContextForPlayer(b1.getUniqueId())).isSameAs(games.getContext("B"));
        assertThat(sessions.getSession("B")).isNotNull();
        verify(b1, never()).setGameMode(GameMode.CREATIVE);
    }

    @Test
    void endGameRestoresRealNamesWhenNickSystemIsPresent() {
        Player first = player("First");
        Player second = player("Second");
        start("Arena", first, second);
        NickManager nicks = mock(NickManager.class);
        games.setNickManager(nicks);

        games.endGame("Arena");

        verify(nicks).restoreNick(first);
        verify(nicks).restoreNick(second);
    }

    // ------------------------------------------------------------------ startRound

    @Test
    void startRoundAssignsRolesIndexesPlayersAndBeginsTheFirstSwipePhase() {
        Player first = player("First");
        Player second = player("Second");
        Player third = player("Third");

        start("Arena", first, second, third);

        SessionGameContext context = games.getContext("Arena");
        assertThat(context).isNotNull();
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        assertThat(context.getGameState().getCurrentRound()).isEqualTo(1);
        assertThat(context.getGameState().getAlivePlayerIds())
                .containsExactlyInAnyOrder(first.getUniqueId(), second.getUniqueId(), third.getUniqueId());
        assertThat(List.of(first, second, third))
                .extracting(p -> context.getGameState().getRole(p.getUniqueId()))
                .containsExactlyInAnyOrder(Role.SPARK, Role.MEDIC, Role.INNOCENT);
        for (Player p : List.of(first, second, third)) {
            assertThat(games.getContextForPlayer(p.getUniqueId())).isSameAs(context);
            assertThat(games.canPlayerJoinSession(p.getUniqueId(), "Other")).isFalse();
            verify(p).setGameMode(GameMode.ADVENTURE);
            verify(p).teleport(any(Location.class));
        }
    }

    @Test
    void startRoundSkipsOfflinePlayers() {
        Player first = player("First");
        Player second = player("Second");
        Player offline = player("Offline");
        when(offline.isOnline()).thenReturn(false);

        start("Arena", first, second, offline);

        SessionGameContext context = games.getContext("Arena");
        assertThat(context.getGameState().getAllParticipatingPlayerIds())
                .containsExactlyInAnyOrder(first.getUniqueId(), second.getUniqueId());
        assertThat(games.getContextForPlayer(offline.getUniqueId())).isNull();
        verify(offline, never()).setGameMode(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"noPlayers", "nullSpawns", "noSpawns", "nullName", "blankName", "unknownSession", "inactiveSession"})
    void startRoundRejectsInvalidInputsWithoutTouchingPlayers(String scenario) {
        Player first = player("First");
        Player second = player("Second");
        List<Player> roster = List.of(first, second);
        GameSession waiting = sessions.createSession("Arena");
        roster.forEach(waiting::addPlayer);
        waiting.setActive(!scenario.equals("inactiveSession"));

        switch (scenario) {
            case "noPlayers" -> games.startRound(List.of(), List.of(spawn), null, "Arena");
            case "nullSpawns" -> games.startRound(roster, null, null, "Arena");
            case "noSpawns" -> games.startRound(roster, List.of(), null, "Arena");
            case "nullName" -> games.startRound(roster, List.of(spawn), null, null);
            case "blankName" -> games.startRound(roster, List.of(spawn), null, "  ");
            case "unknownSession" -> games.startRound(roster, List.of(spawn), null, "Missing");
            case "inactiveSession" -> games.startRound(roster, List.of(spawn), null, "Arena");
            default -> throw new IllegalArgumentException(scenario);
        }

        assertThat(games.getActiveSessionNames()).isEmpty();
        for (Player p : roster) {
            assertThat(games.getContextForPlayer(p.getUniqueId())).isNull();
            verify(p, never()).setGameMode(any());
            verify(p, never()).teleport(any(Location.class));
        }
    }

    @Test
    void convenienceOverloadsWithoutSessionNameNeverStartAGame() {
        Player first = player("First");
        Player second = player("Second");

        games.startRound(List.of(first, second));
        games.startRound(List.of(first, second), List.of(spawn));
        games.startRound(List.of(first, second), List.of(spawn), spawn);

        assertThat(games.getActiveSessionNames()).isEmpty();
        verify(first, never()).setGameMode(any());
    }

    @Test
    void startRoundMovesAPlayerOutOfTheirOlderGameAndEndsIt() {
        Player mover = player("Mover");
        Player oldA = player("OldA");
        Player oldB = player("OldB");
        Player fresh = player("Fresh");
        start("Old", mover, oldA, oldB);
        games.getContext("Old").setWinCheckDeferred(true);

        start("New", mover, fresh);

        assertThat(games.getContext("Old")).isNull();
        assertThat(sessions.getSession("Old")).isNull();
        verify(oldA).setGameMode(GameMode.CREATIVE);
        verify(oldB).setGameMode(GameMode.CREATIVE);
        SessionGameContext fresher = games.getContext("New");
        assertThat(games.getContextForPlayer(mover.getUniqueId())).isSameAs(fresher);
        assertThat(fresher.getGameState().getAllParticipatingPlayerIds())
                .containsExactlyInAnyOrder(mover.getUniqueId(), fresh.getUniqueId());
        assertThat(games.getContextForPlayer(oldA.getUniqueId())).isNull();
    }

    @Test
    void startRoundRestoresSpectatorsBeforeTheyJoinAsParticipants() {
        Player watched = player("Watched");
        Player watchedToo = player("WatchedToo");
        start("Watched", watched, watchedToo);
        Player watcher = player("Watcher");
        when(watcher.teleport(any(Location.class))).thenReturn(true);
        assertThat(games.spectate(watcher, "Watched")).isTrue();
        Player partner = player("Partner");

        start("Fresh", watcher, partner);

        assertThat(games.isSpectating(watcher)).isFalse();
        assertThat(games.getWatchingPlayerIds("Watched")).doesNotContain(watcher.getUniqueId());
        assertThat(games.getContextForPlayer(watcher.getUniqueId())).isSameAs(games.getContext("Fresh"));
    }

    @Test
    void startRoundAppliesSessionUniqueNicksAndWarnsTheLoser() {
        Player first = player("First");
        Player second = player("Second");
        NickManager nicks = mock(NickManager.class);
        when(nicks.getNick(any(UUID.class))).thenReturn("Twin");
        when(nicks.applyNick(eq(first), anySet())).thenReturn(true);
        when(nicks.applyNick(eq(second), anySet())).thenReturn(false);
        games.setNickManager(nicks);

        start("Arena", first, second);

        verify(second).sendMessage("§eYour nick §7Twin§e is already taken in this session. You'll play as your real name.");
        verify(first, never()).sendMessage("§eYour nick §7Twin§e is already taken in this session. You'll play as your real name.");
    }

    // ------------------------------------------------------------------ next round

    @Test
    void finishedVotingWithoutAWinnerStartsTheNextRound() {
        Player first = player("First");
        Player second = player("Second");
        Player third = player("Third");
        Player fourth = player("Fourth");
        start("Arena", first, second, third, fourth);
        SessionGameContext context = games.getContext("Arena");
        context.getPhaseManager().setPhase(GamePhase.VOTING);

        games.endVotingPhase("Arena");

        assertThat(context.getGameState().getCurrentRound()).isEqualTo(2);
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        verify(first).sendMessage("§6§l=== ROUND 2 ===");
        verify(first, times(2)).teleport(any(Location.class));
    }

    @Test
    void nextRoundIsNotStartedForADeactivatedSession() {
        Player first = player("First");
        Player second = player("Second");
        Player third = player("Third");
        Player fourth = player("Fourth");
        start("Arena", first, second, third, fourth);
        SessionGameContext context = games.getContext("Arena");
        context.getPhaseManager().setPhase(GamePhase.VOTING);
        sessions.getSession("Arena").setActive(false);

        games.endVotingPhase("Arena");

        assertThat(context.getGameState().getCurrentRound()).isEqualTo(1);
        verify(first, never()).sendMessage("§6§l=== ROUND 2 ===");
    }

    @Test
    void corruptedStateAtRoundStartEndsTheGameAndRestoresPlayers() {
        Player first = player("First");
        Player second = player("Second");
        Player third = player("Third");
        Player fourth = player("Fourth");
        start("Arena", first, second, third, fourth);
        SessionGameContext context = games.getContext("Arena");
        context.getPhaseManager().setPhase(GamePhase.VOTING);
        // A participant without a role makes the state invalid.
        context.getGameState().addAlivePlayer(player("Intruder"));

        games.endVotingPhase("Arena");

        verify(first).sendMessage("§c§lERROR: Game state is corrupted! Ending game.");
        verify(first).setGameMode(GameMode.CREATIVE);
        assertThat(games.getContext("Arena")).isNull();
        assertThat(sessions.getSession("Arena")).isNull();
    }

    // ------------------------------------------------------------------ helpers

    private void start(String name, Player... players) {
        GameSession session = sessions.getSession(name);
        if (session == null) {
            session = sessions.createSession(name);
        }
        for (Player p : players) {
            session.addPlayer(p);
        }
        session.setActive(true);
        games.startRound(List.of(players), List.of(spawn), null, name);
    }

    private static Player player(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        Location home = locationInLoadedWorld("lobby-" + name);
        when(player.getLocation()).thenReturn(home);
        when(player.getWorld()).thenReturn(home.getWorld());
        AtomicReference<GameMode> mode = new AtomicReference<>(GameMode.CREATIVE);
        when(player.getGameMode()).thenAnswer(call -> mode.get());
        doAnswer(call -> {
            mode.set(call.getArgument(0));
            return null;
        }).when(player).setGameMode(any());
        MockBukkitFactory.registerMockPlayer(player);
        return player;
    }

    private static Location locationInLoadedWorld(String worldName) {
        var world = MockBukkitFactory.createMockWorld();
        when(world.getName()).thenReturn(worldName);
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return new Location(world, 10, 64, 20);
    }
}
