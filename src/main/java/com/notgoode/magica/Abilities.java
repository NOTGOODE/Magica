package com.notgoode.magica;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.IronGolemEntity;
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
        SUMMONS.entrySet().removeIf(e -> {
            if (e.getValue() > now && e.getKey().isAlive()) return false;
            e.getKey().discard();
            return true;
        });
        STOPPED.entrySet().removeIf(e -> {
            if (e.getValue() > now && e.getKey().isAlive()) return false;
            e.getKey().setAiDisabled(false);
            return true;
        });
    }

    static void stopAll() {
        STOPPED.keySet().forEach(mob -> mob.setAiDisabled(false));
        STOPPED.clear();
        SUMMONS.keySet().forEach(LivingEntity::discard);
        SUMMONS.clear();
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

    static final Map<LivingEntity, Long> SUMMONS = new HashMap<>();

    static boolean dash(ServerPlayerEntity player, float power) {
        Vec3d look = player.getRotationVec(1.0F);
        player.addVelocity(look.x * 2.0 * power, look.y * 0.8 + 0.2, look.z * 2.0 * power);
        player.velocityModified = true;
        player.fallDistance = 0;
        SpellCaster.play(player, SoundEvents.ENTITY_BREEZE_JUMP);
        return true;
    }

    static boolean spikes(ServerPlayerEntity player, float power) {
        ServerWorld world = player.getServerWorld();
        Vec3d center = player.raycast(20, 1.0F, false).getPos();
        SpellCaster.play(player, SoundEvents.BLOCK_GLASS_BREAK);
        for (int i = 0; i < 40; i++) {
            Vec3d spot = center.add((world.random.nextDouble() - 0.5) * 7, 0, (world.random.nextDouble() - 0.5) * 7);
            for (int h = 0; h < 6; h++) SpellCaster.spawn(world, ParticleTypes.SNOWFLAKE, spot.add(0, h * 0.25, 0), 1, 0);
        }
        for (LivingEntity target : SpellCaster.around(player, center, 4)) {
            SpellCaster.damage(player, target, 8 * power);
            target.addVelocity(0, 0.8, 0);
            target.velocityModified = true;
        }
        return true;
    }

    static boolean chain(ServerPlayerEntity player, float power) {
        LivingEntity target = SpellCaster.beam(player, 24, ParticleTypes.ELECTRIC_SPARK,
                SoundEvents.ENTITY_LIGHTNING_BOLT_IMPACT);
        if (target == null) return false;
        List<LivingEntity> hit = new ArrayList<>();
        float damage = 10 * power;
        while (target != null && hit.size() < 5) {
            hit.add(target);
            SpellCaster.damage(player, target, damage);
            damage *= 0.8F;
            Vec3d from = target.getBoundingBox().getCenter();
            LivingEntity next = SpellCaster.around(player, from, 7).stream()
                    .filter(e -> !hit.contains(e) && e instanceof net.minecraft.entity.mob.Monster)
                    .min(java.util.Comparator.comparingDouble(e -> e.squaredDistanceTo(from)))
                    .orElse(null);
            if (next != null) {
                Vec3d step = next.getBoundingBox().getCenter().subtract(from);
                for (int i = 1; i < 14; i++) {
                    SpellCaster.spawn(player.getServerWorld(), ParticleTypes.ELECTRIC_SPARK,
                            from.add(step.multiply(i / 14.0)), 3, 0.08);
                }
            }
            target = next;
        }
        return true;
    }

    static boolean invisibility(ServerPlayerEntity player, float power) {
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, (int) (200 * power), 0));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, (int) (200 * power), 0));
        SpellCaster.play(player, SoundEvents.ENTITY_ILLUSIONER_MIRROR_MOVE);
        return true;
    }

    static boolean guardian(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        IronGolemEntity golem = EntityType.IRON_GOLEM.create(world);
        if (golem == null) return false;
        golem.refreshPositionAndAngles(player.getX() + 1.5, player.getY(), player.getZ(), player.getYaw(), 0);
        if (!world.isSpaceEmpty(golem)) golem.refreshPositionAndAngles(player.getX(), player.getY(), player.getZ(), 0, 0);
        golem.setPlayerCreated(true);
        world.spawnEntity(golem);
        SUMMONS.put(golem, now + (long) (400 * power));
        SpellCaster.play(player, SoundEvents.ENTITY_EVOKER_PREPARE_SUMMON);
        return true;
    }

    static boolean swap(ServerPlayerEntity player) {
        LivingEntity target = SpellCaster.beam(player, 24, ParticleTypes.PORTAL, SoundEvents.ENTITY_ENDERMAN_TELEPORT);
        if (target == null || target.getType() == EntityType.ENDER_DRAGON || target.getType() == EntityType.WITHER) {
            return false;
        }
        Vec3d mine = player.getPos();
        Vec3d theirs = target.getPos();
        player.stopRiding();
        target.stopRiding();
        player.requestTeleport(theirs.x, theirs.y, theirs.z);
        target.requestTeleport(mine.x, mine.y, mine.z);
        return true;
    }

    static boolean drain(ServerPlayerEntity player, float power) {
        LivingEntity target = SpellCaster.beam(player, 20, ParticleTypes.DAMAGE_INDICATOR,
                SoundEvents.ENTITY_EVOKER_CAST_SPELL);
        if (target == null) return false;
        SpellCaster.damage(player, target, 7 * power);
        player.heal(5 * power);
        SpellCaster.spawn(player.getServerWorld(), ParticleTypes.HEART, player.getPos().add(0, 1.5, 0), 5, 0.4);
        return true;
    }

    static boolean roots(ServerPlayerEntity player, float power) {
        LivingEntity target = SpellCaster.beam(player, 24, ParticleTypes.COMPOSTER, SoundEvents.BLOCK_ROOTS_PLACE);
        if (target == null) return false;
        int ticks = (int) (120 * power);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, ticks, 9));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.WITHER, ticks, 0));
        return true;
    }

    static boolean poison(ServerPlayerEntity player, float power) {
        Vec3d center = player.raycast(20, 1.0F, false).getPos();
        SpellCaster.play(player, SoundEvents.ENTITY_SPLASH_POTION_BREAK);
        SpellCaster.spawn(player.getServerWorld(), ParticleTypes.SNEEZE, center.add(0, 0.8, 0), 250, 2);
        for (LivingEntity target : SpellCaster.around(player, center, 5)) {
            target.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, (int) (160 * power), 1));
            target.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, (int) (160 * power), 0));
        }
        return true;
    }

    static boolean dome(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        SpellCaster.play(player, SoundEvents.BLOCK_BEACON_ACTIVATE);
        TASKS.add(time -> {
            if (!valid(player, world) || time >= now + (long) (120 * power)) return false;
            Vec3d center = player.getPos().add(0, 1, 0);
            for (int i = 0; i < 40; i++) {
                Vec3d direction = new Vec3d(world.random.nextGaussian(), Math.abs(world.random.nextGaussian()),
                        world.random.nextGaussian()).normalize();
                SpellCaster.spawn(world, ParticleTypes.END_ROD, center.add(direction.multiply(4)), 1, 0);
            }
            for (LivingEntity target : SpellCaster.around(player, center, 4)) {
                if (target instanceof net.minecraft.entity.mob.Monster) {
                    SpellCaster.push(target, target.getPos().subtract(player.getPos()), 0.6);
                }
            }
            return true;
        });
        return true;
    }

    private Abilities() {}
}
