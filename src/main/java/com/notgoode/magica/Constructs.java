package com.notgoode.magica;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Запуск столпа: откуда и как он вызывает свои заклинания. */
final class Constructs {
    static boolean run(ServerPlayerEntity player, Constructor.Part part, boolean shout, long now) {
        ServerWorld world = player.getServerWorld();
        switch (part.form()) {
            case FRONT -> {
                return SpellCaster.runActions(player, part.actions(), part.element(), shout, now);
            }
            case ECHO -> {
                boolean worked = SpellCaster.runActions(player, part.actions(), part.element(), shout, now);
                int[] left = {2};
                long[] next = {now + 20};
                Abilities.schedule(time -> {
                    if (!Abilities.valid(player, world)) return false;
                    if (time < next[0]) return true;
                    next[0] += 20;
                    SpellCaster.runActions(player, part.actions(), part.element(), shout, time);
                    return --left[0] > 0;
                });
                return worked;
            }
            case ORB -> {
                orbs(player, part, 1, shout, now);
                return true;
            }
            case ORBS -> {
                orbs(player, part, 3, shout, now);
                return true;
            }
            default -> {
            }
        }
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d forward = new Vec3d(look.x, 0, look.z).normalize();
        Vec3d right = new Vec3d(-forward.z, 0, forward.x);
        List<Vec3d> offsets = new ArrayList<>();
        switch (part.form()) {
            case ABOVE -> offsets.add(new Vec3d(0, 4, 0));
            case LEFT -> offsets.add(right.multiply(-2.5));
            case RIGHT -> offsets.add(right.multiply(2.5));
            case BEHIND -> offsets.add(forward.multiply(-2.5));
            case SIDES -> {
                offsets.add(right.multiply(-2.5));
                offsets.add(right.multiply(2.5));
            }
            case AROUND -> {
                offsets.add(forward.multiply(3));
                offsets.add(forward.multiply(-3));
                offsets.add(right.multiply(3));
                offsets.add(right.multiply(-3));
            }
            default -> offsets.add(Vec3d.ZERO);
        }
        Vec3d aim = player.raycast(40, 1.0F, false).getPos();
        boolean worked = false;
        for (Vec3d offset : offsets) {
            worked |= emit(player, player.getPos().add(offset), aim, part, shout, now);
        }
        return worked;
    }

    /** Заклинатель на мгновение «переезжает» в точку и смотрит на цель, заклинания работают оттуда. */
    static boolean emit(ServerPlayerEntity player, Vec3d feet, Vec3d aim, Constructor.Part part, boolean shout, long now) {
        Vec3d oldPos = player.getPos();
        float oldYaw = player.getYaw();
        float oldPitch = player.getPitch();
        double eye = player.getEyeY() - player.getY();
        Vec3d dir = aim.subtract(feet.add(0, eye, 0));
        if (dir.lengthSquared() < 0.01) dir = player.getRotationVec(1.0F);
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(dir.y, Math.hypot(dir.x, dir.z)));
        try {
            player.setPosition(feet.x, feet.y, feet.z);
            player.setYaw(yaw);
            player.setPitch(pitch);
            return SpellCaster.runActions(player, part.actions(), part.element(), shout, now);
        } finally {
            player.setPosition(oldPos.x, oldPos.y, oldPos.z);
            player.setYaw(oldYaw);
            player.setPitch(oldPitch);
        }
    }

    private static boolean hostile(LivingEntity entity, ServerPlayerEntity player) {
        return entity instanceof Monster || (entity instanceof MobEntity mob && mob.getTarget() == player);
    }

    /** Сферы летают вокруг игрока и сами стреляют заклинаниями столпа по ближайшему врагу. */
    private static void orbs(ServerPlayerEntity player, Constructor.Part part, int count, boolean shout, long now) {
        ServerWorld world = player.getServerWorld();
        BlockState skin = Abilities.block(part.element() == null ? "light_magic" : part.element().blockName);
        ParticleEffect particle = part.element() != null ? part.element().particle() : ParticleTypes.END_ROD;
        Entity[] orb = new Entity[count];
        for (int i = 0; i < count; i++) {
            orb[i] = Visuals.show(world, skin, player.getPos().add(0, 2, 0), 0.7F, 0.7F, 0.7F, 170);
        }
        SpellCaster.play(player, net.minecraft.sound.SoundEvents.BLOCK_BEACON_ACTIVATE);
        Abilities.schedule(time -> {
            long age = time - now;
            if (age > 160 || !Abilities.valid(player, world)) {
                for (Entity e : orb) Visuals.remove(e);
                return false;
            }
            for (int i = 0; i < count; i++) {
                double angle = age * 0.12 + i * 2 * Math.PI / count;
                Vec3d pos = player.getPos().add(Math.cos(angle) * 2.2, 1.6 + Math.sin(age * 0.1 + i) * 0.3,
                        Math.sin(angle) * 2.2);
                Visuals.move(orb[i], pos);
                SpellCaster.spawn(world, particle, pos, 4, 0.2);
                SpellCaster.spawn(world, ParticleTypes.END_ROD, pos, 1, 0.05);
                if ((age + i * 8L) % 30 == 20) pulse(player, part, shout, time, pos, particle);
            }
            return true;
        });
    }

    private static void pulse(ServerPlayerEntity player, Constructor.Part part, boolean shout, long now, Vec3d orb,
                              ParticleEffect particle) {
        LivingEntity target = SpellCaster.around(player, orb, 16).stream()
                .filter(e -> hostile(e, player))
                .min(Comparator.comparingDouble(e -> e.squaredDistanceTo(orb))).orElse(null);
        Vec3d aim = target != null ? target.getBoundingBox().getCenter() : player.raycast(40, 1.0F, false).getPos();
        Vec3d step = aim.subtract(orb);
        int points = (int) Math.min(40, step.length() * 2);
        for (int i = 1; i <= points; i++) {
            SpellCaster.spawn(player.getServerWorld(), particle, orb.add(step.multiply((double) i / points)), 1, 0.03);
        }
        double eye = player.getEyeY() - player.getY();
        emit(player, orb.subtract(0, eye, 0), aim, part, shout, now);
    }

    private Constructs() {}
}
