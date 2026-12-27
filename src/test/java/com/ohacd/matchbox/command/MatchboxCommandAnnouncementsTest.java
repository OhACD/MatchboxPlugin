package com.ohacd.matchbox.command;

import com.mojang.brigadier.CommandDispatcher;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.phase.DiscussionPhaseHandler;
import com.ohacd.matchbox.game.phase.VotingPhaseHandler;
import com.ohacd.matchbox.game.session.GameSession;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.Managers.InventoryManager;
import com.ohacd.matchbox.game.utils.MessageUtils;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchboxCommandAnnouncementsTest {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack source = mock(CommandSourceStack.class);
    private SessionManager sessions;
    private GameManager games;
    private Player admin;

    @BeforeEach
    void setUp() {
        try (var inventories = mockConstruction(InventoryManager.class)) {
            TestPluginFactory.setUpMockPlugin();
        }
        var plugin = TestPluginFactory.getMockPlugin();
        when(plugin.getServer()).thenReturn(Bukkit.getServer());
        sessions = plugin.getSessionManager();
        games = plugin.getGameManager();
        admin = onlinePlayer("Admin");
        when(admin.hasPermission("matchbox.admin")).thenReturn(true);
        when(source.getSender()).thenReturn(admin);
        dispatcher.getRoot().addChild(new MatchboxCommand(plugin, sessions, games, null).createCommand());
    }

    @AfterEach
    void tearDown() {
        TestPluginFactory.tearDownMockPlugin();
    }

    @Test
    void announcesWaitingRoomAndSuccessfulGameStart() throws Exception {
        dispatcher.execute("matchbox start Arena", source);
        dispatcher.execute("matchbox begin Arena", source);

        verify(Bukkit.getServer(), times(2)).broadcast(any(Component.class));

        GameSession session = sessions.getSession("Arena");
        session.addPlayer(onlinePlayer("Contestant"));
        session.addSpawnLocation(spawn());
        dispatcher.execute("matchbox begin Arena", source);
        dispatcher.execute("matchbox begin Arena", source);

        var announcements = ArgumentCaptor.forClass(Component.class);
        verify(Bukkit.getServer(), times(3)).broadcast(announcements.capture());
        assertThat(announcements.getAllValues())
                .extracting(PlainTextComponentSerializer.plainText()::serialize)
                .containsExactly(
                        "[Matchbox] Admin created a new game session: Arena",
                        "Join with: /matchbox join Arena",
                        "[Matchbox] Started session Arena with 2 players");
    }

    @Test
    void phaseAnnouncementsReachOnlyThePlayingSession() throws Exception {
        Player otherContestant = onlinePlayer("OtherContestant");
        GameSession other = sessions.createSession("Other");
        other.addPlayer(otherContestant);
        other.setActive(true);
        games.startRound(List.of(otherContestant), List.of(spawn()), null, other.getName());
        Player lobbyPlayer = onlinePlayer("LobbyPlayer");
        clearInvocations(otherContestant);

        dispatcher.execute("matchbox start Arena", source);
        Player contestant = onlinePlayer("Contestant");
        GameSession arena = sessions.getSession("Arena");
        arena.addPlayer(contestant);
        arena.addSpawnLocation(spawn());
        dispatcher.execute("matchbox begin Arena", source);

        var plugin = TestPluginFactory.getMockPlugin();
        var messages = new MessageUtils(plugin);
        var aliveIds = games.getContext("Arena").getGameState().getAlivePlayerIds();
        new DiscussionPhaseHandler(plugin, messages, games.getConfigManager())
                .startDiscussionPhase("Arena", 30, aliveIds, () -> {});
        new VotingPhaseHandler(plugin, messages).startVotingPhase("Arena", 15, aliveIds, () -> {});

        for (Player participant : List.of(admin, contestant)) {
            verify(participant).sendMessage("§6Swipe phase started! You have " + games.getConfigManager().getSwipeDuration() + " seconds to swipe.");
            verify(participant).sendMessage("§aDiscussion phase started! You have 30 seconds to discuss.");
            verify(participant).sendMessage("§c§lVOTING PHASE! Vote for who you think is the Spark!");
        }
        verify(otherContestant, never()).sendMessage(anyString());
        verify(lobbyPlayer, never()).sendMessage(anyString());
        verify(plugin.getServer(), never()).sendPlainMessage(anyString());
    }

    private static Player onlinePlayer(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        MockBukkitFactory.registerMockPlayer(player);
        return player;
    }

    private static Location spawn() {
        var world = MockBukkitFactory.createMockWorld();
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return new Location(world, 10, 64, 20);
    }
}
