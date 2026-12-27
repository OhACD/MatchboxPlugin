package com.ohacd.matchbox.game.phase;

import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.nick.NickManager;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DiscussionNameTagsTest {
    private final Plugin plugin = MockBukkitFactory.createMockPlugin();
    private final World world = MockBukkitFactory.createMockWorld();
    private final BukkitTask task = mock(BukkitTask.class);
    private final Map<Integer, TextDisplay> displays = new HashMap<>();
    private final Map<UUID, String> spectatorSessions = new HashMap<>();
    private final ArgumentCaptor<Runnable> update = ArgumentCaptor.forClass(Runnable.class);
    private SessionGameContext context;
    private Player target;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        context = new SessionGameContext(plugin, "Arena");
        context.getPhaseManager().setPhase(GamePhase.DISCUSSION);
        target = player("AccountName", 1, world);
        context.getGameState().addAlivePlayer(target);
        when(Bukkit.getScheduler().runTaskTimer(eq(plugin), update.capture(), eq(1L), eq(1L))).thenReturn(task);
        when(world.spawn(any(Location.class), eq(TextDisplay.class),
                ArgumentMatchers.<Consumer<TextDisplay>>any())).thenAnswer(invocation -> {
            Location position = invocation.getArgument(0);
            Consumer<TextDisplay> initialize = invocation.getArgument(2);
            TextDisplay display = mock(TextDisplay.class);
            when(display.isValid()).thenReturn(true);
            when(display.getWorld()).thenReturn(world);
            when(display.getLocation()).thenReturn(position);
            displays.put(position.getBlockX(), display);
            initialize.accept(display);
            return display;
        });
    }

    @AfterEach
    void tearDown() {
        MockBukkitFactory.tearDownBukkitMocks();
    }

    @Test
    void displaysAppliedNicknameWithFormattingAndUpdatesWhenReset(@TempDir Path data) throws IOException {
        Player other = player("OtherAccount", 2, world);
        context.getGameState().addAlivePlayer(other);
        when(plugin.getDataFolder()).thenReturn(data.toFile());
        Files.writeString(data.resolve("nicks.yml"),
                "%s: '§bAlias'%n%s: '§bAlias'%n".formatted(target.getUniqueId(), other.getUniqueId()));
        NickManager nicks = new NickManager(plugin);
        assertThat(nicks.applyNick(target, Set.of())).isTrue();
        assertThat(nicks.applyNick(other, Set.of("§balias"))).isFalse();
        DiscussionNameTags tags = new DiscussionNameTags(plugin, nicks::getOverheadName, spectatorSessions::get);

        tags.start(context);
        update.getValue().run();

        TextDisplay display = displays.get(1);
        verify(display).text(Component.text("Alias", NamedTextColor.AQUA));
        verify(displays.get(2)).text(Component.text("OtherAccount"));

        nicks.restoreNick(target);
        context.getPhaseManager().setPhase(GamePhase.VOTING);
        tags.start(context);
        update.getValue().run();

        verify(Bukkit.getScheduler()).runTaskTimer(eq(plugin), any(Runnable.class), eq(1L), eq(1L));
        verify(display).text(Component.text("AccountName"));
    }

    @Test
    void labelsFollowPlayersAndAreOnlyShownToEligibleViewers() {
        Player spectator = player("Spectator", 2, world);
        Player outsider = player("OutsideSession", 3, world);
        Player remote = player("OtherWorld", 4, MockBukkitFactory.createMockWorld());
        spectatorSessions.put(remote.getUniqueId(), context.getSessionName());
        DiscussionNameTags tags = new DiscussionNameTags(plugin, p -> Component.text(p.getName()), spectatorSessions::get);

        tags.start(context);
        update.getValue().run();
        TextDisplay display = displays.get(1);
        verify(display).setVisibleByDefault(false);
        verify(spectator, never()).showEntity(plugin, display);

        spectatorSessions.put(spectator.getUniqueId(), context.getSessionName());
        Location newEyes = new Location(world, 5, 65, 0);
        Location expected = newEyes.clone().add(0, 0.55, 0);
        when(target.getEyeLocation()).thenAnswer(invocation -> newEyes.clone());
        when(display.teleport(expected)).thenReturn(true);
        update.getValue().run();

        verify(display).teleport(expected);
        verify(spectator).showEntity(plugin, display);
        verify(outsider, never()).showEntity(plugin, display);
        verify(remote, never()).showEntity(plugin, display);
        verify(target, never()).showEntity(plugin, display);

        spectatorSessions.remove(spectator.getUniqueId());
        update.getValue().run();
        verify(spectator).hideEntity(plugin, display);
        context.getGameState().removeAlivePlayer(target.getUniqueId());
        update.getValue().run();
        verify(display).remove();

        context.getGameState().addAlivePlayer(target);
        update.getValue().run();
        context.getPhaseManager().setPhase(GamePhase.SWIPE);
        update.getValue().run();

        verify(displays.get(5)).remove();
        verify(task).cancel();
    }

    private Player player(String name, int x, World playerWorld) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        when(player.getWorld()).thenReturn(playerWorld);
        when(player.getEyeLocation()).thenAnswer(invocation -> new Location(playerWorld, x, 65, 0));
        when(player.canSee(any(Player.class))).thenReturn(true);
        MockBukkitFactory.registerMockPlayer(player);
        return player;
    }
}
