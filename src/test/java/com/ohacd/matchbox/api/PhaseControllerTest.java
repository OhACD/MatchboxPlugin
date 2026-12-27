package com.ohacd.matchbox.api;

import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Drives a real game through {@link PhaseController}, the API surface used by other plugins to
 * skip or force phases.
 */
class PhaseControllerTest {
    private MockedConstruction<ItemStack> items;
    private Matchbox plugin;
    private GameManager games;
    private SessionManager sessions;
    private static final long PHASE_TIMER_PERIOD = 20L;
    private final List<Runnable> timers = new ArrayList<>();
    private final List<Integer> timerIds = new ArrayList<>();
    private final Set<Integer> cancelledIds = new HashSet<>();
    private final AtomicInteger nextTaskId = new AtomicInteger(1);

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
        items = mockConstruction(ItemStack.class);
        plugin = TestPluginFactory.getMockPlugin();
        games = plugin.getGameManager();
        sessions = plugin.getSessionManager();
        var scheduler = Bukkit.getScheduler();
        when(scheduler.runTaskTimer(any(Plugin.class), any(Runnable.class), anyLong(), anyLong()))
                .thenAnswer(call -> {
                    int id = nextTaskId.getAndIncrement();
                    long period = call.getArgument(3);
                    if (period == PHASE_TIMER_PERIOD) { // per-second phase countdowns only
                        timers.add(call.getArgument(1));
                        timerIds.add(id);
                    }
                    BukkitTask task = mock(BukkitTask.class);
                    when(task.getTaskId()).thenReturn(id);
                    return task;
                });
        doAnswer(call -> cancelledIds.add(call.getArgument(0))).when(scheduler).cancelTask(anyInt());
    }

    @AfterEach
    void tearDown() {
        items.close();
        TestPluginFactory.tearDownMockPlugin();
    }

    @Test
    void skippingWalksAFullRoundAndCancelsEachPhaseTimer() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        PhaseController controller = controller("Arena");
        int swipeTimer = timerIds.getLast();
        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.SWIPE);

        assertThat(controller.skipToNextPhase()).isTrue();

        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.DISCUSSION);
        assertThat(cancelledIds).contains(swipeTimer);
        preDiscussionTask().run();
        int discussionTimer = timerIds.getLast();
        assertThat(discussionTimer).isNotEqualTo(swipeTimer);

        assertThat(controller.skipToNextPhase()).isTrue();

        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.VOTING);
        assertThat(cancelledIds).contains(discussionTimer);
        int votingTimer = timerIds.getLast();
        assertThat(votingTimer).isNotEqualTo(discussionTimer);

        assertThat(controller.skipToNextPhase()).isTrue();

        assertThat(cancelledIds).contains(votingTimer);
        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        assertThat(context.getGameState().getCurrentRound()).isEqualTo(2);
        players.forEach(p -> verify(p).sendMessage("§eNo votes were cast. No one is eliminated."));
    }

    @Test
    void skippingVotingResolvesTheVotesCastSoFar() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        PhaseController controller = controller("Arena");
        controller.skipToNextPhase();
        controller.skipToNextPhase();
        Player spark = players.stream()
                .filter(p -> p.getUniqueId().equals(context.getGameState().getSparkUUID())).findFirst().orElseThrow();
        players.stream().filter(p -> p != spark).forEach(p -> games.handleVote(p, spark));

        assertThat(controller.skipToNextPhase()).isTrue();

        assertThat(games.getContext("Arena")).isNull();
        assertThat(controller.getCurrentPhase()).isNull();
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.ENDED);
    }

    @Test
    void skippingOnlyAffectsTheControlledSession() {
        startGame("Arena", "A", "B", "C");
        startGame("Other", "X", "Y", "Z");

        controller("Arena").skipToNextPhase();

        assertThat(controller("Arena").getCurrentPhase()).isEqualTo(GamePhase.DISCUSSION);
        assertThat(controller("Other").getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
    }

    @Test
    void phasesWithoutANaturalSuccessorCannotBeSkippedOrForced() {
        startGame("Arena", "A", "B", "C");
        SessionGameContext context = games.getContext("Arena");
        PhaseController controller = controller("Arena");
        context.getPhaseManager().setPhase(GamePhase.WAITING);

        assertThat(controller.skipToNextPhase()).isFalse();
        assertThat(controller.forcePhase(GamePhase.SWIPE)).isFalse();
        assertThat(controller.forcePhase(null)).isFalse();

        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.WAITING);
        assertThat(context.getGameState().getCurrentRound()).isEqualTo(1);
    }

    @Test
    void aSessionWithoutARunningGameReportsNoPhaseAndRefusesTransitions() {
        sessions.createSession("Lobby");
        PhaseController controller = controller("Lobby");

        assertThat(controller.getCurrentPhase()).isNull();
        assertThat(controller.getPhaseDescription()).isEqualTo("No active game phase");
        assertThat(controller.skipToNextPhase()).isFalse();
        assertThat(controller.forcePhase(GamePhase.DISCUSSION)).isFalse();
        assertThat(controller.canTransitionTo(GamePhase.SWIPE)).isTrue();
        assertThat(controller.canTransitionTo(GamePhase.VOTING)).isFalse();
        assertThat(controller.toString()).contains("Lobby").contains("currentPhase=null");
    }

    @Test
    void canTransitionToFollowsTheRoundOrder() {
        startGame("Arena", "A", "B", "C");
        PhaseController controller = controller("Arena");

        assertThat(controller.canTransitionTo(GamePhase.DISCUSSION)).isTrue();
        assertThat(controller.canTransitionTo(GamePhase.VOTING)).isFalse();
        assertThat(controller.canTransitionTo(null)).isFalse();
        controller.skipToNextPhase();
        assertThat(controller.canTransitionTo(GamePhase.VOTING)).isTrue();
        assertThat(controller.canTransitionTo(GamePhase.SWIPE)).isFalse();
        controller.skipToNextPhase();
        assertThat(controller.canTransitionTo(GamePhase.SWIPE)).isTrue();
        assertThat(controller.canTransitionTo(GamePhase.DISCUSSION)).isFalse();
        games.getContext("Arena").getPhaseManager().setPhase(GamePhase.ENDED);
        assertThat(controller.canTransitionTo(GamePhase.SWIPE)).isFalse();
    }

    @Test
    void forcingDiscussionFromSwipeEndsTheSwipePhase() {
        startGame("Arena", "A", "B", "C");
        PhaseController controller = controller("Arena");
        int swipeTimer = timerIds.getLast();

        assertThat(controller.forcePhase(GamePhase.DISCUSSION)).isTrue();

        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.DISCUSSION);
        assertThat(cancelledIds).contains(swipeTimer);
    }

    @Test
    void forcingSwipeFromVotingResolvesVotesAndStartsANewSwipe() {
        List<Player> players = startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        PhaseController controller = controller("Arena");
        controller.skipToNextPhase();
        controller.skipToNextPhase();
        Player target = players.stream()
                .filter(p -> context.getGameState().getRole(p.getUniqueId()) == Role.INNOCENT).findFirst().orElseThrow();
        players.stream().filter(p -> p != target).forEach(p -> games.handleVote(p, target));

        assertThat(controller.forcePhase(GamePhase.SWIPE)).isTrue();

        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        assertThat(context.getGameState().isAlive(target.getUniqueId())).isFalse();
        assertThat(context.getGameState().getCurrentRound()).isEqualTo(2);
    }

    @Test
    void forcingSwipeFromDiscussionLeavesNoVotingTimerRunning() {
        startGame("Arena", "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        PhaseController controller = controller("Arena");
        controller.skipToNextPhase();
        preDiscussionTask().run();

        assertThat(controller.forcePhase(GamePhase.SWIPE)).isTrue();
        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        int round = context.getGameState().getCurrentRound();

        // Every phase timer except the one for the current swipe must have been cancelled.
        List<Integer> stillRunning = timerIds.stream().filter(id -> !cancelledIds.contains(id)).toList();
        assertThat(stillRunning).containsExactly(timerIds.getLast());
        // Let any leftover timers expire: the swipe phase and round must be unaffected.
        for (int i = 0; i < timers.size() - 1; i++) {
            if (!cancelledIds.contains(timerIds.get(i))) {
                for (int tick = 0; tick <= 120; tick++) {
                    timers.get(i).run();
                }
            }
        }
        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
        assertThat(context.getGameState().getCurrentRound()).isEqualTo(round);
    }

    @Test
    void forcingVotingFromSwipeEndsInVoting() {
        startGame("Arena", "A", "B", "C");
        PhaseController controller = controller("Arena");

        assertThat(controller.forcePhase(GamePhase.VOTING)).isTrue();

        assertThat(controller.getCurrentPhase()).isEqualTo(GamePhase.VOTING);
    }

    @Test
    void constructorRejectsMissingSession() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PhaseController(null));
    }

    // --- helpers -----------------------------------------------------------------------------

    private PhaseController controller(String sessionName) {
        return new PhaseController(sessions.getSession(sessionName));
    }

    private Runnable preDiscussionTask() {
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        verify(Bukkit.getScheduler(), atLeastOnce()).runTaskLater(eq(plugin), captor.capture(), eq(200L));
        return captor.getValue();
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

    private static Location locationInLoadedWorld(String worldName) {
        var world = MockBukkitFactory.createMockWorld();
        when(world.getName()).thenReturn(worldName);
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return new Location(world, 10, 64, 20);
    }
}
