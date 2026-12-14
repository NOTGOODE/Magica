package com.notgoode.magica;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtFloat;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;

/** Временные 3D-фигуры из блоков (только картинка, без столкновений). */
final class Visuals {
    static final String TAG = "magica_visual";
    static final Map<Entity, Long> SHOWN = new HashMap<>();

    static Entity show(ServerWorld world, BlockState state, Vec3d pos, float sx, float sy, float sz, int ticks) {
        DisplayEntity.BlockDisplayEntity display = EntityType.BLOCK_DISPLAY.create(world);
        if (display == null) return null;
        NbtCompound nbt = display.writeNbt(new NbtCompound());
        nbt.put("block_state", NbtHelper.fromBlockState(state));
        NbtCompound transformation = new NbtCompound();
        transformation.put("translation", floats(-sx / 2, -sy / 2, -sz / 2));
        transformation.put("scale", floats(sx, sy, sz));
        transformation.put("left_rotation", floats(0, 0, 0, 1));
        transformation.put("right_rotation", floats(0, 0, 0, 1));
        nbt.put("transformation", transformation);
        nbt.putInt("teleport_duration", 2);
        NbtCompound brightness = new NbtCompound();
        brightness.putInt("sky", 15);
        brightness.putInt("block", 15);
        nbt.put("brightness", brightness);
        display.readNbt(nbt);
        display.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0, 0);
        display.addCommandTag(TAG);
        SHOWN.put(display, world.getServer().getOverworld().getTime() + ticks);
        world.spawnEntity(display);
        return display;
    }

    static void move(Entity entity, Vec3d pos) {
        if (entity != null) entity.requestTeleport(pos.x, pos.y, pos.z);
    }

    static void remove(Entity entity) {
        if (entity != null) {
            SHOWN.remove(entity);
            entity.discard();
        }
    }

    static void tick(long now) {
        SHOWN.entrySet().removeIf(e -> {
            if (e.getValue() > now) return false;
            e.getKey().discard();
            return true;
        });
    }

    static void clear() {
        SHOWN.keySet().forEach(Entity::discard);
        SHOWN.clear();
    }

    private static NbtList floats(float... values) {
        NbtList list = new NbtList();
        for (float value : values) list.add(NbtFloat.of(value));
        return list;
    }

    private Visuals() {}
}
