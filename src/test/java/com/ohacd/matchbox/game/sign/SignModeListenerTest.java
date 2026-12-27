package com.ohacd.matchbox.game.sign;

import com.ohacd.matchbox.game.GameActionPort;
import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.phase.PhaseManager;
import com.ohacd.matchbox.game.state.GameState;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behavior of {@link SignModeListener}: sign tracking on placement, sign text routing on edit,
 * and tracked-sign protection on break. Uses a real {@link SignModeManager} so tracking is
 * observed end to end.
 */
class SignModeListenerTest {

    @SuppressWarnings("deprecation")
    private static final NamespacedKey SIGN_KEY = new NamespacedKey("matchbox", "sign-mode-item");

    private final GameActionPort gameManager = mock(GameActionPort.class);
    private SignModeManager signModeManager;
    private SignModeListener listener;
    private World world;
    private final List<String> activeSessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        // Material#createBlockData routes through the static Bukkit server.
        MockBukkitFactory.setUpBukkitMocks();
        Plugin plugin = mock(Plugin.class);
        when(plugin.namespace()).thenReturn("matchbox");
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        signModeManager = new SignModeManager(plugin);
        listener = new SignModeListener(gameManager, signModeManager);
        world = mock(World.class);
        when(gameManager.getActiveSessionNames()).thenAnswer(inv -> Set.copyOf(activeSessions));
        when(gameManager.isSignModeEnabled()).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        MockBukkitFactory.tearDownBukkitMocks();
    }

    // ------------------------------------------------------------------ helpers

    private Player playerIn(String session, GamePhase phase) {
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("P-" + id.toString().substring(0, 4));
        when(player.getInventory()).thenReturn(mock(PlayerInventory.class));
        if (session != null) {
            SessionGameContext context = mock(SessionGameContext.class);
            GameState state = mock(GameState.class);
            PhaseManager phaseManager = mock(PhaseManager.class);
            when(context.getSessionName()).thenReturn(session);
            when(context.getGameState()).thenReturn(state);
            when(context.getPhaseManager()).thenReturn(phaseManager);
            when(state.isGameActive()).thenReturn(true);
            when(phaseManager.getCurrentPhase()).thenReturn(phase);
            when(gameManager.getContextForPlayer(id)).thenReturn(context);
            if (!activeSessions.contains(session)) activeSessions.add(session);
        }
        return player;
    }

    private void endGameFor(Player player) {
        SessionGameContext context = gameManager.getContextForPlayer(player.getUniqueId());
        when(context.getGameState().isGameActive()).thenReturn(false);
    }

    private Block block(Material type, int x, int y, int z) {
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(type);
        when(block.getLocation()).thenAnswer(inv -> new Location(world, x, y, z));
        when(block.getWorld()).thenReturn(world);
        return block;
    }

    private static ItemStack signModeItem(Material type, boolean tagged) {
        ItemStack item = mock(ItemStack.class);
        ItemMeta meta = mock(ItemMeta.class);
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        when(item.getType()).thenReturn(type);
        when(item.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer()).thenReturn(pdc);
        when(pdc.has(SIGN_KEY, PersistentDataType.BYTE)).thenReturn(tagged);
        return item;
    }

    private BlockPlaceEvent place(Player player, Block placed, ItemStack inHand) {
        BlockPlaceEvent event = mock(BlockPlaceEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getBlockPlaced()).thenReturn(placed);
        when(event.getItemInHand()).thenReturn(inHand);
        listener.onBlockPlace(event);
        return event;
    }

    private BlockPlaceEvent placeSign(Player player, Block placed) {
        return place(player, placed, signModeItem(Material.OAK_SIGN, true));
    }

    private BlockBreakEvent breakBlock(Player player, Block block) {
        BlockBreakEvent event = mock(BlockBreakEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getBlock()).thenReturn(block);
        listener.onBlockBreak(event);
        return event;
    }

    private SignChangeEvent editSign(Player player, Block block, String... lines) {
        List<Component> components = Arrays.stream(lines).map(Component::text).map(Component.class::cast).toList();
        SignChangeEvent event = mock(SignChangeEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getBlock()).thenReturn(block);
        when(event.lines()).thenReturn(components);
        when(event.line(anyInt())).thenAnswer(inv -> components.get(inv.<Integer>getArgument(0)));
        listener.onSignChange(event);
        return event;
    }

    private void holdAxe(Player player, boolean signModeAxe) {
        ItemStack axe = signModeItem(Material.WOODEN_AXE, signModeAxe);
        when(player.getInventory().getItemInMainHand()).thenReturn(axe);
    }

    // ------------------------------------------------------------------ construction

    @Test
    @DisplayName("Constructor requires both collaborators")
    void constructorRejectsNulls() {
        assertThatThrownBy(() -> new SignModeListener(null, signModeManager))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SignModeListener(gameManager, null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ placement

    @Test
    @DisplayName("Sign-mode sign placed during SWIPE is tracked for the placer's session and logged")
    void placementDuringSwipeIsTrackedForPlayersSession() {
        Player player = playerIn("alpha", GamePhase.SWIPE);
        Block sign = block(Material.OAK_SIGN, 4, 65, 7);

        BlockPlaceEvent event = placeSign(player, sign);

        verify(event, never()).setCancelled(anyBoolean());
        assertThat(signModeManager.isTrackedSign("alpha", sign.getLocation())).isTrue();
        assertThat(signModeManager.getSignPlacer("alpha", sign.getLocation())).isEqualTo(player.getUniqueId());
        assertThat(signModeManager.getSignCount("beta")).isZero();
        verify(gameManager).logSessionEvent(eq("alpha"), eq("SIGN"), contains("placed a sign at 4,65,7"));
    }

    @Test
    @DisplayName("Players who are not in a game are ignored on placement")
    void placementByPlayerNotInGameIsIgnored() {
        Player outsider = playerIn(null, null);
        BlockPlaceEvent event = placeSign(outsider, block(Material.OAK_SIGN, 0, 64, 0));

        verify(event, never()).setCancelled(anyBoolean());
        assertThat(signModeManager.getSignCount("alpha")).isZero();
        verify(gameManager, never()).logSessionEvent(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Players whose game is no longer active are ignored on placement")
    void placementWhenGameInactiveIsIgnored() {
        Player player = playerIn("alpha", GamePhase.SWIPE);
        endGameFor(player);

        BlockPlaceEvent event = placeSign(player, block(Material.OAK_SIGN, 0, 64, 0));

        verify(event, never()).setCancelled(anyBoolean());
        assertThat(signModeManager.getSignCount("alpha")).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = GamePhase.class, names = "SWIPE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("Sign placement outside SWIPE is cancelled and not tracked")
    void placementOutsideSwipeIsCancelled(GamePhase phase) {
        Player player = playerIn("alpha", phase);

        BlockPlaceEvent event = placeSign(player, block(Material.OAK_SIGN, 0, 64, 0));

        verify(event).setCancelled(true);
        assertThat(signModeManager.getSignCount("alpha")).isZero();
    }

    @Test
    @DisplayName("Non-sign blocks are never tracked or cancelled")
    void nonSignPlacementIsIgnored() {
        Player player = playerIn("alpha", GamePhase.DISCUSSION);

        BlockPlaceEvent event = place(player, block(Material.STONE, 0, 64, 0), signModeItem(Material.STONE, false));

        verify(event, never()).setCancelled(anyBoolean());
        assertThat(signModeManager.getSignCount("alpha")).isZero();
    }

    @Test
    @DisplayName("Signs are not tracked when sign mode is disabled or the sign is not a sign-mode item")
    void placementWithoutSignModeOrSignModeItemIsNotTracked() {
        Player player = playerIn("alpha", GamePhase.SWIPE);

        place(player, block(Material.OAK_SIGN, 1, 64, 1), signModeItem(Material.OAK_SIGN, false));
        when(gameManager.isSignModeEnabled()).thenReturn(false);
        placeSign(player, block(Material.OAK_SIGN, 2, 64, 2));

        assertThat(signModeManager.getSignCount("alpha")).isZero();
    }

    // ------------------------------------------------------------------ sign text

    @Test
    @DisplayName("Sign text is logged once, to the editing player's own session, joining non-blank lines")
    void signTextRoutedToPlayersSession() {
        Player player = playerIn("alpha", GamePhase.SWIPE);
        Block sign = block(Material.OAK_SIGN, 1, 64, 1);
        placeSign(player, sign);

        editSign(player, sign, " it was ", "", "Steve", "  ");

        verify(gameManager).logSignMessage("alpha", player.getUniqueId(), player.getName(), "it was | Steve");
        verify(gameManager, never()).logSignMessage(eq("beta"), any(), any(), any());
    }

    @Test
    @DisplayName("Blank sign is logged as <empty-sign>")
    void blankSignLoggedAsEmpty() {
        Player player = playerIn("alpha", GamePhase.SWIPE);
        Block sign = block(Material.OAK_SIGN, 1, 64, 1);
        placeSign(player, sign);

        editSign(player, sign, "", " ", "", "");

        verify(gameManager).logSignMessage("alpha", player.getUniqueId(), player.getName(), "<empty-sign>");
    }

    @Test
    @DisplayName("Editing a sign tracked by another session does not leak text into either session")
    void signTrackedByOtherSessionIsNotLogged() {
        Player alphaPlayer = playerIn("alpha", GamePhase.SWIPE);
        Player betaPlayer = playerIn("beta", GamePhase.SWIPE);
        Block betaSign = block(Material.OAK_SIGN, 9, 64, 9);
        placeSign(betaPlayer, betaSign);

        editSign(alphaPlayer, betaSign, "secret");

        verify(gameManager, never()).logSignMessage(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("Sign edits by players outside a game, or with sign mode off, are not logged")
    void signEditsOutsideGameOrSignModeOffIgnored() {
        Player player = playerIn("alpha", GamePhase.SWIPE);
        Block sign = block(Material.OAK_SIGN, 1, 64, 1);
        placeSign(player, sign);

        editSign(playerIn(null, null), sign, "spectator note");
        when(gameManager.isSignModeEnabled()).thenReturn(false);
        editSign(player, sign, "hello");
        when(gameManager.isSignModeEnabled()).thenReturn(true);
        editSign(player, block(Material.OAK_SIGN, 2, 64, 2), "untracked");

        verify(gameManager, never()).logSignMessage(anyString(), any(), anyString(), anyString());
    }

    // ------------------------------------------------------------------ breaking

    @Test
    @DisplayName("Owner holding the sign axe in SWIPE removes their sign for everyone in that world")
    void ownerWithAxeRemovesOwnSign() {
        Player owner = playerIn("alpha", GamePhase.SWIPE);
        Player viewer = mock(Player.class);
        when(world.getPlayers()).thenReturn(List.of(owner, viewer));
        Block sign = block(Material.OAK_SIGN, 3, 64, 3);
        placeSign(owner, sign);
        holdAxe(owner, true);

        BlockBreakEvent event = breakBlock(owner, sign);

        verify(event).setCancelled(true); // handled manually to avoid adventure-mode desync
        verify(sign).setType(Material.AIR, false);
        verify(viewer).sendBlockChange(eq(new Location(world, 3, 64, 3)), any());
        verify(owner).sendBlockChange(eq(new Location(world, 3, 64, 3)), any());
        assertThat(signModeManager.isTrackedSign("alpha", sign.getLocation())).isFalse();
        verify(gameManager).logSessionEvent(eq("alpha"), eq("SIGN"), contains("removed their sign"));
    }

    @Test
    @DisplayName("Another player cannot break someone else's tracked sign")
    void otherPlayerCannotBreakTrackedSign() {
        Player owner = playerIn("alpha", GamePhase.SWIPE);
        Player other = playerIn("alpha", GamePhase.SWIPE);
        Block sign = block(Material.OAK_SIGN, 3, 64, 3);
        placeSign(owner, sign);
        holdAxe(other, true);

        BlockBreakEvent event = breakBlock(other, sign);

        verify(event).setCancelled(true);
        verify(sign, never()).setType(any(Material.class), anyBoolean());
        assertThat(signModeManager.isTrackedSign("alpha", sign.getLocation())).isTrue();
        verify(gameManager).logSessionEvent(eq("alpha"), eq("SIGN"), contains("attempted to break a protected sign"));
    }

    @Test
    @DisplayName("Owner cannot break their sign without the sign axe or outside SWIPE")
    void ownerNeedsAxeAndSwipePhase() {
        Player owner = playerIn("alpha", GamePhase.SWIPE);
        Block sign = block(Material.OAK_SIGN, 3, 64, 3);
        placeSign(owner, sign);

        holdAxe(owner, false); // plain wooden axe, not the sign-mode one
        BlockBreakEvent plainAxe = breakBlock(owner, sign);

        holdAxe(owner, true);
        when(gameManager.getContextForPlayer(owner.getUniqueId()).getPhaseManager().getCurrentPhase())
            .thenReturn(GamePhase.DISCUSSION);
        BlockBreakEvent wrongPhase = breakBlock(owner, sign);

        verify(plainAxe).setCancelled(true);
        verify(wrongPhase).setCancelled(true);
        verify(sign, never()).setType(any(Material.class), anyBoolean());
        assertThat(signModeManager.isTrackedSign("alpha", sign.getLocation())).isTrue();
    }

    @Test
    @DisplayName("Players outside any game cannot break tracked signs")
    void outsiderCannotBreakTrackedSign() {
        Player owner = playerIn("alpha", GamePhase.SWIPE);
        Block sign = block(Material.OAK_SIGN, 3, 64, 3);
        placeSign(owner, sign);

        BlockBreakEvent event = breakBlock(playerIn(null, null), sign);

        verify(event).setCancelled(true);
        assertThat(signModeManager.isTrackedSign("alpha", sign.getLocation())).isTrue();
    }

    @Test
    @DisplayName("Untracked signs and non-sign blocks are left to other listeners")
    void untrackedBlocksAreIgnored() {
        Player player = playerIn("alpha", GamePhase.SWIPE);

        BlockBreakEvent untrackedSign = breakBlock(player, block(Material.OAK_SIGN, 7, 64, 7));
        BlockBreakEvent stone = breakBlock(player, block(Material.STONE, 7, 64, 7));

        verify(untrackedSign, never()).setCancelled(anyBoolean());
        verify(stone, never()).setCancelled(anyBoolean());
    }

    @Test
    @DisplayName("Non-player break of a tracked sign cleans tracking and clears the block")
    void nonPlayerBreakCleansTracking() {
        Player owner = playerIn("beta", GamePhase.SWIPE);
        playerIn("alpha", GamePhase.SWIPE); // another active session that must not be affected
        when(world.getPlayers()).thenReturn(List.of());
        Block sign = block(Material.OAK_SIGN, 5, 64, 5);
        placeSign(owner, sign);

        BlockBreakEvent event = breakBlock(null, sign);

        verify(event).setCancelled(true);
        verify(sign).setType(Material.AIR, false);
        assertThat(signModeManager.isTrackedSign("beta", sign.getLocation())).isFalse();
        verify(gameManager).logSessionEvent(eq("beta"), eq("SIGN"), contains("Non-player break"));
        verify(gameManager, never()).logSessionEvent(eq("alpha"), anyString(), anyString());
    }
}
