package com.notgoode.magica;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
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

    /** Длящийся эффект помнит стихию своего заклинания. */
    private static void schedule(Task task) {
        Element element = SpellCaster.element;
        TASKS.add(now -> {
            SpellCaster.element = element;
            try {
                return task.tick(now);
            } finally {
                SpellCaster.element = null;
            }
        });
    }

    static boolean isGrabbed(LivingEntity entity) {
        return GRABS.values().stream().anyMatch(grab -> grab.target() == entity);
    }

    private static BlockState block(String name) {
        return Registries.BLOCK.get(Identifier.of(Magica.MOD_ID, name)).getDefaultState();
    }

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
        if (target != null && SpellCaster.element != null) {
            SpellCaster.element.apply(target, player.getServer().getOverworld().getTime());
        }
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
        Element element = SpellCaster.element;
        BlockState skin = block(element == null ? "hand_magic" : element.blockName);
        if (target instanceof ServerPlayerEntity victim) {
            victim.sendMessage(Text.literal("§c§lВас схватили! Крикните «очищение»"), false);
        }
        // ладонь, четыре пальца и большой палец
        float w = target.getWidth() + 0.5F;
        float h = target.getHeight() + 0.3F;
        Entity[] parts = new Entity[6];
        parts[0] = Visuals.show(grab.world(), skin, target.getPos(), w, 0.3F, w, 170);
        for (int i = 1; i < 6; i++) {
            parts[i] = Visuals.show(grab.world(), skin, target.getPos(), 0.22F, h * (i == 5 ? 0.5F : 0.8F), 0.22F, 170);
        }
        schedule(time -> {
            if (GRABS.get(player.getUuid()) != grab || time >= grab.until() || !target.isAlive()
                    || target.getWorld() != grab.world() || !valid(player, grab.world())) {
                GRABS.remove(player.getUuid(), grab);
                for (Entity part : parts) Visuals.remove(part);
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

            Vec3d forward = new Vec3d(look.x, 0, look.z).normalize();
            Vec3d right = new Vec3d(-forward.z, 0, forward.x);
            Vec3d base = target.getPos().add(0, -0.15, 0);
            Visuals.move(parts[0], base);
            for (int i = 1; i <= 4; i++) {
                Visuals.move(parts[i], base.add(right.multiply((i - 2.5) * w / 3.5))
                        .add(forward.multiply(w / 2)).add(0, h * 0.4, 0));
            }
            Visuals.move(parts[5], base.add(right.multiply(w / 2 + 0.1)).add(0, h * 0.25, 0));
            SpellCaster.spawn(grab.world(), element == null ? ParticleTypes.WITCH : element.particle(),
                    target.getPos().add(0, target.getHeight() / 2, 0), 8, w / 2);

            if (element != null) {
                if (element == Element.WATER) {
                    target.setAir(0);
                    SpellCaster.spawn(grab.world(), ParticleTypes.BUBBLE_POP, target.getEyePos(), 10, 0.3);
                }
                if (time % 20 == 0) SpellCaster.damage(player, target, 2);
            }
            return true;
        });
        return true;
    }

    static void dispel(ServerPlayerEntity player) {
        long now = player.getServer().getOverworld().getTime();
        if (isGrabbed(player) && !SpellCaster.shouted) {
            player.sendMessage(Text.literal("§cГромче! Крикните «очищение»"), true);
            return;
        }
        boolean troubled = isGrabbed(player) || player.isOnFire() || SpellCaster.isFrozen(player, now)
                || player.getStatusEffects().stream()
                .anyMatch(e -> e.getEffectType().value().getCategory() == StatusEffectCategory.HARMFUL);
        LivingEntity target = troubled ? null
                : SpellCaster.beam(player, 20, ParticleTypes.END_ROD, SoundEvents.BLOCK_BEACON_DEACTIVATE);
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
            player.setAir(player.getMaxAir());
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
        Entity core = Visuals.show(world, block("void_core"), center, 1.4F, 1.4F, 1.4F, 90);
        Entity shell = Visuals.show(world, block("shadow_magic"), center, 2.0F, 0.15F, 2.0F, 90);
        schedule(time -> {
            if (!valid(player, world)) return false;
            boolean end = time >= now + 80;
            if (end) {
                Visuals.remove(core);
                Visuals.remove(shell);
            } else {
                Visuals.move(shell, center.add(0, Math.sin(time * 0.3) * 0.8, 0));
            }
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
        drop(player, player.raycast(40, 1.0F, false).getPos(), power, now, 2.6F);
    }

    static void starfall(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d center = player.raycast(40, 1.0F, false).getPos();
        for (int i = 0; i < 7; i++) {
            Vec3d spot = center.add((world.random.nextDouble() - 0.5) * 14, 0, (world.random.nextDouble() - 0.5) * 14);
            drop(player, spot, power * 0.7F, now + i * 6L, 1.3F);
        }
    }

    private static void drop(ServerPlayerEntity player, Vec3d impact, float power, long start, float size) {
        ServerWorld world = player.getServerWorld();
        SpellCaster.play(player, SoundEvents.ITEM_FIRECHARGE_USE);
        Entity[] rock = new Entity[1];
        schedule(time -> {
            if (!valid(player, world)) {
                Visuals.remove(rock[0]);
                return false;
            }
            if (time < start) return true;
            long left = start + 25 - time;
            if (left > 0) {
                Vec3d pos = impact.add(left * 0.3, left, 0);
                if (rock[0] == null) rock[0] = Visuals.show(world, block("meteor_core"), pos, size, size, size, 40);
                Visuals.move(rock[0], pos);
                SpellCaster.spawn(world, ParticleTypes.FLAME, pos, 30, size / 3);
                SpellCaster.spawn(world, ParticleTypes.LARGE_SMOKE, pos.add(0.5, 1.2, 0), 12, size / 4);
                SpellCaster.spawn(world, ParticleTypes.LAVA, pos, 4, 0.3);
                return true;
            }
            Visuals.remove(rock[0]);
            SpellCaster.spawn(world, ParticleTypes.EXPLOSION_EMITTER, impact, 1, 0.5);
            Terrain.explode(player, impact, size * 1.8F);
            for (LivingEntity target : SpellCaster.around(player, impact, size + 2.5)) {
                target.setOnFireFor(6);
                SpellCaster.damage(player, target, 16 * power);
                SpellCaster.push(target, target.getPos().subtract(impact), 1.2);
            }
            return false;
        });
    }

    /** Летящий камень: только картинка, урон наносит луч. */
    static void boulder(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        Vec3d start = player.getEyePos().add(player.getRotationVec(1.0F));
        Vec3d step = player.raycast(24, 1.0F, false).getPos().subtract(start).multiply(1.0 / 6);
        Entity stone = Visuals.show(world, block(SpellCaster.element == null ? "earth_magic"
                : SpellCaster.element.blockName), start, 0.8F, 0.8F, 0.8F, 8);
        long begin = player.getServer().getOverworld().getTime();
        schedule(time -> {
            long age = time - begin;
            if (age > 6) {
                Visuals.remove(stone);
                return false;
            }
            Visuals.move(stone, start.add(step.multiply(age)));
            return true;
        });
    }

    static void tornado(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d forward = new Vec3d(look.x, 0, look.z).normalize();
        Vec3d origin = player.getPos().add(forward.multiply(3));
        SpellCaster.play(player, SoundEvents.ENTITY_BREEZE_SHOOT);
        schedule(time -> {
            long age = time - now;
            if (!valid(player, world) || age > 100) return false;
            Vec3d center = origin.add(forward.multiply(age * 0.15));
            for (int i = 0; i < 30; i++) {
                double h = i * 0.2;
                double angle = age * 0.6 + i * 0.7;
                double r = 0.4 + h * 0.3;
                SpellCaster.spawn(world, ParticleTypes.CLOUD,
                        center.add(Math.cos(angle) * r, h, Math.sin(angle) * r), 1, 0);
            }
            for (LivingEntity target : SpellCaster.around(player, center.add(0, 2, 0), 4)) {
                Vec3d in = center.subtract(target.getPos());
                target.setVelocity(in.x * 0.2 - in.z * 0.25, 0.35, in.z * 0.2 + in.x * 0.25);
                target.velocityModified = true;
                if (age % 20 == 0) SpellCaster.damage(player, target, 3 * power);
            }
            return true;
        });
    }

    static void gravity(ServerPlayerEntity player, float power) {
        Vec3d center = player.raycast(24, 1.0F, false).getPos();
        SpellCaster.play(player, SoundEvents.ENTITY_WARDEN_SONIC_BOOM);
        SpellCaster.spawn(player.getServerWorld(), ParticleTypes.REVERSE_PORTAL, center.add(0, 2, 0), 200, 2.5);
        Visuals.show(player.getServerWorld(), block("shadow_magic"), center.add(0, 0.1, 0), 9, 0.1F, 9, 20);
        for (LivingEntity target : SpellCaster.around(player, center, 6)) {
            target.setVelocity(0, -2.5, 0);
            target.velocityModified = true;
            SpellCaster.damage(player, target, 9 * power);
            target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 100, 4));
        }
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
        Terrain.freezeWater(player, center, 4);
        for (int i = 0; i < 14; i++) {
            Vec3d tip = center.add((world.random.nextDouble() - 0.5) * 7, 0.6, (world.random.nextDouble() - 0.5) * 7);
            Visuals.show(world, block("ice_magic"), tip, 0.35F, 1.2F + world.random.nextFloat(), 0.35F, 30);
        }
        for (int i = 0; i < 40; i++) {
            Vec3d spot = center.add((world.random.nextDouble() - 0.5) * 7, 0, (world.random.nextDouble() - 0.5) * 7);
            for (int h = 0; h < 6; h++) SpellCaster.spawn(world, ParticleTypes.SNOWFLAKE, spot.add(0, h * 0.25, 0), 1, 0);
        }
        for (LivingEntity target : SpellCaster.around(player, center, 4)) {
            SpellCaster.damage(player, target, 8 * power);
            SpellCaster.freeze(target, 60, player.getServer().getOverworld().getTime());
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
        schedule(time -> {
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
