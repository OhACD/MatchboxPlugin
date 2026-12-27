package com.ohacd.matchbox.game.chat;

import com.ohacd.matchbox.api.ChatChannel;
import com.ohacd.matchbox.api.ChatMessage;
import com.ohacd.matchbox.game.GameSessionQuery;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.PlayerNameUtils;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Main chat event listener that integrates with the chat pipeline system.
 * Handles intercepting chat messages and routing them through the pipeline.
 */
public class ChatListener implements Listener {

    private final GameSessionQuery gameManager;

    /**
     * Creates a chat listener that integrates chat pipeline and holograms.
     *
     * @param gameManager central game manager for session lookups
     */
    public ChatListener(GameSessionQuery gameManager) {
        this.gameManager = gameManager;
    }

    static Component buildFormattedMessageWithName(Player player, Component messageBody, boolean isSpectator) {
        String displayName = PlayerNameUtils.displayName(player);
        Component playerName = LegacyComponentSerializer.legacySection().deserialize(displayName);

        Component formattedMessage = Component.text("<", NamedTextColor.WHITE)
            .append(playerName)
            .append(Component.text("> ", NamedTextColor.WHITE))
            .append(messageBody);
        return isSpectator
            ? Component.text("[Spectator] ", NamedTextColor.GRAY).append(formattedMessage)
            : formattedMessage;
    }

    @EventHandler
    /**
     * Handles asynchronous chat events and routes them through the chat pipeline.
     *
     * @param event the asynchronous chat event
     */
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }

        UUID playerId = player.getUniqueId();
        String watchedSession = gameManager.getWatchedSessionName(playerId);
        if (watchedSession == null && !event.isAsynchronous()) {
            return;
        }

        SessionGameContext context = watchedSession == null
            ? gameManager.getContextForPlayer(playerId)
            : gameManager.getContext(watchedSession);
        if (context == null) {
            if (watchedSession != null) {
                // The watched session may have ended before the spectator was restored.
                event.setCancelled(true);
            }
            return;
        }

        boolean isSpectator = watchedSession != null || !context.getGameState().isAlive(playerId);

        // Gate: alive players during SWIPE phase are silenced via signs or holograms.
        // Spectators are intentionally exempted and fall through to the pipeline so
        // they can still communicate on the SPECTATOR channel.
        if (!isSpectator && context.getPhaseManager().getCurrentPhase() == GamePhase.SWIPE) {
            event.setCancelled(true);
                if (!gameManager.isSignModeEnabled()) {
                // No sign mode: show floating hologram above the player's head.
                String msg = PlainTextComponentSerializer.plainText().serialize(event.message());
                gameManager.showChatBlockedHologram(player, msg);
            }
            // Sign mode: alive players communicate via placed signs — no fallback.
            return;
        }

        // For all other cases (alive players outside SWIPE, spectators in any phase),
        // route through the chat pipeline.
        try {
            // isSpectator already computed above; invert for the ChatMessage flag.
            boolean isAlivePlayer = !isSpectator;

            Component formattedMessageWithName = buildFormattedMessageWithName(player, event.message(), isSpectator);

            // Create chat message for pipeline processing
            ChatMessage chatMessage = new ChatMessage(
                event.originalMessage(),
                formattedMessageWithName,
                player,
                ChatChannel.GAME, // Default to game channel, pipeline will route appropriately
                context.getSessionName(),
                isAlivePlayer
            );

            // Process through pipeline
            var pipelineResult = gameManager.getChatPipelineManager()
                .processMessage(context.getSessionName(), chatMessage);

            if (watchedSession != null && (gameManager.getContext(watchedSession) != context
                || !watchedSession.equals(gameManager.getWatchedSessionName(playerId)))) {
                event.setCancelled(true);
                return;
            }

            // Handle pipeline result
            switch (pipelineResult.result()) {
                case ALLOW -> {
                    if (pipelineResult.message().channel() != ChatChannel.GLOBAL) {
                        // Send to appropriate recipients based on channel
                        SessionChatHandler handler = gameManager.getChatPipelineManager()
                            .getOrCreateSessionHandler(context);

                        // Custom channel routing - cancel event and handle manually
                        event.setCancelled(true);
                        handler.deliverMessage(pipelineResult.message());
                    }
                    // For GLOBAL channel, let the event proceed normally using the event body
                }
                case DENY, CANCEL -> {
                    // Cancel the message
                    event.setCancelled(true);
                }
            }

        } catch (Exception e) {
            event.setCancelled(true);
            gameManager.getPlugin().getLogger().log(Level.WARNING,
                "Chat pipeline error for session '" + context.getSessionName()
                    + "' sender=" + player.getName(), e);
        }
    }
}
