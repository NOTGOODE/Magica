package com.notgoode.magica;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Клиент -> сервер: создать заклинание (пустые actions — удалить). */
public record TablePayload(BlockPos pos, String word, String actions) implements CustomPayload {
    public static final CustomPayload.Id<TablePayload> ID =
            new CustomPayload.Id<>(Identifier.of(Magica.MOD_ID, "table"));
    public static final PacketCodec<RegistryByteBuf, TablePayload> CODEC = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, TablePayload::pos,
            PacketCodecs.STRING, TablePayload::word,
            PacketCodecs.STRING, TablePayload::actions,
            TablePayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
