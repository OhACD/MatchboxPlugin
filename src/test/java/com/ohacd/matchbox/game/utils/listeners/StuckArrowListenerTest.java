package com.ohacd.matchbox.game.utils.listeners;

import com.ohacd.matchbox.game.GameSessionQuery;
import com.ohacd.matchbox.game.SessionGameContext;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.ArrowBodyCountChangeEvent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StuckArrowListenerTest {

    private final GameSessionQuery gameManager = mock(GameSessionQuery.class);
    private final StuckArrowListener listener = new StuckArrowListener(gameManager);

    private Player player(boolean inGame) {
        UUID id = UUID.randomUUID();
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        when(gameManager.getContextForPlayer(id)).thenReturn(inGame ? mock(SessionGameContext.class) : null);
        return player;
    }

    @Test
    void arrowsDoNotStickToPlayersInAGame() {
        ArrowBodyCountChangeEvent event = new ArrowBodyCountChangeEvent(player(true), 0, 1, false);

        listener.onArrowBodyCountChange(event);

        assertThat(event.getNewAmount()).isZero();
    }

    @Test
    void decayOfLeftoverArrowsClearsThemForPlayersInAGame() {
        ArrowBodyCountChangeEvent event = new ArrowBodyCountChangeEvent(player(true), 3, 2, false);

        listener.onArrowBodyCountChange(event);

        assertThat(event.getNewAmount()).isZero();
    }

    @Test
    void playersOutsideAGameAreUnaffected() {
        ArrowBodyCountChangeEvent event = new ArrowBodyCountChangeEvent(player(false), 0, 1, false);

        listener.onArrowBodyCountChange(event);

        assertThat(event.getNewAmount()).isEqualTo(1);
    }

    @Test
    void nonPlayerEntitiesAreUnaffected() {
        ArrowBodyCountChangeEvent event = new ArrowBodyCountChangeEvent(mock(Zombie.class), 0, 1, false);

        listener.onArrowBodyCountChange(event);

        assertThat(event.getNewAmount()).isEqualTo(1);
    }
}
