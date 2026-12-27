package com.ohacd.matchbox.game.phase;

import com.ohacd.matchbox.game.SessionGameContext;
import com.ohacd.matchbox.game.utils.GamePhase;
import com.ohacd.matchbox.game.utils.Managers.NameTagManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Shows session-only overhead names for live players during Discussion and Voting.
 */
public final class DiscussionNameTags {
    private final Plugin plugin;
    private final Function<Player, Component> name;
    private final Function<UUID, String> spectatorSession;
    private final Map<String, SessionTags> sessions = new HashMap<>();

    public DiscussionNameTags(Plugin plugin, Function<Player, Component> name, Function<UUID, String> spectatorSession) {
        this.plugin = plugin;
        this.name = name;
        this.spectatorSession = spectatorSession;
    }

    public void start(SessionGameContext context) {
        if (!showsNames(context)) {
            return;
        }
        sessions.computeIfAbsent(context.getSessionName(), sessionName -> {
            Map<UUID, Tag> tags = new HashMap<>();
            BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> refresh(context, tags), 1L, 1L);
            return new SessionTags(task, tags);
        });
    }

    public void stop(String sessionName) {
        SessionTags session = sessions.remove(sessionName);
        if (session != null) {
            session.remove();
        }
    }

    public void clear() {
        sessions.values().forEach(SessionTags::remove);
        sessions.clear();
    }

    private void refresh(SessionGameContext context, Map<UUID, Tag> tags) {
        String sessionName = context.getSessionName();
        if (!showsNames(context)) {
            stop(sessionName);
            return;
        }
        Set<UUID> alive = context.getGameState().getAlivePlayerIds();
        List<Player> players = new ArrayList<>();
        List<Player> viewers = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (alive.contains(id) && !player.isDead()) {
                players.add(player);
                viewers.add(player);
            } else if (sessionName.equals(spectatorSession.apply(id))) {
                viewers.add(player);
            }
        }

        Set<UUID> liveTargets = new HashSet<>();
        for (Player player : players) {
            UUID id = player.getUniqueId();
            liveTargets.add(id);
            Tag tag = tags.get(id);
            Location position = player.getEyeLocation().add(0, 0.55, 0);
            position.setYaw(0);
            position.setPitch(0);
            Component text = name.apply(player);
            if (tag == null || !tag.display().isValid() || !tag.display().getWorld().equals(position.getWorld())) {
                if (tag != null) {
                    tag.display().remove();
                }
                // Player renderers ignore custom entity names; keep the account tag hidden.
                NameTagManager.hideNameTag(player, sessionName);
                TextDisplay display = position.getWorld().spawn(position, TextDisplay.class, entity -> {
                    entity.setVisibleByDefault(false);
                    entity.setPersistent(false);
                    entity.setBillboard(Display.Billboard.CENTER);
                    entity.setTeleportDuration(1);
                    entity.text(text);
                });
                tag = new Tag(display, new HashSet<>());
                tags.put(id, tag);
            } else {
                if (!position.equals(tag.display().getLocation()) && !tag.display().teleport(position)) {
                    plugin.getLogger().warning("Failed to move discussion nametag for " + player.getName());
                    tag.display().remove();
                    tags.remove(id);
                    continue;
                }
                if (!text.equals(tag.display().text())) {
                    tag.display().text(text);
                }
            }
            updateViewers(tag, player, viewers);
        }
        tags.keySet().removeIf(id -> {
            if (liveTargets.contains(id)) {
                return false;
            }
            tags.get(id).display().remove();
            return true;
        });
    }

    private static boolean showsNames(SessionGameContext context) {
        GamePhase phase = context.getPhaseManager().getCurrentPhase();
        return phase == GamePhase.DISCUSSION || phase == GamePhase.VOTING;
    }

    private void updateViewers(Tag tag, Player target, List<Player> viewers) {
        Set<Player> current = new HashSet<>();
        for (Player viewer : viewers) {
            if (!viewer.equals(target) && viewer.getWorld().equals(target.getWorld()) && viewer.canSee(target)) {
                current.add(viewer);
                if (!tag.viewers().contains(viewer)) {
                    viewer.showEntity(plugin, tag.display());
                }
            }
        }
        for (Player previous : tag.viewers()) {
            if (!current.contains(previous) && previous.isOnline()) {
                previous.hideEntity(plugin, tag.display());
            }
        }
        tag.viewers().clear();
        tag.viewers().addAll(current);
    }

    private record Tag(TextDisplay display, Set<Player> viewers) {}

    private record SessionTags(BukkitTask task, Map<UUID, Tag> tags) {
        void remove() {
            task.cancel();
            tags.values().forEach(tag -> tag.display().remove());
        }
    }
}
