package com.ohacd.matchbox.utils;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.key.Key;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Test-only {@link RegistryAccess} loaded by Paper through {@code ServiceLoader}
 * (see {@code META-INF/services}). Without it, touching registry-backed constants such as
 * {@link PotionEffectType#BLINDNESS} fails with "No RegistryAccess implementation found".
 * Mob effects resolve to one stable mock per key so tests can verify the exact constant.
 */
public final class TestRegistryAccess implements RegistryAccess {
    private final Map<Object, Registry<?>> registries = new ConcurrentHashMap<>();

    @Override
    public <T extends Keyed> Registry<T> getRegistry(Class<T> type) {
        return registry(type, type);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Keyed> Registry<T> getRegistry(RegistryKey<T> key) {
        Class<T> type = key == RegistryKey.MOB_EFFECT ? (Class<T>) PotionEffectType.class : null;
        return registry(key, type);
    }

    @SuppressWarnings("unchecked")
    private <T extends Keyed> Registry<T> registry(Object id, Class<T> type) {
        return (Registry<T>) registries.computeIfAbsent(id, ignored -> createRegistry(type));
    }

    private static <T extends Keyed> Registry<T> createRegistry(Class<T> type) {
        @SuppressWarnings("unchecked")
        Registry<T> registry = mock(Registry.class);
        if (type == null) {
            return registry;
        }
        Map<String, T> entries = new ConcurrentHashMap<>();
        when(registry.getOrThrow(any(Key.class)))
            .thenAnswer(call -> entries.computeIfAbsent(call.<Key>getArgument(0).asString(), k -> mock(type)));
        when(registry.get(any(NamespacedKey.class)))
            .thenAnswer(call -> entries.computeIfAbsent(call.<NamespacedKey>getArgument(0).asString(), k -> mock(type)));
        return registry;
    }
}
