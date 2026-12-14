package com.notgoode.magica;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Сервер -> клиент: список своих заклинаний и, если нужно, открыть стол. */
public record SyncPayload(String spells, boolean open, BlockPos pos) implements CustomPayload {
    public static final CustomPayload.Id<SyncPayload> ID =
            new CustomPayload.Id<>(Identifier.of(Magica.MOD_ID, "sync"));
    public static final PacketCodec<RegistryByteBuf, SyncPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.string(262144), SyncPayload::spells,
            PacketCodecs.BOOL, SyncPayload::open,
            BlockPos.PACKET_CODEC, SyncPayload::pos,
            SyncPayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
