package com.notgoode.magica;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Уровни максимальной маны игроков (качаются у алтаря). */
public class ManaStorage extends PersistentState {
    private static final Type<ManaStorage> TYPE = new Type<>(ManaStorage::new, ManaStorage::read, null);
    private final Map<String, Integer> levels = new HashMap<>();

    public static ManaStorage get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "magica_mana");
    }

    private static ManaStorage read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        ManaStorage storage = new ManaStorage();
        for (String key : nbt.getKeys()) storage.levels.put(key, nbt.getInt(key));
        return storage;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        levels.forEach(nbt::putInt);
        return nbt;
    }

    public int level(UUID player) {
        return levels.getOrDefault(player.toString(), 0);
    }

    public void set(UUID player, int level) {
        levels.put(player.toString(), level);
        markDirty();
    }
}
