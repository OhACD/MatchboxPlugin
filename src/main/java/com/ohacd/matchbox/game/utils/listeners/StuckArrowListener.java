package com.ohacd.matchbox.game.utils.listeners;

import com.ohacd.matchbox.game.GameSessionQuery;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ArrowBodyCountChangeEvent;

/**
 * Keeps arrows from rendering stuck in players who are in a Matchbox game,
 * so other players cannot tell who has been shot.
 */
public class StuckArrowListener implements Listener {

    private final GameSessionQuery gameManager;

    public StuckArrowListener(GameSessionQuery gameManager) {
        this.gameManager = gameManager;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArrowBodyCountChange(ArrowBodyCountChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getNewAmount() <= 0) return;
        if (gameManager.getContextForPlayer(player.getUniqueId()) == null) return;
        event.setNewAmount(0);
    }
}
