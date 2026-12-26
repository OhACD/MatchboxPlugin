package com.ohacd.matchbox.command;

import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.config.ConfigManager;
import com.ohacd.matchbox.game.nick.NickManager;
import com.ohacd.matchbox.game.session.GameSession;
import com.ohacd.matchbox.game.session.SessionManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchboxCommandSetupToolsTest {

    private CommandDispatcher<CommandSourceStack> dispatcher;
    private SessionManager sessionManager;
    private ConfigManager configManager;
    private Player player;
    private World world;

    @BeforeEach
    void setUp() {
        Matchbox plugin = mock(Matchbox.class);
        sessionManager = mock(SessionManager.class);
        GameManager gameManager = mock(GameManager.class);
        NickManager nickManager = mock(NickManager.class);

        configManager = mock(ConfigManager.class);
        when(gameManager.getConfigManager()).thenReturn(configManager);

        dispatcher = new CommandDispatcher<>();
        dispatcher.getRoot().addChild(new MatchboxCommand(plugin, sessionManager, gameManager, nickManager).createCommand());

        player = mock(Player.class);
        world = mock(World.class);

        when(player.hasPermission("matchbox.admin")).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getName()).thenReturn("MapMaker");
        when(world.getName()).thenReturn("creator-world");

        Location location = mock(Location.class);
        when(location.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(location);

        when(configManager.getWorldMapConfigPath(world)).thenReturn("worlds/creator-world/matchbox-map.yml");
        when(configManager.loadSpawnLocations(world)).thenReturn(List.of(location));
        when(configManager.getSpawnLocationsDisplay(world)).thenReturn(List.of("§7Spawn #1"));
        when(configManager.getSeatLocationsDisplay(world)).thenReturn(List.of("§7Seat 1"));
        when(configManager.getDiscussionSeatSpawns(world)).thenReturn(List.of(1, 2, 3, 4, 5, 6, 7));
        when(configManager.getWorldMapMetadata(world)).thenReturn(java.util.Map.of(
                "id", "creator_map",
                "display-name", "Creator Map",
                "creator", "MapMaker",
                "schema-version", "1",
                "plugin-version", "0.9.7-test"
        ));
    }

    private static CommandSourceStack sourceOf(CommandSender sender) {
        CommandSourceStack source = mock(CommandSourceStack.class);
        when(source.getSender()).thenReturn(sender);
        return source;
    }

    private void run(CommandSender sender, String input) throws CommandSyntaxException {
        dispatcher.execute(input, sourceOf(sender));
    }

    private List<String> suggest(CommandSender sender, String input) {
        return dispatcher.getCompletionSuggestions(dispatcher.parse(input, sourceOf(sender))).join()
                .getList().stream().map(Suggestion::getText).toList();
    }

    @ParameterizedTest
    @CsvSource({"10, 7, true", "10, 10, false", "4, 4, false", "7, 7, false"})
    void shouldEnforceConfiguredJoinCapacity(int maxPlayers, int occupied, boolean canJoin) throws CommandSyntaxException {
        GameSession session = new GameSession("arena");
        IntStream.range(0, occupied).forEach(i -> {
            Player member = mock(Player.class);
            when(member.isOnline()).thenReturn(true);
            when(member.getUniqueId()).thenReturn(UUID.randomUUID());
            session.addPlayer(member);
        });
        when(sessionManager.getSession("arena")).thenReturn(session);
        when(configManager.getMaxPlayers()).thenReturn(maxPlayers);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);

        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(player.getUniqueId())).thenReturn(player);
            run(player, "matchbox join arena");
        }

        assertThat(session.hasPlayer(player)).isEqualTo(canJoin);
        if (canJoin) {
            verify(player).sendMessage("§aYou joined session 'arena'!");
        } else {
            verify(player).sendMessage("§cThis session is full! Maximum " + maxPlayers + " players allowed.");
        }
    }

    @Test
    @DisplayName("Should route setup init to map metadata initializer")
    void shouldRouteSetupInitToMetadataInitializer() throws CommandSyntaxException {
        run(player, "matchbox setup init creator_map Creator Map");

        verify(configManager).initializeWorldMapMetadata(world, "creator_map", "Creator Map", "MapMaker");
        verify(configManager).getWorldMapConfigPath(world);
    }

    @Test
    @DisplayName("Should route setup seatspawns set to ConfigManager with parsed values")
    void shouldRouteSetupSeatSpawnsSetWithParsedValues() throws CommandSyntaxException {
        run(player, "matchbox setup seatspawns set 1, 2,3,7");

        verify(configManager).setDiscussionSeatSpawns(world, List.of(1, 2, 3, 7));
    }

    @Test
    @DisplayName("Should route setup setseat through existing setseat flow")
    void shouldRouteSetupSetSeatThroughExistingFlow() throws CommandSyntaxException {
        run(player, "matchbox setup setseat 4");

        verify(configManager).saveSeatLocation(eq(4), any(Location.class));
    }

    @Test
    @DisplayName("Should reject non-positive and non-numeric seat numbers before reaching the handler")
    void shouldRejectInvalidSeatNumbers() {
        assertThatThrownBy(() -> run(player, "matchbox setup setseat 0")).isInstanceOf(CommandSyntaxException.class);
        assertThatThrownBy(() -> run(player, "matchbox setup setseat abc")).isInstanceOf(CommandSyntaxException.class);

        verify(configManager, never()).saveSeatLocation(any(Integer.class), any(Location.class));
    }

    @Test
    @DisplayName("Should print usage when setup setseat is missing its seat number")
    void shouldPrintUsageWhenSetSeatMissingArgument() throws CommandSyntaxException {
        run(player, "matchbox setup setseat");

        verify(player).sendMessage("§cUsage: /mb setup setseat <seat-number>");
    }

    @Test
    @DisplayName("Should route setup importlegacy overwrite to ConfigManager")
    void shouldRouteSetupImportLegacyOverwrite() throws CommandSyntaxException {
        when(configManager.importLegacyGlobalConfigToWorld(world, true)).thenReturn(true);

        run(player, "matchbox setup importlegacy overwrite");

        verify(configManager).importLegacyGlobalConfigToWorld(world, true);
    }

    @Test
    @DisplayName("Should expose setup subcommands in suggestions")
    void shouldExposeSetupSubcommandsInSuggestions() {
        assertThat(suggest(player, "matchbox setup i")).contains("init", "info", "importlegacy");
    }

    @Test
    @DisplayName("Should not expose removed legacy location commands in top-level suggestions")
    void shouldNotExposeRemovedLegacyLocationCommandsInTopLevelSuggestions() {
        List<String> suggestions = suggest(player, "matchbox s");

        assertThat(suggestions).contains("setup", "start", "stop", "skip");
        assertThat(suggestions)
                .doesNotContain("setspawn", "setseat", "listspawns", "listseatspawns", "removespawn", "removeseat", "clearspawns", "clearseats");
    }

    @Test
    @DisplayName("Should reject removed legacy setspawn as an unknown command")
    void shouldRejectRemovedLegacySetspawn() {
        assertThatThrownBy(() -> run(player, "matchbox setspawn")).isInstanceOf(CommandSyntaxException.class);

        verify(configManager, never()).addSpawnLocation(any(Location.class));
    }

    @Test
    @DisplayName("Should deny setup command for non-player senders")
    void shouldDenySetupForNonPlayerSender() throws CommandSyntaxException {
        CommandSender sender = mock(CommandSender.class);
        when(sender.hasPermission("matchbox.admin")).thenReturn(true);

        run(sender, "matchbox setup info");

        verify(sender).sendMessage("§cSetup tools can only be used by players.");
    }

    @Test
    @DisplayName("Should hide admin subcommands from players without admin permission")
    void shouldHideAdminSubcommandsWithoutPermission() {
        when(player.hasPermission("matchbox.admin")).thenReturn(false);

        assertThatThrownBy(() -> run(player, "matchbox setup info")).isInstanceOf(CommandSyntaxException.class);
        // Paper only sends a player the nodes they can use, so this is what hides them client-side.
        CommandSourceStack source = sourceOf(player);
        List<String> visible = dispatcher.getRoot().getChild("matchbox").getChildren().stream()
                .filter(node -> node.canUse(source))
                .map(node -> node.getName())
                .toList();
        assertThat(visible).containsExactlyInAnyOrder("join", "spectate", "leave", "list", "nick");
        verify(configManager, never()).getWorldMapMetadata(any());
    }

    @Test
    @DisplayName("Should suggest existing session names for session arguments")
    void shouldSuggestSessionNames() {
        when(sessionManager.getAllSessionNames()).thenReturn(Set.of("Alpha", "beta", "Arena"));

        assertThat(suggest(player, "matchbox join a")).containsExactlyInAnyOrder("Alpha", "Arena");
    }

    @Test
    @DisplayName("Should route setup listspawns to world-scoped config display")
    void shouldRouteSetupListSpawnsToWorldScopedConfigDisplay() throws CommandSyntaxException {
        run(player, "matchbox setup listspawns");

        verify(configManager).getSpawnLocationsDisplay(world);
    }

    @Test
    @DisplayName("Should route setup listseats to world-scoped config display")
    void shouldRouteSetupListSeatsToWorldScopedConfigDisplay() throws CommandSyntaxException {
        run(player, "matchbox setup listseats");

        verify(configManager).getSeatLocationsDisplay(world);
        verify(configManager).getDiscussionSeatSpawns(world);
    }
}
