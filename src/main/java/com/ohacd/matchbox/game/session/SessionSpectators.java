package com.ohacd.matchbox.game.session;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/** Tracks non-participating spectators on the server thread. */
public final class SessionSpectators implements Listener {
    private record ReturnState(String sessionName, Location location, GameMode gameMode) {}

    private final Map<UUID, ReturnState> spectators = new HashMap<>();
    private final Logger logger;

    public SessionSpectators(Logger logger) {
        this.logger = logger;
    }

    public boolean contains(UUID playerId) {
        return spectators.containsKey(playerId);
    }

    public boolean enter(Player player, String sessionName, Location arena) {
        UUID playerId = player.getUniqueId();
        ReturnState original = new ReturnState(sessionName, player.getLocation(), player.getGameMode());
        spectators.put(playerId, original);
        player.setGameMode(GameMode.SPECTATOR);
        if (player.getGameMode() != GameMode.SPECTATOR) {
            spectators.remove(playerId);
            player.sendMessage("§cCould not enter spectator mode.");
            return false;
        }
        if (!player.teleport(arena)) {
            player.sendMessage("§cCould not teleport you to session '" + sessionName + "'.");
            restore(player, original, false);
            return false;
        }
        player.sendMessage("§aYou are now spectating '" + sessionName + "'. Use /mb leave to return.");
        return true;
    }

    /** Returns true if the player has no spectator state left to restore. */
    public boolean leave(Player player) {
        ReturnState original = spectators.get(player.getUniqueId());
        if (original == null) {
            return true;
        }
        if (!restore(player, original, true)) {
            return false;
        }
        player.sendMessage("§aYou stopped spectating '" + original.sessionName() + "'.");
        return true;
    }

    public void endSession(String sessionName) {
        for (UUID playerId : List.copyOf(spectators.keySet())) {
            ReturnState original = spectators.get(playerId);
            if (original != null && original.sessionName().equals(sessionName)) {
                Player player = Bukkit.getPlayer(playerId);
                if (player != null) {
                    leave(player);
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        leave(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // Retry if another plugin blocked the return teleport or mode change on quit.
        leave(event.getPlayer());
    }

    private boolean restore(Player player, ReturnState original, boolean returnToLocation) {
        if (player.getGameMode() == GameMode.SPECTATOR && player.getSpectatorTarget() != null) {
            player.setSpectatorTarget(null);
        }
        if (returnToLocation && (!original.location().isWorldLoaded() || !player.teleport(original.location()))) {
            return restoreFailed(player, "return teleport failed");
        }
        player.setGameMode(original.gameMode());
        if (player.getGameMode() != original.gameMode()) {
            return restoreFailed(player, "game mode change failed");
        }
        spectators.remove(player.getUniqueId());
        return true;
    }

    private boolean restoreFailed(Player player, String reason) {
        logger.warning("Could not restore spectator " + player.getName() + ": " + reason);
        player.sendMessage("§cCould not return you to your previous location and game mode. Try /mb leave again or contact an admin.");
        return false;
    }
}
