package com.notgoode.magica;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Алтарь маны: работает только внутри построенной структуры. Каждый уровень стоит монеты магии. */
public class AltarBlock extends Block {
    public static final int MAX_LEVEL = 10;
    public static final int MANA_PER_LEVEL = 15;

    public AltarBlock(Settings settings) {
        super(settings);
    }

    static boolean built(World world, BlockPos center) {
        for (int sx = -2; sx <= 2; sx += 4) {
            for (int sz = -2; sz <= 2; sz += 4) {
                BlockPos base = center.add(sx, 0, sz);
                if (!world.getBlockState(base).isOf(Blocks.CRYING_OBSIDIAN)
                        || !world.getBlockState(base.up()).isOf(Blocks.CRYING_OBSIDIAN)
                        || !world.getBlockState(base.up(2)).isOf(Blocks.AMETHYST_BLOCK)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!(player instanceof ServerPlayerEntity sp)) return ActionResult.success(true);
        if (!built(world, pos)) {
            msg(sp, "§cАлтарь не работает. Постройте 4 колонны по углам квадрата 5×5 вокруг него: "
                    + "2 плачущего обсидиана и аметистовый блок сверху (3 блока высотой, на одном уровне с алтарём).");
            return ActionResult.SUCCESS;
        }
        ManaStorage storage = ManaStorage.get(sp.getServer());
        int level = storage.level(sp.getUuid());
        if (level >= MAX_LEVEL) {
            msg(sp, "§6Алтарь отдал всё, что мог. Максимальная мана: " + (100 + MANA_PER_LEVEL * level));
            return ActionResult.SUCCESS;
        }
        int price = 10 * (level + 1);
        if (!sp.isCreative() && !SpellTable.pay(sp.getInventory(), price)) {
            msg(sp, "Уровень маны " + level + "/" + MAX_LEVEL + ". Следующий уровень: " + price
                    + " монет магии (у вас " + sp.getInventory().count(Magica.MAGIC_COIN) + ")");
            return ActionResult.SUCCESS;
        }
        storage.set(sp.getUuid(), level + 1);
        SpellCaster.resend(sp.getUuid());
        msg(sp, "§dАлтарь принял дар! Максимальная мана: " + (100 + MANA_PER_LEVEL * (level + 1))
                + " (уровень " + (level + 1) + "/" + MAX_LEVEL + ")");
        var serverWorld = sp.getServerWorld();
        SpellCaster.spawn(serverWorld, ParticleTypes.ENCHANT, pos.toCenterPos().add(0, 1, 0), 120, 1.2);
        SpellCaster.spawn(serverWorld, ParticleTypes.END_ROD, pos.toCenterPos().add(0, 1.5, 0), 40, 0.5);
        SpellCaster.play(sp, SoundEvents.BLOCK_BEACON_POWER_SELECT);
        return ActionResult.SUCCESS;
    }

    private static void msg(ServerPlayerEntity player, String text) {
        player.sendMessage(Text.literal(text), false);
    }
}
