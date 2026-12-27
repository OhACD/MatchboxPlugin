package com.ohacd.matchbox.api.events;

import com.ohacd.matchbox.api.MatchboxAPI;
import com.ohacd.matchbox.api.MatchboxEvent;
import com.ohacd.matchbox.api.MatchboxEventListener;
import com.ohacd.matchbox.game.GameActionPort;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.cosmetic.SkinManager;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.state.GameState;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.game.utils.listeners.PlayerQuitListener;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Dispatch of the public API event types through {@link MatchboxAPI#fireEvent},
 * {@link MatchboxAPI#addEventListener} and {@link MatchboxAPI#removeEventListener}.
 * Listener registration is static, so every test removes what it adds.
 */
class MatchboxApiEventDispatchTest {

    private final List<MatchboxEventListener> registered = new ArrayList<>();
    private static final Player ALICE = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), "Alice");
    private static final Player BOB = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), "Bob");

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
    }

    @AfterEach
    void tearDown() {
        registered.forEach(MatchboxAPI::removeEventListener);
        TestPluginFactory.tearDownMockPlugin();
    }

    private <T extends MatchboxEventListener> T register(T listener) {
        MatchboxAPI.addEventListener(listener);
        registered.add(listener);
        return listener;
    }

    /** Records which callback received which event. */
    static final class Recorder implements MatchboxEventListener {
        final List<String> calls = new ArrayList<>();
        final List<MatchboxEvent> events = new ArrayList<>();

        private void rec(String name, MatchboxEvent e) { calls.add(name); events.add(e); }
        @Override public void onGameStart(GameStartEvent e) { rec("onGameStart", e); }
        @Override public void onPhaseChange(PhaseChangeEvent e) { rec("onPhaseChange", e); }
        @Override public void onPlayerEliminate(PlayerEliminateEvent e) { rec("onPlayerEliminate", e); }
        @Override public void onPlayerVote(PlayerVoteEvent e) { rec("onPlayerVote", e); }
        @Override public void onAbilityUse(AbilityUseEvent e) { rec("onAbilityUse", e); }
        @Override public void onGameEnd(GameEndEvent e) { rec("onGameEnd", e); }
        @Override public void onPlayerJoin(PlayerJoinEvent e) { rec("onPlayerJoin", e); }
        @Override public void onPlayerLeave(PlayerLeaveEvent e) { rec("onPlayerLeave", e); }
        @Override public void onSwipe(SwipeEvent e) { rec("onSwipe", e); }
        @Override public void onCure(CureEvent e) { rec("onCure", e); }
    }

    /** event, expected callback, check that the delivered event carries the right data. */
    static Stream<Arguments> everyEventType() {
        return Stream.of(
            Arguments.of(new GameStartEvent("s1", List.of(ALICE, BOB), Map.of(ALICE, Role.SPARK, BOB, Role.INNOCENT)),
                "onGameStart", (Function<MatchboxEvent, Object>) e -> {
                    GameStartEvent g = (GameStartEvent) e;
                    return List.of(g.getSessionName(), g.getPlayers(), g.getRoleAssignments().get(ALICE));
                }, List.of("s1", List.of(ALICE, BOB), Role.SPARK)),
            Arguments.of(new PhaseChangeEvent("s1", GamePhase.SWIPE, GamePhase.DISCUSSION, 3),
                "onPhaseChange", (Function<MatchboxEvent, Object>) e -> {
                    PhaseChangeEvent p = (PhaseChangeEvent) e;
                    return List.of(p.getSessionName(), p.getFromPhase(), p.getToPhase(), p.getCurrentRound());
                }, List.of("s1", GamePhase.SWIPE, GamePhase.DISCUSSION, 3)),
            Arguments.of(new PlayerEliminateEvent("s1", BOB, Role.MEDIC, PlayerEliminateEvent.EliminationReason.VOTED_OUT),
                "onPlayerEliminate", (Function<MatchboxEvent, Object>) e -> {
                    PlayerEliminateEvent p = (PlayerEliminateEvent) e;
                    return List.of(p.getSessionName(), p.getPlayer(), p.getRole(), p.getReason());
                }, List.of("s1", BOB, Role.MEDIC, PlayerEliminateEvent.EliminationReason.VOTED_OUT)),
            Arguments.of(new PlayerVoteEvent("s1", ALICE, BOB),
                "onPlayerVote", (Function<MatchboxEvent, Object>) e -> {
                    PlayerVoteEvent v = (PlayerVoteEvent) e;
                    return List.of(v.getSessionName(), v.getVoter(), v.getTarget());
                }, List.of("s1", ALICE, BOB)),
            Arguments.of(new AbilityUseEvent("s1", ALICE, AbilityUseEvent.AbilityType.SPARK_SWAP, null),
                "onAbilityUse", (Function<MatchboxEvent, Object>) e -> {
                    AbilityUseEvent a = (AbilityUseEvent) e;
                    return java.util.Arrays.asList(a.getSessionName(), a.getPlayer(), a.getAbility(), a.getTarget());
                }, java.util.Arrays.asList("s1", ALICE, AbilityUseEvent.AbilityType.SPARK_SWAP, null)),
            Arguments.of(new GameEndEvent("s1", GameEndEvent.EndReason.SPARK_WIN, List.of(ALICE), Map.of(ALICE, Role.SPARK), 4),
                "onGameEnd", (Function<MatchboxEvent, Object>) e -> {
                    GameEndEvent g = (GameEndEvent) e;
                    return List.of(g.getSessionName(), g.getReason(), g.getRemainingPlayers(),
                        g.getFinalRoles().get(ALICE), g.getTotalRounds());
                }, List.of("s1", GameEndEvent.EndReason.SPARK_WIN, List.of(ALICE), Role.SPARK, 4)),
            Arguments.of(new PlayerJoinEvent("s1", ALICE),
                "onPlayerJoin", (Function<MatchboxEvent, Object>) e -> {
                    PlayerJoinEvent j = (PlayerJoinEvent) e;
                    return List.of(j.getSessionName(), j.getPlayer());
                }, List.of("s1", ALICE)),
            Arguments.of(new PlayerLeaveEvent("s1", BOB, PlayerLeaveEvent.LeaveReason.KICKED),
                "onPlayerLeave", (Function<MatchboxEvent, Object>) e -> {
                    PlayerLeaveEvent l = (PlayerLeaveEvent) e;
                    return List.of(l.getSessionName(), l.getPlayer(), l.getReason());
                }, List.of("s1", BOB, PlayerLeaveEvent.LeaveReason.KICKED)),
            Arguments.of(new SwipeEvent("s1", ALICE, BOB, true),
                "onSwipe", (Function<MatchboxEvent, Object>) e -> {
                    SwipeEvent s = (SwipeEvent) e;
                    return List.of(s.getSessionName(), s.getAttacker(), s.getVictim(), s.isSuccessful());
                }, List.of("s1", ALICE, BOB, true)),
            Arguments.of(new CureEvent("s1", BOB, ALICE, false),
                "onCure", (Function<MatchboxEvent, Object>) e -> {
                    CureEvent c = (CureEvent) e;
                    return List.of(c.getSessionName(), c.getMedic(), c.getTarget(), c.isRealInfection());
                }, List.of("s1", BOB, ALICE, false))
        );
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("everyEventType")
    @DisplayName("Each event type reaches only its own callback, with its data intact")
    void eachEventReachesOnlyItsCallback(MatchboxEvent event, String callback,
                                         Function<MatchboxEvent, Object> extract, Object expected) {
        Recorder recorder = register(new Recorder());

        MatchboxAPI.fireEvent(event);

        assertThat(recorder.calls).containsExactly(callback);
        assertThat(recorder.events).containsExactly(event);
        assertThat(extract.apply(recorder.events.get(0))).isEqualTo(expected);
    }

    @Test
    @DisplayName("Every registered listener receives the event; removed listeners stop receiving")
    void removedListenerStopsReceiving() {
        Recorder first = register(new Recorder());
        Recorder second = register(new Recorder());

        MatchboxAPI.fireEvent(new PlayerJoinEvent("s1", ALICE));
        assertThat(MatchboxAPI.removeEventListener(second)).isTrue();
        MatchboxAPI.fireEvent(new PlayerJoinEvent("s1", BOB));

        assertThat(first.calls).hasSize(2);
        assertThat(second.calls).hasSize(1);
        assertThat(((PlayerJoinEvent) second.events.get(0)).getPlayer()).isSameAs(ALICE);
        assertThat(MatchboxAPI.removeEventListener(second)).isFalse();
        assertThat(MatchboxAPI.getListeners()).contains(first).doesNotContain(second);
    }

    @Test
    @DisplayName("Registering the same listener twice delivers each event once")
    void duplicateRegistrationDeliversOnce() {
        Recorder recorder = register(new Recorder());
        MatchboxAPI.addEventListener(recorder);

        MatchboxAPI.fireEvent(new SwipeEvent("s1", ALICE, BOB, false));

        assertThat(recorder.calls).containsExactly("onSwipe");
    }

    @Test
    @DisplayName("A throwing listener does not stop other listeners from receiving the event")
    void throwingListenerDoesNotBreakOthers() {
        register(new MatchboxEventListener() {
            @Override public void onCure(CureEvent event) { throw new IllegalStateException("boom"); }
        });
        Recorder healthy = register(new Recorder());
        register(new MatchboxEventListener() {
            @Override public void onCure(CureEvent event) { throw new IllegalStateException("boom again"); }
        });

        MatchboxAPI.fireEvent(new CureEvent("s1", BOB, ALICE, true));

        assertThat(healthy.calls).containsExactly("onCure");
    }

    @Test
    @DisplayName("A throwing listener is isolated even when the plugin instance is gone (shutdown)")
    void throwingListenerIsolatedWithoutPluginInstance() {
        register(new MatchboxEventListener() {
            @Override public void onGameEnd(GameEndEvent event) { throw new RuntimeException("boom"); }
        });
        Recorder healthy = register(new Recorder());
        TestPluginFactory.tearDownMockPlugin(); // Matchbox.getInstance() == null
        try {
            MatchboxAPI.fireEvent(new GameEndEvent("s1", GameEndEvent.EndReason.MANUAL_END, List.of(), Map.of(), 0));
        } finally {
            TestPluginFactory.setUpMockPlugin(); // keep @AfterEach symmetric
        }

        assertThat(healthy.calls).containsExactly("onGameEnd");
    }

    @Test
    @DisplayName("Default listener methods ignore events a listener does not override")
    void defaultCallbacksAreNoOps() {
        Recorder leaveOnly = new Recorder();
        MatchboxEventListener partial = register(new MatchboxEventListener() {
            @Override public void onPlayerLeave(PlayerLeaveEvent event) { leaveOnly.calls.add("leave"); }
        });

        everyEventType().map(a -> (MatchboxEvent) a.get()[0]).forEach(MatchboxAPI::fireEvent);

        assertThat(leaveOnly.calls).containsExactly("leave");
        assertThat(MatchboxAPI.getListeners()).contains(partial);
    }

    @Test
    @DisplayName("Null events are ignored and null listeners are rejected")
    void nullHandling() {
        Recorder recorder = register(new Recorder());

        MatchboxAPI.fireEvent(null);

        assertThat(recorder.calls).isEmpty();
        assertThatThrownBy(() -> MatchboxAPI.addEventListener(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(MatchboxAPI.removeEventListener(null)).isFalse();
    }

    @Test
    @DisplayName("Events keep an explicit timestamp, or stamp creation time by default")
    void timestamps() {
        long before = System.currentTimeMillis();
        PlayerVoteEvent stamped = new PlayerVoteEvent("s1", ALICE, BOB);
        long after = System.currentTimeMillis();
        PlayerEliminateEvent explicit = new PlayerEliminateEvent("s1", BOB, Role.INNOCENT,
            PlayerEliminateEvent.EliminationReason.DISCONNECTED, 12345L);
        Recorder recorder = register(new Recorder());

        MatchboxAPI.fireEvent(explicit);

        assertThat(stamped.getTimestamp()).isBetween(before, after);
        assertThat(recorder.events.get(0).getTimestamp()).isEqualTo(12345L);
        assertThat(explicit.toString()).contains("s1", "Bob", "INNOCENT", "DISCONNECTED");
    }

    // ------------------------------------------------------------------ gameplay → API

    @Test
    @DisplayName("Disconnecting mid-game dispatches one DISCONNECTED PlayerLeaveEvent for that player's session")
    void disconnectDispatchesLeaveEventForPlayersSession() {
        GameActionPort gameManager = mock(GameActionPort.class);
        Plugin plugin = mock(Plugin.class);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(gameManager.getPlugin()).thenReturn(plugin);
        when(gameManager.getSkinManager()).thenReturn(mock(SkinManager.class));
        SessionGameContext context = mock(SessionGameContext.class);
        GameState state = mock(GameState.class);
        when(context.getSessionName()).thenReturn("arena-2");
        when(context.getGameState()).thenReturn(state);
        when(state.isGameActive()).thenReturn(true);
        Player quitter = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), "Quitter");
        Player bystander = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), "Bystander");
        when(gameManager.getContextForPlayer(quitter.getUniqueId())).thenReturn(context);
        PlayerQuitListener quitListener = new PlayerQuitListener(gameManager, new SessionManager());
        Recorder recorder = register(new Recorder());

        quitListener.onPlayerQuit(quitEvent(bystander)); // not in a game: nothing fired
        quitListener.onPlayerQuit(quitEvent(quitter));

        assertThat(recorder.calls).containsExactly("onPlayerLeave");
        PlayerLeaveEvent leave = (PlayerLeaveEvent) recorder.events.get(0);
        assertThat(leave.getSessionName()).isEqualTo("arena-2");
        assertThat(leave.getPlayer()).isSameAs(quitter);
        assertThat(leave.getReason()).isEqualTo(PlayerLeaveEvent.LeaveReason.DISCONNECTED);
    }

    private static PlayerQuitEvent quitEvent(Player player) {
        PlayerQuitEvent event = mock(PlayerQuitEvent.class);
        when(event.getPlayer()).thenReturn(player);
        return event;
    }
}
