package com.ohacd.matchbox.api;

import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.session.GameSession;
import com.ohacd.matchbox.game.utils.GamePhase;

import java.util.Optional;

import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Utility class for managing game phases with simplified operations.
 * 
 * <p>This class provides a clean interface for phase control operations,
 * abstracting away the complexity of direct phase manipulation.</p>
 *
 * <p>Reading or changing the game's phase requires the primary server thread.
 * These operations throw {@link IllegalStateException} off-thread.</p>
 * 
 * <p>Example usage:</p>
 * <pre>{@code
 * PhaseController controller = new PhaseController(session);
 * 
 * // Skip to next phase
 * boolean success = controller.skipToNextPhase();
 * 
 * // Force specific phase
 * success = controller.forcePhase(GamePhase.DISCUSSION);
 * 
 * // Check if phase transition is valid
 * boolean canTransition = controller.canTransitionTo(GamePhase.VOTING);
 * }</pre>
 * 
 * @since 0.9.5
 * @author Matchbox Team
 */
public final class PhaseController {
    
    private final GameSession session;
    private final String sessionName;
    
    /**
     * Creates a new phase controller for the specified session.
     * 
     * @param session the game session to control
     * @throws IllegalArgumentException if session is null
     */
    public PhaseController(@NotNull GameSession session) {
        if (session == null) {
            throw new IllegalArgumentException("Game session cannot be null");
        }
        this.session = session;
        this.sessionName = session.getName();
    }
    
    /**
     * Gets the current game phase.
     * 
     * @return the current phase, or null if not available
     */
    @Nullable
    public GamePhase getCurrentPhase() {
        MatchboxAPI.requirePrimaryThread();
        return getGameContext()
                .map(context -> context.getPhaseManager().getCurrentPhase())
                .orElse(null);
    }
    
    /**
     * Skips to the next phase in the natural progression.
     * 
     * @return true if the phase was skipped successfully
     */
    public boolean skipToNextPhase() {
        MatchboxAPI.requirePrimaryThread();
        Matchbox plugin = Matchbox.getInstance();
        if (plugin == null) {
            logError("Plugin instance not available");
            return false;
        }
        
        GameManager gameManager = plugin.getGameManager();
        if (gameManager == null) {
            logError("Game manager not available");
            return false;
        }
        
        GamePhase currentPhase = getCurrentPhase();
        if (currentPhase == null) {
            logError("Current phase not available");
            return false;
        }
        
        try {
            switch (currentPhase) {
                case SWIPE:
                    gameManager.endSwipePhase(sessionName);
                    return true;
                case DISCUSSION:
                    gameManager.endDiscussionPhase(sessionName);
                    return true;
                case VOTING:
                    gameManager.endVotingPhase(sessionName);
                    return true;
                default:
                    logError("Cannot skip from phase: " + currentPhase);
                    return false;
            }
        } catch (Exception e) {
            logError("Failed to skip phase: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Forces the game to a specific phase by ending phases in the normal order
     * (swipe, discussion, voting, next round's swipe) until the target is reached.
     * Each step runs that phase's usual end-of-phase handling, so forcing past voting
     * resolves the votes cast so far. Forcing the current phase advances a full cycle
     * to the next round's occurrence of it.
     * 
     * @param targetPhase the phase to force ({@code SWIPE}, {@code DISCUSSION}, or {@code VOTING})
     * @return true if the game is in the target phase afterwards; false if the target is
     *         not a playable phase or the game ended before reaching it
     */
    public boolean forcePhase(@NotNull GamePhase targetPhase) {
        MatchboxAPI.requirePrimaryThread();
        if (targetPhase == null) {
            logError("Target phase cannot be null");
            return false;
        }
        
        Matchbox plugin = Matchbox.getInstance();
        if (plugin == null) {
            logError("Plugin instance not available");
            return false;
        }
        
        GameManager gameManager = plugin.getGameManager();
        if (gameManager == null) {
            logError("Game manager not available");
            return false;
        }
        
        GamePhase currentPhase = getCurrentPhase();
        if (currentPhase == null) {
            logError("Current phase not available");
            return false;
        }
        
        if (targetPhase != GamePhase.SWIPE && targetPhase != GamePhase.DISCUSSION && targetPhase != GamePhase.VOTING) {
            logError("Cannot force phase: " + targetPhase);
            return false;
        }

        try {
            // A full cycle is at most three transitions; each one runs the normal phase flow.
            for (int step = 0; step < 3; step++) {
                if (!endCurrentPhase(gameManager, currentPhase)) {
                    return false;
                }
                currentPhase = getCurrentPhase();
                if (currentPhase == targetPhase) {
                    return true;
                }
                if (currentPhase == null || currentPhase == GamePhase.ENDED) {
                    return false;
                }
            }
            return false;
        } catch (Exception e) {
            logError("Failed to force phase to " + targetPhase + ": " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Checks if transitioning to a specific phase is valid.
     * 
     * @param targetPhase the phase to check
     * @return true if the transition is valid
     */
    public boolean canTransitionTo(@NotNull GamePhase targetPhase) {
        MatchboxAPI.requirePrimaryThread();
        if (targetPhase == null) {
            return false;
        }
        
        GamePhase currentPhase = getCurrentPhase();
        if (currentPhase == null) {
            return targetPhase == GamePhase.SWIPE; // Only SWIPE is valid from null
        }
        
        // Define valid transitions
        switch (currentPhase) {
            case SWIPE:
                return targetPhase == GamePhase.DISCUSSION;
            case DISCUSSION:
                return targetPhase == GamePhase.VOTING;
            case VOTING:
                return targetPhase == GamePhase.SWIPE; // Next round
            default:
                return false;
        }
    }
    
    /**
     * Gets a description of the current phase state.
     * 
     * @return human-readable phase description
     */
    @NotNull
    public String getPhaseDescription() {
        GamePhase currentPhase = getCurrentPhase();
        if (currentPhase == null) {
            return "No active game phase";
        }
        
        switch (currentPhase) {
            case SWIPE:
                return "Swipe phase - Players can attack each other";
            case DISCUSSION:
                return "Discussion phase - Players can discuss and use abilities";
            case VOTING:
                return "Voting phase - Players vote to eliminate suspects";
            default:
                return "Unknown phase: " + currentPhase;
        }
    }
    
    /**
     * Gets the estimated time remaining in the current phase.
     * 
     * @return estimated seconds remaining, or -1 if not available
     */
    public long getTimeRemaining() {
        // This would require access to phase timers
        // For now, return -1 to indicate not available
        return -1;
    }
    
    /**
     * Ends the current phase.
     */
    private boolean endCurrentPhase(@NotNull GameManager gameManager, @NotNull GamePhase currentPhase) {
        try {
            switch (currentPhase) {
                case SWIPE:
                    gameManager.endSwipePhase(sessionName);
                    return true;
                case DISCUSSION:
                    gameManager.endDiscussionPhase(sessionName);
                    return true;
                case VOTING:
                    gameManager.endVotingPhase(sessionName);
                    return true;
                default:
                    logError("Cannot end phase: " + currentPhase);
                    return false;
            }
        } catch (Exception e) {
            logError("Failed to end current phase " + currentPhase + ": " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Gets the game context for this session.
     */
    private Optional<SessionGameContext> getGameContext() {
        Matchbox plugin = Matchbox.getInstance();
        if (plugin == null) {
            return java.util.Optional.empty();
        }
        
        GameManager gameManager = plugin.getGameManager();
        if (gameManager == null) {
            return java.util.Optional.empty();
        }
        
        return java.util.Optional.ofNullable(gameManager.getContext(sessionName));
    }
    
    /**
     * Logs an error message.
     */
    private void logError(@NotNull String message) {
        JavaPlugin plugin = Matchbox.getInstance();
        if (plugin != null) {
            plugin.getLogger().warning("PhaseController [" + sessionName + "]: " + message);
        }
    }
    
    @Override
    public String toString() {
        // toString may be called from loggers on any thread, so avoid the primary-thread guard.
        String phase = MatchboxAPI.isPrimaryThread() ? String.valueOf(getCurrentPhase()) : "unknown";
        return "PhaseController{sessionName='" + sessionName + "', currentPhase=" + phase + "}";
    }
}
