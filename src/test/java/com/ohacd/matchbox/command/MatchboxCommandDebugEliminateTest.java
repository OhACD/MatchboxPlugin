package com.ohacd.matchbox.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.game.vote.VoteManager;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.util.UUID;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MatchboxCommandDebugEliminateTest {
    private static final String ELIMINATE = "matchbox debug eliminate Tester";

    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack source = mock(CommandSourceStack.class);
    private final CommandSender sender = mock(CommandSender.class);
    private final Server server = mock(Server.class);
    private final GameManager gameManager = mock(GameManager.class);
    private final Player target = mock(Player.class);
    private final UUID targetId = UUID.randomUUID();
    private SessionGameContext context;

    @BeforeEach
    void setUp() {
        Matchbox plugin = mock(Matchbox.class);
        when(plugin.getLogger()).thenReturn(Logger.getLogger(getClass().getName()));
        dispatcher.getRoot().addChild(new MatchboxCommand(plugin, mock(SessionManager.class), gameManager, null).createCommand());
        when(source.getSender()).thenReturn(sender);
        when(sender.hasPermission("matchbox.admin")).thenReturn(true);
        when(sender.getServer()).thenReturn(server);
        when(server.getPlayerExact("Tester")).thenReturn(target);
        when(target.isOnline()).thenReturn(true);
        when(target.getName()).thenReturn("Tester");
        when(target.getUniqueId()).thenReturn(targetId);
        context = new SessionGameContext(plugin, "target-arena");
        context.getGameState().addAlivePlayer(target);
        when(gameManager.getContextForPlayer(targetId)).thenReturn(context);
    }

    @Test
    void adminCanEliminateDuringSwipeInTheTargetsSession() throws CommandSyntaxException {
        context.getPhaseManager().setPhase(GamePhase.SWIPE);

        assertThat(dispatcher.execute(ELIMINATE, source)).isEqualTo(Command.SINGLE_SUCCESS);

        verify(gameManager).eliminatePlayer("target-arena", target);
        verify(sender).sendMessage("§aEliminated Tester in session 'target-arena'.");
    }

    @ParameterizedTest
    @CsvSource({"false, false", "true, false", "true, true"})
    void twoPlayerGameEndsImmediatelyUnlessWinIsDeferred(boolean deferWin, boolean eliminateBoth) throws CommandSyntaxException {
        TestPluginFactory.setUpMockPlugin();
        try {
            Matchbox plugin = TestPluginFactory.getMockPlugin();
            GameManager manager = spy(plugin.getGameManager());
            doReturn(context).when(manager).getContext("target-arena");
            doReturn(context).when(manager).getContextForPlayer(targetId);
            doNothing().when(manager).endGame("target-arena");
            CommandDispatcher<CommandSourceStack> realDispatcher = new CommandDispatcher<>();
            realDispatcher.getRoot().addChild(new MatchboxCommand(plugin, plugin.getSessionManager(), manager, null).createCommand());
            Player spark = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), "Spark");
            when(Bukkit.getServer().getPlayer(spark.getUniqueId())).thenReturn(spark);
            when(Bukkit.getServer().getPlayer(targetId)).thenReturn(target);
            context.getGameState().addAlivePlayer(spark);
            context.getGameState().setRole(spark.getUniqueId(), Role.SPARK);
            context.getGameState().setRole(targetId, Role.INNOCENT);
            context.getPhaseManager().setPhase(GamePhase.SWIPE);

            assertThat(realDispatcher.execute(ELIMINATE + (deferWin ? " defer-win" : ""), source))
                    .isEqualTo(Command.SINGLE_SUCCESS);
            verify(target).setGameMode(GameMode.SPECTATOR);
            assertThat(context.getGameState().isAlive(targetId)).isFalse();

            if (deferWin) {
                BukkitScheduler scheduler = Bukkit.getScheduler();
                when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), eq(0L), eq(20L)))
                        .thenReturn(mock(BukkitTask.class));
                if (eliminateBoth) {
                    manager.eliminatePlayer("target-arena", spark);
                    assertThat(context.getGameState().getAlivePlayerCount()).isZero();
                    manager.endSwipePhase("target-arena");
                    ArgumentCaptor<Runnable> discussionStart = ArgumentCaptor.forClass(Runnable.class);
                    verify(scheduler).runTaskLater(eq(plugin), discussionStart.capture(), eq(200L));
                    discussionStart.getValue().run();
                    ArgumentCaptor<Runnable> discussionTimer = ArgumentCaptor.forClass(Runnable.class);
                    verify(scheduler).runTaskTimer(eq(plugin), discussionTimer.capture(), eq(0L), eq(20L));
                    tickTimer(discussionTimer.getValue(), manager.getConfigManager().getDiscussionDuration());
                } else {
                    context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
                    assertThat(manager.checkForWin("target-arena")).isFalse();
                    manager.endDiscussionPhase("target-arena");
                }
                assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.VOTING);
                assertThat(manager.checkForWin("target-arena")).isFalse();
                verify(manager, never()).endGame("target-arena");

                ArgumentCaptor<Runnable> timers = ArgumentCaptor.forClass(Runnable.class);
                verify(scheduler, times(eliminateBoth ? 2 : 1))
                        .runTaskTimer(eq(plugin), timers.capture(), eq(0L), eq(20L));
                tickTimer(timers.getValue(), manager.getConfigManager().getVotingDuration());
            }
            verify(manager).endGame("target-arena");
        } finally {
            TestPluginFactory.tearDownMockPlugin();
        }
    }

    private static void tickTimer(Runnable timer, int seconds) {
        for (int tick = 0; tick <= seconds; tick++) {
            timer.run();
        }
    }

    @Test
    void eliminationDuringVotingDiscardsOnlyVotesInvolvingTheTarget() throws CommandSyntaxException {
        context.getPhaseManager().setPhase(GamePhase.VOTING);
        VoteManager votes = context.getVoteManager();
        UUID voter = UUID.randomUUID();
        UUID otherVoter = UUID.randomUUID();
        UUID candidate = UUID.randomUUID();
        votes.registerVote(voter, targetId);
        votes.registerVote(targetId, candidate);
        votes.registerVote(otherVoter, candidate);

        assertThat(dispatcher.execute(ELIMINATE, source)).isEqualTo(Command.SINGLE_SUCCESS);

        verify(gameManager).eliminatePlayer("target-arena", target);
        assertThat(votes.getVoters()).containsExactly(otherVoter);
        assertThat(votes.getVoteCount(targetId)).isZero();
        assertThat(votes.getVoteCount(candidate)).isEqualTo(1);
        assertThat(votes.getMostVotedPlayer()).isEqualTo(candidate);
    }

    @Test
    void rejectsNonAdminsBeforeLookingUpPlayers() {
        when(sender.hasPermission("matchbox.admin")).thenReturn(false);

        assertThatThrownBy(() -> dispatcher.execute(ELIMINATE + " defer-win", source))
                .isInstanceOf(CommandSyntaxException.class);

        verifyNoInteractions(server, gameManager);
    }

    @Test
    void rejectsUnknownPlayer() throws CommandSyntaxException {
        assertThat(dispatcher.execute("matchbox debug eliminate Test", source)).isZero();

        verify(sender).sendMessage("§cNo online player named Test.");
        verifyNoInteractions(gameManager);
    }

    @Test
    void rejectsPlayerBeforeTheRoundStarts() throws CommandSyntaxException {
        assertThat(dispatcher.execute(ELIMINATE, source)).isZero();

        verify(sender).sendMessage("§cTester is not in an active Matchbox round.");
        verify(gameManager, never()).eliminatePlayer(any(), any());
    }

    @Test
    void rejectsPlayerWhoIsAlreadySpectating() throws CommandSyntaxException {
        context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
        context.getGameState().removeAlivePlayer(targetId);

        assertThat(dispatcher.execute(ELIMINATE, source)).isZero();

        verify(sender).sendMessage("§cTester is already eliminated.");
        verify(gameManager, never()).eliminatePlayer(any(), any());
    }
}
