package com.ohacd.matchbox.game.hologram;

import com.ohacd.matchbox.utils.MockBukkitFactory;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Lifecycle of the short-lived armor-stand holograms in {@link HologramManager}:
 * spawn, follow, expiry, replacement and bulk cleanup. Ticks are driven manually by
 * capturing the scheduled timer task.
 */
class HologramManagerTest {

    private Plugin plugin;
    private BukkitScheduler scheduler;
    private HologramManager manager;
    private World world;
    private final List<Runnable> timers = new ArrayList<>();
    private final List<Runnable> deferred = new ArrayList<>();
    private final AtomicInteger nextTaskId = new AtomicInteger(1);
    private boolean runTasksInline = true;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        Server server = Bukkit.getServer(); // shared so BukkitRunnable and plugin use one scheduler
        scheduler = server.getScheduler();

        plugin = mock(Plugin.class);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.isEnabled()).thenReturn(true);

        when(scheduler.runTask(eq(plugin), any(Runnable.class))).thenAnswer(inv -> {
            Runnable r = inv.getArgument(1);
            if (runTasksInline) r.run(); else deferred.add(r);
            return mock(BukkitTask.class);
        });
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), anyLong(), anyLong())).thenAnswer(inv -> {
            timers.add(inv.getArgument(1));
            BukkitTask task = mock(BukkitTask.class);
            int id = nextTaskId.getAndIncrement();
            when(task.getTaskId()).thenReturn(id);
            return task;
        });

        manager = new HologramManager(plugin);
        world = mock(World.class);
    }

    @AfterEach
    void tearDown() {
        MockBukkitFactory.tearDownBukkitMocks();
    }

    private Player onlinePlayer(double x, double y, double z) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenAnswer(inv -> new Location(world, x, y, z));
        return player;
    }

    /** Spawned stands report dead once removed, like real entities. */
    private ArmorStand nextStand() {
        ArmorStand stand = mock(ArmorStand.class);
        AtomicBoolean dead = new AtomicBoolean(false);
        when(stand.isDead()).thenAnswer(inv -> dead.get());
        doAnswer(inv -> { dead.set(true); return null; }).when(stand).remove();
        when(world.spawnEntity(any(Location.class), eq(EntityType.ARMOR_STAND))).thenReturn(stand);
        return stand;
    }

    private void tick(int timerIndex, int times) {
        for (int i = 0; i < times; i++) timers.get(timerIndex).run();
    }

    @Test
    @DisplayName("Shows an invisible marker stand with the text above the player, ticking every tick")
    void spawnsMarkerAbovePlayer() {
        Player player = onlinePlayer(10, 64, -5);
        ArmorStand stand = nextStand();

        manager.showTextAbove(player, "Hello", 40);

        ArgumentCaptor<Location> where = ArgumentCaptor.forClass(Location.class);
        verify(world).spawnEntity(where.capture(), eq(EntityType.ARMOR_STAND));
        assertThat(where.getValue().getY()).isEqualTo(66.2, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(where.getValue().getX()).isEqualTo(10);
        verify(stand).setMarker(true);
        verify(stand).setGravity(false);
        verify(stand).setInvisible(true);
        verify(stand).customName(Component.text("Hello"));
        verify(stand).setCustomNameVisible(true);
        verify(scheduler).runTaskTimer(eq(plugin), any(Runnable.class), eq(0L), eq(1L));
    }

    @Test
    @DisplayName("Hologram follows the player and is removed once its duration elapses")
    void followsThenExpires() {
        Player player = onlinePlayer(0, 70, 0);
        ArmorStand stand = nextStand();
        manager.showTextAbove(player, "Ping", 3);

        tick(0, 3);
        verify(stand, times(3)).teleport(any(Location.class));
        verify(stand, never()).remove();

        tick(0, 1);
        verify(stand).remove();
        verify(scheduler).cancelTask(1);
    }

    @Test
    @DisplayName("Hologram is removed early when the player goes offline")
    void removedWhenPlayerLeaves() {
        Player player = onlinePlayer(0, 70, 0);
        ArmorStand stand = nextStand();
        manager.showTextAbove(player, "Bye", 100);

        when(player.isOnline()).thenReturn(false);
        tick(0, 1);

        verify(stand).remove();
        verify(stand, never()).teleport(any(Location.class));
        verify(scheduler).cancelTask(1);
    }

    @Test
    @DisplayName("A new hologram for the same player replaces the old one; other players keep theirs")
    void newHologramReplacesPreviousForSamePlayerOnly() {
        Player alice = onlinePlayer(0, 64, 0);
        Player bob = onlinePlayer(5, 64, 5);
        ArmorStand aliceFirst = nextStand();
        manager.showTextAbove(alice, "one", 100);
        ArmorStand bobStand = nextStand();
        manager.showTextAbove(bob, "bob", 100);
        ArmorStand aliceSecond = nextStand();

        manager.showTextAbove(alice, "two", 100);

        verify(aliceFirst).remove();
        verify(scheduler).cancelTask(1); // alice's first timer
        verify(scheduler, never()).cancelTask(2); // bob's timer
        verify(bobStand, never()).remove();
        verify(aliceSecond, never()).remove();
        verify(aliceSecond).customName(Component.text("two"));
    }

    @Test
    @DisplayName("Nothing is spawned for offline/null players or while the plugin is disabled")
    void skipsWhenPlayerOfflineOrPluginDisabled() {
        Player offline = onlinePlayer(0, 64, 0);
        when(offline.isOnline()).thenReturn(false);

        manager.showTextAbove(null, "x", 10);
        manager.showTextAbove(offline, "x", 10);
        when(plugin.isEnabled()).thenReturn(false);
        manager.showTextAbove(onlinePlayer(0, 64, 0), "x", 10);

        verify(world, never()).spawnEntity(any(Location.class), any(EntityType.class));
        verify(scheduler, never()).runTask(any(Plugin.class), any(Runnable.class));
    }

    @Test
    @DisplayName("clearAll on the main thread removes every hologram and cancels every timer")
    void clearAllOnMainThreadRemovesEverything() {
        ArmorStand a = nextStand();
        manager.showTextAbove(onlinePlayer(0, 64, 0), "a", 100);
        ArmorStand b = nextStand();
        manager.showTextAbove(onlinePlayer(1, 64, 1), "b", 100);

        manager.clearAll();

        verify(a).remove();
        verify(b).remove();
        verify(scheduler).cancelTask(1);
        verify(scheduler).cancelTask(2);

        // A second clear has nothing left to touch.
        manager.clearAll();
        verify(scheduler, times(1)).cancelTask(1);
    }

    @Test
    @DisplayName("clearAll off the main thread defers entity removal to the main thread")
    void clearAllOffThreadIsScheduled() throws Exception {
        ArmorStand stand = nextStand();
        manager.showTextAbove(onlinePlayer(0, 64, 0), "a", 100);
        runTasksInline = false;

        CompletableFuture.runAsync(manager::clearAll).get();

        verify(stand, never()).remove();
        assertThat(deferred).hasSize(1);
        deferred.get(0).run();
        verify(stand).remove();
    }

    @Test
    @DisplayName("clearAll off-thread while disabled never touches entities")
    void clearAllOffThreadWhileDisabledDoesNotTouchEntities() throws Exception {
        ArmorStand stand = nextStand();
        manager.showTextAbove(onlinePlayer(0, 64, 0), "a", 100);
        when(plugin.isEnabled()).thenReturn(false);

        CompletableFuture.runAsync(manager::clearAll).get();

        verify(stand, never()).remove();
        verify(scheduler, never()).cancelTask(anyInt());
        // Entries were dropped, so a later main-thread clear has nothing to remove.
        manager.clearAll();
        verify(stand, never()).remove();
    }

    @Test
    @DisplayName("Expired holograms are dropped from the active map")
    void expiredHologramIsUntracked() throws Exception {
        Player player = onlinePlayer(0, 64, 0);
        nextStand();
        manager.showTextAbove(player, "x", 1);

        tick(0, 2); // one follow tick, then expiry

        assertThat(activeMap()).doesNotContainKey(player.getUniqueId());
    }

    @SuppressWarnings("unchecked")
    private Map<UUID, ?> activeMap() throws Exception {
        Field f = HologramManager.class.getDeclaredField("active");
        f.setAccessible(true);
        return (Map<UUID, ?>) f.get(manager);
    }

    @Test
    @DisplayName("Teleport failures while following do not stop the hologram from expiring")
    void teleportFailureIsTolerated() {
        Player player = onlinePlayer(0, 64, 0);
        ArmorStand stand = nextStand();
        when(stand.teleport(any(Location.class))).thenThrow(new IllegalStateException("unloaded"));
        manager.showTextAbove(player, "x", 2);

        tick(0, 3);

        verify(stand, atLeastOnce()).teleport(any(Location.class));
        verify(stand).remove();
    }
}
