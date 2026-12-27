package com.ohacd.matchbox.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MatchboxCommandSkipTest {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack source = mock(CommandSourceStack.class);
    private final Matchbox plugin = mock(Matchbox.class);
    private final SessionManager sessions = new SessionManager();
    private final GameManager games = mock(GameManager.class);
    private final Player admin = mock(Player.class);
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(plugin.getLogger()).thenReturn(Logger.getLogger(getClass().getName()));
        dispatcher.getRoot().addChild(new MatchboxCommand(plugin, sessions, games, null).createCommand());
        when(source.getSender()).thenReturn(admin);
        when(admin.hasPermission("matchbox.admin")).thenReturn(true);
        when(admin.getUniqueId()).thenReturn(adminId);
    }

    @Test
    void explicitNameOverridesTheAdminsSessionAndIgnoresCase() throws CommandSyntaxException {
        SessionGameContext home = runningSession("Home", GamePhase.SWIPE);
        when(games.getContextForPlayer(adminId)).thenReturn(home);
        runningSession("TargetArena", GamePhase.SWIPE);

        assertThat(dispatcher.execute("matchbox skip targetarena", source)).isEqualTo(Command.SINGLE_SUCCESS);

        verify(games).endSwipePhase("TargetArena");
        verify(games, never()).endSwipePhase("Home");
        verify(admin).sendMessage("§eForce-skipping current phase: SWIPE in session: TargetArena");
    }

    @Test
    void unnamedSkipStillTargetsThePlayersOwnSession() throws CommandSyntaxException {
        SessionGameContext home = runningSession("Home", GamePhase.DISCUSSION);
        when(games.getContextForPlayer(adminId)).thenReturn(home);

        assertThat(dispatcher.execute("matchbox skip", source)).isEqualTo(Command.SINGLE_SUCCESS);

        verify(games).endDiscussionPhase("Home");
    }

    @Test
    void consoleCanSkipOnlyWithASessionName() throws CommandSyntaxException {
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        when(console.hasPermission("matchbox.admin")).thenReturn(true);
        when(source.getSender()).thenReturn(console);
        runningSession("Arena", GamePhase.VOTING);

        assertThat(dispatcher.execute("matchbox skip", source)).isZero();
        verify(console).sendMessage("§cUsage: /matchbox skip <session>");

        assertThat(dispatcher.execute("matchbox skip Arena", source)).isEqualTo(Command.SINGLE_SUCCESS);
        verify(games).endVotingPhase("Arena");
    }

    @Test
    void nonexistentAndWaitingTargetsNeverFallBackToThePlayersSession() throws CommandSyntaxException {
        SessionGameContext home = runningSession("Home", GamePhase.SWIPE);
        when(games.getContextForPlayer(adminId)).thenReturn(home);
        sessions.createSession("Waiting");

        assertThat(dispatcher.execute("matchbox skip Missing", source)).isZero();
        assertThat(dispatcher.execute("matchbox skip Waiting", source)).isZero();

        verify(admin).sendMessage("§cNo running session named 'Missing'.");
        verify(admin).sendMessage("§cNo running session named 'Waiting'.");
        verify(games, never()).endSwipePhase(anyString());
        verify(games, never()).endDiscussionPhase(anyString());
        verify(games, never()).endVotingPhase(anyString());
    }

    @Test
    void suggestsMatchingRunningSessionNames() {
        sessions.createSession("ArenaWaiting");
        when(games.getActiveSessionNames()).thenReturn(Set.of("ArenaLive", "Other"));

        assertThat(dispatcher.getCompletionSuggestions(dispatcher.parse("matchbox skip ar", source))
                .join().getList()).extracting(Suggestion::getText).containsExactly("ArenaLive");
    }

    @Test
    void rejectsBothFormsForNonAdmins() {
        when(admin.hasPermission("matchbox.admin")).thenReturn(false);

        assertThatThrownBy(() -> dispatcher.execute("matchbox skip", source))
                .isInstanceOf(CommandSyntaxException.class);
        assertThatThrownBy(() -> dispatcher.execute("matchbox skip Arena", source))
                .isInstanceOf(CommandSyntaxException.class);
        verifyNoInteractions(games);
    }

    private SessionGameContext runningSession(String name, GamePhase phase) {
        sessions.createSession(name).setActive(true);
        SessionGameContext context = new SessionGameContext(plugin, name);
        context.getPhaseManager().setPhase(phase);
        when(games.getContext(name)).thenReturn(context);
        return context;
    }
}
