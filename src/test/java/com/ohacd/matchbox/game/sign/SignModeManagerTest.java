package com.ohacd.matchbox.game.sign;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behavior of per-session sign tracking and world cleanup in {@link SignModeManager}.
 * Item creation (axe/sign stacks with CAN_BREAK/CAN_PLACE_ON components) needs a live
 * ItemFactory/registry and is left to Paper smoke tests.
 */
class SignModeManagerTest {

    @SuppressWarnings("deprecation")
    private static final NamespacedKey SIGN_KEY = new NamespacedKey("matchbox", "sign-mode-item");

    private SignModeManager manager;
    private World world;

    @BeforeEach
    void setUp() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.namespace()).thenReturn("matchbox");
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        manager = new SignModeManager(plugin);
        world = mock(World.class);
        when(world.getName()).thenReturn("arena");
    }

    private Block blockAt(Location loc, Material type) {
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(type);
        when(world.getBlockAt(eq(new Location(world, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()))))
            .thenReturn(block);
        return block;
    }

    @Test
    @DisplayName("Constructor rejects a null plugin")
    void rejectsNullPlugin() {
        assertThatThrownBy(() -> new SignModeManager(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Placement is tracked per session using normalized block coordinates")
    void tracksPlacementPerSessionByBlockCoordinates() {
        UUID placer = UUID.randomUUID();
        manager.registerSignPlacement("alpha", new Location(world, 10.7, 64.2, -3.4, 90f, 45f), placer);

        // Any position inside the same block resolves to the same tracked sign.
        Location sameBlock = new Location(world, 10.1, 64.9, -3.9);
        assertThat(manager.isTrackedSign("alpha", sameBlock)).isTrue();
        assertThat(manager.getSignPlacer("alpha", sameBlock)).isEqualTo(placer);
        assertThat(manager.getSignCount("alpha")).isEqualTo(1);

        // Other sessions and neighbouring blocks are not affected.
        assertThat(manager.isTrackedSign("beta", sameBlock)).isFalse();
        assertThat(manager.getSignPlacer("beta", sameBlock)).isNull();
        assertThat(manager.getSignCount("beta")).isZero();
        assertThat(manager.isTrackedSign("alpha", new Location(world, 11, 64, -4))).isFalse();
    }

    @Test
    @DisplayName("Same coordinates in a different world are a different sign")
    void sameCoordinatesInOtherWorldAreDistinct() {
        World other = mock(World.class);
        manager.registerSignPlacement("alpha", new Location(world, 1, 2, 3), UUID.randomUUID());

        assertThat(manager.isTrackedSign("alpha", new Location(other, 1, 2, 3))).isFalse();
    }

    @Test
    @DisplayName("Null inputs are ignored rather than tracked")
    void ignoresNullInputs() {
        Location loc = new Location(world, 0, 0, 0);
        manager.registerSignPlacement(null, loc, UUID.randomUUID());
        manager.registerSignPlacement("alpha", null, UUID.randomUUID());
        manager.registerSignPlacement("alpha", loc, null);

        assertThat(manager.getSignCount("alpha")).isZero();
        assertThat(manager.getSignCount(null)).isZero();
        assertThat(manager.isTrackedSign(null, loc)).isFalse();
        assertThat(manager.isTrackedSign("alpha", null)).isFalse();
        assertThat(manager.getSignPlacer(null, loc)).isNull();
        assertThat(manager.getSignPlacer("alpha", null)).isNull();
    }

    @Test
    @DisplayName("Removing tracking only affects the given session and does not touch the world")
    void removeTrackingIsSessionScoped() {
        Location loc = new Location(world, 5, 70, 5);
        manager.registerSignPlacement("alpha", loc, UUID.randomUUID());
        manager.registerSignPlacement("beta", loc, UUID.randomUUID());

        manager.removeSignTracking("alpha", loc.clone().add(0.5, 0.5, 0.5));
        manager.removeSignTracking("missing", loc);
        manager.removeSignTracking(null, loc);
        manager.removeSignTracking("beta", null);

        assertThat(manager.isTrackedSign("alpha", loc)).isFalse();
        assertThat(manager.isTrackedSign("beta", loc)).isTrue();
        verify(world, never()).getBlockAt(any(Location.class));
    }

    @Test
    @DisplayName("Clearing a session removes only that session's sign blocks and tracking")
    void clearSessionSignsRemovesOnlyThatSession() {
        Location a1 = new Location(world, 1, 64, 1);
        Location a2 = new Location(world, 2, 64, 2);
        Location b1 = new Location(world, 3, 64, 3);
        Block signA1 = blockAt(a1, Material.OAK_SIGN);
        Block signA2 = blockAt(a2, Material.SPRUCE_WALL_SIGN);
        Block signB1 = blockAt(b1, Material.OAK_SIGN);

        manager.registerSignPlacement("alpha", a1, UUID.randomUUID());
        manager.registerSignPlacement("alpha", a2, UUID.randomUUID());
        manager.registerSignPlacement("beta", b1, UUID.randomUUID());

        manager.clearSessionSigns("alpha");

        verify(signA1).setType(Material.AIR);
        verify(signA2).setType(Material.AIR);
        verify(signB1, never()).setType(any(Material.class));
        assertThat(manager.getSignCount("alpha")).isZero();
        assertThat(manager.isTrackedSign("beta", b1)).isTrue();
    }

    @Test
    @DisplayName("Cleanup skips replaced blocks and missing worlds, and continues after a failure")
    void clearSessionSignsSkipsNonSignsAndContinuesAfterErrors() {
        Location replaced = new Location(world, 1, 64, 1);
        Location broken = new Location(world, 2, 64, 2);
        Location good = new Location(world, 3, 64, 3);
        Location noWorld = new Location(null, 4, 64, 4);
        Block stone = blockAt(replaced, Material.STONE);
        Block failing = blockAt(broken, Material.OAK_SIGN);
        doThrow(new IllegalStateException("chunk unloaded")).when(failing).setType(Material.AIR);
        Block sign = blockAt(good, Material.OAK_SIGN);

        manager.registerSignPlacement("alpha", replaced, UUID.randomUUID());
        manager.registerSignPlacement("alpha", broken, UUID.randomUUID());
        manager.registerSignPlacement("alpha", good, UUID.randomUUID());
        manager.registerSignPlacement("alpha", noWorld, UUID.randomUUID());

        manager.clearSessionSigns("alpha");

        verify(stone, never()).setType(any(Material.class));
        verify(sign).setType(Material.AIR);
        assertThat(manager.getSignCount("alpha")).isZero();
    }

    @Test
    @DisplayName("Clearing an unknown or null session leaves other sessions alone")
    void clearUnknownSessionIsNoOp() {
        manager.registerSignPlacement("alpha", new Location(world, 1, 1, 1), UUID.randomUUID());

        manager.clearSessionSigns("nope");
        manager.clearSessionSigns(null);

        assertThat(manager.getSignCount("alpha")).isEqualTo(1);
    }

    @Test
    @DisplayName("clearAll removes signs from every tracked session")
    void clearAllClearsEverySession() {
        Location a = new Location(world, 1, 64, 1);
        Location b = new Location(world, 9, 64, 9);
        Block signA = blockAt(a, Material.OAK_SIGN);
        Block signB = blockAt(b, Material.OAK_SIGN);
        manager.registerSignPlacement("alpha", a, UUID.randomUUID());
        manager.registerSignPlacement("beta", b, UUID.randomUUID());

        manager.clearAll();

        verify(signA).setType(Material.AIR);
        verify(signB).setType(Material.AIR);
        assertThat(manager.getSignCount("alpha")).isZero();
        assertThat(manager.getSignCount("beta")).isZero();
    }

    @Test
    @DisplayName("Only items carrying the sign-mode PDC tag are sign-mode items")
    void recognisesSignModeItemsByPdcTag() {
        assertThat(manager.isSignModeItem(null)).isFalse();
        assertThat(manager.isSignModeItem(mock(ItemStack.class))).isFalse(); // no meta
        assertThat(manager.isSignModeItem(itemWithTag(true))).isTrue();
        assertThat(manager.isSignModeItem(itemWithTag(false))).isFalse();
    }

    private static ItemStack itemWithTag(boolean tagged) {
        ItemStack item = mock(ItemStack.class);
        ItemMeta meta = mock(ItemMeta.class);
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        when(item.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer()).thenReturn(pdc);
        when(pdc.has(SIGN_KEY, PersistentDataType.BYTE)).thenReturn(tagged);
        return item;
    }
}
