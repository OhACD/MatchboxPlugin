package com.ohacd.matchbox.command;

import com.mojang.brigadier.CommandDispatcher;
import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.session.GameSession;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.listeners.PlayerQuitListener;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MatchboxCommandWaitingDisconnectTest {

    @Test
    void disconnectRemovesPlayerFromWaitingSessionCounts() throws Exception {
        SessionManager sessions = new SessionManager();
        GameSession shared = sessions.createSession("shared");
        GameSession solo = sessions.createSession("solo");
        Player departing = onlinePlayer();
        Player remaining = onlinePlayer();
        shared.addPlayer(departing);
        shared.addPlayer(remaining);
        solo.addPlayer(departing);

        GameManager games = mock(GameManager.class);
        PlayerQuitEvent event = mock(PlayerQuitEvent.class);
        when(event.getPlayer()).thenReturn(departing);
        new PlayerQuitListener(games, sessions).onPlayerQuit(event);

        assertThat(shared.getPlayerIds()).containsExactly(remaining.getUniqueId());
        assertThat(sessions.getSession("solo")).isNull();

        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.getRoot().addChild(new MatchboxCommand(mock(Matchbox.class), sessions, games, null).createCommand());
        CommandSender observer = mock(CommandSender.class);
        CommandSourceStack source = mock(CommandSourceStack.class);
        when(source.getSender()).thenReturn(observer);
        dispatcher.execute("matchbox list", source);

        verify(observer).sendMessage("§aActive sessions:");
        verify(observer).sendMessage("§7- §eshared §7(1 players) §7[Waiting]");
        verifyNoMoreInteractions(observer);
    }

    private static Player onlinePlayer() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        return player;
    }
}
