package com.notgoode.magica;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Сервер -> клиент: данные конструктора и, если нужно, открыть стол. */
public record ConstructorSyncPayload(String data, boolean open, BlockPos pos) implements CustomPayload {
    public static final CustomPayload.Id<ConstructorSyncPayload> ID =
            new CustomPayload.Id<>(Identifier.of(Magica.MOD_ID, "constructor_sync"));
    public static final PacketCodec<RegistryByteBuf, ConstructorSyncPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.string(262144), ConstructorSyncPayload::data,
            PacketCodecs.BOOL, ConstructorSyncPayload::open,
            BlockPos.PACKET_CODEC, ConstructorSyncPayload::pos,
            ConstructorSyncPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
