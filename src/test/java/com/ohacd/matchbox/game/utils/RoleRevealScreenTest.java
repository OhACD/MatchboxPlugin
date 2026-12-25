package com.ohacd.matchbox.game.utils;

import com.ohacd.matchbox.game.state.GameState;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoleRevealScreenTest {

    private final MessageUtils messageUtils = mock(MessageUtils.class);
    private final RoleRevealScreen screen = new RoleRevealScreen(messageUtils);
    private final GameState gameState = mock(GameState.class);

    private Player online() {
        Player player = mock(Player.class);
        when(player.isOnline()).thenReturn(true);
        return player;
    }

    @Test
    void showsEachAlivePlayerTheirOwnRoleAndInventoryHint() {
        UUID spark = UUID.randomUUID(), medic = UUID.randomUUID(), innocent = UUID.randomUUID();
        Player sparkP = online(), medicP = online(), innocentP = online();
        Map<UUID, Player> players = Map.of(spark, sparkP, medic, medicP, innocent, innocentP);
        when(gameState.isGameActive()).thenReturn(true);
        when(gameState.getAlivePlayerIds()).thenReturn(Set.of(spark, medic, innocent));
        when(gameState.getRole(spark)).thenReturn(Role.SPARK);
        when(gameState.getRole(medic)).thenReturn(Role.MEDIC);
        when(gameState.getRole(innocent)).thenReturn(Role.INNOCENT);

        screen.show(gameState, players::get);

        String hint = "§7Check your inventory for details";
        verify(messageUtils).sendTitle(eq(sparkP), eq("§c§lYou are the SPARK"), eq(hint), anyInt(), anyInt(), anyInt());
        verify(messageUtils).sendTitle(eq(medicP), eq("§a§lYou are the MEDIC"), eq(hint), anyInt(), anyInt(), anyInt());
        verify(messageUtils).sendTitle(eq(innocentP), eq("§f§lYou are INNOCENT"), eq(hint), anyInt(), anyInt(), anyInt());
    }

    @Test
    void showsNothingIfGameEndedBeforeTheDelayedScreenFires() {
        when(gameState.isGameActive()).thenReturn(false);

        screen.show(gameState, id -> online());

        verify(messageUtils, never()).sendTitle(any(Player.class), anyString(), anyString(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void skipsOfflinePlayersAndPlayersWithoutRole() {
        UUID offline = UUID.randomUUID(), noRole = UUID.randomUUID();
        Player offlineP = mock(Player.class);
        when(offlineP.isOnline()).thenReturn(false);
        Player noRoleP = online();
        when(gameState.isGameActive()).thenReturn(true);
        when(gameState.getAlivePlayerIds()).thenReturn(Set.of(offline, noRole));
        when(gameState.getRole(offline)).thenReturn(Role.INNOCENT);
        when(gameState.getRole(noRole)).thenReturn(null);

        screen.show(gameState, Map.of(offline, offlineP, noRole, noRoleP)::get);

        verify(messageUtils, never()).sendTitle(any(Player.class), anyString(), anyString(), anyInt(), anyInt(), anyInt());
    }
}
