package com.ohacd.matchbox.game.utils;

import com.ohacd.matchbox.game.state.GameState;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.function.Function;

/**
 * Shows each player their role on a title screen at game start, directly after
 * the opening round title, and points them at their inventory for details.
 */
public final class RoleRevealScreen {

    /** Round title length (fade-in 10 + stay 40 + fade-out 10) plus a half-second gap. */
    public static final long DELAY_TICKS = 70L;

    private static final int FADE_IN = 10;
    private static final int STAY = 60;
    private static final int FADE_OUT = 10;
    private static final String SUBTITLE = "§7Check your inventory for details";

    private final MessageUtils messageUtils;

    public RoleRevealScreen(MessageUtils messageUtils) {
        this.messageUtils = messageUtils;
    }

    /**
     * Sends the role title to every alive, online player in the game. Reads live
     * state, so it is safe to run from a delayed task: nothing is shown if the
     * game has ended, and eliminated or disconnected players are skipped.
     *
     * @param gameState     the game state of the session
     * @param playerLookup  resolves a player UUID to an online player, or {@code null}
     */
    public void show(GameState gameState, Function<UUID, Player> playerLookup) {
        if (gameState == null || !gameState.isGameActive()) return;

        for (UUID playerId : gameState.getAlivePlayerIds()) {
            Role role = gameState.getRole(playerId);
            if (role == null) continue;
            Player player = playerLookup.apply(playerId);
            if (player == null || !player.isOnline()) continue;
            messageUtils.sendTitle(player, title(role), SUBTITLE, FADE_IN, STAY, FADE_OUT);
        }
    }

    static String title(Role role) {
        return switch (role) {
            case SPARK -> "§c§lYou are the SPARK";
            case MEDIC -> "§a§lYou are the MEDIC";
            case INNOCENT -> "§f§lYou are INNOCENT";
        };
    }
}
