package com.notgoode.magica;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.explosion.Explosion;
import net.minecraft.world.explosion.ExplosionBehavior;

/** Всё, что меняет блоки. Сундуки, столы и неразрушимые блоки не трогаются. */
final class Terrain {
    private static boolean canEdit(ServerPlayerEntity player, BlockPos pos) {
        ServerWorld world = player.getServerWorld();
        BlockState state = world.getBlockState(pos);
        return !world.isOutOfHeightLimit(pos) && player.canModifyBlocks() && world.canPlayerModifyAt(player, pos)
                && state.getHardness(world, pos) >= 0 && !state.hasBlockEntity()
                && !(state.getBlock() instanceof SpellTableBlock);
    }

    static void explode(ServerPlayerEntity player, Vec3d pos, float power) {
        ServerWorld world = player.getServerWorld();
        if (!player.canModifyBlocks() || !world.canPlayerModifyAt(player, BlockPos.ofFloored(pos))) return;
        ExplosionBehavior behavior = new ExplosionBehavior() {
            // урон наносит само заклинание
            @Override
            public boolean shouldDamage(Explosion explosion, Entity entity) {
                return false;
            }

            @Override
            public boolean canDestroyBlock(Explosion explosion, BlockView view, BlockPos at, BlockState state, float p) {
                return !state.hasBlockEntity() && !(state.getBlock() instanceof SpellTableBlock);
            }
        };
        world.createExplosion(player, null, behavior, pos.x, pos.y, pos.z, power, false,
                World.ExplosionSourceType.TNT);
    }

    static void freezeWater(ServerPlayerEntity player, Vec3d center, int radius) {
        ServerWorld world = player.getServerWorld();
        BlockPos origin = BlockPos.ofFloored(center);
        for (BlockPos pos : BlockPos.iterateOutwards(origin, radius, radius, radius)) {
            if (world.getBlockState(pos).isOf(Blocks.WATER) && pos.getSquaredDistance(origin) <= radius * radius
                    && world.canPlayerModifyAt(player, pos)) {
                world.setBlockState(pos, Blocks.ICE.getDefaultState());
                SpellCaster.spawn(world, ParticleTypes.SNOWFLAKE, pos.toCenterPos().add(0, 0.6, 0), 2, 0.3);
            }
        }
    }

    private static BlockPos lookedAt(ServerPlayerEntity player) {
        return BlockPos.ofFloored(player.raycast(24, 1.0F, false).getPos()
                .add(player.getRotationVec(1.0F).multiply(0.05)));
    }

    static void hill(ServerPlayerEntity player, float power) {
        ServerWorld world = player.getServerWorld();
        BlockPos center = lookedAt(player);
        BlockState ground = world.getBlockState(center);
        if (ground.isAir() || ground.hasBlockEntity() || !ground.getFluidState().isEmpty()) {
            ground = Blocks.DIRT.getDefaultState();
        }
        int height = Math.round(4 * power);
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                int h = (int) Math.round(height - Math.sqrt(x * x + z * z));
                for (int y = 1; y <= h; y++) {
                    BlockPos pos = center.add(x, y, z);
                    if (world.getBlockState(pos).isReplaceable() && canEdit(player, pos)) {
                        world.setBlockState(pos, ground);
                        SpellCaster.spawn(world, ParticleTypes.CAMPFIRE_COSY_SMOKE, pos.toCenterPos(), 1, 0.2);
                    }
                }
            }
        }
        for (LivingEntity target : SpellCaster.around(player, center.toCenterPos(), 4)) {
            target.addVelocity(0, 0.9, 0);
            target.velocityModified = true;
        }
        SpellCaster.play(player, SoundEvents.BLOCK_ROOTED_DIRT_PLACE);
    }

    static void pit(ServerPlayerEntity player, float power) {
        ServerWorld world = player.getServerWorld();
        BlockPos center = lookedAt(player);
        int depth = Math.round(4 * power);
        for (BlockPos pos : BlockPos.iterate(center.add(-2, 1 - depth, -2), center.add(2, 1, 2))) {
            if (!world.getBlockState(pos).isAir() && canEdit(player, pos)) {
                world.breakBlock(pos, false);
            }
        }
        SpellCaster.play(player, SoundEvents.BLOCK_GRAVEL_BREAK);
    }

    static void drill(ServerPlayerEntity player, float power) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);
        for (double d = 1; d <= 9 * power; d++) {
            BlockPos center = BlockPos.ofFloored(player.getEyePos().add(look.multiply(d)));
            for (BlockPos pos : BlockPos.iterate(center.add(-1, -1, -1), center.add(1, 1, 1))) {
                if (!world.getBlockState(pos).isAir() && canEdit(player, pos)) world.breakBlock(pos, true, player);
            }
            SpellCaster.spawn(world, ParticleTypes.CRIT, center.toCenterPos(), 12, 0.6);
        }
        SpellCaster.play(player, SoundEvents.BLOCK_STONE_BREAK);
    }

    static void bridge(ServerPlayerEntity player, float power) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d flat = new Vec3d(look.x, 0, look.z).normalize();
        Vec3d side = new Vec3d(-flat.z, 0, flat.x);
        for (double d = 0; d <= 20 * power; d += 0.5) {
            for (double s = -0.5; s <= 0.5; s += 0.5) {
                BlockPos pos = BlockPos.ofFloored(player.getPos().add(flat.multiply(d)).add(side.multiply(s))
                        .add(0, -0.5, 0));
                if (world.getBlockState(pos).isReplaceable() && canEdit(player, pos)) {
                    world.setBlockState(pos, Blocks.COBBLESTONE.getDefaultState());
                    SpellCaster.spawn(world, ParticleTypes.END_ROD, pos.toCenterPos().add(0, 0.7, 0), 1, 0.2);
                }
            }
        }
        SpellCaster.play(player, SoundEvents.BLOCK_STONE_PLACE);
    }

    static void flatten(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        BlockPos feet = player.getBlockPos();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                if (x * x + z * z > 36) continue;
                for (int y = 5; y >= 0; y--) {
                    BlockPos pos = feet.add(x, y, z);
                    if (!world.getBlockState(pos).isAir() && canEdit(player, pos)) world.breakBlock(pos, true, player);
                }
                BlockPos floor = feet.add(x, -1, z);
                if (world.getBlockState(floor).isReplaceable() && canEdit(player, floor)) {
                    world.setBlockState(floor, Blocks.DIRT.getDefaultState());
                }
            }
        }
        SpellCaster.spawn(world, ParticleTypes.CLOUD, player.getPos().add(0, 0.5, 0), 120, 3);
        SpellCaster.play(player, SoundEvents.ITEM_SHOVEL_FLATTEN);
    }

    /** Вырывает блоки из земли и подбрасывает их. */
    static void quake(ServerPlayerEntity player, float power) {
        ServerWorld world = player.getServerWorld();
        BlockPos center = lookedAt(player);
        int launched = 0;
        for (int x = -4; x <= 4 && launched < 45; x++) {
            for (int z = -4; z <= 4 && launched < 45; z++) {
                if (world.random.nextInt(3) != 0) continue;
                for (int y = 2; y >= -2; y--) {
                    BlockPos pos = center.add(x, y, z);
                    BlockState state = world.getBlockState(pos);
                    if (state.isSolidBlock(world, pos) && world.getBlockState(pos.up()).isReplaceable()
                            && canEdit(player, pos)) {
                        FallingBlockEntity block = FallingBlockEntity.spawnFromBlock(world, pos, state);
                        block.setVelocity(0, (0.5 + world.random.nextDouble() * 0.4) * power, 0);
                        block.velocityModified = true;
                        launched++;
                        break;
                    }
                }
            }
        }
        for (LivingEntity target : SpellCaster.around(player, center.toCenterPos(), 6)) {
            SpellCaster.damage(player, target, 7 * power);
            target.addVelocity(0, 0.7, 0);
            target.velocityModified = true;
        }
        SpellCaster.spawn(world, ParticleTypes.EXPLOSION, center.toCenterPos().add(0, 1, 0), 12, 3);
        SpellCaster.play(player, SoundEvents.ENTITY_WARDEN_DIG);
    }

    private Terrain() {}
}
