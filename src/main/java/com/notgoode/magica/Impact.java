package com.notgoode.magica;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.Fertilizable;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.BoneMealItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.EntityTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Что стихия делает с местом попадания: вода в кратере, огонь, лёд, лианы и так далее. */
final class Impact {
    private static final int LIMIT = 220;

    private interface Cell {
        void at(BlockPos surface, int dx, int dz);
    }

    static double radius(Spell spell, float power) {
        double base = switch (spell) {
            case BLAST, METEOR -> 3.5;
            case STARFALL, WAVE, NOVA, QUAKE, FLATTEN, GRAVITY -> 5;
            case BLACK_HOLE, SPIKES, POISON, DOME, HILL, PIT, ZONE, TORNADO, FLASH, GROW, TIME_STOP -> 3.5;
            case DRILL, BRIDGE, FLAME, GUST, LASER -> 2.5;
            default -> 2;
        };
        return base * Math.min(2.0, 0.7 + 0.3 * power);
    }

    static net.minecraft.block.BlockState wallState(Element element) {
        if (element == null) return Blocks.COBBLESTONE.getDefaultState();
        return switch (element) {
            case FIRE, MAGMA -> Blocks.MAGMA_BLOCK.getDefaultState();
            case WATER -> Blocks.PRISMARINE.getDefaultState();
            case AIR -> Blocks.WHITE_STAINED_GLASS.getDefaultState();
            case EARTH -> Blocks.MOSSY_COBBLESTONE.getDefaultState();
            case LIGHTNING -> Blocks.COPPER_BLOCK.getDefaultState();
            case ICE -> Blocks.ICE.getDefaultState();
            case SHADOW -> Blocks.OBSIDIAN.getDefaultState();
            case NATURE -> Blocks.MOSS_BLOCK.getDefaultState();
            case LIGHT -> Blocks.SEA_LANTERN.getDefaultState();
        };
    }

    /** Верхний твёрдый блок колонки рядом с высотой y. */
    static BlockPos surface(ServerWorld world, int x, int y, int z) {
        for (int dy = 4; dy >= -10; dy--) {
            BlockPos pos = new BlockPos(x, y + dy, z);
            if (world.getBlockState(pos).isSolidBlock(world, pos) && world.getBlockState(pos.up()).isReplaceable()) {
                return pos;
            }
        }
        return null;
    }

    private static void cells(ServerWorld world, BlockPos center, int r, Cell cell) {
        int used = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                BlockPos surface = surface(world, center.getX() + dx, center.getY(), center.getZ() + dz);
                if (surface != null && used++ < LIMIT) cell.at(surface, dx, dz);
            }
        }
    }

    /** Эффекты для заклинаний, которые усиливают самого заклинателя. */
    static void buff(ServerPlayerEntity player, Element element, int ticks) {
        switch (element) {
            case FIRE -> {
                add(player, StatusEffects.FIRE_RESISTANCE, ticks, 0);
                add(player, StatusEffects.STRENGTH, ticks, 0);
            }
            case WATER -> {
                add(player, StatusEffects.WATER_BREATHING, ticks, 0);
                add(player, StatusEffects.DOLPHINS_GRACE, ticks, 0);
            }
            case AIR -> {
                add(player, StatusEffects.SPEED, ticks, 1);
                add(player, StatusEffects.JUMP_BOOST, ticks, 1);
            }
            case EARTH -> add(player, StatusEffects.RESISTANCE, ticks, 1);
            case LIGHTNING -> {
                add(player, StatusEffects.HASTE, ticks, 1);
                add(player, StatusEffects.SPEED, ticks, 0);
            }
            case ICE -> {
                player.extinguish();
                add(player, StatusEffects.RESISTANCE, ticks, 0);
            }
            case SHADOW -> {
                add(player, StatusEffects.INVISIBILITY, ticks, 0);
                add(player, StatusEffects.NIGHT_VISION, ticks, 0);
            }
            case MAGMA -> {
                add(player, StatusEffects.FIRE_RESISTANCE, ticks, 0);
                add(player, StatusEffects.STRENGTH, ticks, 0);
                add(player, StatusEffects.RESISTANCE, ticks, 0);
            }
            case NATURE -> add(player, StatusEffects.REGENERATION, ticks, 1);
            case LIGHT -> {
                add(player, StatusEffects.ABSORPTION, ticks, 1);
                add(player, StatusEffects.NIGHT_VISION, ticks, 0);
            }
        }
        SpellCaster.spawn(player.getServerWorld(), element.particle(), player.getPos().add(0, 1, 0), 30, 0.6);
    }

    private static void add(ServerPlayerEntity player, net.minecraft.registry.entry.RegistryEntry<
            net.minecraft.entity.effect.StatusEffect> effect, int ticks, int amplifier) {
        player.addStatusEffect(new StatusEffectInstance(effect, ticks, amplifier));
    }

    static void grow(ServerWorld world, BlockPos center, int r, int limit, double chance) {
        int used = 0;
        for (BlockPos p : BlockPos.iterate(center.add(-r, -2, -r), center.add(r, 3, r))) {
            if (used >= limit) return;
            if (world.random.nextDouble() > chance) continue;
            BlockPos pos = p.toImmutable();
            if (world.getBlockState(pos).getBlock() instanceof Fertilizable
                    && BoneMealItem.useOnFertilizable(new ItemStack(Items.BONE_MEAL), world, pos)) {
                used++;
                SpellCaster.spawn(world, ParticleTypes.HAPPY_VILLAGER, pos.toCenterPos().add(0, 0.5, 0), 3, 0.3);
            }
        }
    }

    /** Заполняет кратер водой до уровня края, а на ровной земле делает лужу. */
    private static void pool(ServerWorld world, BlockPos center, int r) {
        int rim = Integer.MAX_VALUE;
        for (int k = 0; k < 8; k++) {
            double angle = k * Math.PI / 4;
            BlockPos edge = surface(world, center.getX() + (int) Math.round(Math.cos(angle) * (r + 2)),
                    center.getY(), center.getZ() + (int) Math.round(Math.sin(angle) * (r + 2)));
            if (edge != null) rim = Math.min(rim, edge.getY());
        }
        int rimLevel = rim;
        cells(world, center, r, (s, dx, dz) -> {
            int depth = rimLevel == Integer.MAX_VALUE ? 0 : rimLevel - s.getY();
            int top = depth > 0 ? Math.min(rimLevel, s.getY() + 4)
                    : (dx * dx + dz * dz <= Math.max(1, r * r * 0.4) ? s.getY() + 1 : s.getY());
            for (int y = s.getY() + 1; y <= top; y++) {
                BlockPos pos = new BlockPos(s.getX(), y, s.getZ());
                if (world.getBlockState(pos).isReplaceable()) world.setBlockState(pos, Blocks.WATER.getDefaultState());
            }
        });
    }

    static void apply(ServerPlayerEntity player, Element element, Vec3d at, double radius, float power, long now) {
        if (element == null) return;
        ServerWorld world = player.getServerWorld();
        int r = Math.max(1, (int) Math.round(radius));
        BlockPos center = BlockPos.ofFloored(at);
        long until = now + 600;

        for (LivingEntity target : SpellCaster.around(player, at, radius + 1)) {
            element.apply(target, now);
            if (element == Element.LIGHT && target.getType().isIn(EntityTypeTags.UNDEAD)) {
                SpellCaster.damage(player, target, 6 * power);
            }
        }
        SpellCaster.spawn(world, element.particle(), at.add(0, 0.5, 0), 40, radius / 2);

        switch (element) {
            case FIRE -> cells(world, center, r, (s, dx, dz) -> {
                BlockPos above = s.up();
                if (world.getBlockState(above).isOf(Blocks.SNOW)) {
                    world.setBlockState(above, Blocks.AIR.getDefaultState());
                } else if (world.getBlockState(s).isOf(Blocks.ICE)) {
                    world.setBlockState(s, Blocks.WATER.getDefaultState());
                } else if (world.random.nextFloat() < 0.4F && world.getBlockState(above).isAir()
                        && Blocks.FIRE.getDefaultState().canPlaceAt(world, above) && Terrain.canEdit(player, above)) {
                    world.setBlockState(above, Blocks.FIRE.getDefaultState());
                }
            });
            case MAGMA -> cells(world, center, r, (s, dx, dz) -> {
                if (world.random.nextFloat() < 0.55F && Terrain.canEdit(player, s)
                        && world.getBlockState(s).getFluidState().isEmpty()) {
                    SpellCaster.temporary(world, s, Blocks.MAGMA_BLOCK.getDefaultState(), until);
                    if (r >= 3 && dx * dx + dz * dz <= 1 && world.getBlockState(s.up()).isAir()) {
                        SpellCaster.temporary(world, s.up(), Blocks.LAVA.getDefaultState(), now + 160);
                    }
                }
            });
            case WATER -> {
                for (BlockPos p : BlockPos.iterate(center.add(-r, -1, -r), center.add(r, 3, r))) {
                    if (world.getBlockState(p).isOf(Blocks.FIRE)) world.setBlockState(p, Blocks.AIR.getDefaultState());
                }
                pool(world, center, r);
            }
            case ICE -> {
                Terrain.freezeWater(player, at, r + 1);
                cells(world, center, r, (s, dx, dz) -> {
                    BlockPos above = s.up();
                    if (world.random.nextFloat() < 0.6F && world.getBlockState(above).isAir()
                            && Blocks.SNOW.getDefaultState().canPlaceAt(world, above)) {
                        SpellCaster.temporary(world, above, Blocks.SNOW.getDefaultState(), until);
                    }
                });
            }
            case AIR -> {
                for (BlockPos p : BlockPos.iterate(center.add(-r, 0, -r), center.add(r, 2, r))) {
                    BlockState state = world.getBlockState(p);
                    if (state.isOf(Blocks.FIRE) || state.isOf(Blocks.SNOW)) {
                        world.setBlockState(p.toImmutable(), Blocks.AIR.getDefaultState());
                    }
                }
                for (LivingEntity target : SpellCaster.around(player, at, radius + 2)) {
                    SpellCaster.push(target, target.getPos().subtract(at), 1.6 * power);
                }
                Abilities.ring(world, ParticleTypes.CLOUD, at, radius + 2, 8, now);
            }
            case EARTH -> cells(world, center, r, (s, dx, dz) -> {
                if (world.random.nextFloat() > 0.18F) return;
                int height = 1 + world.random.nextInt(2) + (power > 2 ? 1 : 0);
                for (int h = 1; h <= height; h++) {
                    BlockPos pos = s.up(h);
                    if (world.getBlockState(pos).isReplaceable() && Terrain.canEdit(player, pos)
                            && world.getOtherEntities(null, new Box(pos), e -> e instanceof LivingEntity).isEmpty()) {
                        SpellCaster.temporary(world, pos, Blocks.MOSSY_COBBLESTONE.getDefaultState(), now + 400);
                    }
                }
            });
            case LIGHTNING -> {
                LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(world);
                if (bolt != null) {
                    bolt.refreshPositionAfterTeleport(at);
                    bolt.setCosmetic(true);
                    world.spawnEntity(bolt);
                }
                for (LivingEntity target : SpellCaster.around(player, at, 3.5)) {
                    SpellCaster.damage(player, target, 6 * power);
                }
                cells(world, center, Math.min(r, 2), (s, dx, dz) -> {
                    if ((world.getBlockState(s).isOf(Blocks.SAND) || world.getBlockState(s).isOf(Blocks.RED_SAND))
                            && Terrain.canEdit(player, s)) {
                        world.setBlockState(s, Blocks.GLASS.getDefaultState());
                    }
                });
            }
            case SHADOW -> {
                cells(world, center, r, (s, dx, dz) -> {
                    if (world.random.nextFloat() < 0.6F && Terrain.canEdit(player, s)
                            && world.getBlockState(s).getFluidState().isEmpty()) {
                        SpellCaster.temporary(world, s, Blocks.SCULK.getDefaultState(), until);
                    }
                });
                SpellCaster.spawn(world, ParticleTypes.SCULK_SOUL, at.add(0, 1, 0), 25, radius / 2);
            }
            case NATURE -> {
                cells(world, center, r, (s, dx, dz) -> {
                    if (world.getBlockState(s).isOf(Blocks.DIRT) && Terrain.canEdit(player, s)) {
                        world.setBlockState(s, Blocks.GRASS_BLOCK.getDefaultState());
                    }
                    BlockPos above = s.up();
                    if (world.getBlockState(s).isOf(Blocks.GRASS_BLOCK) && world.getBlockState(above).isAir()
                            && world.random.nextFloat() < 0.25F) {
                        BlockState flower = switch (world.random.nextInt(4)) {
                            case 0 -> Blocks.POPPY.getDefaultState();
                            case 1 -> Blocks.DANDELION.getDefaultState();
                            case 2 -> Blocks.CORNFLOWER.getDefaultState();
                            default -> Blocks.OXEYE_DAISY.getDefaultState();
                        };
                        world.setBlockState(above, flower);
                    }
                });
                grow(world, center, r, 40, 0.4);
            }
            case LIGHT -> {
                for (int i = 0; i < 24; i++) {
                    SpellCaster.spawn(world, ParticleTypes.END_ROD, at.add(0, i * 0.5, 0), 2, 0.1);
                }
                player.heal(1.0F * power);
            }
        }
    }

    private Impact() {}
}
