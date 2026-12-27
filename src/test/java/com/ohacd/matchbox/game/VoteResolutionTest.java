package com.ohacd.matchbox.game;

import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression tests for vote resolution at the end of the voting phase, driven through the real
 * {@link GameManager#handleVote} / {@link GameManager#endVotingPhase} path.
 */
class VoteResolutionTest {
    private MockedConstruction<ItemStack> items;
    private Matchbox plugin;
    private GameManager games;
    private SessionManager sessions;

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
        items = mockConstruction(ItemStack.class);
        plugin = TestPluginFactory.getMockPlugin();
        games = plugin.getGameManager();
        sessions = plugin.getSessionManager();
        BukkitScheduler scheduler = Bukkit.getScheduler();
        // Phase timers are BukkitRunnables; they need a scheduled task so cancel() works.
        when(scheduler.runTaskTimer(any(Plugin.class), any(Runnable.class), anyLong(), anyLong()))
                .thenAnswer(call -> mock(BukkitTask.class));
    }

    @AfterEach
    void tearDown() {
        items.close();
        TestPluginFactory.tearDownMockPlugin();
    }

    @Test
    void majorityVoteEliminatesTheTargetAsAGhostAndTheGameContinues() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        Player bystander = startGame("Elsewhere", "Bystander").getFirst();
        SessionGameContext context = enterVoting("Arena");
        Player target = plainInnocents("Arena", players).getFirst();
        List<Player> voters = players.stream().filter(p -> p != target).toList();

        voters.forEach(voter -> assertThat(games.handleVote(voter, target)).isTrue());
        games.endVotingPhase("Arena");

        assertThat(context.getGameState().isAlive(target.getUniqueId())).isFalse();
        assertThat(context.getGameState().getAllParticipatingPlayerIds()).contains(target.getUniqueId());
        assertThat(games.getSpectators().isGhost(target.getUniqueId())).isTrue();
        assertThat(target.getGameMode()).isEqualTo(GameMode.ADVENTURE);
        verify(target).sendMessage("§cYou have been eliminated!");
        String result = "§c" + target.getName() + " was eliminated with 3 vote(s)!";
        players.forEach(p -> verify(p).sendMessage(result));
        verify(bystander, never()).sendMessage(result);
        assertThat(context.getConsecutiveNoEliminationPhases()).isZero();
        // Three players remain (Spark + two others): no win, so the next round starts.
        assertThat(games.getContext("Arena")).isSameAs(context);
        assertThat(context.getGameState().getCurrentRound()).isEqualTo(2);
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        assertThat(context.getGameState().getAlivePlayerIds()).doesNotContain(target.getUniqueId()).hasSize(3);
    }

    @Test
    void votingOutTheSparkEndsTheGameWithAnInnocentsWin() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = enterVoting("Arena");
        Player spark = spark("Arena", players);
        nonSparks("Arena", players).forEach(voter -> games.handleVote(voter, spark));

        games.endVotingPhase("Arena");

        assertThat(games.getContext("Arena")).isNull();
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.ENDED);
        verify(spark).sendMessage("§cYou have been eliminated!");
        ArgumentCaptor<Runnable> winScreen = ArgumentCaptor.forClass(Runnable.class);
        verify(plugin.getServer().getScheduler()).runTaskLater(eq(plugin), winScreen.capture(), eq(20L));
        winScreen.getValue().run();
        for (Player p : players) {
            assertThat(titlesShownTo(p)).contains("§a§lINNOCENTS WIN|§7The Spark has been unmasked");
            verify(p).sendMessage(startsWith("§6§l  GAME OVER  §e— §aInnocents"));
        }
        // Only round 1 started a swipe; the ended game must not begin another.
        verify(spark, times(1)).sendMessage("§6§l>> SWIPE PHASE STARTED <<");
    }

    @Test
    void tieBelowThresholdEliminatesNobodyAndCountsAsANoEliminationPhase() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = enterVoting("Arena");
        Player first = players.get(0);
        Player second = players.get(1);
        games.handleVote(first, second);
        games.handleVote(second, first);

        games.endVotingPhase("Arena");

        assertThat(context.getGameState().getAlivePlayerIds()).hasSize(4);
        players.forEach(p -> verify(p).sendMessage("§eTie occurred but not enough votes to eliminate. Required: 2, Got: 1"));
        players.forEach(p -> verify(p, never()).sendMessage("§cYou have been eliminated!"));
        assertThat(context.getConsecutiveNoEliminationPhases()).isEqualTo(1);
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
    }

    @Test
    void tieMeetingThresholdEliminatesExactlyOneOfTheTiedPlayers() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = enterVoting("Arena");
        // Two non-Spark players tied at 2 votes each so either elimination keeps the game running.
        List<Player> nonSparks = nonSparks("Arena", players);
        Player x = nonSparks.get(0);
        Player y = nonSparks.get(1);
        List<Player> others = players.stream().filter(p -> p != x && p != y).toList();
        games.handleVote(y, x);
        games.handleVote(others.get(0), x);
        games.handleVote(x, y);
        games.handleVote(others.get(1), y);
        context.incrementNoEliminationPhases();

        games.endVotingPhase("Arena");

        var state = context.getGameState();
        assertThat(List.of(state.isAlive(x.getUniqueId()), state.isAlive(y.getUniqueId())))
                .containsExactlyInAnyOrder(true, false);
        Player eliminated = state.isAlive(x.getUniqueId()) ? y : x;
        assertThat(games.getSpectators().isGhost(eliminated.getUniqueId())).isTrue();
        String tieMessage = "§cTie! " + eliminated.getName() + " was randomly eliminated with 2 vote(s)!";
        players.forEach(p -> verify(p).sendMessage(tieMessage));
        assertThat(context.getConsecutiveNoEliminationPhases()).isZero();
    }

    @Test
    void whenEveryoneAbstainsNobodyIsEliminatedAndThePenaltyGrows() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = enterVoting("Arena");

        games.endVotingPhase("Arena");

        assertThat(context.getGameState().getAlivePlayerIds()).hasSize(4);
        players.forEach(p -> verify(p).sendMessage("§eNo votes were cast. No one is eliminated."));
        assertThat(context.getConsecutiveNoEliminationPhases()).isEqualTo(1);
        assertThat(context.getGameState().getCurrentRound()).isEqualTo(2);
    }

    @Test
    void aSingleVoteBelowThresholdDoesNotEliminate() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = enterVoting("Arena");
        games.handleVote(players.get(0), players.get(1));

        games.endVotingPhase("Arena");

        assertThat(context.getGameState().isAlive(players.get(1).getUniqueId())).isTrue();
        players.forEach(p -> verify(p).sendMessage("§eNot enough votes to eliminate. Required: 2, Got: 1"));
        assertThat(context.getConsecutiveNoEliminationPhases()).isEqualTo(1);
    }

    @Test
    void abstentionsDoNotBlockAnEliminationThatMeetsTheThreshold() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D", "E");
        SessionGameContext context = enterVoting("Arena");
        Player target = plainInnocents("Arena", players).getFirst();
        List<Player> voters = players.stream().filter(p -> p != target).limit(2).toList();
        voters.forEach(v -> games.handleVote(v, target));

        games.endVotingPhase("Arena");

        assertThat(context.getGameState().isAlive(target.getUniqueId())).isFalse();
        String result = "§c" + target.getName() + " was eliminated with 2 vote(s)!";
        verify(target).sendMessage(result);
    }

    @Test
    void consecutiveNoEliminationPhasesLowerTheThresholdUntilAnEliminationResetsIt() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D", "E", "F", "G");
        SessionGameContext context = enterVoting("Arena");
        Player target = plainInnocents("Arena", players).getFirst();
        List<Player> voters = players.stream().filter(p -> p != target).limit(2).toList();

        voters.forEach(v -> games.handleVote(v, target));
        games.endVotingPhase("Arena");

        assertThat(context.getGameState().isAlive(target.getUniqueId())).isTrue();
        verify(target).sendMessage("§eNot enough votes to eliminate. Required: 3, Got: 2");
        assertThat(context.getConsecutiveNoEliminationPhases()).isEqualTo(1);

        enterVoting("Arena");
        voters.forEach(v -> assertThat(games.handleVote(v, target)).isTrue());
        games.endVotingPhase("Arena");

        assertThat(context.getGameState().isAlive(target.getUniqueId())).isFalse();
        assertThat(context.getConsecutiveNoEliminationPhases()).isZero();
    }

    @Test
    void votedOutPlayerWhoWentOfflineIsStillRemovedFromTheAliveSet() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = enterVoting("Arena");
        Player target = plainInnocents("Arena", players).getFirst();
        players.stream().filter(p -> p != target).forEach(v -> games.handleVote(v, target));
        when(target.isOnline()).thenReturn(false);

        games.endVotingPhase("Arena");

        assertThat(context.getGameState().isAlive(target.getUniqueId())).isFalse();
        assertThat(games.getSpectators().isGhost(target.getUniqueId())).isFalse();
        String result = "§c" + target.getName() + " was eliminated with 3 vote(s)!";
        players.stream().filter(p -> p != target).forEach(p -> verify(p).sendMessage(result));
    }

    @Test
    void ghostsAndPlayersFromOtherSessionsCannotInfluenceTheResult() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D", "E");
        Player outsider = startGame("Elsewhere", "Outsider").getFirst();
        SessionGameContext context = enterVoting("Arena");
        context.setWinCheckDeferred(true);
        Player ghost = plainInnocents("Arena", players).getFirst();
        games.eliminatePlayer("Arena", ghost);
        Player target = nonSparks("Arena", players).stream().filter(p -> p != ghost).findFirst().orElseThrow();
        Player voter = players.stream().filter(p -> p != ghost && p != target).findFirst().orElseThrow();

        assertThat(games.handleVote(ghost, target)).isFalse();
        assertThat(games.handleVote(outsider, target)).isFalse();
        assertThat(games.handleVote(voter, ghost)).isFalse();
        assertThat(games.handleVote(voter, target)).isTrue();
        assertThat(games.handleVote(voter, target)).isFalse();
        games.endVotingPhase("Arena");

        assertThat(context.getGameState().isAlive(target.getUniqueId())).isTrue();
        verify(voter).sendMessage(startsWith("§eNot enough votes to eliminate."));
    }

    @Test
    void endingVotingForAnUnknownSessionDoesNothing() {
        List<Player> players = startGame("Arena", "A", "B", "C");
        SessionGameContext context = enterVoting("Arena");

        games.endVotingPhase("Missing");

        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.VOTING);
        players.forEach(p -> verify(p, never()).sendMessage(startsWith("§c§l>> VOTING PHASE ENDED")));
    }

    // --- helpers -----------------------------------------------------------------------------

    private SessionGameContext enterVoting(String sessionName) {
        SessionGameContext context = games.getContext(sessionName);
        context.getPhaseManager().setPhase(GamePhase.VOTING);
        context.getVoteManager().clearVotes();
        return context;
    }

    private List<Player> startGame(String sessionName, String... names) {
        List<Player> players = new ArrayList<>();
        for (String name : names) {
            players.add(onlinePlayer(name));
        }
        var session = sessions.createSession(sessionName);
        players.forEach(session::addPlayer);
        session.setActive(true);
        games.startRound(players, List.of(locationInLoadedWorld(sessionName)), null, sessionName);
        return players;
    }

    private Player onlinePlayer(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        AtomicReference<GameMode> mode = new AtomicReference<>(GameMode.SURVIVAL);
        when(player.getGameMode()).thenAnswer(call -> mode.get());
        doAnswer(call -> {
            mode.set(call.getArgument(0));
            return null;
        }).when(player).setGameMode(any());
        MockBukkitFactory.registerMockPlayer(player);
        when(Bukkit.getServer().getPlayer(player.getUniqueId())).thenReturn(player);
        when(plugin.getServer().getPlayer(player.getUniqueId())).thenReturn(player);
        return player;
    }

    private Player spark(String sessionName, List<Player> players) {
        UUID sparkId = games.getContext(sessionName).getGameState().getSparkUUID();
        return players.stream().filter(p -> p.getUniqueId().equals(sparkId)).findFirst().orElseThrow();
    }

    private List<Player> nonSparks(String sessionName, List<Player> players) {
        UUID sparkId = games.getContext(sessionName).getGameState().getSparkUUID();
        return players.stream().filter(p -> !p.getUniqueId().equals(sparkId)).toList();
    }

    private List<Player> plainInnocents(String sessionName, List<Player> players) {
        var state = games.getContext(sessionName).getGameState();
        return players.stream().filter(p -> state.getRole(p.getUniqueId()) == Role.INNOCENT).toList();
    }

    private static List<String> titlesShownTo(Player player) {
        ArgumentCaptor<Title> captor = ArgumentCaptor.forClass(Title.class);
        verify(player, atLeastOnce()).showTitle(captor.capture());
        var legacy = LegacyComponentSerializer.legacySection();
        return captor.getAllValues().stream()
                .map(t -> legacy.serialize(t.title()) + "|" + legacy.serialize(t.subtitle()))
                .toList();
    }

    private static Location locationInLoadedWorld(String worldName) {
        var world = MockBukkitFactory.createMockWorld();
        when(world.getName()).thenReturn(worldName);
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return new Location(world, 10, 64, 20);
    }
}
