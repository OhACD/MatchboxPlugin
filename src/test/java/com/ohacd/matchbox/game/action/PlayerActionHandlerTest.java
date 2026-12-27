package com.ohacd.matchbox.game.action;

import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.state.GameState;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behavior of swipe, cure, delusion and vote actions against a real session context and game state.
 */
class PlayerActionHandlerTest {
    private final List<Runnable> delayed = new ArrayList<>();
    private final List<Long> delays = new ArrayList<>();
    private final BukkitTask scheduledTask = mock(BukkitTask.class);
    private Plugin plugin;
    private PlayerActionHandler handler;
    private SessionGameContext context;
    private GameState state;
    private Player spark;
    private Player medic;
    private Player innocent;
    private Player bystander;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        when(Bukkit.getScheduler().runTaskLater(any(Plugin.class), any(Runnable.class), anyLong())).thenAnswer(call -> {
            delayed.add(call.getArgument(1));
            delays.add(call.getArgument(2));
            return scheduledTask;
        });
        plugin = mock(Plugin.class);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        handler = new PlayerActionHandler(plugin);

        spark = player("Spark");
        medic = player("Medic");
        innocent = player("Innocent");
        bystander = player("Bystander");
        context = sessionWith("Arena", spark, medic, innocent, bystander);
        state = context.getGameState();
        state.setRole(spark.getUniqueId(), Role.SPARK);
        state.setRole(medic.getUniqueId(), Role.MEDIC);
        state.setRole(innocent.getUniqueId(), Role.INNOCENT);
        state.setRole(bystander.getUniqueId(), Role.INNOCENT);
    }

    @AfterEach
    void tearDown() {
        MockBukkitFactory.tearDownBukkitMocks();
    }

    @Nested
    class Swipe {
        @Test
        void sparkWithOpenWindowInfectsTargetAndClosesWindow() {
            openWindow(context.getActiveSwipeWindow(), spark);

            handler.handleSwipe(context, spark, innocent);

            assertThat(state.hasPendingDeath(innocent.getUniqueId())).isTrue();
            assertThat(state.wasInfectedThisRound(innocent.getUniqueId())).isTrue();
            assertThat(state.hasSwipedThisRound(spark.getUniqueId())).isTrue();
            assertThat(context.getActiveSwipeWindow()).doesNotContainKey(spark.getUniqueId());
        }

        @Test
        void isIgnoredOutsideSwipePhase() {
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
            openWindow(context.getActiveSwipeWindow(), spark);

            handler.handleSwipe(context, spark, innocent);

            assertNoInfection(innocent);
            assertThat(state.hasSwipedThisRound(spark.getUniqueId())).isFalse();
        }

        @Test
        void nonSparkCannotSwipeEvenWithAWindow() {
            openWindow(context.getActiveSwipeWindow(), medic);

            handler.handleSwipe(context, medic, innocent);

            assertNoInfection(innocent);
        }

        @Test
        void requiresAnOpenWindow() {
            handler.handleSwipe(context, spark, innocent);

            assertNoInfection(innocent);
            assertThat(state.hasSwipedThisRound(spark.getUniqueId())).isFalse();
        }

        @Test
        void expiredWindowIsRejectedAndPurged() {
            context.getActiveSwipeWindow().put(spark.getUniqueId(), System.currentTimeMillis() - 1);

            handler.handleSwipe(context, spark, innocent);

            assertNoInfection(innocent);
            assertThat(context.getActiveSwipeWindow()).doesNotContainKey(spark.getUniqueId());
        }

        @Test
        void targetFromAnotherSessionIsRejectedWithoutSpendingTheWindow() {
            Player outsider = player("Outsider");
            sessionWith("Other", outsider);
            openWindow(context.getActiveSwipeWindow(), spark);

            handler.handleSwipe(context, spark, outsider);

            assertNoInfection(outsider);
            assertThat(state.hasSwipedThisRound(spark.getUniqueId())).isFalse();
            assertThat(handler.isSwipeWindowActive(context, spark.getUniqueId())).isTrue();
        }

        @Test
        void alreadyInfectedTargetClosesWindowWithoutResettingDeadlineOrSpendingSwipe() {
            state.setPendingDeath(innocent.getUniqueId(), 1234L);
            openWindow(context.getActiveSwipeWindow(), spark);

            handler.handleSwipe(context, spark, innocent);

            assertThat(state.getPendingDeathTime(innocent.getUniqueId())).isEqualTo(1234L);
            assertThat(state.hasSwipedThisRound(spark.getUniqueId())).isFalse();
            assertThat(context.getActiveSwipeWindow()).doesNotContainKey(spark.getUniqueId());
        }

        @Test
        void isIgnoredOnceTheGameHasEnded() {
            openWindow(context.getActiveSwipeWindow(), spark);
            state.clearGameState();

            handler.handleSwipe(context, spark, innocent);

            assertNoInfection(innocent);
        }

        @Test
        void eliminatedParticipantCannotBeSwiped() {
            state.removeAlivePlayer(bystander.getUniqueId());
            openWindow(context.getActiveSwipeWindow(), spark);

            handler.handleSwipe(context, spark, bystander);

            assertNoInfection(bystander);
            assertThat(state.hasSwipedThisRound(spark.getUniqueId())).isFalse();
        }

        @Test
        void nullArgumentsAreIgnored() {
            openWindow(context.getActiveSwipeWindow(), spark);

            handler.handleSwipe(null, spark, innocent);
            handler.handleSwipe(context, null, innocent);
            handler.handleSwipe(context, spark, null);

            assertNoInfection(innocent);
            assertThat(handler.isSwipeWindowActive(context, spark.getUniqueId())).isTrue();
        }
    }

    @Nested
    class Cure {
        @Test
        void medicCuresSwipedTargetSoTheyNoLongerDie() {
            swipe(innocent);
            openWindow(context.getActiveCureWindow(), medic);

            handler.handleCure(context, medic, innocent);

            assertThat(state.hasPendingDeath(innocent.getUniqueId())).isFalse();
            assertThat(state.hasBeenCuredThisRound(innocent.getUniqueId())).isTrue();
            assertThat(state.hasCuredThisRound(medic.getUniqueId())).isTrue();
            assertThat(state.isAlive(innocent.getUniqueId())).isTrue();
            assertThat(context.getActiveCureWindow()).doesNotContainKey(medic.getUniqueId());
        }

        @Test
        void curingAFakeDelusionInfectionWastesTheCure() {
            state.markDelusionInfected(innocent.getUniqueId());
            openWindow(context.getActiveCureWindow(), medic);

            handler.handleCure(context, medic, innocent);

            assertThat(state.isDelusionInfected(innocent.getUniqueId())).isFalse();
            assertThat(state.hasBeenCuredThisRound(innocent.getUniqueId())).isFalse();
            assertThat(state.hasCuredThisRound(medic.getUniqueId())).isTrue();
        }

        @Test
        void curingAHealthyTargetClosesTheWindowWithoutRevealingAnything() {
            openWindow(context.getActiveCureWindow(), medic);

            handler.handleCure(context, medic, innocent);

            assertThat(state.hasCuredThisRound(medic.getUniqueId())).isFalse();
            assertThat(state.hasBeenCuredThisRound(innocent.getUniqueId())).isFalse();
            assertThat(context.getActiveCureWindow()).doesNotContainKey(medic.getUniqueId());
        }

        @Test
        void nonMedicCannotCure() {
            swipe(innocent);
            openWindow(context.getActiveCureWindow(), bystander);

            handler.handleCure(context, bystander, innocent);

            assertThat(state.hasPendingDeath(innocent.getUniqueId())).isTrue();
        }

        @Test
        void isIgnoredOutsideSwipePhase() {
            swipe(innocent);
            openWindow(context.getActiveCureWindow(), medic);
            context.getPhaseManager().setPhase(GamePhase.VOTING);

            handler.handleCure(context, medic, innocent);

            assertThat(state.hasPendingDeath(innocent.getUniqueId())).isTrue();
            assertThat(state.hasCuredThisRound(medic.getUniqueId())).isFalse();
        }

        @Test
        void requiresAnUnexpiredWindow() {
            swipe(innocent);
            context.getActiveCureWindow().put(medic.getUniqueId(), System.currentTimeMillis() - 1);

            handler.handleCure(context, medic, innocent);

            assertThat(state.hasPendingDeath(innocent.getUniqueId())).isTrue();
            assertThat(handler.isCureWindowActive(context, medic.getUniqueId())).isFalse();
        }

        @Test
        void cannotCureAPlayerFromAnotherSession() {
            Player outsider = player("Outsider");
            SessionGameContext other = sessionWith("Other", outsider);
            other.getGameState().setPendingDeath(outsider.getUniqueId(), 1L);
            openWindow(context.getActiveCureWindow(), medic);

            handler.handleCure(context, medic, outsider);

            assertThat(other.getGameState().hasPendingDeath(outsider.getUniqueId())).isTrue();
            assertThat(state.hasCuredThisRound(medic.getUniqueId())).isFalse();
            assertThat(handler.isCureWindowActive(context, medic.getUniqueId())).isTrue();
        }
    }

    @Nested
    class Delusion {
        @Test
        void appliesFakeInfectionThatNeverKillsAndClosesWindow() {
            openWindow(context.getActiveDelusionWindow(), spark);

            handler.handleDelusion(context, spark, innocent);

            assertThat(state.isDelusionInfected(innocent.getUniqueId())).isTrue();
            assertThat(state.hasPendingDeath(innocent.getUniqueId())).isFalse();
            assertThat(state.hasUsedDelusionThisRound(spark.getUniqueId())).isTrue();
            assertThat(state.hasSwipedThisRound(spark.getUniqueId())).isFalse();
            assertThat(context.getActiveDelusionWindow()).doesNotContainKey(spark.getUniqueId());
        }

        @Test
        void decaysAfterThirtySecondsAndIsCancelledWithTheSession() {
            openWindow(context.getActiveDelusionWindow(), spark);
            handler.handleDelusion(context, spark, innocent);

            assertThat(delays).containsExactly(600L);
            delayed.getFirst().run();
            assertThat(state.isDelusionInfected(innocent.getUniqueId())).isFalse();

            context.cleanup();
            verify(scheduledTask).cancel();
        }

        @Test
        void decayAfterTheGameEndedDoesNothing() {
            openWindow(context.getActiveDelusionWindow(), spark);
            handler.handleDelusion(context, spark, innocent);
            state.clearGameState();
            state.markDelusionInfected(innocent.getUniqueId());

            delayed.getFirst().run();

            assertThat(state.isDelusionInfected(innocent.getUniqueId())).isTrue();
        }

        @Test
        void duplicateDelusionOnSameTargetIsNotSpentAndSchedulesNoSecondDecay() {
            state.markDelusionInfected(innocent.getUniqueId());
            openWindow(context.getActiveDelusionWindow(), spark);

            handler.handleDelusion(context, spark, innocent);

            assertThat(state.hasUsedDelusionThisRound(spark.getUniqueId())).isFalse();
            assertThat(context.getActiveDelusionWindow()).doesNotContainKey(spark.getUniqueId());
            assertThat(delayed).isEmpty();
        }

        @Test
        void onlyASparkInSwipePhaseWithAnOpenWindowCanApplyDelusion() {
            openWindow(context.getActiveDelusionWindow(), medic);
            handler.handleDelusion(context, medic, innocent);
            assertThat(state.isDelusionInfected(innocent.getUniqueId())).isFalse();

            handler.handleDelusion(context, spark, innocent);
            assertThat(state.isDelusionInfected(innocent.getUniqueId())).isFalse();

            openWindow(context.getActiveDelusionWindow(), spark);
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
            handler.handleDelusion(context, spark, innocent);
            assertThat(state.isDelusionInfected(innocent.getUniqueId())).isFalse();
            assertThat(delayed).isEmpty();
        }

        @Test
        void cannotTargetAPlayerFromAnotherSession() {
            Player outsider = player("Outsider");
            SessionGameContext other = sessionWith("Other", outsider);
            openWindow(context.getActiveDelusionWindow(), spark);

            handler.handleDelusion(context, spark, outsider);

            assertThat(state.isDelusionInfected(outsider.getUniqueId())).isFalse();
            assertThat(other.getGameState().isDelusionInfected(outsider.getUniqueId())).isFalse();
            assertThat(handler.isDelusionWindowActive(context, spark.getUniqueId())).isTrue();
        }

        @Test
        void expiredWindowIsPurged() {
            context.getActiveDelusionWindow().put(spark.getUniqueId(), System.currentTimeMillis() - 1);

            assertThat(handler.isDelusionWindowActive(context, spark.getUniqueId())).isFalse();
            assertThat(context.getActiveDelusionWindow()).isEmpty();
            assertThat(handler.isDelusionWindowActive(null, spark.getUniqueId())).isFalse();
        }
    }

    @Nested
    class Vote {
        @BeforeEach
        void votingPhase() {
            context.getPhaseManager().setPhase(GamePhase.VOTING);
        }

        @Test
        void aliveVoterCanVoteForAliveTargetOnce() {
            assertThat(handler.handleVote(context, innocent, spark)).isTrue();
            assertThat(handler.handleVote(context, innocent, medic)).isFalse();

            assertThat(context.getVoteManager().getMostVotedPlayer()).isEqualTo(spark.getUniqueId());
        }

        @Test
        void votesOutsideVotingPhaseAreRejected() {
            context.getPhaseManager().setPhase(GamePhase.DISCUSSION);

            assertThat(handler.handleVote(context, innocent, spark)).isFalse();
            assertThat(context.getVoteManager().hasVoted(innocent.getUniqueId())).isFalse();
        }

        @Test
        void eliminatedPlayersCannotVoteOrBeVotedFor() {
            state.removeAlivePlayer(bystander.getUniqueId());

            assertThat(handler.handleVote(context, bystander, spark)).isFalse();
            assertThat(handler.handleVote(context, innocent, bystander)).isFalse();
            assertThat(context.getVoteManager().hasVoted(innocent.getUniqueId())).isFalse();
        }

        @Test
        void cannotVoteForAPlayerFromAnotherSession() {
            Player outsider = player("Outsider");
            sessionWith("Other", outsider);

            assertThat(handler.handleVote(context, innocent, outsider)).isFalse();
        }

        @Test
        void cannotVoteForSelf() {
            assertThat(handler.handleVote(context, innocent, innocent)).isFalse();
        }

        @Test
        void rejectedWhenGameIsNotActiveOrArgumentsMissing() {
            assertThat(handler.handleVote(null, innocent, spark)).isFalse();
            assertThat(handler.handleVote(context, null, spark)).isFalse();
            state.clearGameState();
            assertThat(handler.handleVote(context, innocent, spark)).isFalse();
        }
    }

    private void swipe(Player target) {
        openWindow(context.getActiveSwipeWindow(), spark);
        handler.handleSwipe(context, spark, target);
        assertThat(state.hasPendingDeath(target.getUniqueId())).isTrue();
    }

    private void assertNoInfection(Player target) {
        assertThat(state.hasPendingDeath(target.getUniqueId())).isFalse();
        assertThat(state.wasInfectedThisRound(target.getUniqueId())).isFalse();
    }

    private static void openWindow(java.util.Map<UUID, Long> window, Player player) {
        window.put(player.getUniqueId(), System.currentTimeMillis() + 8_000L);
    }

    private SessionGameContext sessionWith(String name, Player... players) {
        SessionGameContext ctx = new SessionGameContext(plugin, name);
        for (Player p : players) {
            ctx.getGameState().addAlivePlayer(p);
        }
        ctx.getPhaseManager().setPhase(GamePhase.SWIPE);
        return ctx;
    }

    private static Player player(String name) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getName()).thenReturn(name);
        return player;
    }
}
