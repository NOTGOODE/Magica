package com.notgoode.magica;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Сервер -> клиент: текущая мана. */
public record ManaPayload(int mana, int max) implements CustomPayload {
    public static final CustomPayload.Id<ManaPayload> ID =
            new CustomPayload.Id<>(Identifier.of(Magica.MOD_ID, "mana"));
    public static final PacketCodec<RegistryByteBuf, ManaPayload> CODEC =
            PacketCodec.tuple(PacketCodecs.INTEGER, ManaPayload::mana,
                    PacketCodecs.INTEGER, ManaPayload::max, ManaPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
