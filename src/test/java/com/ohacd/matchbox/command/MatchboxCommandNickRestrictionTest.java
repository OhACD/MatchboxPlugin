package com.ohacd.matchbox.command;

import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.config.ConfigManager;
import com.ohacd.matchbox.game.nick.NickManager;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.state.GameState;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression: non-admin players cannot change their nick while their session
 * has an active game in progress. Admin override is exempt.
 */
class MatchboxCommandNickRestrictionTest {

    private CommandDispatcher<CommandSourceStack> dispatcher;
    private CommandSourceStack source;
    private Player player;
    private GameManager gameManager;
    private NickManager nickManager;
    private SessionGameContext context;
    private GameState gameState;
    private UUID playerId;

    @BeforeEach
    void setUp() throws CommandSyntaxException {
        Matchbox plugin = mock(Matchbox.class);
        SessionManager sessionManager = mock(SessionManager.class);
        gameManager = mock(GameManager.class);
        nickManager = mock(NickManager.class);
        ConfigManager configManager = mock(ConfigManager.class);
        when(gameManager.getConfigManager()).thenReturn(configManager);

        dispatcher = new CommandDispatcher<>();
        dispatcher.getRoot().addChild(new MatchboxCommand(plugin, sessionManager, gameManager, nickManager).createCommand());

        player = mock(Player.class);
        source = mock(CommandSourceStack.class);
        when(source.getSender()).thenReturn(player);
        playerId = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(playerId);
        when(player.getName()).thenReturn("Bob");

        context = mock(SessionGameContext.class);
        gameState = mock(GameState.class);
        when(context.getGameState()).thenReturn(gameState);
        when(gameManager.getContextForPlayer(playerId)).thenReturn(context);
    }

    @Test
    @DisplayName("Non-admin cannot set a nick during an active game")
    void nonAdminBlockedDuringActiveGame() throws CommandSyntaxException {
        when(player.hasPermission("matchbox.admin")).thenReturn(false);
        when(gameState.isGameActive()).thenReturn(true);

        dispatcher.execute("matchbox nick Phantom", source);

        verify(player).sendMessage(contains("cannot change your nick during an active game"));
        verify(nickManager, never()).setNick(any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("Admin can set a nick during an active game")
    void adminBypassesActiveGameRestriction() throws CommandSyntaxException {
        when(player.hasPermission("matchbox.admin")).thenReturn(true);
        when(gameState.isGameActive()).thenReturn(true);
        when(nickManager.setNick(eq(playerId), eq("Phantom"), eq(true)))
            .thenReturn(NickManager.NickResult.SUCCESS);

        dispatcher.execute("matchbox nick Phantom", source);

        verify(nickManager).setNick(eq(playerId), eq("Phantom"), eq(true));
    }

    @Test
    @DisplayName("Non-admin can set a nick when not in an active game")
    void nonAdminAllowedOutsideActiveGame() throws CommandSyntaxException {
        when(player.hasPermission("matchbox.admin")).thenReturn(false);
        when(gameManager.getContextForPlayer(playerId)).thenReturn(null);
        when(nickManager.setNick(eq(playerId), eq("Phantom"), eq(false)))
            .thenReturn(NickManager.NickResult.SUCCESS);

        dispatcher.execute("matchbox nick Phantom", source);

        verify(nickManager).setNick(eq(playerId), eq("Phantom"), eq(false));
    }

    @Test
    @DisplayName("Non-admin cannot use the admin-only /mb nick <player> <nick> form")
    void nonAdminCannotSetAnotherPlayersNick() {
        when(player.hasPermission("matchbox.admin")).thenReturn(false);
        when(gameManager.getContextForPlayer(playerId)).thenReturn(null);

        assertThatThrownBy(() -> dispatcher.execute("matchbox nick Alice Phantom", source))
            .isInstanceOf(CommandSyntaxException.class);
        verify(nickManager, never()).setNick(any(), any(), anyBoolean());
    }
}
