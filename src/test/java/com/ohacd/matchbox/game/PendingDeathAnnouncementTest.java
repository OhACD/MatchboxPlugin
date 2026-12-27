package com.ohacd.matchbox.game;

import com.ohacd.matchbox.Matchbox;
import com.ohacd.matchbox.game.session.SessionManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Role;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression tests for the swipe → discussion transition: pending deaths are applied, announced to the
 * surviving players of that session only, and discussion starts after the hold-in-place delay.
 */
class PendingDeathAnnouncementTest {
    private static final long PRE_DISCUSSION_DELAY_TICKS = 200L;
    private static final String TELEPORTING = "§7Teleporting in 10s";

    private MockedConstruction<ItemStack> items;
    private Matchbox plugin;
    private GameManager games;
    private SessionManager sessions;
    private static final long PHASE_TIMER_PERIOD = 20L;
    private final List<Runnable> timers = new ArrayList<>();
    private final List<Integer> timerIds = new ArrayList<>();
    private final AtomicInteger nextTaskId = new AtomicInteger(1);

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
        items = mockConstruction(ItemStack.class);
        plugin = TestPluginFactory.getMockPlugin();
        games = plugin.getGameManager();
        sessions = plugin.getSessionManager();
        BukkitScheduler scheduler = Bukkit.getScheduler();
        when(scheduler.runTaskTimer(any(Plugin.class), any(Runnable.class), anyLong(), anyLong()))
                .thenAnswer(call -> {
                    int id = nextTaskId.getAndIncrement();
                    long period = call.getArgument(3);
                    if (period == PHASE_TIMER_PERIOD) { // per-second phase countdowns only
                        timers.add(call.getArgument(1));
                        timerIds.add(id);
                    }
                    BukkitTask task = mock(BukkitTask.class);
                    when(task.getTaskId()).thenReturn(id);
                    return task;
                });
    }

    @AfterEach
    void tearDown() {
        items.close();
        TestPluginFactory.tearDownMockPlugin();
    }

    @Test
    void pendingDeathIsAnnouncedOnlyToTheSurvivorsOfThatSession() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C", "D");
        List<Player> other = startGame("Other", null, "X", "Y", "Z");
        SessionGameContext context = games.getContext("Arena");
        Player victim = plainInnocents("Arena", arena).getFirst();
        context.getGameState().setPendingDeath(victim.getUniqueId(), System.currentTimeMillis());
        List<Player> survivors = arena.stream().filter(p -> p != victim).toList();

        games.endSwipePhase("Arena");

        assertThat(context.getGameState().isAlive(victim.getUniqueId())).isFalse();
        assertThat(context.getGameState().hasPendingDeath(victim.getUniqueId())).isFalse();
        assertThat(games.getSpectators().isGhost(victim.getUniqueId())).isTrue();
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.DISCUSSION);
        String announcement = victim.getName() + "|§chas been eliminated §8| " + TELEPORTING;
        for (Player survivor : survivors) {
            assertThat(titlesShownTo(survivor)).containsExactly(announcement);
            verify(survivor, times(2)).addPotionEffect(any(PotionEffect.class));
        }
        assertThat(titlesShownTo(victim)).isEmpty();
        verify(victim, never()).addPotionEffect(any(PotionEffect.class));
        for (Player outsider : other) {
            assertThat(titlesShownTo(outsider)).isEmpty();
            verify(outsider, never()).addPotionEffect(any(PotionEffect.class));
            verify(outsider, never()).sendMessage("§e§l>> SWIPE PHASE ENDED <<");
        }
        assertThat(games.getContext("Other").getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.SWIPE);
    }

    @Test
    void severalPendingDeathsAreAnnouncedTogether() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C", "D", "E", "F");
        SessionGameContext context = games.getContext("Arena");
        List<Player> innocents = plainInnocents("Arena", arena);
        Player first = innocents.get(0);
        Player second = innocents.get(1);
        context.getGameState().setPendingDeath(first.getUniqueId(), System.currentTimeMillis());
        context.getGameState().setPendingDeath(second.getUniqueId(), System.currentTimeMillis());
        Player survivor = arena.stream().filter(p -> p != first && p != second).findFirst().orElseThrow();

        games.endSwipePhase("Arena");

        String subtitle = "|§chave been eliminated §8| " + TELEPORTING;
        assertThat(titlesShownTo(survivor)).containsAnyOf(
                first.getName() + ", " + second.getName() + subtitle,
                second.getName() + ", " + first.getName() + subtitle);
        assertThat(context.getGameState().getAlivePlayerIds()).hasSize(4);
    }

    @Test
    void withoutPendingDeathsPlayersAreOnlyToldDiscussionIsComing() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C");

        games.endSwipePhase("Arena");

        arena.forEach(p -> assertThat(titlesShownTo(p)).containsExactly("§6Discussion Incoming|" + TELEPORTING));
        assertThat(games.getContext("Arena").getGameState().getAlivePlayerIds()).hasSize(3);
    }

    @Test
    void curedPlayerIsToldTheyAreSafeAndStaysInTheGame() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        Player cured = plainInnocents("Arena", arena).getFirst();
        context.getGameState().markBeenCured(cured.getUniqueId());

        games.endSwipePhase("Arena");

        verify(cured).sendMessage("§9You feel the Medic's cure take hold. You're safe this round!");
        assertThat(context.getGameState().isAlive(cured.getUniqueId())).isTrue();
        assertThat(context.getGameState().hasBeenCuredThisRound(cured.getUniqueId())).isFalse();
        assertThat(titlesShownTo(cured)).containsExactly("§6Discussion Incoming|" + TELEPORTING);
    }

    @Test
    void offlineVictimIsRemovedWithoutBeingNamedOrGhosted() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        Player victim = plainInnocents("Arena", arena).getFirst();
        context.getGameState().setPendingDeath(victim.getUniqueId(), System.currentTimeMillis());
        when(victim.isOnline()).thenReturn(false);
        Player survivor = arena.stream().filter(p -> p != victim).findFirst().orElseThrow();

        games.endSwipePhase("Arena");

        assertThat(context.getGameState().isAlive(victim.getUniqueId())).isFalse();
        assertThat(context.getGameState().hasPendingDeath(victim.getUniqueId())).isFalse();
        assertThat(games.getSpectators().isGhost(victim.getUniqueId())).isFalse();
        assertThat(titlesShownTo(survivor)).containsExactly("§6Discussion Incoming|" + TELEPORTING);
    }

    @Test
    void pendingDeathThatDecidesTheGameEndsItBeforeDiscussion() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C");
        SessionGameContext context = games.getContext("Arena");
        Player victim = nonSparks("Arena", arena).getFirst();
        context.getGameState().setPendingDeath(victim.getUniqueId(), System.currentTimeMillis());

        games.endSwipePhase("Arena");

        // Spark is left alone with one other player: Spark wins and nobody is held for discussion.
        assertThat(games.getContext("Arena")).isNull();
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.ENDED);
        arena.forEach(p -> assertThat(titlesShownTo(p)).isEmpty());
        verify(Bukkit.getScheduler(), never()).runTaskLater(eq(plugin), any(Runnable.class), eq(PRE_DISCUSSION_DELAY_TICKS));
    }

    @Test
    void afterTheDelaySurvivorsAreReleasedTeleportedAndTheDiscussionTimerRuns() {
        Location table = locationInLoadedWorld("table");
        List<Player> arena = startGame("Arena", table, "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        Player victim = plainInnocents("Arena", arena).getFirst();
        context.getGameState().setPendingDeath(victim.getUniqueId(), System.currentTimeMillis());
        List<Player> survivors = arena.stream().filter(p -> p != victim).toList();
        games.endSwipePhase("Arena");
        int timersBefore = timers.size();

        preDiscussionTask().run();

        for (Player survivor : survivors) {
            verify(survivor).removePotionEffect(PotionEffectType.BLINDNESS);
            verify(survivor).removePotionEffect(PotionEffectType.SLOWNESS);
            verify(survivor).teleport(table);
            verify(survivor).sendMessage(startsWith("§aDiscussion phase started!"));
        }
        verify(victim, never()).teleport(table);
        assertThat(timers).hasSize(timersBefore + 1);
        int discussionTimer = timerIds.getLast();

        games.endDiscussionPhase("Arena");

        verify(Bukkit.getScheduler()).cancelTask(discussionTimer);
        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.VOTING);
        survivors.forEach(p -> verify(p).sendMessage("§e§l>> DISCUSSION PHASE ENDED <<"));
    }

    @Test
    void discussionTimerExpiringMovesTheGameToVoting() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C", "D");
        SessionGameContext context = games.getContext("Arena");
        games.endSwipePhase("Arena");
        preDiscussionTask().run();
        Runnable discussionTimer = timers.getLast();

        for (int tick = 0; tick < 1_000 && context.getPhaseManager().getCurrentPhase() == GamePhase.DISCUSSION; tick++) {
            discussionTimer.run();
        }

        assertThat(context.getPhaseManager().getCurrentPhase()).isEqualTo(GamePhase.VOTING);
        arena.forEach(p -> verify(p).sendMessage("§eDiscussion phase ends in 10 seconds!"));
    }

    @Test
    void delayedDiscussionStartIsDroppedIfTheGameEndedMeanwhile() {
        List<Player> arena = startGame("Arena", null, "A", "B", "C");
        games.endSwipePhase("Arena");
        Runnable delayed = preDiscussionTask();
        games.endGame("Arena");
        int timersBefore = timers.size();

        delayed.run();

        assertThat(timers).hasSize(timersBefore);
        arena.forEach(p -> verify(p, never()).sendMessage(startsWith("§aDiscussion phase started!")));
    }

    // --- helpers -----------------------------------------------------------------------------

    private Runnable preDiscussionTask() {
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        verify(Bukkit.getScheduler(), atLeastOnce()).runTaskLater(eq(plugin), captor.capture(), eq(PRE_DISCUSSION_DELAY_TICKS));
        return captor.getValue();
    }

    private List<Player> startGame(String sessionName, Location discussion, String... names) {
        List<Player> players = new ArrayList<>();
        for (String name : names) {
            players.add(onlinePlayer(name));
        }
        var session = sessions.createSession(sessionName);
        players.forEach(session::addPlayer);
        session.setActive(true);
        games.startRound(players, List.of(locationInLoadedWorld(sessionName)), discussion, sessionName);
        return players;
    }

    private Player onlinePlayer(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        AtomicReference<GameMode> mode = new AtomicReference<>(GameMode.SURVIVAL);
        when(player.getGameMode()).thenAnswer(call -> mode.get());
        doAnswer(call -> {
            mode.set(call.getArgument(0));
            return null;
        }).when(player).setGameMode(any());
        MockBukkitFactory.registerMockPlayer(player);
        when(Bukkit.getServer().getPlayer(player.getUniqueId())).thenReturn(player);
        when(plugin.getServer().getPlayer(player.getUniqueId())).thenReturn(player);
        return player;
    }

    private List<Player> nonSparks(String sessionName, List<Player> players) {
        UUID sparkId = games.getContext(sessionName).getGameState().getSparkUUID();
        return players.stream().filter(p -> !p.getUniqueId().equals(sparkId)).toList();
    }

    private List<Player> plainInnocents(String sessionName, List<Player> players) {
        var state = games.getContext(sessionName).getGameState();
        return players.stream().filter(p -> state.getRole(p.getUniqueId()) == Role.INNOCENT).toList();
    }

    private static List<String> titlesShownTo(Player player) {
        boolean shown = mockingDetails(player).getInvocations().stream()
                .anyMatch(call -> call.getMethod().getName().equals("showTitle"));
        if (!shown) {
            return List.of();
        }
        ArgumentCaptor<Title> captor = ArgumentCaptor.forClass(Title.class);
        verify(player, atLeastOnce()).showTitle(captor.capture());
        var legacy = LegacyComponentSerializer.legacySection();
        return captor.getAllValues().stream()
                .map(t -> legacy.serialize(t.title()) + "|" + legacy.serialize(t.subtitle()))
                .filter(title -> !title.startsWith("§6§lROUND "))
                .toList();
    }

    private static Location locationInLoadedWorld(String worldName) {
        var world = MockBukkitFactory.createMockWorld();
        when(world.getName()).thenReturn(worldName);
        when(Bukkit.getServer().getWorld(world.getUID())).thenReturn(world);
        return new Location(world, 10, 64, 20);
    }
}
