package com.notgoode.magica;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public class ConstructorBlock extends SpellTableBlock {
    public ConstructorBlock(Settings settings) {
        super(settings);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (player instanceof ServerPlayerEntity sp) {
            ServerPlayNetworking.send(sp, new ConstructorSyncPayload(
                    ConstructorStorage.get(sp.getServer()).of(sp.getUuid()), true, pos));
        }
        return ActionResult.success(world.isClient);
    }
}
