package com.ohacd.matchbox.game.utils.listeners;

import com.ohacd.matchbox.game.session.SessionSpectators;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpectatorListenerTest {
    private final Plugin plugin = MockBukkitFactory.createMockPlugin();
    private MockedConstruction<ItemStack> items;
    private SessionSpectators spectators;
    private SpectatorListener listener;
    private Player ghost;
    private Player alive;

    @BeforeEach
    void setUp() {
        MockBukkitFactory.setUpBukkitMocks();
        when(plugin.getServer()).thenReturn(Bukkit.getServer());
        items = mockConstruction(ItemStack.class);
        ghost = player("Ghost");
        alive = player("Alive");
        spectators = new SessionSpectators(plugin, session -> List.of(alive));
        spectators.makeGhost(ghost, "Arena");
        listener = new SpectatorListener(spectators, plugin);
    }

    @AfterEach
    void tearDown() {
        items.close();
        MockBukkitFactory.tearDownBukkitMocks();
    }

    @Test
    void spectatorsCannotBeHurtOrHurtOthersOrBlockProjectiles() {
        EntityDamageEvent hurt = mock(EntityDamageEvent.class);
        when(hurt.getEntity()).thenReturn(ghost);
        listener.onDamage(hurt);
        verify(hurt).setCancelled(true);

        EntityDamageByEntityEvent attack = mock(EntityDamageByEntityEvent.class);
        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(ghost);
        when(attack.getEntity()).thenReturn(alive);
        when(attack.getDamager()).thenReturn(arrow);
        listener.onDamage(attack);
        verify(attack).setCancelled(true);

        ProjectileHitEvent hit = mock(ProjectileHitEvent.class);
        when(hit.getHitEntity()).thenReturn(ghost);
        listener.onProjectileHit(hit);
        verify(hit).setCancelled(true);

        EntityTargetLivingEntityEvent target = mock(EntityTargetLivingEntityEvent.class);
        when(target.getTarget()).thenReturn(ghost);
        listener.onTarget(target);
        verify(target).setCancelled(true);

        EntityDamageEvent livePlayerHurt = mock(EntityDamageEvent.class);
        when(livePlayerHurt.getEntity()).thenReturn(alive);
        listener.onDamage(livePlayerHurt);
        verify(livePlayerHurt, never()).setCancelled(true);
    }

    @Test
    void spectatorsCannotInteractOrDropItemsButLivePlayersCan() {
        PlayerInteractEntityEvent touch = mock(PlayerInteractEntityEvent.class);
        when(touch.getPlayer()).thenReturn(ghost);
        listener.onInteractEntity(touch);
        verify(touch).setCancelled(true);

        PlayerDropItemEvent drop = mock(PlayerDropItemEvent.class);
        when(drop.getPlayer()).thenReturn(ghost);
        listener.onDrop(drop);
        verify(drop).setCancelled(true);

        PlayerInteractEvent plate = interact(alive, Action.PHYSICAL, null);
        listener.onInteract(plate);
        verify(plate, never()).setCancelled(true);

        plate = interact(ghost, Action.PHYSICAL, null);
        listener.onInteract(plate);
        verify(plate).setCancelled(true);
        verify(ghost, never()).openInventory(any(Inventory.class));
    }

    @Test
    void rightClickingTheCompassOpensTheMenuAndClickingAHeadTeleports() {
        Inventory menu = mock(Inventory.class);
        ArgumentCaptor<InventoryHolder> holder = ArgumentCaptor.forClass(InventoryHolder.class);
        when(Bukkit.getServer().createInventory(holder.capture(), eq(9), any(Component.class))).thenReturn(menu);

        PlayerInteractEvent offHand = interact(ghost, Action.RIGHT_CLICK_AIR, compass());
        when(offHand.getHand()).thenReturn(EquipmentSlot.OFF_HAND);
        listener.onInteract(offHand);
        verify(ghost, never()).openInventory(menu);

        PlayerInteractEvent use = interact(ghost, Action.RIGHT_CLICK_BLOCK, compass());
        listener.onInteract(use);
        verify(use).setCancelled(true);
        verify(ghost).openInventory(menu);

        InventoryClickEvent click = mock(InventoryClickEvent.class, RETURNS_DEEP_STUBS);
        when(click.getView().getTopInventory().getHolder(false)).thenReturn(holder.getValue());
        when(click.getWhoClicked()).thenReturn(ghost);
        when(click.getRawSlot()).thenReturn(0);
        when(click.getSlot()).thenReturn(0);
        listener.onInventoryClick(click);
        verify(click).setCancelled(true);

        ArgumentCaptor<Runnable> teleport = ArgumentCaptor.forClass(Runnable.class);
        verify(Bukkit.getScheduler()).runTask(eq(plugin), teleport.capture());
        Location destination = mock(Location.class);
        when(alive.getLocation()).thenReturn(destination);
        when(ghost.teleport(destination)).thenReturn(true);
        teleport.getValue().run();
        verify(ghost).closeInventory();
        verify(ghost).teleport(destination);
    }

    private static ItemStack compass() {
        ItemStack compass = mock(ItemStack.class);
        PersistentDataContainerView data = mock(PersistentDataContainerView.class);
        when(compass.getType()).thenReturn(Material.COMPASS);
        when(compass.getPersistentDataContainer()).thenReturn(data);
        when(data.has(any(NamespacedKey.class), eq(PersistentDataType.BOOLEAN))).thenReturn(true);
        return compass;
    }

    private static PlayerInteractEvent interact(Player player, Action action, ItemStack item) {
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getAction()).thenReturn(action);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getItem()).thenReturn(item);
        return event;
    }

    private static Player player(String name) {
        Player player = MockBukkitFactory.createMockPlayer(UUID.randomUUID(), name);
        AtomicReference<GameMode> mode = new AtomicReference<>(GameMode.SURVIVAL);
        when(player.getGameMode()).thenAnswer(call -> mode.get());
        doAnswer(call -> {
            mode.set(call.getArgument(0));
            return null;
        }).when(player).setGameMode(any());
        MockBukkitFactory.registerMockPlayer(player);
        return player;
    }
}
