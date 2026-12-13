package com.notgoode.magica;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Способности, в том числе длящиеся несколько секунд. */
final class Abilities {
    private interface Task {
        /** @return false, когда эффект закончился */
        boolean tick(long now);
    }

    private record Grab(LivingEntity target, ServerWorld world, double distance, long until) {}

    private static final List<Task> TASKS = new ArrayList<>();
    private static final Map<UUID, Grab> GRABS = new HashMap<>();
    private static final Map<MobEntity, Long> STOPPED = new HashMap<>();

    static void tick(long now) {
        TASKS.removeIf(task -> !task.tick(now));
        STOPPED.entrySet().removeIf(e -> {
            if (e.getValue() > now && e.getKey().isAlive()) return false;
            e.getKey().setAiDisabled(false);
            return true;
        });
    }

    static void stopAll() {
        STOPPED.keySet().forEach(mob -> mob.setAiDisabled(false));
        STOPPED.clear();
        GRABS.clear();
        TASKS.clear();
    }

    private static boolean valid(ServerPlayerEntity player, ServerWorld world) {
        return player.isAlive() && !player.isDisconnected() && player.getServerWorld() == world;
    }

    static void lift(ServerPlayerEntity player, float power) {
        LivingEntity target = SpellCaster.beam(player, 24, ParticleTypes.END_ROD, SoundEvents.ENTITY_SHULKER_SHOOT);
        LivingEntity lifted = target != null ? target : player;
        lifted.addStatusEffect(new StatusEffectInstance(StatusEffects.LEVITATION, (int) (50 * power), 2));
        if (lifted == player) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 160, 0));
        }
    }

    /** Повторное заклинание бросает того, кого держит рука. */
    static boolean throwGrabbed(ServerPlayerEntity player) {
        Grab grab = GRABS.remove(player.getUuid());
        if (grab == null || !grab.target().isAlive() || !valid(player, grab.world())) return false;
        grab.target().setVelocity(player.getRotationVec(1.0F).multiply(2.2));
        grab.target().velocityModified = true;
        SpellCaster.play(player, SoundEvents.ENTITY_BREEZE_SHOOT);
        return true;
    }

    static boolean grab(ServerPlayerEntity player, long now) {
        LivingEntity target = SpellCaster.beam(player, 20, ParticleTypes.WITCH, SoundEvents.ENTITY_EVOKER_PREPARE_ATTACK);
        if (target == null || target.getType() == EntityType.ENDER_DRAGON || target.getType() == EntityType.WITHER) {
            return false;
        }
        double distance = Math.max(3, Math.min(10, player.distanceTo(target)));
        Grab grab = new Grab(target, player.getServerWorld(), distance, now + 160);
        GRABS.put(player.getUuid(), grab);
        TASKS.add(time -> {
            if (GRABS.get(player.getUuid()) != grab) return false;
            if (time >= grab.until() || !target.isAlive() || target.getWorld() != grab.world()
                    || !valid(player, grab.world())) {
                GRABS.remove(player.getUuid());
                return false;
            }
            Vec3d look = player.getRotationVec(1.0F);
            Vec3d wanted = player.getEyePos().add(look.multiply(grab.distance()))
                    .subtract(0, target.getHeight() / 2, 0);
            Vec3d move = wanted.subtract(target.getPos()).multiply(0.4);
            if (move.length() > 1.5) move = move.normalize().multiply(1.5);
            target.setVelocity(move);
            target.velocityModified = true;
            target.fallDistance = 0;
            drawHand(grab.world(), target, look);
            return true;
        });
        return true;
    }

    /** Ладонь и пять пальцев из частиц вокруг цели. */
    private static void drawHand(ServerWorld world, LivingEntity target, Vec3d look) {
        Vec3d forward = new Vec3d(look.x, 0, look.z).normalize();
        Vec3d right = new Vec3d(-forward.z, 0, forward.x);
        double w = target.getWidth() / 2 + 0.3;
        Vec3d bottom = target.getPos().subtract(0, 0.2, 0);
        for (int finger = -2; finger <= 2; finger++) {
            for (int k = 0; k <= 4; k++) {
                double t = k / 4.0;
                Vec3d p = bottom.add(right.multiply(finger * w / 2 * (0.4 + t * 0.6)))
                        .add(forward.multiply(Math.sin(t * Math.PI * 0.8) * w))
                        .add(0, t * (target.getHeight() + 0.3), 0);
                SpellCaster.spawn(world, ParticleTypes.WITCH, p, 1, 0);
            }
        }
    }

    static void dispel(ServerPlayerEntity player) {
        LivingEntity target = SpellCaster.beam(player, 20, ParticleTypes.END_ROD, SoundEvents.BLOCK_BEACON_DEACTIVATE);
        if (target != null) {
            target.clearStatusEffects();
            cleanse(target);
        } else {
            // на себя: только вредные эффекты
            for (StatusEffectInstance effect : List.copyOf(player.getStatusEffects())) {
                if (effect.getEffectType().value().getCategory() == StatusEffectCategory.HARMFUL) {
                    player.removeStatusEffect(effect.getEffectType());
                }
            }
            cleanse(player);
        }
    }

    private static void cleanse(LivingEntity entity) {
        entity.extinguish();
        entity.setFrozenTicks(0);
        SpellCaster.forget(entity);
        if (entity instanceof MobEntity mob && STOPPED.remove(mob) != null) mob.setAiDisabled(false);
        GRABS.values().removeIf(grab -> grab.target() == entity);
        SpellCaster.spawn((ServerWorld) entity.getWorld(), ParticleTypes.HAPPY_VILLAGER,
                entity.getPos().add(0, 1, 0), 30, 0.5);
    }

    static boolean blink(ServerPlayerEntity player) {
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d hit = player.raycast(24, 1.0F, false).getPos();
        double max = hit.distanceTo(player.getEyePos());
        // отступаем назад, пока игрок не поместится
        for (double d = max - 0.5; d > 1; d -= 0.5) {
            Vec3d to = player.getEyePos().add(look.multiply(d));
            Vec3d delta = to.subtract(player.getPos());
            if (player.getWorld().isSpaceEmpty(player, player.getBoundingBox().offset(delta))) {
                SpellCaster.spawn(player.getServerWorld(), ParticleTypes.PORTAL, player.getPos().add(0, 1, 0), 60, 0.5);
                player.stopRiding();
                player.requestTeleport(to.x, to.y, to.z);
                player.fallDistance = 0;
                SpellCaster.play(player, SoundEvents.ENTITY_ENDERMAN_TELEPORT);
                return true;
            }
        }
        return false;
    }

    static void blackHole(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d center = player.raycast(20, 1.0F, false).getPos().subtract(look).add(0, 1, 0);
        SpellCaster.play(player, SoundEvents.BLOCK_PORTAL_TRIGGER);
        TASKS.add(time -> {
            if (!valid(player, world)) return false;
            boolean end = time >= now + 80;
            SpellCaster.spawn(world, ParticleTypes.SQUID_INK, center, 8, 0.2);
            SpellCaster.spawn(world, ParticleTypes.REVERSE_PORTAL, center, 30, 1.0);
            for (LivingEntity target : SpellCaster.around(player, center, 8)) {
                if (end) {
                    SpellCaster.damage(player, target, 10 * power);
                } else {
                    Vec3d pull = center.subtract(target.getPos()).normalize().multiply(0.18 * power);
                    target.addVelocity(pull.x, pull.y, pull.z);
                    target.velocityModified = true;
                    target.fallDistance = 0;
                }
            }
            if (end) SpellCaster.spawn(world, ParticleTypes.SONIC_BOOM, center, 1, 0);
            return !end;
        });
    }

    static void meteor(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d impact = player.raycast(40, 1.0F, false).getPos();
        SpellCaster.play(player, SoundEvents.ITEM_FIRECHARGE_USE);
        TASKS.add(time -> {
            if (!valid(player, world)) return false;
            long left = now + 25 - time;
            if (left > 0) {
                Vec3d pos = impact.add(left * 0.3, left, 0);
                SpellCaster.spawn(world, ParticleTypes.FLAME, pos, 40, 0.6);
                SpellCaster.spawn(world, ParticleTypes.LARGE_SMOKE, pos, 15, 0.6);
                SpellCaster.spawn(world, ParticleTypes.LAVA, pos, 5, 0.3);
                return true;
            }
            SpellCaster.spawn(world, ParticleTypes.EXPLOSION_EMITTER, impact, 2, 0.5);
            world.playSound(null, impact.x, impact.y, impact.z, SoundEvents.ENTITY_GENERIC_EXPLODE.value(),
                    net.minecraft.sound.SoundCategory.PLAYERS, 3.0F, 0.7F);
            for (LivingEntity target : SpellCaster.around(player, impact, 5)) {
                target.setOnFireFor(6);
                SpellCaster.damage(player, target, 16 * power);
                SpellCaster.push(target, target.getPos().subtract(impact), 1.2);
            }
            return false;
        });
    }

    static void timeStop(ServerPlayerEntity player, float power, long now) {
        SpellCaster.play(player, SoundEvents.BLOCK_BELL_RESONATE);
        for (LivingEntity target : SpellCaster.around(player, player.getPos(), 10)) {
            if (target instanceof MobEntity mob && target.getType() != EntityType.ENDER_DRAGON
                    && target.getType() != EntityType.WITHER && (!mob.isAiDisabled() || STOPPED.containsKey(mob))) {
                mob.setAiDisabled(true);
                STOPPED.put(mob, now + (long) (80 * power));
                SpellCaster.spawn(player.getServerWorld(), ParticleTypes.END_ROD, mob.getPos().add(0, 1, 0), 15, 0.4);
            }
        }
    }

    static void heal(ServerPlayerEntity player, float power) {
        LivingEntity target = SpellCaster.beam(player, 16, ParticleTypes.HEART, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME);
        LivingEntity healed = target != null ? target : player;
        healed.heal(6 * power);
        healed.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 100, 1));
        SpellCaster.spawn(player.getServerWorld(), ParticleTypes.HEART, healed.getPos().add(0, 1.5, 0), 8, 0.5);
    }

    private Abilities() {}
}
