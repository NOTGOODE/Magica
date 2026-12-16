package com.notgoode.magica;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Клиент -> сервер: действие в конструкторе. */
public record ConstructorPayload(BlockPos pos, String op, String a, String b, String c) implements CustomPayload {
    public static final CustomPayload.Id<ConstructorPayload> ID =
            new CustomPayload.Id<>(Identifier.of(Magica.MOD_ID, "constructor"));
    public static final PacketCodec<RegistryByteBuf, ConstructorPayload> CODEC = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, ConstructorPayload::pos,
            PacketCodecs.STRING, ConstructorPayload::op,
            PacketCodecs.STRING, ConstructorPayload::a,
            PacketCodecs.STRING, ConstructorPayload::b,
            PacketCodecs.STRING, ConstructorPayload::c,
            ConstructorPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
