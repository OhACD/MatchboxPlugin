package com.ohacd.matchbox.game.utils.listeners;

import com.ohacd.matchbox.game.session.SessionSpectators;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;

/**
 * Keeps spectators from affecting the game: they cannot be hurt, interact with the world or
 * players, pick up or move items, or block projectiles. Their compass opens the teleport menu.
 */
public class SpectatorListener implements Listener {
    private final SessionSpectators spectators;
    private final Plugin plugin;

    public SpectatorListener(SessionSpectators spectators, Plugin plugin) {
        this.spectators = spectators;
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!isGhost(player)) {
            return;
        }
        event.setCancelled(true);
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
        boolean rightClick = event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (rightClick && event.getHand() == EquipmentSlot.HAND && SessionSpectators.isCompass(event.getItem())) {
            spectators.openTeleportMenu(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        cancelFor(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof SessionSpectators.TeleportMenu menu) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player && event.getRawSlot() == event.getSlot()) {
                var target = menu.getTarget(event.getSlot());
                if (target != null) {
                    // Close and teleport outside the click handler, as Paper recommends.
                    plugin.getServer().getScheduler().runTask(plugin, () -> {
                        player.closeInventory();
                        spectators.teleportTo(player, menu.getSessionName(), target);
                    });
                }
            }
            return;
        }
        if (event.getWhoClicked() instanceof Player player) {
            cancelFor(player, event);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof SessionSpectators.TeleportMenu) {
            event.setCancelled(true);
        } else if (event.getWhoClicked() instanceof Player player) {
            cancelFor(player, event);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        cancelFor(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        cancelFor(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            cancelFor(player, event);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickupArrow(PlayerPickupArrowEvent event) {
        cancelFor(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        boolean attackerIsGhost = event instanceof EntityDamageByEntityEvent byEntity && isGhost(attacker(byEntity.getDamager()));
        if (isGhost(event.getEntity()) || attackerIsGhost) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        cancelFor(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        cancelFor(event.getEntity(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        cancelFor(event.getTarget(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onProjectileHit(ProjectileHitEvent event) {
        // A cancelled hit lets the projectile fly through the hidden spectator.
        cancelFor(event.getHitEntity(), event);
    }

    private void cancelFor(Entity entity, Cancellable event) {
        if (isGhost(entity)) {
            event.setCancelled(true);
        }
    }

    private boolean isGhost(Entity entity) {
        return entity instanceof Player player && spectators.isGhost(player.getUniqueId());
    }

    private static Entity attacker(Entity damager) {
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            return shooter;
        }
        return damager;
    }
}
