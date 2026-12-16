package com.notgoode.magica;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Столпы и сложные заклинания игроков сохраняются вместе с миром. */
public class ConstructorStorage extends PersistentState {
    private static final Type<ConstructorStorage> TYPE =
            new Type<>(ConstructorStorage::new, ConstructorStorage::read, null);
    private final Map<String, String> players = new HashMap<>();

    public static ConstructorStorage get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "magica_constructor");
    }

    private static ConstructorStorage read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        ConstructorStorage storage = new ConstructorStorage();
        for (String key : nbt.getKeys()) storage.players.put(key, nbt.getString(key));
        return storage;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        players.forEach(nbt::putString);
        return nbt;
    }

    public String of(UUID player) {
        return players.getOrDefault(player.toString(), "");
    }

    public void set(UUID player, String data) {
        players.put(player.toString(), data);
        markDirty();
    }
}
