package com.ohacd.matchbox.game.session;

import com.ohacd.matchbox.game.utils.PlayerNameUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tracks session spectators on the server thread.
 *
 * <p>Spectators stay in adventure mode with flight, are hidden from every other player, and
 * carry a compass that opens a teleport menu of the session's live players. This applies to
 * players watching through {@code /mb spectate} and to eliminated participants.</p>
 */
public final class SessionSpectators implements Listener {
    /** Hotbar slot that holds the spectator compass. */
    public static final int COMPASS_SLOT = 8;
    static final NamespacedKey COMPASS_KEY = Objects.requireNonNull(NamespacedKey.fromString("matchbox:spectator_compass"));

    private record ReturnState(String sessionName, Location location, GameMode gameMode,
                               ItemStack[] contents, boolean allowFlight, boolean flying) {}

    /** Inventory holder for the teleport menu; maps menu slots to live player IDs. */
    public static final class TeleportMenu implements InventoryHolder {
        private final String sessionName;
        private final List<UUID> targets;
        private Inventory inventory;

        private TeleportMenu(String sessionName, List<UUID> targets) {
            this.sessionName = sessionName;
            this.targets = List.copyOf(targets);
        }

        public String getSessionName() {
            return sessionName;
        }

        public UUID getTarget(int slot) {
            return slot >= 0 && slot < targets.size() ? targets.get(slot) : null;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    // Chat reads command-watcher membership off-thread; spectator mutations remain on the server thread.
    private final Map<UUID, ReturnState> spectators = new ConcurrentHashMap<>();
    private final Map<UUID, String> ghosts = new HashMap<>();
    private final Plugin plugin;
    private final Function<String, List<Player>> liveTargets;

    /**
     * @param plugin      owner of the visibility changes
     * @param liveTargets returns the online live players of a session, in menu order
     */
    public SessionSpectators(Plugin plugin, Function<String, List<Player>> liveTargets) {
        this.plugin = plugin;
        this.liveTargets = liveTargets;
    }

    /** Returns true if the player watches through {@code /mb spectate}. */
    public boolean contains(UUID playerId) {
        return playerId != null && spectators.containsKey(playerId);
    }

    /** Returns the session the player watches through {@code /mb spectate}, or null. */
    public String getWatchedSessionName(UUID playerId) {
        ReturnState state = playerId == null ? null : spectators.get(playerId);
        return state == null ? null : state.sessionName();
    }

    /** Returns a snapshot of the command watchers of this session, excluding eliminated participants. */
    public Set<UUID> getWatchingPlayerIds(String sessionName) {
        return spectators.entrySet().stream()
            .filter(entry -> sessionName.equals(entry.getValue().sessionName()))
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    }

    /** Returns true for any spectator, including eliminated participants. */
    public boolean isGhost(UUID playerId) {
        return playerId != null && ghosts.containsKey(playerId);
    }

    /** Returns the session a spectator watches, or null. */
    public String getSessionName(UUID playerId) {
        return playerId == null ? null : ghosts.get(playerId);
    }

    public boolean enter(Player player, String sessionName, Location arena) {
        ReturnState original = new ReturnState(sessionName, player.getLocation(), player.getGameMode(),
            copy(player.getInventory().getContents()), player.getAllowFlight(), player.isFlying());
        if (!player.teleport(arena)) {
            player.sendMessage("§cCould not teleport you to session '" + sessionName + "'.");
            return false;
        }
        spectators.put(player.getUniqueId(), original);
        if (!makeGhost(player, sessionName)) {
            player.sendMessage("§cCould not enter spectator mode.");
            restore(player, original, true);
            return false;
        }
        player.sendMessage("§aYou are now spectating '" + sessionName + "'. Right-click the compass to teleport to players. Use /mb leave to return.");
        return true;
    }

    /**
     * Turns a player into a hidden, flying spectator of the session. Callers own restoring
     * the player's previous inventory and game mode.
     *
     * @return false if the player could not be put in adventure mode
     */
    public boolean makeGhost(Player player, String sessionName) {
        player.setGameMode(GameMode.ADVENTURE);
        if (player.getGameMode() != GameMode.ADVENTURE) {
            return false;
        }
        ghosts.put(player.getUniqueId(), sessionName);
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        inventory.setItem(COMPASS_SLOT, createCompass());
        inventory.setHeldItemSlot(COMPASS_SLOT);
        player.setAllowFlight(true);
        player.setFlying(true);
        player.setCollidable(false);
        player.setFireTicks(0);
        hideFromOthers(player);
        return true;
    }

    /** Makes a spectator visible again and removes the compass and flight. */
    public void clearGhost(Player player) {
        if (ghosts.remove(player.getUniqueId()) == null) {
            return;
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) {
                viewer.showPlayer(plugin, player);
            }
        }
        player.setCollidable(true);
        player.setFlying(false);
        player.setAllowFlight(false);
        removeCompass(player);
    }

    /** Returns true if the player has no spectator state left to restore. */
    public boolean leave(Player player) {
        ReturnState original = spectators.get(player.getUniqueId());
        if (original == null) {
            return true;
        }
        if (!restore(player, original, true)) {
            return false;
        }
        player.sendMessage("§aYou stopped spectating '" + original.sessionName() + "'.");
        return true;
    }

    public void endSession(String sessionName) {
        for (UUID playerId : List.copyOf(ghosts.keySet())) {
            if (!sessionName.equals(ghosts.get(playerId))) {
                continue;
            }
            Player player = Bukkit.getPlayer(playerId);
            if (spectators.containsKey(playerId)) {
                if (player != null) {
                    leave(player);
                }
            } else if (player != null) {
                clearGhost(player);
            } else {
                ghosts.remove(playerId);
            }
        }
    }

    /** Opens the teleport menu, or explains that nobody is left to watch. */
    public void openTeleportMenu(Player spectator) {
        String sessionName = getSessionName(spectator.getUniqueId());
        if (sessionName == null) {
            return;
        }
        List<Player> targets = liveTargets.apply(sessionName);
        if (targets.isEmpty()) {
            spectator.sendMessage("§cThere are no live players to teleport to.");
            return;
        }
        List<Player> shown = targets.subList(0, Math.min(targets.size(), 54));
        TeleportMenu menu = new TeleportMenu(sessionName, shown.stream().map(Player::getUniqueId).toList());
        int size = Math.max(9, (shown.size() + 8) / 9 * 9);
        Inventory inventory = Bukkit.createInventory(menu, size, Component.text("Teleport to a player"));
        menu.inventory = inventory;
        for (int slot = 0; slot < shown.size(); slot++) {
            inventory.setItem(slot, createHead(shown.get(slot)));
        }
        spectator.openInventory(inventory);
    }

    /** Teleports a spectator to a live player of the session they watch. */
    public boolean teleportTo(Player spectator, String sessionName, UUID targetId) {
        if (targetId == null || !sessionName.equals(getSessionName(spectator.getUniqueId()))) {
            return false;
        }
        Player target = liveTargets.apply(sessionName).stream()
            .filter(candidate -> candidate.getUniqueId().equals(targetId))
            .findFirst().orElse(null);
        if (target == null) {
            spectator.sendMessage("§cThat player is no longer in the game.");
            return false;
        }
        if (!spectator.teleport(target.getLocation())) {
            spectator.sendMessage("§cCould not teleport you to " + PlayerNameUtils.displayName(target) + ".");
            return false;
        }
        spectator.setAllowFlight(true);
        spectator.setFlying(true);
        spectator.sendMessage("§aTeleported to " + PlayerNameUtils.displayName(target) + ".");
        return true;
    }

    public static boolean isCompass(ItemStack item) {
        if (item == null || item.getType() != Material.COMPASS) {
            return false;
        }
        var data = item.getPersistentDataContainer();
        return data != null && data.has(COMPASS_KEY, PersistentDataType.BOOLEAN);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        leave(player);
        if (isGhost(player.getUniqueId())) {
            // Viewers keep per-player hide state while online; reveal now and hide again on rejoin.
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (!viewer.equals(player)) {
                    viewer.showPlayer(plugin, player);
                }
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Retry if another plugin blocked the return teleport or mode change on quit.
        leave(player);
        if (isGhost(player.getUniqueId())) {
            makeGhost(player, ghosts.get(player.getUniqueId()));
        } else {
            removeCompass(player);
        }
        for (UUID ghostId : ghosts.keySet()) {
            Player ghost = Bukkit.getPlayer(ghostId);
            if (ghost != null && !ghost.equals(player)) {
                player.hidePlayer(plugin, ghost);
            }
        }
    }

    private void hideFromOthers(Player player) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) {
                viewer.hidePlayer(plugin, player);
            }
        }
    }

    private boolean restore(Player player, ReturnState original, boolean returnToLocation) {
        if (returnToLocation && (!original.location().isWorldLoaded() || !player.teleport(original.location()))) {
            return restoreFailed(player, "return teleport failed");
        }
        player.setGameMode(original.gameMode());
        if (player.getGameMode() != original.gameMode()) {
            return restoreFailed(player, "game mode change failed");
        }
        clearGhost(player);
        player.getInventory().setContents(original.contents());
        player.setAllowFlight(original.allowFlight());
        player.setFlying(original.allowFlight() && original.flying());
        spectators.remove(player.getUniqueId());
        return true;
    }

    private boolean restoreFailed(Player player, String reason) {
        plugin.getLogger().warning("Could not restore spectator " + player.getName() + ": " + reason);
        player.sendMessage("§cCould not return you to your previous location and game mode. Try /mb leave again or contact an admin.");
        return false;
    }

    private static void removeCompass(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        if (contents == null) {
            return;
        }
        for (int slot = 0; slot < contents.length; slot++) {
            if (isCompass(contents[slot])) {
                inventory.setItem(slot, null);
            }
        }
    }

    private static ItemStack[] copy(ItemStack[] contents) {
        if (contents == null) {
            return new ItemStack[0];
        }
        ItemStack[] copy = new ItemStack[contents.length];
        for (int slot = 0; slot < contents.length; slot++) {
            copy[slot] = contents[slot] == null ? null : contents[slot].clone();
        }
        return copy;
    }

    private static ItemStack createCompass() {
        ItemStack compass = new ItemStack(Material.COMPASS);
        compass.editMeta(meta -> {
            meta.displayName(Component.text("Teleport to a player", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Right-click to choose a live player", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            meta.getPersistentDataContainer().set(COMPASS_KEY, PersistentDataType.BOOLEAN, true);
        });
        return compass;
    }

    private static ItemStack createHead(Player target) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, meta -> {
            meta.setOwningPlayer(target);
            meta.displayName(Component.text(PlayerNameUtils.displayName(target), NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            if (!PlayerNameUtils.displayName(target).equals(target.getName())) {
                lore.add(Component.text(target.getName(), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            lore.add(Component.text("Click to teleport", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
        });
        return head;
    }
}
