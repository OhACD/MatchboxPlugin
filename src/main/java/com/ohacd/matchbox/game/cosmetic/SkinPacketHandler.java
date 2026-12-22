package com.ohacd.matchbox.game.cosmetic;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.wrappers.EnumWrappers;
import com.comphenix.protocol.wrappers.PlayerInfoData;
import com.comphenix.protocol.wrappers.WrappedGameProfile;
import com.comphenix.protocol.wrappers.WrappedSignedProperty;
import com.google.common.collect.Multimap;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Holds every ProtocolLib reference used for skin overrides.
 *
 * This class is only loaded when ProtocolLib is enabled, so {@link SkinManager}
 * keeps working on servers without ProtocolLib (direct profile skin updates).
 */
final class SkinPacketHandler {
    private final Plugin plugin;
    private final Map<UUID, SkinManager.SkinData> assignedSkins;
    private final Set<UUID> discussionOriginalView;
    private final ProtocolManager protocolManager;
    private final boolean active;

    SkinPacketHandler(Plugin plugin,
                      Map<UUID, SkinManager.SkinData> assignedSkins,
                      Set<UUID> discussionOriginalView) {
        this.plugin = plugin;
        this.assignedSkins = assignedSkins;
        this.discussionOriginalView = discussionOriginalView;

        ProtocolManager manager = null;
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("ProtocolLib")) {
                manager = ProtocolLibrary.getProtocolManager();
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[SkinManager] ProtocolLib not available for packet skins: " + t.getMessage());
        }
        this.protocolManager = manager;
        this.active = manager != null;

        if (active) {
            registerPacketListener();
        }
    }

    boolean isActive() {
        return active;
    }

    private void registerPacketListener() {
        PacketType[] packetTypes = resolvePlayerInfoPacketTypes();
        if (packetTypes.length == 0) {
            plugin.getLogger().warning("[SkinManager] No supported player-info packet types found. Skin packet overrides disabled.");
            return;
        }

        PacketAdapter adapter = new PacketAdapter(plugin, ListenerPriority.NORMAL, packetTypes) {
            @Override
            public void onPacketSending(PacketEvent event) {
                if (event == null || event.getPacket() == null) {
                    return;
                }
                try {
                    rewritePlayerInfoPacket(event.getPacket());
                } catch (Exception e) {
                    plugin.getLogger().warning("[SkinManager] Failed to rewrite PLAYER_INFO packet: " + e.getMessage());
                }
            }
        };
        protocolManager.addPacketListener(adapter);
        plugin.getLogger().info("[SkinManager] Listening for packet skin rewrites on " + packetTypes.length + " player-info packet type(s).");
    }

    private PacketType[] resolvePlayerInfoPacketTypes() {
        List<PacketType> types = new ArrayList<>(2);

        PacketType playerInfo = resolvePlayerInfoPacketType("PLAYER_INFO");
        if (playerInfo != null) {
            types.add(playerInfo);
        }

        PacketType playerInfoUpdate = resolvePlayerInfoPacketType("PLAYER_INFO_UPDATE");
        if (playerInfoUpdate != null && !types.contains(playerInfoUpdate)) {
            types.add(playerInfoUpdate);
        }

        return types.toArray(new PacketType[0]);
    }

    private PacketType resolvePlayerInfoPacketType(String fieldName) {
        try {
            Field field = PacketType.Play.Server.class.getField(fieldName);
            Object value = field.get(null);
            if (value instanceof PacketType packetType) {
                return packetType;
            }
        } catch (NoSuchFieldException ignored) {
            // Packet not present on this ProtocolLib version.
        } catch (Exception e) {
            plugin.getLogger().warning("[SkinManager] Failed to resolve packet type '" + fieldName + "': " + e.getMessage());
        }
        return null;
    }

    private void rewritePlayerInfoPacket(PacketContainer packet) {
        if (!isAddPlayerAction(packet)) {
            return;
        }

        if (packet.getPlayerInfoDataLists().size() <= 0) {
            return;
        }

        List<PlayerInfoData> entries = packet.getPlayerInfoDataLists().read(0);
        if (entries == null || entries.isEmpty()) {
            return;
        }

        boolean changed = false;
        List<PlayerInfoData> rewritten = new ArrayList<>(entries.size());

        for (PlayerInfoData entry : entries) {
            PlayerInfoData updated = rewriteEntry(entry);
            rewritten.add(updated);
            if (updated != entry) {
                changed = true;
            }
        }

        if (changed) {
            packet.getPlayerInfoDataLists().write(0, rewritten);
        }
    }

    private boolean isAddPlayerAction(PacketContainer packet) {
        if (packet.getPlayerInfoActions().size() > 0) {
            Set<EnumWrappers.PlayerInfoAction> actions = packet.getPlayerInfoActions().read(0);
            return actions != null && actions.contains(EnumWrappers.PlayerInfoAction.ADD_PLAYER);
        }
        if (packet.getPlayerInfoAction().size() > 0) {
            EnumWrappers.PlayerInfoAction action = packet.getPlayerInfoAction().read(0);
            return action == EnumWrappers.PlayerInfoAction.ADD_PLAYER;
        }
        return false;
    }

    private PlayerInfoData rewriteEntry(PlayerInfoData entry) {
        if (entry == null) {
            return entry;
        }

        WrappedGameProfile sourceProfile = entry.getProfile();
        if (sourceProfile == null) {
            return entry;
        }

        UUID profileId = entry.getProfileId();
        if (profileId == null) {
            profileId = sourceProfile.getUUID();
        }
        if (profileId == null || discussionOriginalView.contains(profileId)) {
            return entry;
        }

        SkinManager.SkinData skinData = assignedSkins.get(profileId);
        if (skinData == null) {
            return entry;
        }

        WrappedGameProfile updatedProfile = cloneWithSkin(sourceProfile, skinData);
        return new PlayerInfoData(
            profileId,
            entry.getLatency(),
            entry.isListed(),
            entry.getGameMode(),
            updatedProfile,
            entry.getDisplayName(),
            entry.isShowHat(),
            entry.getListOrder(),
            entry.getRemoteChatSessionData()
        );
    }

    private WrappedGameProfile cloneWithSkin(WrappedGameProfile source, SkinManager.SkinData skinData) {
        WrappedGameProfile clone = new WrappedGameProfile(source.getUUID(), source.getName());
        Multimap<String, WrappedSignedProperty> sourceProperties = source.getProperties();
        Multimap<String, WrappedSignedProperty> cloneProperties = clone.getProperties();

        for (Map.Entry<String, WrappedSignedProperty> property : sourceProperties.entries()) {
            if ("textures".equalsIgnoreCase(property.getKey())) {
                continue;
            }
            cloneProperties.put(property.getKey(), property.getValue());
        }

        if (skinData.value() != null && !skinData.value().isBlank()) {
            cloneProperties.put(
                "textures",
                new WrappedSignedProperty("textures", skinData.value(), skinData.signature() != null ? skinData.signature() : "")
            );
        }

        return clone;
    }
}
