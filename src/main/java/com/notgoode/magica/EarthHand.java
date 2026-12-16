package com.notgoode.magica;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Рука земли: вырывает кусок ландшафта, держит перед игроком; повторное заклинание бросает его. */
final class EarthHand {
    private static final class Hold {
        final ServerWorld world;
        final long until;
        final List<BlockState> states = new ArrayList<>();
        final List<BlockPos> origins = new ArrayList<>();
        final List<Vec3d> offsets = new ArrayList<>();
        final List<Entity> displays = new ArrayList<>();
        double distance;
        Vec3d position = Vec3d.ZERO;
        Vec3d from = Vec3d.ZERO;
        Vec3d to = Vec3d.ZERO;
        long flightStart = -1;

        Hold(ServerWorld world, long until) {
            this.world = world;
            this.until = until;
        }
    }

    private static final Map<UUID, Hold> HOLDS = new HashMap<>();

    static boolean cast(ServerPlayerEntity player, float power, long now) {
        Hold current = HOLDS.get(player.getUuid());
        if (current != null) {
            if (current.flightStart < 0) {
                current.from = current.position;
                current.to = player.raycast(40, 1.0F, false).getPos().add(0, 0.5, 0);
                current.flightStart = now;
                SpellCaster.play(player, SoundEvents.ENTITY_BREEZE_SHOOT);
            }
            return true;
        }

        ServerWorld world = player.getServerWorld();
        BlockPos hit = BlockPos.ofFloored(player.raycast(24, 1.0F, false).getPos()
                .add(player.getRotationVec(1.0F).multiply(0.05)));
        BlockPos base = Impact.surface(world, hit.getX(), hit.getY(), hit.getZ());
        if (base == null) return false;
        Hold hold = new Hold(world, now + 200);
        for (int dy = 0; dy >= -1; dy--) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx * dx + dz * dz > 5 || hold.states.size() >= 16) continue;
                    BlockPos pos = base.add(dx, dy, dz);
                    BlockState state = world.getBlockState(pos);
                    if (state.isAir() || !state.getFluidState().isEmpty() || !state.isSolidBlock(world, pos)
                            || !Terrain.canEdit(player, pos)) continue;
                    hold.states.add(state);
                    hold.origins.add(pos);
                    hold.offsets.add(new Vec3d(dx, dy + 0.5, dz));
                    world.breakBlock(pos, false);
                }
            }
        }
        if (hold.states.isEmpty()) return false;
        hold.distance = Math.max(5, Math.min(9, player.getEyePos().distanceTo(base.toCenterPos())));
        for (BlockState state : hold.states) {
            hold.displays.add(Visuals.show(world, state, player.getPos(), 1F, 1F, 1F, 230));
        }
        HOLDS.put(player.getUuid(), hold);
        SpellCaster.play(player, SoundEvents.ENTITY_WARDEN_DIG);

        Abilities.schedule(time -> {
            boolean flying = hold.flightStart >= 0;
            if (!Abilities.valid(player, world) || (!flying && time >= hold.until)) {
                land(player, hold, power, time);
                return false;
            }
            Vec3d center;
            if (!flying) {
                center = player.getEyePos().add(player.getRotationVec(1.0F).multiply(hold.distance));
            } else {
                double t = Math.min(1.0, (time - hold.flightStart + 1) / 6.0);
                center = hold.from.add(hold.to.subtract(hold.from).multiply(t));
                if (t >= 1.0) {
                    hold.position = center;
                    land(player, hold, power, time);
                    return false;
                }
            }
            hold.position = center;
            for (int i = 0; i < hold.displays.size(); i++) {
                Visuals.move(hold.displays.get(i), center.add(hold.offsets.get(i)));
            }
            SpellCaster.spawn(world, new BlockStateParticleEffect(ParticleTypes.BLOCK, hold.states.get(0)), center, 6, 0.9);
            return true;
        });
        return true;
    }

    private static BlockPos groundBelow(ServerWorld world, Vec3d at) {
        int x = (int) Math.floor(at.x);
        int z = (int) Math.floor(at.z);
        for (int y = (int) Math.floor(at.y) + 1; y > world.getBottomY(); y--) {
            BlockPos pos = new BlockPos(x, y, z);
            if (world.getBlockState(pos).isSolidBlock(world, pos) && world.getBlockState(pos.up()).isReplaceable()) {
                return pos;
            }
        }
        return null;
    }

    /** Кладёт вырванные блоки на землю в месте падения и бьёт всех рядом. */
    private static void land(ServerPlayerEntity player, Hold hold, float power, long now) {
        HOLDS.remove(player.getUuid(), hold);
        ServerWorld world = hold.world;
        for (Entity display : hold.displays) Visuals.remove(display);
        BlockPos found = groundBelow(world, hold.position);
        BlockPos ground = found != null ? found : player.getBlockPos().down();
        Vec3d center = ground.up().toCenterPos();

        List<BlockPos> columns = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx * dx + dz * dz > 5) continue;
                BlockPos surface = Impact.surface(world, ground.getX() + dx, ground.getY(), ground.getZ() + dz);
                if (surface != null) columns.add(surface);
            }
        }
        columns.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(ground)));
        int[] stack = new int[Math.max(1, columns.size())];
        for (int i = 0; i < hold.states.size(); i++) {
            BlockState state = hold.states.get(i);
            if (columns.isEmpty()) {
                world.spawnEntity(new ItemEntity(world, center.x, center.y, center.z, new ItemStack(state.getBlock())));
                continue;
            }
            int c = i % columns.size();
            BlockPos spot = columns.get(c).up(1 + stack[c]++);
            if (world.getBlockState(spot).isReplaceable() && Terrain.canEdit(player, spot)) {
                world.setBlockState(spot, state);
            } else {
                world.spawnEntity(new ItemEntity(world, center.x, center.y + 1, center.z, new ItemStack(state.getBlock())));
            }
        }
        SpellCaster.spawn(world, ParticleTypes.EXPLOSION, center.add(0, 0.5, 0), 4, 1.2);
        SpellCaster.spawn(world, new BlockStateParticleEffect(ParticleTypes.BLOCK, hold.states.get(0)),
                center.add(0, 0.5, 0), 60, 1.2);
        SpellCaster.play(player, SoundEvents.BLOCK_STONE_BREAK);
        for (LivingEntity target : SpellCaster.around(player, center, 3.5)) {
            SpellCaster.damage(player, target, 10 * power);
            SpellCaster.push(target, target.getPos().subtract(center), 1.0);
        }
        Impact.apply(player, SpellCaster.element, center, 3, power, now);
    }

    /** При остановке сервера вырванные блоки возвращаются на место. */
    static void releaseAll() {
        for (Hold hold : HOLDS.values()) {
            for (int i = 0; i < hold.origins.size(); i++) {
                if (hold.world.getBlockState(hold.origins.get(i)).isAir()) {
                    hold.world.setBlockState(hold.origins.get(i), hold.states.get(i));
                }
            }
        }
        HOLDS.clear();
    }

    private EarthHand() {}
}
