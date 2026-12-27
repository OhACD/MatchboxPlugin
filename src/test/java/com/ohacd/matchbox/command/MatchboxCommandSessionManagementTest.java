package com.ohacd.matchbox.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.config.ConfigManager;
import com.ohacd.matchbox.game.phase.PhaseManager;
import com.ohacd.matchbox.game.session.GameSession;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.state.GameState;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Session management branches of {@code /matchbox} (start, begin, debugstart, join, leave,
 * stop, remove, list, setdiscussion, debug, cleanup) exercised through the real Brigadier tree.
 * The game engine is mocked so these tests pin the command contract, not game internals.
 */
class MatchboxCommandSessionManagementTest {
    private static final String PLAYERS_ONLY = "§cThis command can only be used by players.";

    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private SessionManager sessions;
    private GameManager games;
    private ConfigManager config;
    private Player admin;
    private Player user;
    private ConsoleCommandSender console;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        MockBukkitFactory.initializePlayerRegistry();
        sessions = new SessionManager();
        games = mock(GameManager.class);
        config = mock(ConfigManager.class);
        when(games.getConfigManager()).thenReturn(config);
        when(games.canPlayerJoinSession(any(), anyString())).thenReturn(true);
        when(config.getMinPlayers()).thenReturn(2);
        when(config.getMaxPlayers()).thenReturn(7);
        when(config.getMinSpawnLocations()).thenReturn(1);
        when(config.loadSpawnLocations(any())).thenReturn(List.of());
        when(config.loadSeatLocations(any())).thenReturn(Map.of());

        admin = player("Admin");
        when(admin.hasPermission("matchbox.admin")).thenReturn(true);
        user = player("User");
        console = mock(ConsoleCommandSender.class);
        when(console.hasPermission("matchbox.admin")).thenReturn(true);
        when(console.getName()).thenReturn("CONSOLE");

        dispatcher.getRoot().addChild(new MatchboxCommand(mock(Matchbox.class), sessions, games, null).createCommand());
    }

    @AfterEach
    void tearDown() {
        MockBukkitFactory.tearDownBukkitMocks();
    }

    // ------------------------------------------------------------------ tree, permissions, senders

    @Test
    void bareCommandShowsHelpToAnySender() throws CommandSyntaxException {
        run(user, "matchbox");
        run(console, "matchbox");

        verify(user).sendMessage("§6=== Matchbox Commands ===");
        verify(console).sendMessage("§6=== Matchbox Commands ===");
    }

    @ParameterizedTest
    @ValueSource(strings = {"matchbox start Arena", "matchbox begin Arena", "matchbox debugstart Arena",
            "matchbox stop Arena", "matchbox remove Arena", "matchbox setdiscussion Arena",
            "matchbox cleanup", "matchbox debug", "matchbox setup info"})
    void adminBranchesAreUnavailableWithoutPermission(String input) {
        sessions.createSession("Arena");

        assertThatThrownBy(() -> run(user, input)).isInstanceOf(CommandSyntaxException.class);
        assertThat(sessions.getSession("Arena")).isNotNull();
        verify(games, never()).restoreAllNameTags();
    }

    @ParameterizedTest
    @ValueSource(strings = {"start", "begin", "debugstart", "stop", "remove", "setdiscussion", "join", "leave"})
    void consoleIsToldSessionCommandsArePlayerOnly(String subcommand) throws CommandSyntaxException {
        GameSession arena = sessions.createSession("Arena");
        arena.addPlayer(user);

        run(console, "matchbox " + subcommand + " Arena");

        verify(console).sendMessage(PLAYERS_ONLY);
        assertThat(sessions.getSession("Arena")).isSameAs(arena);
        assertThat(arena.getPlayerIds()).containsExactly(user.getUniqueId());
        assertThat(arena.isActive()).isFalse();
        verify(games, never()).startRound(anyList(), anyList(), any(), anyString());
    }

    @ParameterizedTest
    @CsvSource({
            "start, §cUsage: /matchbox start <name>",
            "begin, §cUsage: /matchbox begin <name>",
            "debugstart, §cUsage: /matchbox debugstart <name>",
            "stop, §cUsage: /matchbox stop <name>",
            "remove, §cUsage: /matchbox remove <name>",
            "setdiscussion, §cUsage: /matchbox setdiscussion <name>",
            "join, §cUsage: /matchbox join <name>",
            "leave, §cUsage: /matchbox leave <session-name>"})
    void sessionCommandsWithoutANamePrintUsage(String subcommand, String usage) throws CommandSyntaxException {
        run(admin, "matchbox " + subcommand);

        verify(admin).sendMessage(usage);
        assertThat(sessions.getAllSessionNames()).isEmpty();
    }

    @Test
    void sessionArgumentSuggestsExistingSessionsByPrefix() {
        sessions.createSession("Arena");
        sessions.createSession("Archive");
        sessions.createSession("Lobby");

        assertThat(suggest(user, "matchbox join Ar")).containsExactlyInAnyOrder("Arena", "Archive");
        assertThat(suggest(admin, "matchbox stop lo")).containsExactly("Lobby");
    }

    // ------------------------------------------------------------------ start

    @Test
    void startCreatesAWaitingSessionWithTheCreatorAndAnnouncesIt() throws CommandSyntaxException {
        run(admin, "matchbox start Arena");

        GameSession arena = sessions.getSession("Arena");
        assertThat(arena).isNotNull();
        assertThat(arena.isActive()).isFalse();
        assertThat(arena.getPlayerIds()).containsExactly(admin.getUniqueId());
        verify(admin).sendMessage("§aSession 'Arena' created! Use /matchbox join Arena to join.");
        verify(Bukkit.getServer(), times(2)).broadcast(any(Component.class));
    }

    @Test
    void startRejectsADuplicateNameIgnoringCase() throws CommandSyntaxException {
        GameSession existing = sessions.createSession("Arena");

        run(admin, "matchbox start arena");

        verify(admin).sendMessage("§cA session with that name already exists!");
        assertThat(sessions.getSession("Arena")).isSameAs(existing);
        assertThat(existing.getPlayerIds()).isEmpty();
        verify(Bukkit.getServer(), never()).broadcast(any(Component.class));
    }

    @Test
    void spectatorsMustLeaveBeforeCreatingOrJoiningSessions() throws CommandSyntaxException {
        GameSession waiting = sessions.createSession("Waiting");
        when(games.isSpectating(admin)).thenReturn(true);

        run(admin, "matchbox start Arena");
        run(admin, "matchbox join Waiting");

        verify(admin).sendMessage("§cUse /mb leave before creating a session.");
        verify(admin).sendMessage("§cUse /mb leave before joining a session.");
        assertThat(sessions.getSession("Arena")).isNull();
        assertThat(waiting.getPlayerIds()).isEmpty();
    }

    // ------------------------------------------------------------------ begin / debugstart

    @Test
    void beginRejectsUnknownAlreadyActiveAndEmptySessions() throws CommandSyntaxException {
        GameSession active = sessions.createSession("Active");
        active.addPlayer(admin);
        active.setActive(true);
        sessions.createSession("Empty");

        run(admin, "matchbox begin Missing");
        run(admin, "matchbox begin Active");
        run(admin, "matchbox begin Empty");

        verify(admin).sendMessage("§cSession 'Missing' does not exist!");
        verify(admin).sendMessage("§cThis session is already active!");
        verify(admin).sendMessage("§cNo players in this session to start a game.");
        assertThat(sessions.getSession("Empty").isActive()).isFalse();
        verify(games, never()).startRound(anyList(), anyList(), any(), anyString());
    }

    @Test
    void beginRequiresTheConfiguredMinimumButDebugstartOverridesIt() throws CommandSyntaxException {
        Location spawn = location(world("arena"));
        GameSession solo = sessions.createSession("Solo");
        solo.addPlayer(admin);
        solo.addSpawnLocation(spawn);

        run(admin, "matchbox begin Solo");

        verify(admin).sendMessage("§cYou need at least 2 players to start a game!");
        assertThat(solo.isActive()).isFalse();
        verify(games, never()).startRound(anyList(), anyList(), any(), anyString());

        run(admin, "matchbox debugstart Solo");

        verify(admin).sendMessage("§eDebug override: starting with 1 player(s). Normal minimum is 2.");
        assertThat(solo.isActive()).isTrue();
        verify(games).startRound(List.of(admin), List.of(spawn), null, "Solo");
        verify(admin).sendMessage("§aGame started! Good luck!");
    }

    @Test
    void beginRejectsSessionsAboveTheConfiguredMaximum() throws CommandSyntaxException {
        when(config.getMaxPlayers()).thenReturn(2);
        GameSession crowded = sessions.createSession("Crowded");
        crowded.addPlayer(admin);
        crowded.addPlayer(user);
        crowded.addPlayer(player("Third"));
        crowded.addSpawnLocation(location(world("arena")));

        run(admin, "matchbox debugstart Crowded");

        verify(admin).sendMessage("§cThis session has too many players! Maximum 2 players allowed.");
        assertThat(crowded.isActive()).isFalse();
        verify(games, never()).startRound(anyList(), anyList(), any(), anyString());
    }

    @Test
    void beginRefusesToStartWithoutEnoughSpawnLocations() throws CommandSyntaxException {
        GameSession arena = sessions.createSession("Arena");
        arena.addPlayer(admin);
        arena.addPlayer(user);

        run(admin, "matchbox begin Arena");

        verify(admin).sendMessage("§cNot enough spawn locations! You need at least 1 spawn location(s).");
        assertThat(arena.isActive()).isFalse();
        verify(games, never()).startRound(anyList(), anyList(), any(), anyString());
    }

    @Test
    void beginLoadsValidSpawnsAndSeatsFromTheDiscussionWorldMapConfig() throws CommandSyntaxException {
        World mapWorld = world("map");
        Location discussion = location(mapWorld);
        Location validSpawn = location(mapWorld);
        Location validSeat = location(mapWorld);
        when(config.loadSpawnLocations(mapWorld)).thenReturn(List.of(validSpawn, new Location(null, 0, 0, 0)));
        Map<Integer, Location> seats = new LinkedHashMap<>();
        seats.put(1, validSeat);
        seats.put(2, new Location(null, 0, 0, 0));
        when(config.loadSeatLocations(mapWorld)).thenReturn(seats);
        when(config.hasWorldMapConfig(mapWorld)).thenReturn(true);
        GameSession arena = sessions.createSession("Arena");
        arena.addPlayer(admin);
        arena.addPlayer(user);
        arena.setDiscussionLocation(discussion);

        run(admin, "matchbox begin Arena");

        verify(admin).sendMessage("§eWarning: 1 invalid spawn location(s) in config were skipped.");
        verify(admin).sendMessage("§eWarning: 1 invalid seat location(s) in config were skipped.");
        verify(admin).sendMessage("§7Starting game using map config from world 'map'.");
        assertThat(arena.getSpawnLocations()).containsExactly(validSpawn);
        assertThat(arena.getSeatLocation(1)).isEqualTo(validSeat);
        assertThat(arena.hasSeatLocation(2)).isFalse();
        assertThat(arena.isActive()).isTrue();
        verify(games).startRound(eq(arena.getPlayers()), eq(List.of(validSpawn)), eq(discussion), eq("Arena"));
        verify(user).sendMessage("§aGame started! Good luck!");
    }

    @Test
    void beginFallsBackToGlobalDefaultsWhenThePlayersWorldHasNoMapConfig() throws CommandSyntaxException {
        Location globalSpawn = location(world("global"));
        when(config.loadSpawnLocations(any())).thenReturn(List.of(globalSpawn));
        GameSession arena = sessions.createSession("Arena");
        arena.addPlayer(admin);
        arena.addPlayer(user);

        run(admin, "matchbox begin Arena");

        verify(admin).sendMessage("§7Starting game using global config defaults (no map config found).");
        verify(admin).sendMessage("§7  Using 1 spawn location(s) from config.");
        verify(games).startRound(anyList(), eq(List.of(globalSpawn)), eq(null), eq("Arena"));
    }

    // ------------------------------------------------------------------ join

    @Test
    void joinAddsThePlayerAndNotifiesExistingMembers() throws CommandSyntaxException {
        GameSession arena = sessions.createSession("Arena");
        arena.addPlayer(admin);

        run(user, "matchbox join arena");

        assertThat(arena.getPlayerIds()).containsExactlyInAnyOrder(admin.getUniqueId(), user.getUniqueId());
        verify(user).sendMessage("§aYou joined session 'arena'!");
        verify(admin).sendMessage("§eUser joined the session. (2 players)");
        verify(user, never()).sendMessage(startsWith("§eUser joined"));
    }

    @Test
    void joinRejectsMissingActiveAndRepeatedJoins() throws CommandSyntaxException {
        GameSession running = sessions.createSession("Running");
        running.setActive(true);
        GameSession waiting = sessions.createSession("Waiting");
        waiting.addPlayer(user);

        run(user, "matchbox join Missing");
        run(user, "matchbox join Running");
        run(user, "matchbox join Waiting");

        verify(user).sendMessage("§cSession 'Missing' does not exist!");
        verify(user).sendMessage("§cThis session is currently active. You cannot join right now.");
        verify(user).sendMessage("§cYou are already in this session!");
        assertThat(running.getPlayerIds()).isEmpty();
        assertThat(waiting.getPlayerCount()).isEqualTo(1);
    }

    @Test
    void joinRejectsPlayersStillInAnotherRunningGame() throws CommandSyntaxException {
        GameSession waiting = sessions.createSession("Waiting");
        SessionGameContext other = context("Other", true);
        when(games.canPlayerJoinSession(user.getUniqueId(), "Waiting")).thenReturn(false);
        when(games.getContextForPlayer(user.getUniqueId())).thenReturn(other);

        run(user, "matchbox join Waiting");

        verify(user).sendMessage("§cYou are already in an active game in session 'Other'!");
        assertThat(waiting.getPlayerIds()).isEmpty();
    }

    // ------------------------------------------------------------------ leave

    @Test
    void leaveStopsSpectatingWithoutTouchingSessions() throws CommandSyntaxException {
        GameSession waiting = sessions.createSession("Waiting");
        waiting.addPlayer(admin);
        when(games.isSpectating(user)).thenReturn(true);

        run(user, "matchbox leave");

        verify(games).stopSpectating(user);
        verify(games, never()).removePlayerFromGame(any());
        assertThat(waiting.getPlayerCount()).isEqualTo(1);
    }

    @Test
    void leaveRemovesAPlayingParticipantFromTheirGameAndReportsFailures() throws CommandSyntaxException {
        SessionGameContext running = context("Running", true);
        when(games.getContextForPlayer(user.getUniqueId())).thenReturn(running);
        when(games.removePlayerFromGame(user)).thenReturn(true, false);

        run(user, "matchbox leave");
        verify(user, never()).sendMessage(anyString());

        run(user, "matchbox leave Running");
        verify(games, times(2)).removePlayerFromGame(user);
        verify(user).sendMessage("§cFailed to remove you from the game. Please contact an admin.");
    }

    @Test
    void leaveRejectsUnknownForeignAndActiveSessions() throws CommandSyntaxException {
        sessions.createSession("Foreign").addPlayer(admin);
        GameSession active = sessions.createSession("Active");
        active.addPlayer(user);
        active.setActive(true);

        run(user, "matchbox leave Missing");
        run(user, "matchbox leave Foreign");
        run(user, "matchbox leave Active");

        verify(user).sendMessage("§cSession 'Missing' does not exist!");
        verify(user).sendMessage("§cYou are not in this session!");
        verify(user).sendMessage("§cThis session is currently active. You cannot leave during a game.");
        assertThat(active.hasPlayer(user)).isTrue();
    }

    @Test
    void leavingAWaitingSessionNotifiesOthersAndRemovesItOnceEmpty() throws CommandSyntaxException {
        GameSession waiting = sessions.createSession("Waiting");
        waiting.addPlayer(admin);
        waiting.addPlayer(user);

        run(user, "matchbox leave Waiting");

        assertThat(waiting.getPlayerIds()).containsExactly(admin.getUniqueId());
        verify(admin).sendMessage("§eUser left the session. (1 players)");
        assertThat(sessions.getSession("Waiting")).isNotNull();

        run(admin, "matchbox leave Waiting");

        assertThat(sessions.getSession("Waiting")).isNull();
        verify(admin).sendMessage("§7Session 'Waiting' was removed (no players left).");
    }

    // ------------------------------------------------------------------ stop / remove

    @Test
    void stopEndsAnActiveGameRemovesTheSessionAndNotifiesOtherMembers() throws CommandSyntaxException {
        GameSession arena = sessions.createSession("Arena");
        arena.addPlayer(admin);
        arena.addPlayer(user);
        arena.setActive(true);

        run(admin, "matchbox stop arena");

        verify(games).endGame("Arena");
        assertThat(sessions.getSession("Arena")).isNull();
        verify(user).sendMessage("§cSession 'arena' has been stopped by Admin.");
        verify(admin, never()).sendMessage("§cSession 'arena' has been stopped by Admin.");
        verify(admin).sendMessage("§aSession 'arena' has been stopped and removed.");
    }

    @Test
    void stopRemovesAWaitingSessionWithoutEndingAGame() throws CommandSyntaxException {
        sessions.createSession("Waiting").addPlayer(user);

        run(admin, "matchbox stop Waiting");
        run(admin, "matchbox stop Waiting");

        verify(games, never()).endGame(anyString());
        assertThat(sessions.getSession("Waiting")).isNull();
        verify(admin).sendMessage("§cSession 'Waiting' doesn't exist.");
    }

    @Test
    void removeDeletesExistingSessionsAndReportsUnknownOnes() throws CommandSyntaxException {
        sessions.createSession("Arena");

        run(admin, "matchbox remove Arena");
        run(admin, "matchbox remove Arena");

        assertThat(sessions.getSession("Arena")).isNull();
        verify(admin).sendMessage("§cSession removed.");
        verify(admin).sendMessage("§cSession doesn't exist.");
    }

    // ------------------------------------------------------------------ list / setdiscussion

    @Test
    void listReportsNoSessionsToConsole() throws CommandSyntaxException {
        run(console, "matchbox list");

        verify(console).sendMessage("§eNo active sessions.");
    }

    @Test
    void listShowsWaitingAndActiveSessionsAndPrunesEmptyOnes() throws CommandSyntaxException {
        sessions.createSession("Ghost");
        sessions.createSession("Waiting").addPlayer(admin);
        GameSession running = sessions.createSession("Running");
        running.addPlayer(user);
        running.setActive(true);

        run(user, "matchbox list");

        verify(user).sendMessage("§aActive sessions:");
        verify(user).sendMessage("§7- §eWaiting §7(1 players) §7[Waiting]");
        verify(user).sendMessage("§7- §eRunning §7(1 players) §c[ACTIVE]");
        verify(user, never()).sendMessage(startsWith("§7- §eGhost"));
        assertThat(sessions.getSession("Ghost")).isNull();
    }

    @Test
    void setDiscussionStoresTheAdminsCurrentLocationOnTheSession() throws CommandSyntaxException {
        GameSession arena = sessions.createSession("Arena");
        Location here = location(world("hall"));
        when(admin.getLocation()).thenReturn(here);

        run(admin, "matchbox setdiscussion Arena");
        run(admin, "matchbox setdiscussion Missing");

        assertThat(arena.getDiscussionLocation()).isEqualTo(here);
        verify(admin).sendMessage("§aDiscussion location set for session 'Arena'!");
        verify(admin).sendMessage("§cSession 'Missing' does not exist!");
    }

    // ------------------------------------------------------------------ debug / cleanup

    @Test
    void debugReportsRunningContextsAndAllSessions() throws CommandSyntaxException {
        SessionGameContext live = context("Live", true);
        when(live.getGameState().getDebugInfo()).thenReturn("STATE");
        when(live.getGameState().validateState()).thenReturn(false);
        when(live.getPhaseManager().getDebugInfo()).thenReturn("PHASE");
        when(games.getActiveSessionNames()).thenReturn(Set.of("Live"));
        when(games.getContext("Live")).thenReturn(live);
        GameSession waiting = sessions.createSession("Waiting");
        waiting.addPlayer(user);

        run(console, "matchbox debug");

        verify(console).sendMessage("§eActive Game Sessions: 1");
        verify(console).sendMessage("    §7Game State: STATE");
        verify(console).sendMessage("    §7State Valid: §cNo");
        verify(console).sendMessage("    §7Phase Info: PHASE");
        verify(console).sendMessage("§eAll Sessions: 1");
        verify(console).sendMessage("  §7- Waiting (Active: false, Players: 1)");
    }

    @Test
    void cleanupRestoresAllNameTags() throws CommandSyntaxException {
        run(console, "matchbox cleanup");

        verify(games).restoreAllNameTags();
        verify(console).sendMessage("§aCleanup complete! All nametags restored.");
    }

    // ------------------------------------------------------------------ helpers

    private void run(CommandSender sender, String input) throws CommandSyntaxException {
        dispatcher.execute(input, sourceOf(sender));
    }

    private List<String> suggest(CommandSender sender, String input) {
        return dispatcher.getCompletionSuggestions(dispatcher.parse(input, sourceOf(sender))).join()
                .getList().stream().map(Suggestion::getText).toList();
    }

    private static CommandSourceStack sourceOf(CommandSender sender) {
        CommandSourceStack source = mock(CommandSourceStack.class);
        when(source.getSender()).thenReturn(sender);
        return source;
    }

    private static SessionGameContext context(String name, boolean active) {
        SessionGameContext context = mock(SessionGameContext.class);
        GameState state = mock(GameState.class);
        PhaseManager phases = mock(PhaseManager.class);
        when(context.getSessionName()).thenReturn(name);
        when(context.getGameState()).thenReturn(state);
        when(context.getPhaseManager()).thenReturn(phases);
        when(state.isGameActive()).thenReturn(active);
        return context;
    }

    private static Player player(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        MockBukkitFactory.registerMockPlayer(player);
        return player;
    }

    private static World world(String name) {
        World world = MockBukkitFactory.createMockWorld();
        when(world.getName()).thenReturn(name);
        // Location keeps only a weak reference to its world; keep the mock reachable.
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return world;
    }

    private static Location location(World world) {
        return new Location(world, 1, 64, 1);
    }
}
