package com.ohacd.matchbox.game.phase;

import com.ohacd.matchbox.game.config.ConfigManager;
import com.ohacd.matchbox.game.utils.MessageUtils;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behaviour of the per-session discussion countdown: warnings, natural expiry, cancellation,
 * isolation between sessions and seat teleportation.
 */
class DiscussionPhaseHandlerTest {
    private final MessageUtils messages = mock(MessageUtils.class);
    private final ConfigManager config = mock(ConfigManager.class);
    private static final long PHASE_TIMER_PERIOD = 20L;
    private final List<Runnable> timers = new ArrayList<>();
    private final List<Integer> timerIds = new ArrayList<>();
    private final AtomicInteger nextTaskId = new AtomicInteger(1);
    private Plugin plugin;
    private DiscussionPhaseHandler handler;

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
        plugin = TestPluginFactory.getMockPlugin();
        when(Bukkit.getScheduler().runTaskTimer(any(Plugin.class), any(Runnable.class), anyLong(), anyLong()))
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
        handler = new DiscussionPhaseHandler(plugin, messages, config);
    }

    @AfterEach
    void tearDown() {
        TestPluginFactory.tearDownMockPlugin();
    }

    @Test
    void countdownWarnsOnlyItsOwnSessionAndRunsTheCallbackOnceWhenItExpires() {
        Player first = onlinePlayer("First");
        Player second = onlinePlayer("Second");
        Player outsider = onlinePlayer("Outsider");
        AtomicInteger arenaEnded = new AtomicInteger();
        AtomicInteger otherEnded = new AtomicInteger();
        handler.startDiscussionPhase("Arena", 5, ids(first, second), arenaEnded::incrementAndGet);
        handler.startDiscussionPhase("Other", 30, ids(outsider), otherEnded::incrementAndGet);
        Runnable arenaTimer = timers.get(0);

        verify(messages).sendMessage(List.of(first, second), "§aDiscussion phase started! You have 5 seconds to discuss.");
        for (int tick = 0; tick < 5; tick++) {
            arenaTimer.run();
        }

        for (Player p : List.of(first, second)) {
            verify(messages).sendActionBar(p, "§eDiscussion: 5s");
            verify(messages).sendActionBar(p, "§eDiscussion: 1s");
            verify(p).sendMessage("§eDiscussion phase ends in 5 seconds!");
            verify(p).sendMessage("§eDiscussion phase ends in 3 seconds!");
            verify(p).sendMessage("§eDiscussion phase ends in 1 seconds!");
            verify(p, never()).sendMessage("§eDiscussion phase ends in 4 seconds!");
        }
        assertThat(arenaEnded).hasValue(0);
        assertThat(handler.isActive("Arena")).isTrue();

        arenaTimer.run();

        assertThat(arenaEnded).hasValue(1);
        assertThat(handler.isActive("Arena")).isFalse();
        verify(Bukkit.getScheduler()).cancelTask(timerIds.get(0));
        verify(messages).sendActionBar(first, "");
        verify(messages).sendActionBar(second, "");
        verify(outsider, never()).sendMessage(anyString());
        verify(messages, never()).sendActionBar(eq(outsider), anyString());
        assertThat(handler.isActive("Other")).isTrue();
        assertThat(otherEnded).hasValue(0);
    }

    @Test
    void restartingASessionsDiscussionCancelsThePreviousTimer() {
        Player player = onlinePlayer("Player");
        AtomicInteger staleEnded = new AtomicInteger();
        AtomicInteger freshEnded = new AtomicInteger();
        handler.startDiscussionPhase("Arena", 10, ids(player), staleEnded::incrementAndGet);

        handler.startDiscussionPhase("Arena", 1, ids(player), freshEnded::incrementAndGet);

        verify(Bukkit.getScheduler()).cancelTask(timerIds.get(0));
        verify(Bukkit.getScheduler(), never()).cancelTask(timerIds.get(1));
        timers.get(1).run();
        timers.get(1).run();
        assertThat(freshEnded).hasValue(1);
        assertThat(staleEnded).hasValue(0);
    }

    @Test
    void cancellingStopsTheTimerClearsActionBarsAndLeavesOtherSessionsRunning() {
        Player arenaPlayer = onlinePlayer("ArenaPlayer");
        Player otherPlayer = onlinePlayer("OtherPlayer");
        AtomicInteger arenaEnded = new AtomicInteger();
        handler.startDiscussionPhase("Arena", 10, ids(arenaPlayer), arenaEnded::incrementAndGet);
        handler.startDiscussionPhase("Other", 10, ids(otherPlayer), () -> { });

        handler.cancelDiscussionTask("Arena");

        assertThat(handler.isActive("Arena")).isFalse();
        assertThat(handler.isActive("Other")).isTrue();
        verify(Bukkit.getScheduler()).cancelTask(timerIds.get(0));
        verify(Bukkit.getScheduler(), never()).cancelTask(timerIds.get(1));
        verify(messages).sendActionBar(arenaPlayer, "");
        verify(messages, never()).sendActionBar(otherPlayer, "");
        assertThat(arenaEnded).hasValue(0);

        handler.cancelDiscussionTask("Arena");
        handler.cancelDiscussionTask(null);
        verify(Bukkit.getScheduler(), times(1)).cancelTask(timerIds.get(0));

        handler.cancelAllDiscussionTasks();

        assertThat(handler.isActive("Other")).isFalse();
        verify(Bukkit.getScheduler()).cancelTask(timerIds.get(1));
    }

    @Test
    void invalidStartRequestsScheduleNothing() {
        Collection<UUID> players = ids(onlinePlayer("Player"));
        Runnable callback = () -> { };

        handler.startDiscussionPhase(null, 10, players, callback);
        handler.startDiscussionPhase("  ", 10, players, callback);
        handler.startDiscussionPhase("Arena", 0, players, callback);
        handler.startDiscussionPhase("Arena", 10, null, callback);
        handler.startDiscussionPhase("Arena", 10, players, null);

        assertThat(timers).isEmpty();
        assertThat(handler.isActive("Arena")).isFalse();
        verify(messages, never()).sendMessage(any(Collection.class), anyString());
    }

    @Test
    void playersAreSpreadOverConfiguredSeatsReusingSeatsWhenThereAreMorePlayersThanSeats() {
        Player first = onlinePlayer("First");
        Player second = onlinePlayer("Second");
        Player third = onlinePlayer("Third");
        Location seatOne = seat();
        Location seatTwo = seat();
        Location unconfiguredSeat = seat();
        when(config.getDiscussionSeatSpawns(any(World.class))).thenReturn(List.of(1, 2));

        handler.startDiscussionPhase("Arena", 10, ids(first, second, third), () -> { },
                Map.of(1, seatOne, 2, seatTwo, 3, unconfiguredSeat));

        Set<Location> used = new HashSet<>();
        for (Player p : List.of(first, second, third)) {
            var captor = org.mockito.ArgumentCaptor.forClass(Location.class);
            verify(p).teleport(captor.capture());
            used.add(captor.getValue());
        }
        assertThat(used).containsExactlyInAnyOrder(seatOne, seatTwo);
    }

    @Test
    void seatTeleportSkipsOfflinePlayersAndSurvivesATeleportFailure() {
        Player failing = onlinePlayer("Failing");
        Player offline = onlinePlayer("Offline");
        Player fine = onlinePlayer("Fine");
        when(offline.isOnline()).thenReturn(false);
        Location seatOne = seat();
        when(failing.teleport(any(Location.class))).thenThrow(new IllegalStateException("boom"));
        when(config.getDiscussionSeatSpawns(any(World.class))).thenReturn(List.of(1));

        handler.startDiscussionPhase("Arena", 10, ids(failing, offline, fine), () -> { }, Map.of(1, seatOne));

        verify(fine).teleport(seatOne);
        verify(offline, never()).teleport(any(Location.class));
        assertThat(handler.isActive("Arena")).isTrue();
    }

    @Test
    void noTeleportHappensWithoutUsableSeats() {
        Player player = onlinePlayer("Player");
        Location worldlessSeat = new Location(null, 0, 64, 0);

        when(config.getDiscussionSeatSpawns(any(World.class))).thenReturn(List.of());
        handler.startDiscussionPhase("NoSeatsConfigured", 10, ids(player), () -> { }, Map.of(1, seat()));
        when(config.getDiscussionSeatSpawns(any(World.class))).thenReturn(List.of(1, 2));
        handler.startDiscussionPhase("NoSeatLocations", 10, ids(player), () -> { }, Map.of(1, worldlessSeat));

        verify(player, never()).teleport(any(Location.class));
        assertThat(handler.isActive("NoSeatsConfigured")).isTrue();
        assertThat(handler.isActive("NoSeatLocations")).isTrue();
    }

    private static Collection<UUID> ids(Player... players) {
        List<UUID> ids = new ArrayList<>();
        for (Player p : players) {
            ids.add(p.getUniqueId());
        }
        return ids;
    }

    private static Player onlinePlayer(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        MockBukkitFactory.registerMockPlayer(player);
        return player;
    }

    private static Location seat() {
        return new Location(MockBukkitFactory.createMockWorld(), Math.random() * 100, 64, 0);
    }
}
