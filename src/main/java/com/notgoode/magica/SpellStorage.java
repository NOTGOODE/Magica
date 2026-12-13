package com.notgoode.magica;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Свои заклинания игроков сохраняются вместе с миром. */
public class SpellStorage extends PersistentState {
    private static final Type<SpellStorage> TYPE = new Type<>(SpellStorage::new, SpellStorage::read, null);
    private final Map<String, String> players = new HashMap<>();

    public static SpellStorage get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "magica_spells");
    }

    private static SpellStorage read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        SpellStorage storage = new SpellStorage();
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

    public void set(UUID player, String spells) {
        players.put(player.toString(), spells);
        markDirty();
    }
}
