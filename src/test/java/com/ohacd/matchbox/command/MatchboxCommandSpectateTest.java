package com.ohacd.matchbox.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.ohacd.matchbox.api.ChatProcessor.ChatProcessingResult;
import com.ohacd.matchbox.game.GameManager;
import com.ohacd.matchbox.game.chat.ChatListener;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.MockedConstruction;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchboxCommandSpectateTest {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final CommandSourceStack source = mock(CommandSourceStack.class);
    private Location home;
    private Location arena;
    private final Player watcher = player("Watcher");
    private final Player contestant = player("Contestant");
    private final AtomicReference<GameMode> mode = new AtomicReference<>(GameMode.CREATIVE);
    private GameManager games;
    private SessionManager sessions;
    private Plugin plugin;
    private MockedConstruction<ItemStack> items;

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
        items = mockConstruction(ItemStack.class);
        var plugin = TestPluginFactory.getMockPlugin();
        this.plugin = plugin;
        MockBukkitFactory.registerMockPlayer(watcher);
        MockBukkitFactory.registerMockPlayer(contestant);
        games = plugin.getGameManager();
        sessions = plugin.getSessionManager();
        home = locationInLoadedWorld("lobby");
        arena = locationInLoadedWorld("arena");
        when(watcher.getLocation()).thenReturn(home);
        when(watcher.getGameMode()).thenAnswer(call -> mode.get());
        doAnswer(call -> {
            mode.set(call.getArgument(0));
            return null;
        }).when(watcher).setGameMode(any());
        when(watcher.teleport(arena)).thenReturn(true);
        when(watcher.teleport(home)).thenReturn(true);
        when(Bukkit.getServer().getPlayer(watcher.getUniqueId())).thenReturn(watcher);
        startSession("Arena", contestant, arena);
        sessions.createSession("Waiting");
        when(source.getSender()).thenReturn(watcher);
        dispatcher.getRoot().addChild(new MatchboxCommand(plugin, sessions, games, null).createCommand());
    }

    @AfterEach
    void tearDown() {
        items.close();
        TestPluginFactory.tearDownMockPlugin();
    }

    @Test
    void watchesAsANonParticipantAndLeavesToOriginalLocationAndMode() throws Exception {
        assertThat(dispatcher.execute("matchbox spectate arena", source)).isEqualTo(1);

        verify(watcher).teleport(arena);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.ADVENTURE);
        verify(watcher).setAllowFlight(true);
        verify(watcher).setFlying(true);
        verify(watcher).setCollidable(false);
        verify(contestant).hidePlayer(plugin, watcher);
        verify(watcher.getInventory()).clear();
        verify(watcher.getInventory()).setItem(8, items.constructed().getLast());
        assertThat(games.getSpectators().isGhost(watcher.getUniqueId())).isTrue();
        assertThat(sessions.getSession("Arena").getPlayerIds()).containsExactly(contestant.getUniqueId());
        assertThat(games.getContext("Arena").getGameState().getAllParticipatingPlayerIds()).containsExactly(contestant.getUniqueId());
        assertThat(games.getContextForPlayer(watcher.getUniqueId())).isNull();
        dispatcher.execute("matchbox join Waiting", source);
        assertThat(sessions.getSession("Waiting").getPlayerIds()).isEmpty();

        dispatcher.execute("matchbox leave", source);

        verify(watcher).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        verify(contestant).showPlayer(plugin, watcher);
        verify(watcher.getInventory()).setContents(any());
        verify(watcher).setCollidable(true);
        assertThat(games.isSpectating(watcher)).isFalse();
        assertThat(games.getSpectators().isGhost(watcher.getUniqueId())).isFalse();
    }

    @Test
    void formerParticipantCanSpectateAfterLeavingAReusedSessionBeforeItStarts() throws Exception {
        startSession("Reused", watcher, arena);
        games.endGame("Reused");

        var replacement = sessions.createSession("Reused");
        var replacementContestant = player("ReplacementContestant");
        assertThat(replacement.addPlayer(watcher)).isTrue();
        assertThat(replacement.addPlayer(replacementContestant)).isTrue();
        assertThat(dispatcher.execute("matchbox leave Reused", source)).isEqualTo(1);
        assertThat(replacement.getPlayerIds()).containsExactly(replacementContestant.getUniqueId());
        replacement.setActive(true);
        games.startRound(List.of(replacementContestant), List.of(arena), null, replacement.getName());

        dispatcher.execute("matchbox leave", source);
        assertThat(dispatcher.execute("matchbox spectate Reused", source)).isEqualTo(1);
        verify(watcher, never()).sendMessage("§cFailed to remove you from the game. Please contact an admin.");
        assertThat(games.getContextForPlayer(watcher.getUniqueId())).isNull();
        assertThat(games.getContextForPlayer(contestant.getUniqueId())).isSameAs(games.getContext("Arena"));
    }

    @Test
    void spectatorChatIsPrefixedAndStaysInItsSession() throws Exception {
        var sameSessionWatcher = addWatcher("SameSessionWatcher", "Arena", arena);
        var otherContestant = player("OtherContestant");
        var otherArena = locationInLoadedWorld("other-arena");
        registerChatRecipient(otherContestant);
        startSession("Other", otherContestant, otherArena);
        var otherWatcher = addWatcher("OtherWatcher", "Other", otherArena);
        when(source.getSender()).thenReturn(watcher);
        assertThat(dispatcher.execute("matchbox spectate Arena", source)).isEqualTo(1);
        when(watcher.displayName()).thenReturn(Component.text("WatcherNick", NamedTextColor.GREEN));
        registerChatRecipient(contestant);

        var listener = new ChatListener(games);
        String watcherChat = "§7[Spectator] §f<§aWatcherNick§f> hello";
        var event = chatEvent(watcher);
        listener.onChat(event);

        verify(event).setCancelled(true);
        verify(watcher).sendMessage(chatLine(watcherChat));
        verify(sameSessionWatcher).sendMessage(chatLine(watcherChat));
        verify(contestant, never()).sendMessage(chatLine(watcherChat));
        verify(otherWatcher, never()).sendMessage(chatLine(watcherChat));
        verify(otherContestant, never()).sendMessage(chatLine(watcherChat));

        String gameChat = "§f<Contestant> hello";
        var context = games.getContext("Arena");
        context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
        listener.onChat(chatEvent(contestant));
        verify(watcher).sendMessage(chatLine(gameChat));
        verify(sameSessionWatcher).sendMessage(chatLine(gameChat));
        verify(otherWatcher, never()).sendMessage(chatLine(gameChat));

        context.getGameState().removeAlivePlayer(contestant.getUniqueId());
        listener.onChat(chatEvent(watcher));
        verify(contestant).sendMessage(chatLine(watcherChat));
        listener.onChat(chatEvent(contestant));
        String eliminatedChat = "§7[Spectator] §f<Contestant> hello";
        verify(sameSessionWatcher).sendMessage(chatLine(eliminatedChat));
        verify(otherWatcher, never()).sendMessage(chatLine(eliminatedChat));

        dispatcher.execute("matchbox leave", source);
        var lobbyChat = chatEvent(watcher);
        listener.onChat(lobbyChat);
        verify(lobbyChat, never()).setCancelled(true);
    }

    @Test
    void leavingDuringChatProcessingDoesNotFallBackToServerChat() throws Exception {
        assertThat(dispatcher.execute("matchbox spectate Arena", source)).isEqualTo(1);
        games.getChatPipelineManager().registerProcessor("Arena", message -> {
            games.stopSpectating(watcher);
            return ChatProcessingResult.allow(message);
        });

        var event = chatEvent(watcher);
        new ChatListener(games).onChat(event);

        assertThat(games.isSpectating(watcher)).isFalse();
        verify(event).setCancelled(true);
    }

    @Test
    void queuedChatDoesNotReachAWatcherWhoChangedSessions() throws Exception {
        var otherContestant = player("OtherContestant");
        var otherArena = locationInLoadedWorld("other-arena");
        startSession("Other", otherContestant, otherArena);
        var sender = addWatcher("Sender", "Arena", arena);
        when(source.getSender()).thenReturn(watcher);
        assertThat(dispatcher.execute("matchbox spectate Arena", source)).isEqualTo(1);
        var message = Component.text("queued spectator chat");
        games.getChatPipelineManager().registerProcessor("Arena",
            chat -> ChatProcessingResult.allow(chat.withFormattedMessage(message)));
        var event = chatEvent(sender);
        var delivery = ArgumentCaptor.forClass(Runnable.class);
        when(Bukkit.isPrimaryThread()).thenReturn(false);
        new ChatListener(games).onChat(event);
        verify(event).setCancelled(true);
        verify(Bukkit.getScheduler()).runTask(eq(plugin), delivery.capture());

        when(Bukkit.isPrimaryThread()).thenReturn(true);
        assertThat(dispatcher.execute("matchbox leave", source)).isEqualTo(1);
        when(watcher.teleport(otherArena)).thenReturn(true);
        assertThat(dispatcher.execute("matchbox spectate Other", source)).isEqualTo(1);
        delivery.getValue().run();

        verify(sender).sendMessage(message);
        verify(watcher, never()).sendMessage(message);
    }

    private Player addWatcher(String name, String sessionName, Location spawn) throws Exception {
        var player = player(name);
        registerChatRecipient(player);
        when(player.getLocation()).thenReturn(home);
        when(player.getGameMode()).thenReturn(GameMode.ADVENTURE);
        when(player.teleport(spawn)).thenReturn(true);
        when(player.teleport(home)).thenReturn(true);
        when(source.getSender()).thenReturn(player);
        assertThat(dispatcher.execute("matchbox spectate " + sessionName, source)).isEqualTo(1);
        return player;
    }

    private static void registerChatRecipient(Player player) {
        MockBukkitFactory.registerMockPlayer(player);
        when(Bukkit.getServer().getPlayer(player.getUniqueId())).thenReturn(player);
    }

    private static AsyncChatEvent chatEvent(Player sender) {
        var event = mock(AsyncChatEvent.class);
        when(event.isAsynchronous()).thenReturn(true);
        when(event.getPlayer()).thenReturn(sender);
        when(event.originalMessage()).thenReturn(Component.text("hello"));
        when(event.message()).thenReturn(Component.text("hello"));
        return event;
    }

    private static Component chatLine(String expected) {
        return argThat(new ArgumentMatcher<>() {
            @Override
            public boolean matches(Component message) {
                return message != null && expected.equals(LegacyComponentSerializer.legacySection().serialize(message));
            }

            @Override
            public String toString() {
                return expected;
            }
        });
    }

    @Test
    void suggestsOnlyRunningGamesAndRejectsWaitingSessionsMembersAndConsole() throws Exception {
        assertThat(dispatcher.getCompletionSuggestions(dispatcher.parse("matchbox spectate ", source))
                .join().getList()).extracting(Suggestion::getText).containsExactly("Arena");
        assertThat(dispatcher.execute("matchbox spectate Waiting", source)).isZero();
        verify(watcher).sendMessage("§cNo running session named 'Waiting'.");

        sessions.getSession("Waiting").addPlayer(watcher);
        dispatcher.execute("matchbox spectate Arena", source);
        verify(watcher).sendMessage("§cLeave your current game or waiting session before spectating.");
        verify(watcher, never()).teleport(any(Location.class));

        var console = mock(ConsoleCommandSender.class);
        when(source.getSender()).thenReturn(console);
        dispatcher.execute("matchbox spectate Arena", source);
        verify(console).sendMessage("§cThis command can only be used by players.");
    }

    @Test
    void disconnectAndStoppingTheWatchedGameRestoreSpectators() throws Exception {
        dispatcher.execute("matchbox spectate Arena", source);
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(watcher);
        games.getSpectators().onQuit(quit);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();

        dispatcher.execute("matchbox spectate Arena", source);
        startSession("Other", player("Other contestant"), locationInLoadedWorld("other-arena"));
        Player admin = player("Admin");
        when(admin.hasPermission("matchbox.admin")).thenReturn(true);
        when(source.getSender()).thenReturn(admin);
        dispatcher.execute("matchbox stop other", source);
        assertThat(games.getContext("Other")).isNull();
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.ADVENTURE);
        verify(watcher).teleport(home);

        dispatcher.execute("matchbox stop arena", source);
        verify(watcher, times(2)).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();
    }

    @Test
    void cancelledArenaTeleportRestoresModeWithoutStartingSpectating() throws Exception {
        when(watcher.teleport(arena)).thenReturn(false);
        dispatcher.execute("matchbox spectate Arena", source);

        verify(watcher).sendMessage("§cCould not teleport you to session 'Arena'.");
        verify(watcher, never()).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();
    }

    @Test
    void blockedReturnOnDisconnectCanBeRetriedOnJoin() throws Exception {
        when(watcher.teleport(home)).thenReturn(false, true);
        dispatcher.execute("matchbox spectate Arena", source);
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(watcher);
        games.getSpectators().onQuit(quit);
        assertThat(games.isSpectating(watcher)).isTrue();

        var join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(watcher);
        games.getSpectators().onJoin(join);

        verify(watcher, times(2)).teleport(home);
        assertThat(watcher.getGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(games.isSpectating(watcher)).isFalse();
    }

    private void startSession(String name, Player player, Location spawn) {
        var running = sessions.createSession(name);
        running.addPlayer(player);
        running.setActive(true);
        games.startRound(List.of(player), List.of(spawn), null, name);
    }

    private static Location locationInLoadedWorld(String worldName) {
        var world = MockBukkitFactory.createMockWorld();
        when(world.getName()).thenReturn(worldName);
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return new Location(world, 10, 64, 20);
    }

    private static Player player(String name) {
        return MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
    }
}
