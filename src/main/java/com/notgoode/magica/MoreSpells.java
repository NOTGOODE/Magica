package com.notgoode.magica;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.EntityTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Новые заклинания с видимыми эффектами. */
final class MoreSpells {
    private static boolean hostile(LivingEntity entity, ServerPlayerEntity player) {
        return entity instanceof Monster || (entity instanceof MobEntity mob && mob.getTarget() == player);
    }

    static void tsunami(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d forward = new Vec3d(look.x, 0, look.z).normalize();
        Vec3d right = new Vec3d(-forward.z, 0, forward.x);
        Vec3d origin = player.getPos().add(forward.multiply(2));
        Element chosen = SpellCaster.element;
        BlockState skin = Abilities.block(chosen == null ? "water_magic" : chosen.blockName);
        Entity[] wall = new Entity[7];
        for (int i = 0; i < wall.length; i++) wall[i] = Visuals.show(world, skin, origin, 1.3F, 2.5F, 1.3F, 40);
        Set<UUID> hit = new HashSet<>();
        SpellCaster.play(player, SoundEvents.ENTITY_PLAYER_SPLASH_HIGH_SPEED);
        Abilities.schedule(time -> {
            long age = time - now;
            Vec3d front = origin.add(forward.multiply(age * 0.9));
            if (age > 14 || !Abilities.valid(player, world)) {
                for (Entity part : wall) Visuals.remove(part);
                Impact.apply(player, SpellCaster.element != null ? SpellCaster.element : Element.WATER, front, 3, power, time);
                return false;
            }
            for (int i = 0; i < wall.length; i++) {
                Vec3d p = front.add(right.multiply((i - 3) * 1.3)).add(0, 1.25, 0);
                Visuals.move(wall[i], p);
                SpellCaster.spawn(world, ParticleTypes.SPLASH, p.add(0, 1, 0), 8, 0.6);
                SpellCaster.spawn(world, ParticleTypes.FALLING_WATER, p.add(0, 1.5, 0), 3, 0.6);
            }
            for (LivingEntity target : SpellCaster.around(player, front.add(0, 1, 0), 5)) {
                Vec3d rel = target.getPos().subtract(front);
                if (Math.abs(rel.dotProduct(right)) <= 5 && Math.abs(rel.dotProduct(forward)) <= 2
                        && hit.add(target.getUuid())) {
                    SpellCaster.damage(player, target, 8 * power);
                    SpellCaster.soak(target, time + 200);
                    SpellCaster.push(target, forward, 1.8 * power);
                }
            }
            return true;
        });
    }

    static void blizzard(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d center = player.raycast(30, 1.0F, false).getPos();
        SpellCaster.play(player, SoundEvents.BLOCK_GLASS_BREAK);
        Abilities.schedule(time -> {
            long age = time - now;
            if (age > 100 || !Abilities.valid(player, world)) return false;
            Element el = SpellCaster.element != null ? SpellCaster.element : Element.ICE;
            for (int i = 0; i < 40; i++) {
                Vec3d p = center.add((world.random.nextDouble() - 0.5) * 11, 1 + world.random.nextDouble() * 5,
                        (world.random.nextDouble() - 0.5) * 11);
                SpellCaster.spawn(world, ParticleTypes.SNOWFLAKE, p, 1, 0.05);
                if (i % 5 == 0) SpellCaster.spawn(world, el.particle(), p, 1, 0.05);
            }
            if (age % 10 == 0) {
                for (LivingEntity target : SpellCaster.around(player, center, 5.5)) {
                    SpellCaster.damage(player, target, 2 * power);
                    SpellCaster.freeze(target, 40, time);
                }
            }
            if (age % 40 == 0) Impact.apply(player, el, center, 4, power, time);
            return true;
        });
    }

    static void vine(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d start = player.getEyePos().add(look.multiply(1.5)).subtract(0, 0.6, 0);
        Vec3d end = player.raycast(14, 1.0F, false).getPos();
        Vec3d line = end.subtract(start);
        int n = (int) Math.max(3, Math.min(14, line.length()));
        BlockState skin = Abilities.block(SpellCaster.element == null ? "nature_magic" : SpellCaster.element.blockName);
        Set<UUID> hit = new HashSet<>();
        SpellCaster.play(player, SoundEvents.BLOCK_ROOTS_PLACE);
        Abilities.schedule(time -> {
            long age = time - now;
            if (age > n + 20 || !Abilities.valid(player, world)) {
                Impact.apply(player, SpellCaster.element != null ? SpellCaster.element : Element.NATURE, end, 2.5, power, time);
                return false;
            }
            if (age < n) {
                Vec3d p = start.add(line.multiply((age + 1.0) / n));
                Visuals.show(world, skin, p.add(0, Math.sin(age) * 0.2, 0), 0.4F, 0.4F, 0.4F, 25);
                SpellCaster.spawn(world, ParticleTypes.COMPOSTER, p, 10, 0.3);
                SpellCaster.spawn(world, ParticleTypes.SPORE_BLOSSOM_AIR, p, 4, 0.4);
                for (LivingEntity target : SpellCaster.around(player, p, 1.6)) {
                    if (hit.add(target.getUuid())) {
                        SpellCaster.damage(player, target, 6 * power);
                        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 80, 4));
                        if (SpellCaster.element == null) Element.NATURE.apply(target, time);
                    }
                }
            }
            return true;
        });
    }

    static void mirror(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        long until = now + (long) (200 * power);
        UUID id = player.getUuid();
        Abilities.MIRROR.put(id, until);
        Abilities.MIRROR_ELEMENT.put(id, SpellCaster.element);
        BlockState skin = Abilities.block(SpellCaster.element == null ? "light_magic" : SpellCaster.element.blockName);
        Entity[] shards = new Entity[3];
        for (int i = 0; i < shards.length; i++) {
            shards[i] = Visuals.show(world, skin, player.getPos().add(0, 1, 0), 0.5F, 0.9F, 0.5F, (int) (until - now) + 10);
        }
        SpellCaster.play(player, SoundEvents.BLOCK_BEACON_ACTIVATE);
        Abilities.schedule(time -> {
            if (!Abilities.valid(player, world) || time >= until) {
                for (Entity shard : shards) Visuals.remove(shard);
                Abilities.MIRROR.remove(id, until);
                return false;
            }
            for (int i = 0; i < shards.length; i++) {
                double angle = time * 0.25 + i * 2 * Math.PI / shards.length;
                Vec3d p = player.getPos().add(Math.cos(angle) * 1.3, 1.0, Math.sin(angle) * 1.3);
                Visuals.move(shards[i], p);
                SpellCaster.spawn(world, ParticleTypes.END_ROD, p, 1, 0.05);
            }
            return true;
        });
    }

    private static void pull(Entity entity, Vec3d center, double strength) {
        Vec3d delta = center.subtract(entity.getPos());
        if (delta.length() < 0.6) return;
        Vec3d velocity = delta.normalize().multiply(Math.min(strength, delta.length() * 0.25));
        entity.setVelocity(velocity);
        entity.velocityModified = true;
    }

    static void magnet(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        SpellCaster.play(player, SoundEvents.ENTITY_ENDERMAN_TELEPORT);
        Abilities.schedule(time -> {
            long age = time - now;
            if (age > 60 || !Abilities.valid(player, world)) return false;
            Vec3d center = player.getPos().add(0, 1, 0);
            Box box = Box.of(center, 28, 28, 28);
            for (ItemEntity item : world.getEntitiesByClass(ItemEntity.class, box, e -> true)) {
                pull(item, center, 0.9);
                SpellCaster.spawn(world, ParticleTypes.PORTAL, item.getPos(), 2, 0.1);
            }
            for (ExperienceOrbEntity orb : world.getEntitiesByClass(ExperienceOrbEntity.class, box, e -> true)) {
                pull(orb, center, 0.9);
            }
            for (LivingEntity target : SpellCaster.around(player, center, 10)) {
                Vec3d delta = center.subtract(target.getPos()).normalize().multiply(0.12 * power);
                target.addVelocity(delta.x, 0, delta.z);
                target.velocityModified = true;
            }
            SpellCaster.spawn(world, ParticleTypes.REVERSE_PORTAL, center, 25, 1.8);
            return true;
        });
    }

    static void sanctuary(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d center = player.getPos();
        SpellCaster.play(player, SoundEvents.BLOCK_BEACON_POWER_SELECT);
        Abilities.schedule(time -> {
            long age = time - now;
            if (age > 160 || !Abilities.valid(player, world)) return false;
            for (int i = 0; i < 30; i++) {
                double angle = i * Math.PI / 15;
                SpellCaster.spawn(world, ParticleTypes.END_ROD, center.add(Math.cos(angle) * 5, 0.1 + (age % 20) * 0.1,
                        Math.sin(angle) * 5), 1, 0.02);
            }
            SpellCaster.spawn(world, ParticleTypes.HAPPY_VILLAGER, center.add(0, 0.5, 0), 4, 2.5);
            if (age % 20 == 10) {
                if (player.squaredDistanceTo(center) <= 27) player.heal(3 * power);
                for (LivingEntity target : SpellCaster.around(player, center, 5.2)) {
                    if (target instanceof ServerPlayerEntity) {
                        target.heal(3 * power);
                        target.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 40, 1));
                    } else if (target.getType().isIn(EntityTypeTags.UNDEAD)) {
                        SpellCaster.damage(player, target, 4 * power);
                    }
                }
            }
            return true;
        });
    }

    static boolean souls(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        List<LivingEntity> targets = SpellCaster.around(player, player.getPos(), 18).stream()
                .filter(e -> hostile(e, player))
                .sorted(Comparator.comparingDouble(e -> e.squaredDistanceTo(player))).limit(4).toList();
        if (targets.isEmpty()) return false;
        Vec3d from = player.getEyePos();
        SpellCaster.play(player, SoundEvents.ENTITY_EVOKER_CAST_SPELL);
        Abilities.schedule(time -> {
            long age = time - now;
            if (!Abilities.valid(player, world)) return false;
            for (int i = 0; i < targets.size(); i++) {
                Vec3d to = targets.get(i).getBoundingBox().getCenter();
                double t = (age + 1) / 12.0;
                Vec3d p = from.add(to.subtract(from).multiply(t))
                        .add(Math.sin(age + i * 2) * 0.5 * (1 - t), Math.cos(age + i) * 0.4 * (1 - t), 0);
                SpellCaster.spawn(world, ParticleTypes.SOUL_FIRE_FLAME, p, 3, 0.05);
                SpellCaster.spawn(world, ParticleTypes.SOUL, p, 2, 0.1);
            }
            if (age >= 12) {
                for (LivingEntity target : targets) {
                    if (target.isAlive()) {
                        SpellCaster.damage(player, target, 6 * power);
                        player.heal(1.0F);
                    }
                }
                return false;
            }
            return true;
        });
        return true;
    }

    static void mine(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d center = player.raycast(30, 1.0F, false).getPos();
        SpellCaster.play(player, SoundEvents.BLOCK_BELL_RESONATE);
        Abilities.schedule(time -> {
            long age = time - now;
            if (age > 600 || !Abilities.valid(player, world)) return false;
            net.minecraft.particle.ParticleEffect particle =
                    SpellCaster.element != null ? SpellCaster.element.particle() : ParticleTypes.WITCH;
            if (age % 4 == 0) {
                for (int i = 0; i < 16; i++) {
                    double angle = i * Math.PI / 8;
                    SpellCaster.spawn(world, particle, center.add(Math.cos(angle) * 2, 0.1, Math.sin(angle) * 2), 1, 0.02);
                }
            }
            for (LivingEntity target : SpellCaster.around(player, center, 2.2)) {
                if (hostile(target, player)) {
                    world.playSound(null, center.x, center.y, center.z, SoundEvents.ENTITY_GENERIC_EXPLODE.value(),
                            SoundCategory.PLAYERS, 1.5F, 1.2F);
                    SpellCaster.spawn(world, ParticleTypes.EXPLOSION_EMITTER, center.add(0, 0.5, 0), 1, 0);
                    for (LivingEntity victim : SpellCaster.around(player, center, 4)) {
                        SpellCaster.damage(player, victim, 12 * power);
                        SpellCaster.push(victim, victim.getPos().subtract(center), 1.2);
                    }
                    Impact.apply(player, SpellCaster.element, center, 3.5, power, time);
                    return false;
                }
            }
            return true;
        });
    }

    static void blade(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);
        Vec3d forward = new Vec3d(look.x, 0, look.z).normalize();
        net.minecraft.particle.ParticleEffect particle =
                SpellCaster.element != null ? SpellCaster.element.particle() : ParticleTypes.CRIT;
        SpellCaster.play(player, SoundEvents.ENTITY_BREEZE_SHOOT);
        for (int k = -6; k <= 6; k++) {
            double angle = Math.toRadians(k * 10);
            Vec3d dir = new Vec3d(forward.x * Math.cos(angle) - forward.z * Math.sin(angle), 0,
                    forward.x * Math.sin(angle) + forward.z * Math.cos(angle));
            Vec3d p = player.getPos().add(0, 1.1, 0).add(dir.multiply(2.8));
            if (k % 3 == 0) SpellCaster.spawn(world, ParticleTypes.SWEEP_ATTACK, p, 1, 0);
            SpellCaster.spawn(world, particle, p, 6, 0.1);
        }
        for (LivingEntity target : SpellCaster.around(player, player.getPos(), 4)) {
            Vec3d rel = target.getPos().subtract(player.getPos());
            if (new Vec3d(rel.x, 0, rel.z).normalize().dotProduct(forward) > 0.34) {
                SpellCaster.damage(player, target, 8 * power);
                SpellCaster.push(target, rel, 0.8);
            }
        }
    }

    static void collapse(ServerPlayerEntity player, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d center = player.raycast(30, 1.0F, false).getPos();
        BlockState skin = Abilities.block(SpellCaster.element == null ? "earth_magic" : SpellCaster.element.blockName);
        int n = 8;
        Vec3d[] spots = new Vec3d[n];
        Entity[] rocks = new Entity[n];
        boolean[] landed = new boolean[n];
        for (int i = 0; i < n; i++) {
            spots[i] = center.add((world.random.nextDouble() - 0.5) * 7, 0, (world.random.nextDouble() - 0.5) * 7);
        }
        SpellCaster.play(player, SoundEvents.BLOCK_STONE_BREAK);
        Abilities.schedule(time -> {
            long age = time - now;
            boolean pending = false;
            if (!Abilities.valid(player, world)) age = 200;
            for (int i = 0; i < n; i++) {
                if (landed[i]) continue;
                long fall = age - i * 2L;
                if (fall < 0) {
                    pending = true;
                    continue;
                }
                double h = 10 - fall * 1.2;
                if (h > 0.6) {
                    if (rocks[i] == null) rocks[i] = Visuals.show(world, skin, spots[i].add(0, 10, 0), 1.2F, 1.2F, 1.2F, 40);
                    Visuals.move(rocks[i], spots[i].add(0, h, 0));
                    SpellCaster.spawn(world, ParticleTypes.SMOKE, spots[i].add(0, h + 0.8, 0), 4, 0.2);
                    pending = true;
                } else {
                    landed[i] = true;
                    Visuals.remove(rocks[i]);
                    SpellCaster.spawn(world, ParticleTypes.EXPLOSION, spots[i].add(0, 0.4, 0), 2, 0.4);
                    SpellCaster.spawn(world, new net.minecraft.particle.BlockStateParticleEffect(ParticleTypes.BLOCK,
                            net.minecraft.block.Blocks.STONE.getDefaultState()), spots[i].add(0, 0.4, 0), 30, 0.6);
                    world.playSound(null, spots[i].x, spots[i].y, spots[i].z, SoundEvents.BLOCK_STONE_BREAK,
                            SoundCategory.PLAYERS, 1.2F, 0.7F);
                    for (LivingEntity target : SpellCaster.around(player, spots[i], 2.2)) {
                        SpellCaster.damage(player, target, 7 * power);
                        SpellCaster.push(target, target.getPos().subtract(spots[i]), 0.7);
                    }
                }
            }
            if (!pending) {
                Impact.apply(player, SpellCaster.element, center, 4, power, time);
                return false;
            }
            return true;
        });
    }

    private MoreSpells() {}
}
